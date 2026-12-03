package ru.joutak.adhd.game.mode.loader.concrete

import org.bukkit.configuration.ConfigurationSection
import ru.joutak.adhd.game.mode.loader.ModeMetaLoader
import ru.joutak.adhd.game.mode.meta.ModeMeta
import ru.joutak.adhd.game.mode.meta.concrete.JumpRopeModeMeta

class JumpRopeModeMetaLoader : ModeMetaLoader {
    override fun load(section: ConfigurationSection): ModeMeta {
        val jumpRopeSpeed = section.getDouble("jump_rope_speed")
        val spawnInterval = section.getLong("spawn_interval")
        return JumpRopeModeMeta(jumpRopeSpeed, spawnInterval);
    }
}