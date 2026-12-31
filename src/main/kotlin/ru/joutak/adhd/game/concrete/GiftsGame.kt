package ru.joutak.adhd.game.concrete

import com.destroystokyo.paper.profile.ProfileProperty
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import net.kyori.adventure.title.Title
import org.bukkit.Bukkit
import org.bukkit.GameMode
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.Particle
import org.bukkit.Sound
import org.bukkit.World
import org.bukkit.block.Block
import org.bukkit.block.Skull
import org.bukkit.entity.Player
import org.bukkit.inventory.ItemStack
import ru.joutak.adhd.ADHDPlugin
import ru.joutak.adhd.config.map.meta.concrete.GiftsMapMeta
import ru.joutak.adhd.game.Game
import ru.joutak.adhd.game.GameState
import ru.joutak.adhd.game.mode.meta.ModeMeta
import ru.joutak.adhd.game.mode.meta.concrete.GiftsModeMeta
import ru.joutak.adhd.tournament.TournamentManager
import ru.joutak.adhd.world.Arena
import ru.joutak.adhd.world.SpawnPoint
import java.util.UUID
import java.util.logging.Level
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.random.Random

/**
 * 1v1 mode: gifts are scattered over the walkable floor of the arena map, the player who picks up
 * more of them wins.
 *
 * A gift is a placed PLAYER_HEAD block standing on a real floor block (no runtime platform, no
 * entity, no item stack): the mode listener resolves a click or a break attempt on that block into a
 * point, the block itself is removed, so gifts cannot leak after the round.
 *
 * The playfield is derived from the arena spawns on every round. The map supplies only the placement
 * rectangle as offsets from the spawn bounding box ([GiftsMapMeta]), because WorldManager shifts the
 * spawns (and with them the whole arena copy) by 512 blocks per copy while map metas stay unshifted.
 */
class GiftsGame : Game() {

    private data class Gift(val x: Int, val y: Int, val z: Int) {
        var collected: Boolean = false
    }

    /** A block placed by a participant during the round; removed again in [finish]. */
    private data class PlacedBlock(val x: Int, val y: Int, val z: Int, val material: Material)

    private data class Rect(val minX: Int, val maxX: Int, val minZ: Int, val maxZ: Int) {

        fun contains(x: Int, z: Int): Boolean = x in minX..maxX && z in minZ..maxZ

        fun expanded(by: Int): Rect = Rect(minX - by, maxX + by, minZ - by, maxZ + by)
    }

    lateinit var worldName: String
    lateinit var arena: Arena
    lateinit var members: Set<UUID>
    lateinit var meta: GiftsModeMeta

    var state = GameState.START
    val result = mutableMapOf<UUID, Double>()
    val scores = mutableMapOf<UUID, Int>()
    private var gifts = mutableListOf<Gift>()

    /**
     * Blocks the participants placed out of the temporary building stack, keyed by block position.
     * [finish] deletes exactly these blocks, so the arena copy is left as it was before the round.
     */
    private val placedBlocks = LinkedHashMap<Long, PlacedBlock>()

    var ticks = 0

    private val ticketChunks = mutableSetOf<Pair<Int, Int>>()

