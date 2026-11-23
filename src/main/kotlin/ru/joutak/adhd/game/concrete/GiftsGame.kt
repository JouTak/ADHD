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
import ru.joutak.adhd.ADHDPlugin
import ru.joutak.adhd.config.map.meta.concrete.GiftsMapMeta
import ru.joutak.adhd.game.Game
import ru.joutak.adhd.game.GameState
import ru.joutak.adhd.game.mode.meta.ModeMeta
import ru.joutak.adhd.game.mode.meta.concrete.GiftsModeMeta
import ru.joutak.adhd.world.Arena
import ru.joutak.adhd.world.SpawnPoint
import java.util.UUID
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.random.Random

/**
 * 1v1 mode: gifts are scattered over the arena, the player who picks up more of them wins.
 *
 * A gift is a placed PLAYER_HEAD block standing on the arena floor. Pickup is resolved by the
 * mode listener when a participant clicks the block, so no entity, no metadata marker and no
 * item stack are required: players cannot break the block in adventure mode, and nothing can
 * leak after the round.
 */
class GiftsGame : Game() {

    private data class Gift(val x: Int, val y: Int, val z: Int) {
        var collected: Boolean = false
    }

    lateinit var worldName: String
    lateinit var arena: Arena
    lateinit var members: Set<UUID>
    var meta: GiftsModeMeta = GiftsModeMeta(DEFAULT_COUNT, DEFAULT_FIELD_SIZE, "")

    var state = GameState.START
    val result = mutableMapOf<UUID, Double>()
    val scores = mutableMapOf<UUID, Int>()
    private var gifts = mutableListOf<Gift>()
    var ticks = 0

    private val ticketChunks = mutableSetOf<Pair<Int, Int>>()

    override fun start(worldName: String, arena: Arena, members: Set<UUID>, modeMeta: ModeMeta?) {
        this.worldName = worldName
        this.arena = arena
        this.members = members
        (modeMeta as? GiftsModeMeta)?.let { meta = it }

        result.clear()
        scores.clear()
        gifts = mutableListOf()
        ticks = 0

        val world = Bukkit.getWorld(worldName) ?: error("World $worldName not found")

        val centerX = arena.spawnPoints.map { it.x }.average()
        val centerZ = arena.spawnPoints.map { it.z }.average()
        val groundY = arena.spawnPoints[0].y

        val mapMeta = arena.metas["gifts"] as? GiftsMapMeta

        if (mapMeta != null) {
            buildPlatform(world, mapMeta, centerX, centerZ, groundY)
        }

        for (spawn in arena.spawnPoints) {
            tickets(world, spawn)
        }

        spawnGifts(world, centerX, centerZ, groundY, mapMeta)

        members.forEachIndexed { index, uuid ->
            scores[uuid] = 0

            val player = Bukkit.getPlayer(uuid) ?: return@forEachIndexed

            teleportToSpawn(player, index)
            restoreStats(player)
            player.inventory.clear()
            player.sendActionBar(Component.empty())
        }

        state = GameState.RUN
    }

    override fun getGameState(): GameState = state

    override fun update() {
        if (state != GameState.RUN) return

        ticks++

        if (ticks % 20 == 0) {
            sendActionBars()
        }
    }

    override fun finish() {
        if (state == GameState.FINISH) return

        state = GameState.FINISH

        val world = Bukkit.getWorld(worldName)

        if (world != null) {
            for (gift in gifts) {
                if (gift.collected) continue

                world.getBlockAt(gift.x, gift.y, gift.z).setType(Material.AIR, false)
            }
        }

        for ((chunkX, chunkZ) in ticketChunks) {
            world?.getChunkAt(chunkX, chunkZ)?.removePluginChunkTicket(ADHDPlugin.instance)
        }

        ticketChunks.clear()
        gifts.clear()

        val best = scores.values.maxOrNull() ?: 0
        val leaders = scores.filter { it.value == best && best > 0 }.keys

        result.clear()

        if (leaders.size == 1) {
            result[leaders.first()] = 1.0
        }

        for (uuid in members) {
            val player = Bukkit.getPlayer(uuid) ?: continue

            player.sendActionBar(Component.empty())
            player.activePotionEffects.clear()
            player.inventory.clear()

            val own = scores[uuid] ?: 0
            val subtitle = Component.text("Вы: $own | Соперник: ${best}")

            when {
                result.containsKey(uuid) -> player.showTitle(
                    Title.title(
                        Component.text("Победа!", NamedTextColor.GREEN),
                        Component.text("Вы собрали больше подарков!").color(NamedTextColor.GREEN),
                    ),
                )

                leaders.isEmpty() -> player.showTitle(
                    Title.title(
                        Component.text("Ничья", NamedTextColor.YELLOW),
                        subtitle.color(NamedTextColor.YELLOW),
                    ),
                )

                else -> player.showTitle(
                    Title.title(
                        Component.text("Поражение...", NamedTextColor.RED),
                        Component.text("Соперник собрал больше подарков").color(NamedTextColor.RED),
                    ),
                )
            }
        }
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
        player.gameMode = GameMode.ADVENTURE
        player.health = 20.0
        player.saturation = 20.0f
        player.foodLevel = 20
        player.activePotionEffects.clear()
        player.inventory.clear()
    }

