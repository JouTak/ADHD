package ru.joutak.adhd.game.concrete

import net.minecraft.world.phys.Vec3
import org.bukkit.*
import org.bukkit.entity.BlockDisplay
import org.bukkit.entity.Entity
import org.bukkit.entity.Player
import org.bukkit.util.BoundingBox
import org.bukkit.util.Transformation
import org.joml.AxisAngle4f
import org.joml.Vector3f
import ru.joutak.adhd.config.map.meta.concrete.JumpRopeMapMeta
import ru.joutak.adhd.game.Game
import ru.joutak.adhd.game.GameState
import ru.joutak.adhd.game.mode.meta.ModeMeta
import ru.joutak.adhd.game.mode.meta.concrete.JumpRopeModeMeta
import ru.joutak.adhd.world.Arena
import ru.joutak.adhd.world.SpawnPoint
import java.util.*
import kotlin.math.floor

class JumpRopeGame : Game() {

    lateinit var worldName: String
    lateinit var arena: Arena
    lateinit var members: Set<UUID>
    var result = mutableMapOf<UUID, Double>()
    var state = GameState.START
    var lSpawn: SpawnPoint? = null

    var gameMeta: JumpRopeModeMeta? = null

    var activeEntity = mutableListOf<Entity>()

    var jumpRopeMapMeta: JumpRopeMapMeta? = null

    var timeCounter = 1L

    override fun start(
        worldName: String,
        arena: Arena,
        members: Set<UUID>,
        modeMeta: ModeMeta?
    ) {
        this.worldName = worldName
        this.arena = arena
        this.members = members
        gameMeta = modeMeta as? JumpRopeModeMeta?: return
        jumpRopeMapMeta = arena.metas["jump_rope"] as? JumpRopeMapMeta

        activeEntity.clear()

        val world = Bukkit.getWorld(worldName)!!
        world.setGameRule(GameRules.IMMEDIATE_RESPAWN, true)
        for (uuid in members) {
            val player = Bukkit.getPlayer(uuid) ?: continue

            teleportToSpawn(player)

            restoreStats(player)

            giveLayout(player)
        }
        state = GameState.RUN
    }
    fun delJumpRope(jumpRope: Entity) {
        if (jumpRope.isValid){
            jumpRope.remove()
        }
    }

    fun checkTouch(playerBox: BoundingBox, ropeBox: BoundingBox) : Boolean {
        return playerBox.overlaps(ropeBox)
    }

    fun buildRopeBoundingBox(startPos: Location, endPos: Location): BoundingBox {
        val jumpRopeLength = gameMeta?.length?.toFloat() ?: 16.0f
        val jumpRopeThickness = gameMeta?.thickness?.toFloat() ?: 0.1f
        val ropeBox = BoundingBox()
        val dirRope = Vec3(endPos.x - startPos.x, endPos.y - startPos.y, endPos.z - startPos.z).normalize()


        // слишком сложно:
        if (dirRope.x != 0.0){
            ropeBox.resize(
                startPos.x + ( (-dirRope.x) * jumpRopeThickness/2 ),
                startPos.y - jumpRopeThickness/2,
                startPos.z - jumpRopeLength/2,
                endPos.x + ( (dirRope.x) * jumpRopeThickness/2 ),
                endPos.y + jumpRopeThickness/2,
                endPos.z + jumpRopeLength/2
            )
        }else{
            ropeBox.resize(
                startPos.x - jumpRopeLength/2,
                startPos.y - jumpRopeThickness/2,
                startPos.z + ( (-dirRope.z) * jumpRopeThickness/2 ),
                endPos.x + jumpRopeLength/2,
                endPos.y + jumpRopeThickness/2,
                endPos.z + ( (dirRope.z) * jumpRopeThickness/2 )
            )
        }
        return ropeBox
    }

    fun moveJumpRope(jumpRope: Entity) {
        val jumpRopeSpeed = gameMeta?.jumpRopeSpeed?: 0.0
        val speedPerUpdate = jumpRopeSpeed / 10.0
        val endLoc = jumpRopeMapMeta?.jumpRopeSpawns?.second?: return

        val curX = jumpRope.x
        val curY = jumpRope.y
        val curZ = jumpRope.z

        val firstSpawn = arena.spawnPoints.firstOrNull() ?: return
        val offsetX = floor(firstSpawn.x / 512) * 512
        val offsetZ = floor(firstSpawn.z / 512) * 512

        val jumpRopeEndX = endLoc.x + offsetX
        val jumpRopeEndY = endLoc.y
        val jumpRopeEndZ = endLoc.z + offsetZ


        val diff = Vec3(jumpRopeEndX - curX, jumpRopeEndY - curY, jumpRopeEndZ - curZ).length()
        if (diff <= 1){
            delJumpRope(jumpRope)
            return
        }
        val dir = Vec3(jumpRopeEndX - curX, jumpRopeEndY - curY, jumpRopeEndZ - curZ).normalize()

        val nextPos = Vec3(
            curX + dir.x*speedPerUpdate,
            curY + dir.y*speedPerUpdate,
            curZ + dir.z*speedPerUpdate)
        val nextLoc = Location(jumpRope.world, nextPos.x, nextPos.y, nextPos.z, jumpRope.yaw, 0f)
        jumpRope.teleport(nextLoc)

        for (uuid in members) {
            val player = Bukkit.getPlayer(uuid) ?: continue
            val lastLoc = Location(
                Bukkit.getWorld(worldName),
                curX,
                curY,
                curZ
            )
            val tf = checkTouch(player.boundingBox, buildRopeBoundingBox(
                lastLoc,
                nextLoc
            ))
            if (tf){
                val damage = gameMeta?.damage ?: 3.0
                player.damage(damage)
            }
        }
    }

