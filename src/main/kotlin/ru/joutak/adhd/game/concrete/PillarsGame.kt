package ru.joutak.adhd.game.concrete

import org.bukkit.inventory.ItemStack
import org.bukkit.Bukkit
import org.bukkit.GameMode
import org.bukkit.GameRules
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.entity.Player
import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.NamedTextColor
import ru.joutak.adhd.ADHDPlugin
import ru.joutak.adhd.config.map.meta.concrete.PillarsMapMeta
import ru.joutak.adhd.game.Game
import ru.joutak.adhd.game.GameState
import ru.joutak.adhd.game.mode.meta.ModeMeta
import ru.joutak.adhd.game.mode.meta.concrete.PillarsModeMeta
import ru.joutak.adhd.listener.FreezeListener
import ru.joutak.adhd.world.Arena
import ru.joutak.adhd.world.SpawnPoint
import java.util.UUID
import kotlin.math.floor

class PillarsGame : Game() {
    lateinit var arena: Arena

    lateinit var worldName: String

    lateinit var members: Set<UUID>

    lateinit var meta: PillarsModeMeta

    val interval: Double
        get() = meta.interval

    var result = mutableMapOf<UUID, Double>()

    var lSpawn : SpawnPoint? = null

    var state = GameState.START

    private var tickCounter = 0
    private var intervalTicks = 0
    private var roundTicks = 0
    private var visibleLavaTopY: Int? = null

    private var isFinished = false

    private lateinit var set: MutableMap<String, MutableList<Material>>

    override fun start(worldName: String, arena: Arena, members: Set<UUID>, modeMeta: ModeMeta?) {
        this.worldName = worldName
        this.arena = arena
        this.members = members

        this.meta = modeMeta as? PillarsModeMeta ?: throw IllegalArgumentException("PillarsGame requires PillarsModeMeta.")

        set = getRandomSet() ?: return


        for (uuid in members) {
            val player = Bukkit.getPlayer(uuid) ?: continue

            FreezeListener.freeze[uuid] = true

            Bukkit.getScheduler().runTaskLater(ADHDPlugin.instance, Runnable { FreezeListener.freeze[uuid] = false }, 20L)

            teleportToSpawn(player)
            player.inventory.clear()
            restoreStats(player)
            announceMapModifiers(player)
        }

        state = GameState.RUN

        intervalTicks = (interval * 20).toInt()
        tickCounter = 0
        roundTicks = 0
        visibleLavaTopY = null
        placeVisibleLava()
    }

    fun teleportToSpawn(player: Player) {
        val world = Bukkit.getWorld(worldName)!!

        val spawns = arena.spawnPoints.toMutableSet()

        if (lSpawn != null) {
            spawns -= mutableSetOf(lSpawn!!)
        }

        val chosen: SpawnPoint = if (spawns.isEmpty()){
            lSpawn!!
        } else {
            spawns.random()
        }

        lSpawn = chosen

        player.teleport(Location(world, chosen.x, chosen.y, chosen.z, chosen.yaw, chosen.pitch))
    }

    fun restoreStats(player: Player) {
        player.gameMode = GameMode.SURVIVAL
        player.health = 20.0
        player.saturation = 20.0f
        player.foodLevel = 20
    }

    fun calculateResult(player: Player) {
        members.filter {uUID -> uUID != player.uniqueId}.forEach { uUID -> result[uUID] = 1.0 }
    }

    override fun update() {
        if (isFinished || state != GameState.RUN) return

        tickCounter++
        roundTicks++

        eliminateBelowHazards()
        placeVisibleLava()

        if (tickCounter >= intervalTicks) {
            tickCounter = 0
            for (uuid in members) {
            val player = Bukkit.getPlayer(uuid) ?: continue

            if (player.isDead || !player.isOnline) continue

            getRandomItem(set)?.let { item ->
                player.inventory.addItem(item)
            }
        }
        }
    }