    override fun start(worldName: String, arena: Arena, members: Set<UUID>, modeMeta: ModeMeta?) {
        this.worldName = worldName
        this.arena = arena
        this.members = members
        meta = modeMeta as? GiftsModeMeta
            ?: throw IllegalArgumentException("GiftsGame requires GiftsModeMeta.")

        state = GameState.START
        result.clear()
        scores.clear()
        gifts = mutableListOf()
        placedBlocks.clear()
        ticketsReleased()
        ticks = 0

        val world = Bukkit.getWorld(worldName) ?: error("World $worldName not found")

        val mapMeta = arena.metas[MAP_META_KEY] as? GiftsMapMeta ?: GiftsMapMeta()
        val rect = placementRect(mapMeta)

        for (spawn in arena.spawnPoints) {
            tickets(world, spawn)
        }

        tickets(world, rect.expanded(TICKET_MARGIN))

        val placed = try {
            scatterGifts(world, rect, mapMeta)
        } catch (t: Throwable) {
            ADHDPlugin.instance.logger.log(Level.SEVERE, "Gifts: scatter failed in $rect of $worldName", t)
            finish()
            return
        }

        if (placed == 0) {
            ADHDPlugin.instance.logger.warning(
                "Gifts: no gift could be placed in $rect of $worldName, aborting the round",
            )
            finish()
            return
        }

        members.forEachIndexed { index, uuid ->
            scores[uuid] = 0

            val player = Bukkit.getPlayer(uuid) ?: return@forEachIndexed

            teleportToSpawn(player, index)
            restoreStats(player)
            giveBuildingBlocks(player)
        }

        state = GameState.RUN
    }

    override fun getGameState(): GameState = state

    override fun update() {
        if (state != GameState.RUN) return

        ticks++

        // update() runs every 2 ticks, so % 10 keeps the score bar about a second behind.
        if (ticks % 10 == 0) {
            sendActionBars()
        }
    }

    override fun finish() {
        if (state == GameState.FINISH) return

        state = GameState.FINISH

        val world = Bukkit.getWorld(worldName)

        if (world != null) {
            for (placed in placedBlocks.values) {
                val block = world.getBlockAt(placed.x, placed.y, placed.z)

                // Only delete what a participant actually placed; a block that was replaced by
                // something else in the meantime (or a gift head) stays untouched.
                if (block.type == placed.material) {
                    block.setType(Material.AIR, false)
                }
            }

            for (gift in gifts) {
                if (gift.collected) continue

                world.getBlockAt(gift.x, gift.y, gift.z).setType(Material.AIR, false)
            }
        }

        placedBlocks.clear()

        ticketsReleased()

        gifts.clear()

        if (result.isEmpty() && allMembersActive()) {
            val best = scores.values.maxOrNull() ?: 0
            val leaders = scores.filter { it.value == best && best > 0 }.keys

            if (leaders.size == 1) {
                result[leaders.first()] = 1.0
            }
        }

        for (uuid in members) {
            val player = Bukkit.getPlayer(uuid) ?: continue

            player.sendActionBar(Component.empty())
            player.activePotionEffects.forEach { player.removePotionEffect(it.type) }
            player.inventory.clear()

            when {
                result.containsKey(uuid) -> player.showTitle(
                    Title.title(
                        Component.text("Победа!", NamedTextColor.GREEN),
                        Component.text("Вы собрали больше подарков!").color(NamedTextColor.GREEN),
                    ),
                )

                result.isEmpty() -> {
                    val own = scores[uuid] ?: 0
                    val other = members.filter { it != uuid }.maxOfOrNull { scores[it] ?: 0 } ?: 0
                    val subtitle = Component.text("Вы: $own | соперник: $other")

                    player.showTitle(
                        Title.title(
                            Component.text("Ничья", NamedTextColor.YELLOW),
                            subtitle.color(NamedTextColor.YELLOW),
                        ),
                    )
                }

                else -> player.showTitle(
                    Title.title(
                        Component.text("Поражение...", NamedTextColor.RED),
                        Component.text("Соперник собрал больше подарков").color(NamedTextColor.RED),
                    ),
                )
            }
        }
    }

    fun calculateResult(player: Player) {
        result.clear()
        members.filter { it != player.uniqueId }.forEach { result[it] = 1.0 }
    }

    private fun allMembersActive(): Boolean = members.all { uuid ->
        TournamentManager.playerTournaments[uuid]?.playerGames?.get(uuid) === this
    }

    override fun summarize(): Map<UUID, Double> = result.toMap()

