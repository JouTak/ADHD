package ru.joutak.adhd.listener.mode.saper

import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.player.PlayerInteractEvent
import ru.joutak.adhd.game.GameState
import ru.joutak.adhd.game.concrete.SaperGame
import ru.joutak.adhd.tournament.TournamentManager

class ClickListener: Listener {

    @EventHandler
    fun onClick(event: PlayerInteractEvent){
        val player = event.player as? Player ?: return
        val game = TournamentManager.getGame(player)
        if (game != null && game.getGameState() == GameState.RUN && game is SaperGame){
            when (event.clickedBlock?.type ?: Material.AIR){
                Material.AIR -> return
                Material.BARRIER -> return
                else -> {
                    val loc: Location = event.clickedBlock?.location ?: Location(game.world, 0.0, 0.0, 0.0)
                    if (event.action.isRightClick){
                        game.open(game.getNumberByCoordinates(loc))
                    }
                    else if (event.action.isLeftClick){
                        game.flag(game.getNumberByCoordinates(loc))
                    }
                    else {
                        return
                    }
                }
            }

        }
    }
}