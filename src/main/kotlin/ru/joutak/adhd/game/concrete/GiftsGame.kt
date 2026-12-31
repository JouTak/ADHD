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
import org.bukkit.block.data.Openable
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

    private data class Spot(val x: Int, val y: Int, val z: Int)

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

        if (shouldFinishEarly()) {
            finish()
        }
    }

    private fun shouldFinishEarly(): Boolean {
        val remaining = gifts.count { !it.collected }
        if (remaining == 0) return true
        if (members.size < 2) return false

        val sortedScores = members.map { scores[it] ?: 0 }.sortedDescending()
        return sortedScores[0] > sortedScores[1] + remaining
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
     * Scatters [GiftsModeMeta.count] gifts over reachable 3D surfaces inside [rect], including
     * building interiors (through open doorways and wooden doors) and elevated ledges/roofs
     * reachable with the building stack.
     *
     * Returns the number of gifts actually placed.
     */
    private fun scatterGifts(world: World, rect: Rect, mapMeta: GiftsMapMeta): Int {
        val referenceY = floor(arena.spawnPoints.maxOf { it.y }).toInt()
        val area = rect.expanded(BFS_MARGIN)
        val minY = maxOf(world.minHeight + 1, referenceY - MAX_DROP_BELOW)
        val maxY = minOf(world.maxHeight - 2, referenceY + MAX_CLIMB_ABOVE)
        val reachable = reachableSpots(world, rect, area, minY, maxY)

        val candidates = reachable.filter { spot ->
            arena.spawnPoints.all { spawn ->
                maxOf(abs(spot.x + 0.5 - spawn.x), abs(spot.z + 0.5 - spawn.z)) >= SPAWN_CLEARANCE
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

        for (spot in spots) {
            if (placed >= meta.count) break

            if (placeGift(world, spot.x, spot.y, spot.z)) placed++
        }

        if (placed < meta.count) {
            for (spot in candidates.shuffled(Random)) {
                if (placed >= meta.count) break

                if (placeGift(world, spot.x, spot.y, spot.z)) placed++
            }
        }

        if (placed < meta.count) {
            ADHDPlugin.instance.logger.warning(
                "Gifts: placed $placed of ${meta.count} gifts in $rect of $worldName " +
                    "(spacing $spacing, ${candidates.size} reachable candidate spots)",
            )
        }

        return placed
    }

    /**
     * Picks at most [GiftsModeMeta.count] candidate spots whose 3D Chebyshev distance to every
     * already picked spot is at least [spacing].
     */
    private fun pickSpots(candidates: List<Spot>, spacing: Int): List<Spot> {
        val picked = ArrayList<Spot>(meta.count.coerceAtLeast(0))

        for (spot in candidates.shuffled(Random)) {
            if (picked.size >= meta.count) break

            if (picked.any {
                    maxOf(abs(it.x - spot.x), abs(it.y - spot.y), abs(it.z - spot.z)) < spacing
                }
            ) {
                continue
            }

            picked.add(spot)
        }

        return picked
    }

    /**
     * 3D flood fill seeded from the spawns within [area] x [minY..maxY].
     *
     * Players can walk horizontally (including through wooden doors/gates) and climb/drop
     * vertically with the temporary building stack. Any visited air cell standing on a solid
     * non-barrier floor inside [rect] is collected as a candidate gift spot.
     */
    private fun reachableSpots(
        world: World,
        rect: Rect,
        area: Rect,
        minY: Int,
        maxY: Int,
    ): List<Spot> {
        if (minY > maxY) return emptyList()

        val width = area.maxX - area.minX + 1
        val depth = area.maxZ - area.minZ + 1
        val height = maxY - minY + 1
        val total = width * depth * height
        if (total <= 0) return emptyList()

        val grid = BlockGrid(world, area.minX, minY - 1, area.minZ, width, height + 2, depth)
        val visited = BooleanArray(total)
        val queue = IntArray(total)
        var head = 0
        var tail = 0

        fun indexOf(x: Int, y: Int, z: Int): Int =
            ((y - minY) * depth + (z - area.minZ)) * width + (x - area.minX)

        fun enqueue(x: Int, y: Int, z: Int) {
            if (!area.contains(x, z) || y !in minY..maxY) return
            val idx = indexOf(x, y, z)
            if (visited[idx]) return
            if (!grid.isPlayerSpace(x, y, z)) return

            visited[idx] = true
            queue[tail++] = idx
        }

        for (spawn in arena.spawnPoints) {
            val seed = findSeed(grid, area, minY, maxY, spawn) ?: continue
            enqueue(seed.x, seed.y, seed.z)
        }

        val reachable = ArrayList<Spot>()
        val planeSize = width * depth

        while (head < tail) {
            val idx = queue[head++]
            val yOff = idx / planeSize
            val rem = idx - yOff * planeSize
            val zOff = rem / width
            val xOff = rem - zOff * width

            val x = area.minX + xOff
            val y = minY + yOff
            val z = area.minZ + zOff

            if (rect.contains(x, z) && grid.canPlaceGiftAt(x, y, z)) {
                reachable.add(Spot(x, y, z))
            }

            enqueue(x + 1, y, z)
            enqueue(x - 1, y, z)
            enqueue(x, y, z + 1)
            enqueue(x, y, z - 1)
            enqueue(x, y + 1, z)
            enqueue(x, y - 1, z)
        }

        return reachable
    }

    private fun findSeed(
        grid: BlockGrid,
        area: Rect,
        minY: Int,
        maxY: Int,
        spawn: SpawnPoint,
    ): Spot? {
        val spawnX = floor(spawn.x).toInt()
        val spawnY = floor(spawn.y).toInt()
        val spawnZ = floor(spawn.z).toInt()

        if (area.contains(spawnX, spawnZ) && spawnY in minY..maxY && grid.isPlayerSpace(spawnX, spawnY, spawnZ)) {
            return Spot(spawnX, spawnY, spawnZ)
        }

        var best: Spot? = null
        var bestDistance = Int.MAX_VALUE

        for (dx in -SEED_RADIUS..SEED_RADIUS) {
            for (dz in -SEED_RADIUS..SEED_RADIUS) {
                val x = spawnX + dx
                val z = spawnZ + dz
                if (!area.contains(x, z)) continue

                for (dy in -2..2) {
                    val y = spawnY + dy
                    if (y !in minY..maxY) continue
                    if (!grid.isPlayerSpace(x, y, z)) continue

                    val distance = dx * dx + dy * dy + dz * dz
                    if (distance >= bestDistance) continue

                    bestDistance = distance
                    best = Spot(x, y, z)
                }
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

    /** Lazy 3D block classification cache for one arena copy. */
    private class BlockGrid(
        private val world: World,
        private val minX: Int,
        private val minY: Int,
        private val minZ: Int,
        private val width: Int,
        height: Int,
        private val depth: Int,
    ) {

        private val kinds = ByteArray(width * depth * height)

        fun isPlayerSpace(x: Int, y: Int, z: Int): Boolean =
            canPass(x, y, z) && canPass(x, y + 1, z)

        fun canPlaceGiftAt(x: Int, y: Int, z: Int): Boolean =
            kindAt(x, y, z) == AIR && canPass(x, y + 1, z) && kindAt(x, y - 1, z) == FLOOR

        private fun canPass(x: Int, y: Int, z: Int): Boolean {
            val kind = kindAt(x, y, z)
            return kind == PASSABLE || kind == AIR
        }

        private fun kindAt(x: Int, y: Int, z: Int): Byte {
            val idx = ((y - minY) * depth + (z - minZ)) * width + (x - minX)
            val cached = kinds[idx]
            if (cached != UNKNOWN) return cached

            val block = world.getBlockAt(x, y, z)
            val type = block.type
            val kind = when {
                type.isAir -> AIR
                block.isLiquid -> BLOCKED
                block.isPassable -> PASSABLE
                type != Material.IRON_DOOR && type != Material.IRON_TRAPDOOR && block.blockData is Openable -> PASSABLE
                type.isSolid && type != Material.BARRIER -> FLOOR
                else -> BLOCKED
            }

            kinds[idx] = kind
            return kind
        }

        private companion object {
            private const val UNKNOWN: Byte = 0
            private const val BLOCKED: Byte = 1
            private const val FLOOR: Byte = 2
            private const val PASSABLE: Byte = 3
            private const val AIR: Byte = 4
        }
    }

    companion object {
        private const val MAP_META_KEY = "gifts"

        /** Minimum Chebyshev distance between gift columns and both spawns. */
        private const val SPAWN_CLEARANCE = 8

        /** Vertical scan window relative to spawn Y (allows interiors and climbing onto roofs). */
        private const val MAX_CLIMB_ABOVE = 12
        private const val MAX_DROP_BELOW = 6

        /** Search radius (Chebyshev) around a spawn point for the flood-fill seed cell. */
        private const val SEED_RADIUS = 4

        /** Flood fill is allowed this many blocks outside the placement rectangle. */
        private const val BFS_MARGIN = 2

        /** Chunk tickets cover the rectangle plus this many blocks. */
        private const val TICKET_MARGIN = 8

        private const val TEXTURE_PROPERTY = "textures"
    }
}

/** Packs a block position into one key (26 bits per horizontal axis, 12 bits for the height). */
private fun blockKey(x: Int, y: Int, z: Int): Long =
    ((x.toLong() and 0x3FF_FFFFL) shl 38) or
        ((z.toLong() and 0x3FF_FFFFL) shl 12) or
        (y.toLong() and 0xFFFL)
