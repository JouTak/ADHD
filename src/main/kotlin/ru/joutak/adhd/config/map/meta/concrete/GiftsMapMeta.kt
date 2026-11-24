package ru.joutak.adhd.config.map.meta.concrete

import ru.joutak.adhd.config.map.meta.MapMeta

/**
 * Map-side description of the Gifts playfield.
 *
 * The placement rectangle is stored as offsets from the spawn bounding box, never as absolute
 * coordinates: WorldManager shifts every arena copy by 512 blocks per copy while the map metas are
 * copied unshifted, so only a spawn-relative rectangle follows the copy a round runs in.
 *
 * [spacing] is the minimum Chebyshev distance between two gifts (relaxed at runtime when the floor
 * cannot hold the configured gift count at that distance).
 */
class GiftsMapMeta(
    val minXOffset: Int = -DEFAULT_OFFSET,
    val maxXOffset: Int = DEFAULT_OFFSET,
    val minZOffset: Int = -DEFAULT_OFFSET,
    val maxZOffset: Int = DEFAULT_OFFSET,
    spacing: Int = DEFAULT_SPACING,
) : MapMeta() {

    val spacing: Int = spacing.coerceAtLeast(MIN_SPACING)

    companion object {
        /** Fallback half-size of the placement rectangle around the spawn bounding box. */
        const val DEFAULT_OFFSET = 24

        const val DEFAULT_SPACING = 3

        const val MIN_SPACING = 2
    }
}