    /**
     * Handles a click (or a break attempt) on [block] by [player]. Returns true when the block was
     * a live gift of this game and has been collected.
     */
    fun tryCollect(player: Player, block: Block): Boolean {
        if (state != GameState.RUN) return false
        if (!members.contains(player.uniqueId)) return false
        if (block.world.name != worldName) return false

        val gift = gifts.firstOrNull {
            !it.collected && it.x == block.x && it.y == block.y && it.z == block.z
        } ?: return false

        collect(player.uniqueId, player, gift)

        return true
    }

    private fun collect(uuid: UUID, player: Player, gift: Gift) {
        gift.collected = true

        val world = Bukkit.getWorld(worldName) ?: return

        world.getBlockAt(gift.x, gift.y, gift.z).setType(Material.AIR, false)
        world.spawnParticle(
            Particle.HAPPY_VILLAGER,
            gift.x + 0.5,
            gift.y + 0.5,
            gift.z + 0.5,
            12,
            0.3,
            0.3,
            0.3,
            0.0,
        )

        scores[uuid] = (scores[uuid] ?: 0) + 1

        player.playSound(player.location, Sound.ENTITY_ITEM_PICKUP, 1.0f, 1.2f)

        if (gifts.all { it.collected }) {
            finish()
        }
    }

    private fun sendActionBars() {
        for (uuid in members) {
            val player = Bukkit.getPlayer(uuid) ?: continue

            val own = scores[uuid] ?: 0
            val other = members.filter { it != uuid }.maxOfOrNull { scores[it] ?: 0 } ?: 0

            player.sendActionBar(
                Component.text("Подарки: вы ", NamedTextColor.GRAY)
                    .append(Component.text(own.toString(), NamedTextColor.GREEN))
                    .append(Component.text(" | соперник ", NamedTextColor.GRAY))
                    .append(Component.text(other.toString(), NamedTextColor.RED)),
            )
        }
    }

    private fun teleportToSpawn(player: Player, index: Int) {
        val world = Bukkit.getWorld(worldName) ?: return

        if (arena.spawnPoints.isEmpty()) return

        val spawn = arena.spawnPoints[index % arena.spawnPoints.size]

        player.teleport(
            Location(
                world,
                spawn.x,
                spawn.y,
                spawn.z,
                spawn.yaw,
                spawn.pitch,
            ),
        )
    }

    private fun restoreStats(player: Player) {
        // SURVIVAL, not ADVENTURE: the temporary building stack can only be used when block
        // placement is allowed. Break/place events are filtered by the mode listener, so the arena
        // itself stays intact and only the blocks tracked here are removed in finish().
        player.gameMode = GameMode.SURVIVAL
        player.health = 20.0
        player.saturation = 20.0f
        player.foodLevel = 20
        player.activePotionEffects.forEach { player.removePotionEffect(it.type) }
        player.inventory.clear()
    }

    /** Hands every participant the temporary building stack described by [meta]. */
    private fun giveBuildingBlocks(player: Player) {
        val count = meta.blockCount.coerceIn(0, GiftsModeMeta.MAX_BLOCK_COUNT)

        if (count <= 0) return

        player.inventory.addItem(ItemStack(meta.blockMaterial, count))
    }

    /** True while a round is actually running and block events should be filtered. */
    fun isRunning(): Boolean = state == GameState.RUN

    fun isMember(uuid: UUID): Boolean = members.contains(uuid)

    /**
     * Records a block a participant placed during the round. [finish] removes exactly these blocks,
     * so the arena copy is restored after the round.
     */
    fun trackPlaced(block: Block) {
        if (state != GameState.RUN) return
        if (block.world.name != worldName) return

        placedBlocks[blockKey(block.x, block.y, block.z)] =
            PlacedBlock(block.x, block.y, block.z, block.type)
    }

    /** True when [block] was placed by a participant during this round. */
    fun isTracked(block: Block): Boolean =
        block.world.name == worldName && placedBlocks.containsKey(blockKey(block.x, block.y, block.z))

    /** Forgets a tracked block (it was broken and refunded). */
    fun untrack(block: Block) {
        placedBlocks.remove(blockKey(block.x, block.y, block.z))
    }

