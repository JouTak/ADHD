package ru.joutak.adhd.game.mode.loader.concrete

import org.bukkit.configuration.ConfigurationSection
import ru.joutak.adhd.game.mode.loader.ModeMetaLoader
import ru.joutak.adhd.game.mode.meta.ModeMeta
import ru.joutak.adhd.game.mode.meta.concrete.JumpRopeModeMeta

class JumpRopeModeMetaLoader : ModeMetaLoader {
    override fun load(section: ConfigurationSection): ModeMeta {
        val jumpRopeSpeed = (section.get("jump_rope_speed") as Number?)?.toDouble()
        val jumpRopeMaxSpeed = (section.get("jump_rope_max_speed") as Number?)?.toDouble()
        val spawnInterval = (section.get("spawn_interval") as Number?)?.toLong()
        val length = (section.get("length") as Number?)?.toDouble()
        val thickness = (section.get("thickness") as Number?)?.toDouble()
        val damage = (section.get("damage") as Number?)?.toDouble()

        return JumpRopeModeMeta(jumpRopeSpeed, jumpRopeMaxSpeed, spawnInterval, length, thickness, damage);
    }
}