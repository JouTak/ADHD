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

    private companion object {
        const val UPDATES_PER_SECOND = 10L
        const val GAME_DURATION = 30.0 // значение надо брать из конфига
    }

    lateinit var worldName: String
    lateinit var arena: Arena
    lateinit var members: Set<UUID>
    var result = mutableMapOf<UUID, Double>()
    var state = GameState.START
    var lSpawn: SpawnPoint? = null

    var gameMeta: JumpRopeModeMeta? = null

    var jumpRopeMapMeta: JumpRopeMapMeta? = null

    var activeEntity = mutableListOf<Entity>()

    var pendingRemoval = mutableListOf<Entity>()

    private var elapsedUpdatesCounter = 0L // счетчик времени раунда
    private val speedJumpRopes = mutableMapOf<UUID, Double>() // скорости существующих скакалок в мире

    var spawnTimeCounter = 1L

    override fun start(
        worldName: String,
        arena: Arena,
        members: Set<UUID>,
        modeMeta: ModeMeta?
    ) {
        this.worldName = worldName
        this.arena = arena
        this.members= members

        gameMeta = modeMeta as? JumpRopeModeMeta
        jumpRopeMapMeta = arena.metas["jump_rope"] as? JumpRopeMapMeta

        clearRopes()

        spawnTimeCounter = 1L
        elapsedUpdatesCounter = 0L
        lSpawn = null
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
        // параметры скакалки
        val halfLength = (gameMeta?.length ?: 16.0) / 2.0
        val halfThickness = (gameMeta?.thickness ?: 0.1) / 2.0
        val dirRope = Vec3(endPos.x - startPos.x, endPos.y - startPos.y, endPos.z - startPos.z).normalize()

        // Определяем, вдоль какой оси расположена сама скакалка (по направлению спавна)
        val isRopeAlongZ = (dirRope.z != 0.0)

        val expandX = if (isRopeAlongZ) halfLength else halfThickness
        val expandY = halfThickness
        val expandZ = if (isRopeAlongZ) halfThickness else halfLength

        return BoundingBox.of(startPos, endPos).expand(expandX, expandY, expandZ)
    }

    fun currentJumpRopeSpeed() : Double{
        val startSpeed = gameMeta?.jumpRopeSpeed ?: 2.0
        val maximumSpeed = gameMeta?.jumpRopeMaxSpeed ?: startSpeed
        val curSeconds = elapsedUpdatesCounter.toDouble() / UPDATES_PER_SECOND.toDouble() // переводим счетчик в секунды
        val multiplier = (curSeconds / GAME_DURATION).coerceIn(0.0, 1.0)
        return startSpeed + ( (maximumSpeed - startSpeed) * multiplier )
    }

    fun moveJumpRope(jumpRope: Entity) {
        val jumpRopeSpeed = speedJumpRopes[jumpRope.uniqueId] ?: return
        val speedPerUpdate = jumpRopeSpeed / UPDATES_PER_SECOND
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

        // Сохраняем расстояние до конечной точки, чтобы после телепорта, проверить что мы дошли до конца
        val toEnd = Vec3(jumpRopeEndX - curX, jumpRopeEndY - curY, jumpRopeEndZ - curZ)
        val oldDiff = toEnd.length()
        if (oldDiff == 0.0) {
            pendingRemoval.add(jumpRope)
            return
        }

        val reachedEnd = oldDiff <= speedPerUpdate // проверка, что при следующем телепорте, скакалка достигнет конца
        val nextLoc = if (reachedEnd) {
            Location(jumpRope.world, jumpRopeEndX, jumpRopeEndY, jumpRopeEndZ, jumpRope.yaw, 0f)
        } else {
            val curPlusDiff = speedPerUpdate / oldDiff
            Location(jumpRope.world, curX + toEnd.x * curPlusDiff, curY + toEnd.y * curPlusDiff,
                curZ + toEnd.z * curPlusDiff, jumpRope.yaw, 0f)
        }
        if (!jumpRope.teleport(nextLoc)) return

        // для каждого игрока проверяем, попал ли он в зону движения скакалки
        val lastLoc = Location(jumpRope.world, curX, curY, curZ)
        val damage = gameMeta?.damage ?: 3.0
        val jumpRopeBoundingBox = buildRopeBoundingBox(lastLoc, nextLoc)
        for (uuid in members) {
            val player = Bukkit.getPlayer(uuid) ?: continue
            if (player.world != jumpRope.world) continue
            val isTouched = checkTouch(player.boundingBox, jumpRopeBoundingBox)

            if (isTouched){
                player.damage(damage)
                if (state != GameState.RUN) return
            }
        }

        // Проверяем что скакалке с предыдущей позиции хватило скорости чтобы дойти до конечной точки
        if (reachedEnd) {
            pendingRemoval.add(jumpRope)
        }
    }

    fun spawnJumpRope(startPos: SpawnPoint, endPos: SpawnPoint){
        // Параметры скакалки

        val speedForCur = currentJumpRopeSpeed()
        val jumpRopeLength = gameMeta?.length?.toFloat() ?: 16.0f
        val jumpRopeThickness = gameMeta?.thickness?.toFloat() ?: 0.1f

        val firstSpawn = arena.spawnPoints.firstOrNull() ?: return
        val offsetX = floor(firstSpawn.x / 512) * 512
        val offsetZ = floor(firstSpawn.z / 512) * 512

        val world = Bukkit.getWorld(worldName)!!
        val spawnLocation = Location(world, startPos.x+offsetX, startPos.y, startPos.z+offsetZ, startPos.yaw, 0f)
        val jumpRopeDirection = Vec3(endPos.x-startPos.x, endPos.y-startPos.y, endPos.z-startPos.z).normalize()

        // взависимости от оси движения (x или z) настраиваем параметры и растягиваем в нужные стороны

        val isDirAxisZ = (jumpRopeDirection.z != 0.0)

        val scale = Vector3f(
            if (isDirAxisZ) jumpRopeLength else jumpRopeThickness,
            jumpRopeThickness,
            if (isDirAxisZ) jumpRopeThickness else jumpRopeLength
        )

        val translation = Vector3f(scale).mul(-0.5f)

        // спавн в мире
        val display = world.spawn(spawnLocation, BlockDisplay::class.java) { entity ->
            entity.block = Material.YELLOW_TERRACOTTA.createBlockData()

            entity.transformation = Transformation(
                translation,
                AxisAngle4f(),
                scale,
                AxisAngle4f()
            )

            entity.teleportDuration = 2
            entity.interpolationDuration = 2
        }
        speedJumpRopes[display.uniqueId] = speedForCur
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

        // удаляем все отрасивованные скакалки
        for (display in pendingRemoval) {
            delJumpRope(display)
        }
        pendingRemoval.clear()

        if (spawnTimeCounter <= 0L){
            spawnTimeCounter = (gameMeta?.spawnInterval?: 5L) * UPDATES_PER_SECOND
            val spawnLoc = jumpRopeMapMeta?.jumpRopeSpawns?.first?: return
            val endLoc = jumpRopeMapMeta?.jumpRopeSpawns?.second?: return
            spawnJumpRope(spawnLoc, endLoc)
        }

        spawnTimeCounter--
        elapsedUpdatesCounter++

        for (display in activeEntity){
            if (!display.isValid){continue}
            moveJumpRope(display)

            if (state != GameState.RUN) return
        }

        activeEntity.removeAll { display ->
            val finished = !display.isValid || display in pendingRemoval
            if (finished) speedJumpRopes.remove(display.uniqueId)
            finished
        }
    }

    override fun getGameState(): GameState {
        return state
    }

    override fun finish() {
        state = GameState.FINISH
        clearRopes()
        for (uuid in members){
            val player = Bukkit.getPlayer(uuid) ?: continue
            if (player.isDead || player.health <= 0.0) continue

            result[uuid] = 1.0
        }
    }

    fun clearRopes() {
        activeEntity.forEach { it.remove() }
        activeEntity.clear()
        speedJumpRopes.clear()
        pendingRemoval.forEach { it.remove() }
        pendingRemoval.clear()
    }

    override fun summarize(): Map<UUID, Double> {
        return result
    }
}