    /** Gives a broken building block back, so a participant cannot run out while climbing. */
    fun refundBlock(player: Player, material: Material) {
        if (!isRunning() || !isMember(player.uniqueId)) return

        player.inventory.addItem(ItemStack(material, 1))
    }

    /**
     * Placement rectangle in world coordinates: the spawn bounding box shifted by the map offsets.
     * Spawns are already displaced for the arena copy the round runs in, so the rectangle follows
     * the copy without any knowledge of the 512-block offset math.
     */
    private fun placementRect(mapMeta: GiftsMapMeta): Rect {
        val spawns = arena.spawnPoints

        check(spawns.isNotEmpty()) { "Gifts arena in $worldName has no spawn points" }

        return Rect(
            minX = floor(spawns.minOf { it.x }).toInt() + mapMeta.minXOffset,
            maxX = ceil(spawns.maxOf { it.x }).toInt() + mapMeta.maxXOffset,
            minZ = floor(spawns.minOf { it.z }).toInt() + mapMeta.minZOffset,
            maxZ = ceil(spawns.maxOf { it.z }).toInt() + mapMeta.maxZOffset,
        )
    }

    /**
     * Scatters [GiftsModeMeta.count] gifts over the reachable floor inside [rect].
     *
     * Columns of the rect (plus a margin, so the flood fill can leave and re-enter the rect) are
     * resolved to a standing surface, flood filled from the spawns, filtered by distance to the
     * spawns, then thinned by a random Chebyshev [GiftsMapMeta.spacing]. When the floor cannot hold
     * the requested count at that spacing, the spacing is relaxed by one and the thinning retried,
     * down to 1; a shortfall is logged with the achieved count and, past the top spots, the
     * remaining reachable columns are tried as backfill so that a blocked column does not silently
     * shrink the round.
     *
     * Returns the number of gifts actually placed.
     */
    private fun scatterGifts(world: World, rect: Rect, mapMeta: GiftsMapMeta): Int {
        val referenceY = floor(arena.spawnPoints.maxOf { it.y }).toInt()
        val surfaces = SurfaceCache(world, referenceY)
        val reachable = reachableColumns(surfaces, rect.expanded(BFS_MARGIN))

        val candidates = reachable.filter { (x, z) ->
            rect.contains(x, z) && arena.spawnPoints.all { spawn ->
                maxOf(abs(x + 0.5 - spawn.x), abs(z + 0.5 - spawn.z)) >= SPAWN_CLEARANCE
            }
        }

        if (candidates.isEmpty()) {
            ADHDPlugin.instance.logger.warning(
                "Gifts: no reachable floor for ${meta.count} gifts in $rect of $worldName",
            )
            return 0
        }

        var spacing = mapMeta.spacing
        var spots = pickSpots(candidates, spacing)

        while (spots.size < meta.count && spacing > 1) {
            spacing--
            spots = pickSpots(candidates, spacing)
        }

        var placed = 0

        for ((x, z) in spots) {
            if (placed >= meta.count) break

            val surfaceY = surfaces.surfaceAt(x, z) ?: continue

            if (placeGift(world, x, surfaceY + 1, z)) placed++
        }

        if (placed < meta.count) {
            for ((x, z) in candidates.shuffled(Random)) {
                if (placed >= meta.count) break

                val surfaceY = surfaces.surfaceAt(x, z) ?: continue

                if (placeGift(world, x, surfaceY + 1, z)) placed++
            }
        }

        if (placed < meta.count) {
            ADHDPlugin.instance.logger.warning(
                "Gifts: placed $placed of ${meta.count} gifts in $rect of $worldName " +
                    "(spacing $spacing, ${candidates.size} reachable candidate columns)",
            )
        }

        return placed
    }

