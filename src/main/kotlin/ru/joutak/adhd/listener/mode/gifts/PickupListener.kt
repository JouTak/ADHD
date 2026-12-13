package ru.joutak.adhd.listener.mode.gifts

import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.block.Action
import org.bukkit.event.block.BlockBreakEvent
import org.bukkit.event.player.PlayerInteractEvent
import ru.joutak.adhd.game.concrete.GiftsGame
import ru.joutak.adhd.tournament.TournamentManager

/**
 * Pickup of a gift: a player clicks the placed PLAYER_HEAD with the left or the right mouse
 * button. Breaking the head is cancelled and treated as a pickup as a safety net.
 */
class PickupListener : Listener {

    @EventHandler
    fun onInteract(event: PlayerInteractEvent) {
        val action = event.action

        if (action != Action.LEFT_CLICK_BLOCK && action != Action.RIGHT_CLICK_BLOCK) return

        val block = event.clickedBlock ?: return
        val game = activeGame(event.player) ?: return

        if (game.tryCollect(event.player, block)) {
            event.isCancelled = true
        }
    }

    @EventHandler(ignoreCancelled = true)
    fun onBreak(event: BlockBreakEvent) {
        val game = activeGame(event.player) ?: return

        if (game.tryCollect(event.player, event.block)) {
            event.isCancelled = true
        }
    }

    private fun activeGame(player: Player): GiftsGame? = TournamentManager.getGame(player) as? GiftsGame
}
