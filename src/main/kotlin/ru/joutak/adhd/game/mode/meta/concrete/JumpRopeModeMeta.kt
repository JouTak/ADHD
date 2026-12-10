package ru.joutak.adhd.game.mode.meta.concrete

import ru.joutak.adhd.game.mode.meta.ModeMeta

class JumpRopeModeMeta(
    val jumpRopeSpeed: Double? = null,
    val jumpRopeMaxSpeed: Double? = null,
    val spawnInterval: Long? = null,
    val length: Double? = null,
    val thickness: Double? = null,
    val damage: Double? = null
) : ModeMeta() {}