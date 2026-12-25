package ru.joutak.adhd.game.mode.loader.concrete

import org.bukkit.Material
import org.bukkit.configuration.ConfigurationSection
import ru.joutak.adhd.ADHDPlugin
import ru.joutak.adhd.game.mode.loader.ModeMetaLoader
import ru.joutak.adhd.game.mode.meta.ModeMeta
import ru.joutak.adhd.game.mode.meta.concrete.GiftsModeMeta
import java.util.logging.Level

/**
 * Reads the Gifts mode meta:
 *
 * ```
 * meta:
 *   gifts:
 *     count: 45
 *     texture: "<base64>"
 *     blocks:
 *       material: SCAFFOLDING
 *       count: 64
 * ```
 *
 * Unknown keys are ignored, and a missing `blocks` section keeps the defaults, so a config without
 * the building stack still launches a round.
 */
class GiftsModeMetaLoader : ModeMetaLoader {

    override fun load(section: ConfigurationSection): ModeMeta {
        val gifts = section.getConfigurationSection("gifts")
        val blocks = gifts?.getConfigurationSection("blocks")
        val texture = gifts?.getString("texture")

        if (texture.isNullOrBlank()) {
            ADHDPlugin.instance.logger.log(
                Level.WARNING,
                "Gifts: head texture is blank, gifts will use the default player-head skin",
            )
        }

        return GiftsModeMeta(
            count = gifts?.getInt("count", GiftsModeMeta.DEFAULT_COUNT) ?: GiftsModeMeta.DEFAULT_COUNT,
            texture = texture ?: "",
            blockMaterial = readMaterial(blocks?.getString("material")),
            blockCount = (blocks?.getInt("count", GiftsModeMeta.DEFAULT_BLOCK_COUNT)
                ?: GiftsModeMeta.DEFAULT_BLOCK_COUNT).coerceIn(0, GiftsModeMeta.MAX_BLOCK_COUNT),
        )
    }

    private fun readMaterial(name: String?): Material {
        if (name.isNullOrBlank()) return DEFAULT_BLOCK_MATERIAL

        val material = Material.matchMaterial(name)

        if (material == null || material.isAir || !material.isBlock) {
            ADHDPlugin.instance.logger.log(
                Level.WARNING,
                "Gifts: unknown building block material '$name', falling back to $DEFAULT_BLOCK_MATERIAL",
            )

            return DEFAULT_BLOCK_MATERIAL
        }

        return material
    }

    companion object {
        val DEFAULT_BLOCK_MATERIAL: Material = Material.SCAFFOLDING
    }
}
