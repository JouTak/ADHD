package ru.joutak.adhd.config.map.loader.concrete

import org.bukkit.Material
import org.bukkit.configuration.ConfigurationSection
import ru.joutak.adhd.config.map.loader.MapMetaLoader
import ru.joutak.adhd.config.map.meta.MapMeta
import ru.joutak.adhd.config.map.meta.concrete.GiftsMapMeta

class GiftsMapMetaLoader : MapMetaLoader {

    override fun load(section: ConfigurationSection): MapMeta {
        val material = Material.matchMaterial(section.getString("material") ?: "") ?: Material.QUARTZ_BLOCK

        return GiftsMapMeta(
            material = material,
            size = section.getInt("size", DEFAULT_SIZE).coerceAtLeast(8),
            y = if (section.contains("y")) section.getInt("y") else null,
        )
    }

    companion object {
        const val DEFAULT_SIZE = 96
    }
}
