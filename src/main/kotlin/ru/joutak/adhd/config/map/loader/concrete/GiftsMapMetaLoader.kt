package ru.joutak.adhd.config.map.loader.concrete

import org.bukkit.configuration.ConfigurationSection
import ru.joutak.adhd.config.map.loader.MapMetaLoader
import ru.joutak.adhd.config.map.meta.MapMeta
import ru.joutak.adhd.config.map.meta.concrete.GiftsMapMeta

/**
 * Reads the Gifts placement rectangle (offsets from the arena spawn bounding box, since
 * `WorldManager` shifts each arena copy):
 *
 * ```
 * meta:
 *   gifts:
 *     area:
 *       min-x: -19
 *       max-x: 19
 *       min-z: -9
 *       max-z: 9
 *     spacing: 3
 * ```
 *
 * A missing or incomplete/inverted `area` section falls back to `+-24` blocks around the spawn
 * bounding box. Unknown keys are ignored, so an old config with extra keys still loads.
 */
class GiftsMapMetaLoader : MapMetaLoader {

    override fun load(section: ConfigurationSection): MapMeta {
        val spacing = section.intOrNull("spacing") ?: GiftsMapMeta.DEFAULT_SPACING
        val area = section.getConfigurationSection("area") ?: return GiftsMapMeta(spacing = spacing)

        val minX = area.intOrNull("min-x") ?: return GiftsMapMeta(spacing = spacing)
        val maxX = area.intOrNull("max-x") ?: return GiftsMapMeta(spacing = spacing)
        val minZ = area.intOrNull("min-z") ?: return GiftsMapMeta(spacing = spacing)
        val maxZ = area.intOrNull("max-z") ?: return GiftsMapMeta(spacing = spacing)

        if (minX > maxX || minZ > maxZ) {
            return GiftsMapMeta(spacing = spacing)
        }

        return GiftsMapMeta(
            minXOffset = minX,
            maxXOffset = maxX,
            minZOffset = minZ,
            maxZOffset = maxZ,
            spacing = spacing,
        )
    }

    private fun ConfigurationSection.intOrNull(path: String): Int? =
        if (isInt(path)) getInt(path) else null
}
