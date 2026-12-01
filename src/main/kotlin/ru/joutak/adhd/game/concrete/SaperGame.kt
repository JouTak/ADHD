package ru.joutak.adhd.game.concrete

import net.kyori.adventure.text.Component
import net.kyori.adventure.text.format.TextColor
import org.bukkit.Bukkit
import org.bukkit.GameMode
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.World
import org.bukkit.block.Block
import org.bukkit.entity.Display
import org.bukkit.entity.Player
import org.bukkit.entity.TextDisplay
import ru.joutak.adhd.ADHDPlugin
import ru.joutak.adhd.game.Game
import ru.joutak.adhd.game.GameState
import ru.joutak.adhd.game.mode.meta.ModeMeta
import ru.joutak.adhd.game.mode.meta.concrete.SaperModeMeta
import ru.joutak.adhd.listener.FreezeListener
import ru.joutak.adhd.world.Arena
import java.util.*

class SaperGame : Game() {
    lateinit var arena: Arena
    lateinit var worldName: String
    lateinit var members: Set<UUID>
    lateinit var world: World

    var state = GameState.START

    private val result: Map<UUID, Double> = mutableMapOf()

    private var fieldWidth: Int = 0
    private var fieldHeight: Int = 0
    private var mines: Int = 0
    private var closedMaterial: String = ""
    private var freeMaterial: String = ""
    private var digitMaterial: String = ""
    private var mineMaterial: String = ""
    private val colors: MutableList<String> = mutableListOf()

    private val origin: Location = Location(null, 0.0, 0.0, 0.0)
    private val field: MutableList<MutableList<Int>> = mutableListOf()
    private val flags: MutableList<Int> = mutableListOf()
    private val flagsDisplays: MutableMap<Int, TextDisplay> = mutableMapOf()
    private val digitsDisplays: MutableList<TextDisplay> = mutableListOf()
    private val closed: MutableSet<Int> = mutableSetOf()
    private val positionsForGenerator: MutableSet<Int> = mutablseSetOf()
    private val blocks: MutableList<Block> = mutableListOf()
    private var started: Boolean = false
    lateinit var player: Player
    private var flagsCount: Int = 0
    private var correctCount: Int = 0

    override fun start(worldName: String, arena: Arena, members: Set<UUID>, modeMeta: ModeMeta?) {
        this.arena = arena
        this.worldName = worldName
        this.members = members

        val meta = modeMeta as? SaperModeMeta ?: return
        world = Bukkit.getWorld(worldName)!!
        fieldWidth = meta.fieldWidth
        fieldHeight = meta.fieldHeight
        mines = if(meta.mines < meta.fieldWidth * meta.fieldHeight) meta.mines else meta.fieldWidth * meta.fieldHeight - 1
        closedMaterial = meta.closeMaterial
        freeMaterial = meta.freeMaterial
        digitMaterial = meta.digitMaterial
        mineMaterial = meta.mineMaterial
        for (color in meta.color){
            colors.add(color)
        }
        origin.world = world
        origin.x = arena.spawnPoints[0].x
        origin.y = arena.spawnPoints[0].y
        origin.z = arena.spawnPoints[0].z

        normalize()

        for(UUID in members){
            player = Bukkit.getPlayer(UUID)!!
            player.inventory.clear()
            player.gameMode = GameMode.ADVENTURE
            player.health = 20.0
            player.saturation = 20.0f
            player.foodLevel = 20
        }
        player.teleport(Location(world, origin.x + fieldWidth / 2, origin.y + 2, origin.z + fieldHeight / 2))
        FreezeListener.freeze[player.uniqueId] = true

        for(x: Int in origin.x.toInt() until origin.x.toInt()+fieldWidth) {
            for (z: Int in origin.z.toInt() until origin.z.toInt() + fieldHeight) {
                val block: Block = Location(world, x.toDouble(), origin.y, z.toDouble()).block
                block.type = Material.valueOf(closedMaterial)
                blocks.add(block)
            }
        }

        for(x: Int in origin.x.toInt() until origin.x.toInt()+fieldWidth){
            for(y: Int in origin.y.toInt()..origin.y.toInt()+1){
                Location(world, x.toDouble(), y.toDouble(), origin.z - 1).block.type = Material.BARRIER
                Location(world, x.toDouble(), y.toDouble(), origin.z + fieldHeight).block.type = Material.BARRIER
            }
        }

        for(z: Int in origin.z.toInt()..origin.z.toInt()+fieldHeight){
            for(y: Int in origin.y.toInt()..origin.y.toInt()+1){
                Location(world, origin.x - 1, y.toDouble(), z.toDouble()).block.type = Material.BARRIER
                Location(world, origin.x + fieldWidth, y.toDouble(), z.toDouble()).block.type = Material.BARRIER
            }
        }
        Bukkit.getScheduler().runTaskLater(ADHDPlugin.instance, Runnable { FreezeListener.freeze[player.uniqueId] = false }, 20L)

        state = GameState.RUN
    }

