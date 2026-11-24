package ru.joutak.adhd.game.mode.meta.concrete

import org.bukkit.Material
import ru.joutak.adhd.game.mode.meta.ModeMeta

/**
 * Gifts mode meta.
 *
 * [blockMaterial]/[blockCount] describe the temporary building stack every participant gets at the
 * start of a round: the blocks let a player climb onto the arena geometry and are removed again when
 * the round finishes.
 */
class GiftsModeMeta(
    val count: Int,
    val texture: String,
    val blockMaterial: Material = Material.SCAFFOLDING,
    val blockCount: Int = DEFAULT_BLOCK_COUNT,
) : ModeMeta() {

    companion object {
        /** Gift count used when the config does not override `meta.gifts.count`. */
        const val DEFAULT_COUNT = 45

        const val DEFAULT_BLOCK_COUNT = 64

        /** Hard cap for the temporary building stack (a double chest), guards against config typos. */
        const val MAX_BLOCK_COUNT = 64 * 27
    }
}