    fun spawnJumpRope(startPos: SpawnPoint, endPos: SpawnPoint){
        val jumpRopeLength = gameMeta?.length?.toFloat() ?: 16.0f
        val jumpRopeThickness = gameMeta?.thickness?.toFloat() ?: 0.1f
        val world = Bukkit.getWorld(worldName)!!
        val firstSpawn = arena.spawnPoints.firstOrNull() ?: return
        val offsetX = floor(firstSpawn.x / 512) * 512
        val offsetZ = floor(firstSpawn.z / 512) * 512
        val spawnLocation = Location(world, startPos.x+offsetX, startPos.y, startPos.z+offsetZ, startPos.yaw, 0f)
        val jumpRopeDirection = Vec3(endPos.x-startPos.x, endPos.y-startPos.y, endPos.z-startPos.z).normalize()

        // если и то и то равно != 0, то return
        val scale = Vector3f(0.0f,0.0f,0.0f)
        val translation = Vector3f(0.0f,0.0f,0.0f)

        // слишком сложно:
        if (jumpRopeDirection.x == 0.0){
            scale.x = jumpRopeLength
            scale.y = jumpRopeThickness
            scale.z = jumpRopeThickness
            translation.x = -jumpRopeLength/2
            translation.y = -jumpRopeThickness/2
            translation.z = -jumpRopeThickness/2
        }
        else{
            scale.x = jumpRopeThickness
            scale.y = jumpRopeThickness
            scale.z = jumpRopeLength
            translation.x = -jumpRopeThickness/2f
            translation.y = -jumpRopeThickness/2
            translation.z = -jumpRopeLength/2
        }

        val display = world.spawn(spawnLocation, BlockDisplay::class.java) { entity ->
            entity.block = Material.BROWN_WOOL.createBlockData()

            entity.transformation = Transformation(
                translation,
                AxisAngle4f(),
                scale,
                AxisAngle4f()
            )

            entity.teleportDuration = 2
            entity.interpolationDuration = 2
        }
        activeEntity.add(display)
    }

    fun teleportToSpawn(player: Player) {
        val world = Bukkit.getWorld(worldName)!!

        val spawns = arena.spawnPoints.toMutableSet()

        if (lSpawn != null) spawns -= mutableSetOf(lSpawn!!)

        val chosen: SpawnPoint = if (spawns.isEmpty())
            lSpawn!!
        else
            spawns.random()

        lSpawn = chosen

        player.teleport(Location(world, chosen.x, chosen.y, chosen.z, chosen.yaw, chosen.pitch))
    }

    fun restoreStats(player: Player) {
        player.gameMode = GameMode.ADVENTURE
        player.health = 20.0
        player.saturation = 20.0f
        player.foodLevel = 20
    }

    fun giveLayout(player: Player) {
        player.inventory.clear()
    }

    fun calculateResult(player: Player) {
        members.filter { uUID -> uUID != player.uniqueId }.forEach { uUID -> result[uUID] = 1.0 }
    }

    override fun update() {
        if (state != GameState.RUN) return
        if (timeCounter <= 0L){
            timeCounter = (gameMeta?.spawnInterval?: 5L)*10L
            val spawnLoc = jumpRopeMapMeta?.jumpRopeSpawns?.first?: return
            val endLoc = jumpRopeMapMeta?.jumpRopeSpawns?.second?: return
            spawnJumpRope(spawnLoc, endLoc)
        }

        timeCounter--

        for (display in activeEntity){
            if (display.isValid){
                moveJumpRope(display)
            }
        }
        activeEntity.removeAll { !it.isValid }
    }

    override fun getGameState(): GameState {
        return state
    }

    override fun finish() {
        state = GameState.FINISH

        activeEntity.forEach { it.remove() }
        activeEntity.clear()
    }

    override fun summarize(): Map<UUID, Double> {
        return result
    }
}