    /**
     * Picks at most [GiftsModeMeta.count] candidate columns whose Chebyshev distance to every already
     * picked column is at least [spacing]. Every relaxation pass reshuffles the candidates, so the
     * result is random; the caller keeps the pass that fits the count.
     */
    private fun pickSpots(candidates: List<Pair<Int, Int>>, spacing: Int): List<Pair<Int, Int>> {
        val picked = ArrayList<Pair<Int, Int>>(meta.count.coerceAtLeast(0))

        for ((x, z) in candidates.shuffled(Random)) {
            if (picked.size >= meta.count) break

            if (picked.any { maxOf(abs(it.first - x), abs(it.second - z)) < spacing }) continue

            picked.add(x to z)
        }

        return picked
    }

    /**
     * Flood fill over the 8 horizontal neighbours of [area], seeded from the column nearest to every
     * spawn. A step is allowed only when the standing surface of the two columns differs by at most
     * [MAX_STEP] blocks, which keeps gifts on the floor the players can actually walk to.
     */
    private fun reachableColumns(surfaces: SurfaceCache, area: Rect): List<Pair<Int, Int>> {
        val visited = HashSet<Long>()
        val queue = ArrayDeque<Pair<Int, Int>>()

        for (spawn in arena.spawnPoints) {
            val seed = findSeed(surfaces, spawn) ?: continue

            if (!visited.add(columnKey(seed.first, seed.second))) continue

            queue.addLast(seed)
        }

        val reachable = ArrayList<Pair<Int, Int>>()

        while (queue.isNotEmpty()) {
            val (x, z) = queue.removeFirst()
            val surfaceY = surfaces.surfaceAt(x, z) ?: continue

            reachable.add(x to z)

            for (dx in -1..1) {
                for (dz in -1..1) {
                    if (dx == 0 && dz == 0) continue

                    val nx = x + dx
                    val nz = z + dz

                    if (!area.contains(nx, nz)) continue
                    if (visited.contains(columnKey(nx, nz))) continue

                    val neighbourY = surfaces.surfaceAt(nx, nz) ?: continue

                    if (abs(neighbourY - surfaceY) > MAX_STEP) continue

                    visited.add(columnKey(nx, nz))

                    queue.addLast(nx to nz)
                }
            }
        }

        return reachable
    }

    /**
     * The column nearest to [spawn] whose standing surface is within [MAX_SEED_DROP] blocks of the
     * spawn feet level. [SEED_RADIUS] is kept small on purpose: the seed must be the spawn cell, a
     * wider search could start the flood fill on a neighbouring tier.
     */
    private fun findSeed(surfaces: SurfaceCache, spawn: SpawnPoint): Pair<Int, Int>? {
        val spawnX = floor(spawn.x).toInt()
        val spawnZ = floor(spawn.z).toInt()
        val feetY = floor(spawn.y).toInt() - 1

        var best: Pair<Int, Int>? = null
        var bestDistance = Int.MAX_VALUE

        for (dx in -SEED_RADIUS..SEED_RADIUS) {
            for (dz in -SEED_RADIUS..SEED_RADIUS) {
                val surfaceY = surfaces.surfaceAt(spawnX + dx, spawnZ + dz) ?: continue

                if (abs(surfaceY - feetY) > MAX_SEED_DROP) continue

                val distance = dx * dx + dz * dz

                if (distance >= bestDistance) continue

                bestDistance = distance
                best = (spawnX + dx) to (spawnZ + dz)
            }
        }

        return best
    }

    private fun placeGift(world: World, x: Int, y: Int, z: Int): Boolean {
        val block = world.getBlockAt(x, y, z)

        if (!block.type.isAir) return false

        block.setType(Material.PLAYER_HEAD, false)

        if (meta.texture.isNotBlank()) {
            val skull = block.state as? Skull

            if (skull != null) {
                val profile = Bukkit.createProfile(UUID.randomUUID())

                profile.setProperty(ProfileProperty(TEXTURE_PROPERTY, meta.texture))

                skull.setPlayerProfile(profile)
                skull.update(true, false)
            }
        }

        gifts.add(Gift(x, y, z))

        return true
    }

