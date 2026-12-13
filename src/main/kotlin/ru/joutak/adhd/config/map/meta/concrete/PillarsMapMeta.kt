package ru.joutak.adhd.config.map.meta.concrete

import ru.joutak.adhd.config.map.meta.MapMeta

class PillarsMapMeta(
    val setsBanList: List<String> = emptyList(),
    /** Players at or below this Y coordinate are eliminated immediately. */
    val voidY: Double? = null,
    /** Optional rising hazard. It uses a Y plane, so the map can provide its own lava visuals. */
    val risingLava: RisingLava? = null,
) : MapMeta()

class RisingLava(
    val initialY: Double,
    /** Blocks per second. */
    val speed: Double,
    /** Seconds from the round start before the lava begins to rise. */
    val startAfterSeconds: Double,
    /** Area in the source map that receives visible lava blocks. */
    val bounds: LavaBounds? = null,
) {
    init {
        require(speed >= 0.0) { "Rising lava speed must not be negative." }
        require(startAfterSeconds >= 0.0) { "Rising lava start delay must not be negative." }
    }

    fun levelAt(elapsedSeconds: Double): Double =
        initialY + (elapsedSeconds - startAfterSeconds).coerceAtLeast(0.0) * speed
}

class LavaBounds(
    val minX: Int,
    val maxX: Int,
    val minZ: Int,
    val maxZ: Int,
) {
    init {
        require(minX <= maxX) { "Rising lava min_x must not exceed max_x." }
        require(minZ <= maxZ) { "Rising lava min_z must not exceed max_z." }
    }
}
