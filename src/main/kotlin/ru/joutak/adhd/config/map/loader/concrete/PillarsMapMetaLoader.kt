package ru.joutak.adhd.config.map.loader.concrete

import org.bukkit.configuration.ConfigurationSection
import ru.joutak.adhd.ADHDPlugin
import ru.joutak.adhd.config.map.loader.MapMetaLoader
import ru.joutak.adhd.config.map.meta.MapMeta
import ru.joutak.adhd.config.map.meta.concrete.LavaBounds
import ru.joutak.adhd.config.map.meta.concrete.PillarsMapMeta
import ru.joutak.adhd.config.map.meta.concrete.RisingLava

class PillarsMapMetaLoader : MapMetaLoader {
    override fun load(section: ConfigurationSection): MapMeta {
        val bannedSets = section.getStringList("banned_sets")
        val voidY = section.getDoubleOrNull("void_y")
        val risingLava = section.getConfigurationSection("rising_lava")
            ?.takeIf { it.getBoolean("enabled", true) }
            ?.let { lava ->
                val minX = lava.getIntOrNull("min_x", "minx")
                val maxX = lava.getIntOrNull("max_x", "maxx")
                val minZ = lava.getIntOrNull("min_z", "minz")
                val maxZ = lava.getIntOrNull("max_z", "maxz")
                val bounds = if (listOf(minX, maxX, minZ, maxZ).any { it != null }) {
                    LavaBounds(
                        minX ?: error("Rising lava requires min_x."),
                        maxX ?: error("Rising lava requires max_x."),
                        minZ ?: error("Rising lava requires min_z."),
                        maxZ ?: error("Rising lava requires max_z."),
                    )
                } else null

                RisingLava(
                    initialY = lava.getDouble("initial_y"),
                    speed = lava.getDouble("speed", 1.0),
                    startAfterSeconds = lava.getDouble("start_after", 0.0),
                    bounds = bounds,
                )
            }

        return PillarsMapMeta(bannedSets, voidY, risingLava)
    }

    private fun ConfigurationSection.getDoubleOrNull(path: String): Double? =
        if (contains(path)) getDouble(path) else null

    private fun ConfigurationSection.getIntOrNull(vararg paths: String): Int? =
        paths.firstOrNull { contains(it) }?.let(::getInt)
}
