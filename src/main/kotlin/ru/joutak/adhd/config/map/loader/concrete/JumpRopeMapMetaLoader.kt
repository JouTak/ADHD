package ru.joutak.adhd.config.map.loader.concrete

import org.bukkit.configuration.ConfigurationSection
import ru.joutak.adhd.config.map.loader.MapMetaLoader
import ru.joutak.adhd.config.map.meta.MapMeta
import ru.joutak.adhd.config.map.meta.concrete.JumpRopeMapMeta
import ru.joutak.adhd.world.SpawnPoint
import kotlin.math.floor

class JumpRopeMapMetaLoader : MapMetaLoader {
    override fun load(section: ConfigurationSection): MapMeta {
        var jumpRopeWayLine: Pair<SpawnPoint, SpawnPoint>

        val startX = section.getDouble("start.x")
        val startY = section.getDouble("start.y")
        var startZ = section.getDouble("start.z")
        startZ -= floor(startZ / 512) * 512

        val endX = section.getDouble("end.x")
        val endY = section.getDouble("end.y")
        var endZ = section.getDouble("end.z")
        endZ -= floor(endZ / 512) * 512

        val startPos = SpawnPoint(startX, startY, startZ,0f,0f)
        val endPos = SpawnPoint(endX, endY, endZ,0.0f,0.0f)

        jumpRopeWayLine = startPos to endPos

        return JumpRopeMapMeta(jumpRopeWayLine);
    }
}