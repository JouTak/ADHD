package ru.joutak.adhd.game.mode.loader.concrete

import org.bukkit.configuration.ConfigurationSection
import ru.joutak.adhd.game.mode.loader.ModeMetaLoader
import ru.joutak.adhd.game.mode.meta.ModeMeta
import ru.joutak.adhd.game.mode.meta.concrete.GiftsModeMeta

class GiftsModeMetaLoader : ModeMetaLoader {

    override fun load(section: ConfigurationSection): ModeMeta {
        val gifts = section.getConfigurationSection("gifts")

        return GiftsModeMeta(
            count = gifts?.getInt("count", DEFAULT_COUNT) ?: DEFAULT_COUNT,
            fieldSize = gifts?.getInt("field_size", DEFAULT_FIELD_SIZE) ?: DEFAULT_FIELD_SIZE,
            texture = gifts?.getString("texture") ?: "",
        )
    }

    companion object {
        const val DEFAULT_COUNT = 21
        const val DEFAULT_FIELD_SIZE = 64
    }
}