    private fun tickets(world: World, spawn: SpawnPoint) {
        ticket(world, floor(spawn.x).toInt() shr 4, floor(spawn.z).toInt() shr 4)
    }

    private fun tickets(world: World, rect: Rect) {
        for (chunkX in (rect.minX shr 4)..(rect.maxX shr 4)) {
            for (chunkZ in (rect.minZ shr 4)..(rect.maxZ shr 4)) {
                ticket(world, chunkX, chunkZ)
            }
        }
    }

    private fun ticket(world: World, chunkX: Int, chunkZ: Int) {
        if (!ticketChunks.add(chunkX to chunkZ)) return

        world.getChunkAt(chunkX, chunkZ).addPluginChunkTicket(ADHDPlugin.instance)
        world.getChunkAt(chunkX, chunkZ).load()
    }

    private fun ticketsReleased() {
        if (ticketChunks.isEmpty()) return

        val world = Bukkit.getWorld(worldName)

        for ((chunkX, chunkZ) in ticketChunks) {
            world?.getChunkAt(chunkX, chunkZ)?.removePluginChunkTicket(ADHDPlugin.instance)
        }

        ticketChunks.clear()
    }

    /**
     * Cached standing-surface lookup of one arena copy.
     *
     * The world is multi-storey (upper tiers and roofs above the plate), so the world height is
     * useless as a floor hint: the scan starts at [referenceY] plus [SCAN_ABOVE] and walks
     * [SCAN_DEPTH] blocks down, taking the topmost colliding block whose two blocks above are
     * passable. Columns without such a block (holes, walls, the void next to the plate) return null.
     */
    private class SurfaceCache(private val world: World, private val referenceY: Int) {

        private val cache = HashMap<Long, Int>()

        fun surfaceAt(x: Int, z: Int): Int? {
            val key = columnKey(x, z)

            cache[key]?.let { return if (it == NO_SURFACE) null else it }

            val surface = findStandingSurface(x, z)

            cache[key] = surface ?: NO_SURFACE

            return surface
        }

        private fun findStandingSurface(x: Int, z: Int): Int? {
            val startY = minOf(referenceY + SCAN_ABOVE, world.getHighestBlockYAt(x, z))

            for (y in startY downTo startY - SCAN_DEPTH) {
                if (world.getBlockAt(x, y, z).isPassable) continue
                if (!world.getBlockAt(x, y + 1, z).isPassable) continue
                if (!world.getBlockAt(x, y + 2, z).isPassable) continue

                return y
            }

            return null
        }

        private companion object {
            private const val NO_SURFACE = Int.MIN_VALUE
            private const val SCAN_ABOVE = 3
            private const val SCAN_DEPTH = 4
        }
    }

    companion object {
        private const val MAP_META_KEY = "gifts"

        /** Minimum Chebyshev distance between gift columns and both spawns. */
        private const val SPAWN_CLEARANCE = 8

        /** Maximum standing-surface height difference a flood-fill step may cross. */
        private const val MAX_STEP = 1

        /** Search radius (Chebyshev) around a spawn point for the flood-fill seed column. */
        private const val SEED_RADIUS = 6

        /** How far the seed surface may sit below the spawn feet level. */
        private const val MAX_SEED_DROP = 2

        /** Flood fill is allowed this many blocks outside the placement rectangle. */
        private const val BFS_MARGIN = 8

        /** Chunk tickets cover the rectangle plus this many blocks. */
        private const val TICKET_MARGIN = 8

        private const val TEXTURE_PROPERTY = "textures"
    }
}

private fun columnKey(x: Int, z: Int): Long = (x.toLong() shl 32) xor (z.toLong() and 0xFFFF_FFFFL)

/** Packs a block position into one key (26 bits per horizontal axis, 12 bits for the height). */
private fun blockKey(x: Int, y: Int, z: Int): Long =
    ((x.toLong() and 0x3FF_FFFFL) shl 38) or
        ((z.toLong() and 0x3FF_FFFFL) shl 12) or
        (y.toLong() and 0xFFFL)