    private fun eliminateBelowHazards() {
        val mapMeta = arena.metas["pillars"] as? PillarsMapMeta ?: return
        val lavaY = mapMeta.risingLava?.levelAt(roundTicks / 20.0)

        for (uuid in members) {
            val player = Bukkit.getPlayer(uuid) ?: continue
            if (!player.isOnline || player.isDead) continue

            val y = player.location.y
            if ((mapMeta.voidY != null && y <= mapMeta.voidY) || (lavaY != null && y <= lavaY)) {
                player.health = 0.0
            }
        }
    }

    private fun placeVisibleLava() {
        val lava = (arena.metas["pillars"] as? PillarsMapMeta)?.risingLava ?: return
        val bounds = lava.bounds ?: return
        val targetY = floor(lava.levelAt(roundTicks / 20.0)).toInt()
        val previousTopY = visibleLavaTopY
        if (previousTopY != null && targetY <= previousTopY) return

        val world = Bukkit.getWorld(worldName) ?: return
        val spawn = arena.spawnPoints.firstOrNull() ?: return
        val xOffset = arenaOffset(spawn.x, bounds.minX.toDouble())
        val zOffset = arenaOffset(spawn.z, bounds.minZ.toDouble())
        val startY = previousTopY?.plus(1) ?: floor(lava.initialY).toInt()

        for (y in startY..targetY) {
            for (x in bounds.minX + xOffset..bounds.maxX + xOffset) {
                for (z in bounds.minZ + zOffset..bounds.maxZ + zOffset) {
                    val block = world.getBlockAt(x, y, z)
                    if (block.type.isAir || block.type == Material.LAVA) {
                        block.setType(Material.LAVA, false)
                    }
                }
            }
        }

        visibleLavaTopY = targetY
    }

    private fun arenaOffset(actualCoordinate: Double, configuredCoordinate: Double): Int =
        floor(actualCoordinate / 512.0).toInt() * 512 - floor(configuredCoordinate / 512.0).toInt() * 512

    private fun announceMapModifiers(player: Player) {
        val mapMeta = arena.metas["pillars"] as? PillarsMapMeta ?: return
        val lava = mapMeta.risingLava ?: return

        player.sendMessage(
            Component.text("Модификатор карты: поднимающаяся лава. ", NamedTextColor.GOLD)
                .append(Component.text(
                    "Старт через ${formatNumber(lava.startAfterSeconds)} сек., скорость ${formatNumber(lava.speed)} блок./сек.",
                    NamedTextColor.YELLOW,
                )),
        )
    }

    private fun formatNumber(value: Double): String =
        if (value % 1.0 == 0.0) value.toInt().toString() else value.toString()

    private fun getRandomSet(): MutableMap<String, MutableList<Material>>? {
        val mapMeta = arena.metas["pillars"] as? PillarsMapMeta
        val bannedSetsFromMap = mapMeta?.setsBanList ?: emptyList()

        val availableSets: Map<String, MutableMap<String, MutableList<Material>>> = if (bannedSetsFromMap.isNotEmpty()) {
            meta.getSetsExcluding(bannedSetsFromMap)
        } else{
            meta.getAllSets()
        }

        ADHDPlugin.instance.logger.info("Pillars: banned=$bannedSetsFromMap, availableSets keys=${availableSets.keys}, size=${availableSets.size}")

        return availableSets.values.randomOrNull()
    }

    private fun getRandomItem(currentSet: MutableMap<String, MutableList<Material>>): ItemStack? {
        if (currentSet.isEmpty()) return null

        val randomType = currentSet.keys.random()
        val materials = currentSet[randomType] ?: return null
        if (materials.isEmpty()) return null

        val randomMaterial = materials.random()

        return ItemStack(randomMaterial)
    }


    override fun getGameState(): GameState { return state }

    override fun summarize(): Map<UUID, Double> {
        return result
    }

    override fun finish() {
        isFinished = true
        state = GameState.FINISH
    }
}
