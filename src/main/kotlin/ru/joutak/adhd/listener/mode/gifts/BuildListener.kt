package ru.joutak.adhd.listener.mode.gifts

import org.bukkit.entity.Player
import org.bukkit.entity.Projectile
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.block.BlockBreakEvent
import org.bukkit.event.block.BlockPlaceEvent
import org.bukkit.event.entity.EntityDamageByEntityEvent
import org.bukkit.event.entity.EntityDamageEvent
import org.bukkit.event.entity.ItemSpawnEvent
import org.bukkit.event.hanging.HangingBreakByEntityEvent
import org.bukkit.event.player.PlayerDropItemEvent
import ru.joutak.adhd.game.concrete.GiftsGame
import ru.joutak.adhd.tournament.TournamentManager

/**
 * Temporary building blocks of a Gifts round.
 *
 * Every participant starts with a stack of the configured building block (`config_Gifts.yml` ->
 * `meta.gifts.blocks`), so a player can climb onto the arena geometry. A placement is recorded on
 * the game and deleted again in [GiftsGame.finish], which keeps the arena copy clean.
 *
 * Breaking is restricted to those recorded blocks: the arena decoration and the gift heads cannot be
 * mined, and breaking a recorded block drops no item while the block is handed back to the inventory
 * of the breaker (any participant may break any recorded block — towers are fair game).
 */
class BuildListener : Listener {

    @EventHandler(ignoreCancelled = true)
    fun onPlace(event: BlockPlaceEvent) {
        val game = activeGame(event.player) ?: return

        if (!game.isRunning()) return
        if (!game.isMember(event.player.uniqueId)) return

        game.trackPlaced(event.blockPlaced)
    }

    @EventHandler(ignoreCancelled = true)
    fun onBreak(event: BlockBreakEvent) {
        val game = activeGame(event.player) ?: return

        if (!game.isRunning()) return
        if (!game.isMember(event.player.uniqueId)) return

        if (!game.isTracked(event.block)) {
            // Only the blocks this round placed itself may be mined: gifts are picked up by
            // PickupListener and any other block belongs to the arena.
            event.isCancelled = true

            return
        }

        event.isDropItems = false

        game.untrack(event.block)
        game.refundBlock(event.player, event.block.type)
    }

    /**
     * SURVIVAL is required for placing, so the round must not punish the participants for using the
     * stack: a death would drop the whole building stack (and the round would lose the climber).
     * PvP between participants and fall damage are therefore cancelled while the round runs.
     */
    @EventHandler(ignoreCancelled = true)
    fun onDamage(event: EntityDamageByEntityEvent) {
        val victim = event.entity as? Player ?: return
        // Projectiles count as their shooter, otherwise a ranged hit would bypass the guard and
        // could drop the victim's building stack.
        val damager = event.damager as? Player
            ?: (event.damager as? Projectile)?.shooter as? Player
            ?: return

        val game = activeGame(victim) ?: return

        if (!game.isRunning()) return
        if (!game.isMember(victim.uniqueId) || !game.isMember(damager.uniqueId)) return

        event.isCancelled = true
    }

    @EventHandler(ignoreCancelled = true)
    fun onFallDamage(event: EntityDamageEvent) {
        if (event.cause != EntityDamageEvent.DamageCause.FALL) return

        val player = event.entity as? Player ?: return

        val game = activeGame(player) ?: return

        if (!game.isRunning()) return
        if (!game.isMember(player.uniqueId)) return

        event.isCancelled = true
    }

    @EventHandler(ignoreCancelled = true)
    fun onDrop(event: PlayerDropItemEvent) {
        val game = activeGame(event.player) ?: return

        if (!game.isRunning()) return
        if (!game.isMember(event.player.uniqueId)) return

        event.isCancelled = true
    }

    @EventHandler(ignoreCancelled = true)
    fun onItemSpawn(event: ItemSpawnEvent) {
        val block = event.location.block
        val game = TournamentManager.activeTournaments
            .asSequence()
            .flatMap { it.games.asSequence() }
            .filterIsInstance<GiftsGame>()
            .firstOrNull { it.isRunning() && it.isTracked(block) }
            ?: return

        event.isCancelled = true
        game.untrack(block)
    }

    @EventHandler(ignoreCancelled = true)
    fun onHangingBreak(event: HangingBreakByEntityEvent) {
        val player = event.remover as? Player ?: return
        val game = activeGame(player) ?: return

        if (!game.isRunning()) return
        if (!game.isMember(player.uniqueId)) return

        event.isCancelled = true
    }

    private fun activeGame(player: Player): GiftsGame? = TournamentManager.getGame(player) as? GiftsGame
}