    override fun getGameState(): GameState {
        return state
    }

    override fun finish() {
        state = GameState.FINISH
        for (disp in digitsDisplays){
            disp.remove()
        }
        digitsDisplays.clear()
        for (disp in flagsDisplays.values){
            disp.remove()
        }
        flagsDisplays.clear()
    }

    override fun summarize(): Map<UUID, Double> {
        return result
    }

    fun getNumberByCoordinates(loc: Location): Int {
        if (loc.y != origin.y) return -1
        val x = loc.x - origin.x
        val z = loc.z - origin.z
        return if(-1 < x && x < fieldWidth && -1 < z && z < fieldHeight) (x + z * fieldWidth).toInt() else -1
    }

    override fun update() {
        TODO("Not yet implemented")
    }

    fun open(number: Int){
        if (number == -1 || !closed.contains(number) || flags.contains(number)) return
        closed.remove(number)
        if(!started){
            started = true;
            positionsForGenerator.remove(number)
            generator()
        }
        when (field[number / fieldWidth][number % fieldWidth]){
            0 -> {
                blocks[number].type = Material.valueOf(freeMaterial)
                if((number / fieldWidth) > 0) open(number - fieldWidth)
                if((number / fieldWidth) < fieldHeight - 1) open(number + fieldWidth)
                if(number > 0) open(number - 1)
                if(number < fieldWidth - 1) open(number + 1)
            }
            -1 -> {
                blocks[number].type = Material.valueOf(mineMaterial)
                finish()
            }
            else -> {
                blocks[number].type = Material.valueOf(digitMaterial)
                val disp: TextDisplay = world.spawn(blocks[number].location, TextDisplay::class.java)
                disp.location.y += 0.6
                disp.text(Component.text(field[number / fieldWidth][number % fieldWidth].toString()).color(TextColor.fromHexString(colors[field[number / fieldWidth][number % fieldWidth] - 1])))
                disp.billboard = Display.Billboard.HORIZONTAL
                digitsDisplays.add(disp)
            }
        }
    }

    fun normalize(){
        if (fieldWidth < 0){
            origin.x += fieldWidth
            fieldWidth = -fieldWidth
        }
        if (fieldHeight < 0){
            origin.z += fieldHeight
            fieldHeight = -fieldHeight
        }
    }

    fun flag(number: Int){
        if (!closed.contains(number)) return
        if (!flags.contains(number)){
            if (flagsCount == mines) return
            flagsCount++
            if (field[number / fieldWidth][number % fieldWidth] == -1) correctCount++
            val disp: TextDisplay = world.spawn(blocks[number].location, TextDisplay::class.java)
            disp.location.y += 1
            disp.text(Component.text("🚩"))
            disp.billboard = Display.Billboard.CENTER
            flagsDisplays.put(number, disp)
            flags.add(number)
            if (correctCount == mines) {
                result[player.uniqueId] = 1.0
                finish()
            }
        }
        else{
            flags.remove(number)
            flagsCount--
            if (field[number / fieldWidth][number % fieldWidth] == -1) correctCount--
            flagsDisplays[number]!!.remove()
            flagsDisplays.remove(number)
        }
    }

    fun generator(){
        for (i in 0..mines) {
            val target: Int = positionsForGenerator.random()
            positionsForGenerator.remove(target)
            field[target / fieldWidth][target % fieldWidth] = -1
            for (yOffset in -1..1) {
                for (xOffset in -1..1) {
                    val temp: Int = target + fieldWidth * yOffset + xOffset
                    if (0 <= temp && temp < fieldWidth * fieldHeight) {
                        if (field[temp / fieldWidth][temp % fieldWidth] != -1) {
                            field[temp / fieldWidth][temp % fieldWidth] += 1
                        }
                    }
                }
            }
        }
    }
}