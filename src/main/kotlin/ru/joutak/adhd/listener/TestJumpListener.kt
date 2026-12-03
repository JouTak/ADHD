package ru.joutak.adhd.listener

import io.papermc.paper.configuration.WorldConfiguration
import org.bukkit.Bukkit
import org.bukkit.Location
import org.bukkit.Material
import org.bukkit.entity.BlockDisplay
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.player.PlayerInteractEvent
import org.bukkit.util.Transformation
import org.joml.AxisAngle4f
import org.joml.Vector3f
import ru.joutak.adhd.game.Game
import ru.joutak.adhd.game.concrete.JumpRopeGame
import ru.joutak.adhd.tournament.TournamentManager
import ru.joutak.adhd.world.SpawnPoint

class TestJumpListener : Listener{
    @EventHandler
    fun onRightClick(event: PlayerInteractEvent) {
        val player = event.player
        val game = TournamentManager.getGame(player) as? JumpRopeGame ?: return

        val loc = event.player.location
        val pos = SpawnPoint(loc.x,loc.y,loc.z,loc.yaw,loc.pitch)

        game.spawnJumpRope(pos,pos)
    }
}