    private fun buildPlatform(world: World, mapMeta: GiftsMapMeta, centerX: Double, centerZ: Double, groundY: Double) {
        val y = mapMeta.y ?: (floor(groundY).toInt() - 1)
        val half = mapMeta.size / 2

        val minX = floor(centerX).toInt() - half
        val minZ = floor(centerZ).toInt() - half

        for (x in minX until minX + mapMeta.size) {
            for (z in minZ until minZ + mapMeta.size) {
                tickets(world, x, z)

                world.getBlockAt(x, y, z).setType(mapMeta.material, false)
            }
        }
    }

    private fun spawnGifts(world: World, centerX: Double, centerZ: Double, groundY: Double, mapMeta: GiftsMapMeta?) {
        val y = floor(groundY).toInt()

        val fieldHalf = meta.fieldSize.coerceAtLeast(16) / 2.0
        val platformHalf = if (mapMeta != null) mapMeta.size / 2.0 - 2.0 else fieldHalf
        val maxRadius = minOf(fieldHalf, maxOf(platformHalf, MIN_RADIUS)).coerceAtLeast(MIN_RADIUS)

        var attempts = 0

        while (gifts.size < meta.count && attempts < meta.count * MAX_ATTEMPTS_PER_GIFT) {
            attempts++

            val angle = Random.nextDouble(0.0, Math.PI * 2)
            val radius = MIN_RADIUS + Random.nextDouble(0.0, maxOf(maxRadius - MIN_RADIUS, 0.0))

            val x = floor(centerX + cos(angle) * radius).toInt()
            val z = floor(centerZ + sin(angle) * radius).toInt()

            if (!insideArena(x, z)) continue
            if (!insidePlatform(x, z, centerX, centerZ, mapMeta)) continue
            if (gifts.any { it.x == x && it.z == z }) continue

            placeGift(world, x, y, z)
        }
    }

    private fun placeGift(world: World, x: Int, y: Int, z: Int) {
        tickets(world, x, z)

        val block = world.getBlockAt(x, y, z)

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
    }

    private fun insideArena(x: Int, z: Int): Boolean {
        val xLimit = floor(arena.spawnPoints[0].x / 512) * 512
        val zLimit = floor(arena.spawnPoints[0].z / 512) * 512

        return x >= xLimit + ARENA_MARGIN && x <= xLimit + 512 - ARENA_MARGIN &&
            z >= zLimit + ARENA_MARGIN && z <= zLimit + 512 - ARENA_MARGIN
    }

    private fun insidePlatform(x: Int, z: Int, centerX: Double, centerZ: Double, mapMeta: GiftsMapMeta?): Boolean {
        if (mapMeta == null) return true

        val half = mapMeta.size / 2.0 - 1.0

        return kotlin.math.abs(x + 0.5 - centerX) <= half && kotlin.math.abs(z + 0.5 - centerZ) <= half
    }

    private fun tickets(world: World, x: Int, z: Int) {
        ticket(world, x shr 4, z shr 4)
    }

    private fun tickets(world: World, spawn: SpawnPoint) {
        ticket(world, floor(spawn.x).toInt() shr 4, floor(spawn.z).toInt() shr 4)
    }

    private fun ticket(world: World, chunkX: Int, chunkZ: Int) {
        if (!ticketChunks.add(chunkX to chunkZ)) return

        world.getChunkAt(chunkX, chunkZ).addPluginChunkTicket(ADHDPlugin.instance)
        world.getChunkAt(chunkX, chunkZ).load()
    }

    companion object {
        private const val DEFAULT_COUNT = 21
        private const val DEFAULT_FIELD_SIZE = 64
        private const val MIN_RADIUS = 6.0
        private const val ARENA_MARGIN = 10
        private const val MAX_ATTEMPTS_PER_GIFT = 60
        private const val TEXTURE_PROPERTY = "textures"
    }
}
