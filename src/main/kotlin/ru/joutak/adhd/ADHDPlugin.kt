package ru.joutak.adhd

import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents
import org.bukkit.Bukkit
import org.bukkit.plugin.java.JavaPlugin
import ru.joutak.adhd.command.ADHDCommand
import ru.joutak.adhd.config.ADHDConfig
import ru.joutak.adhd.listener.BoundListener
import ru.joutak.adhd.listener.ArenaSwitchListener
import ru.joutak.adhd.listener.FreezeListener
import ru.joutak.adhd.listener.GameDeathRespawnListener
import ru.joutak.adhd.listener.KeepInventoryListener
import ru.joutak.adhd.listener.PlayerSessionListener
import ru.joutak.adhd.listener.SpectatorListener
import ru.joutak.adhd.tournament.TournamentManager
import ru.joutak.minigames.MiniGamesCore
import ru.joutak.minigames.managers.MatchmakingManager

class ADHDPlugin : JavaPlugin() {
    companion object {
        @JvmStatic
        lateinit var instance: ADHDPlugin
    }

    override fun onEnable() {
        instance = this

        MiniGamesCore.initialize(this)

        ADHDConfig.load()

        TournamentManager.load()

        Bukkit.getPluginManager().registerEvents(PlayerSessionListener(), instance)
        Bukkit.getPluginManager().registerEvents(FreezeListener(), instance)
        Bukkit.getPluginManager().registerEvents(BoundListener(), instance)
        Bukkit.getPluginManager().registerEvents(ArenaSwitchListener(), instance)
        Bukkit.getPluginManager().registerEvents(KeepInventoryListener(), instance)
        Bukkit.getPluginManager().registerEvents(SpectatorListener(), instance)
        Bukkit.getPluginManager().registerEvents(GameDeathRespawnListener(), instance)

        Bukkit.getPluginManager().registerEvents(ru.joutak.adhd.listener.mode.snipers.FireListener(), instance)
        Bukkit.getPluginManager().registerEvents(ru.joutak.adhd.listener.mode.knights.FireListener(), instance)
        Bukkit.getPluginManager().registerEvents(ru.joutak.adhd.listener.mode.rps.GuiListener(), instance)
        Bukkit.getPluginManager().registerEvents(ru.joutak.adhd.listener.mode.casino.GuiListener(), instance)
        Bukkit.getPluginManager().registerEvents(ru.joutak.adhd.listener.mode.casino.InteractListener(), instance)
        Bukkit.getPluginManager().registerEvents(ru.joutak.adhd.listener.mode.memory.HitListener(), instance)
        Bukkit.getPluginManager().registerEvents(ru.joutak.adhd.listener.mode.overtake.ZoneListener(), instance)
        Bukkit.getPluginManager().registerEvents(ru.joutak.adhd.listener.mode.ricochet_arena.FireListener(), instance)
        Bukkit.getPluginManager().registerEvents(ru.joutak.adhd.listener.mode.rglight.PlayerMoveListener(), instance)
        Bukkit.getPluginManager().registerEvents(ru.joutak.adhd.listener.mode.rglight.FinishLineListener(), instance)
        Bukkit.getPluginManager().registerEvents(ru.joutak.adhd.listener.mode.tnt_bows.FireListener(), instance)
        Bukkit.getPluginManager().registerEvents(ru.joutak.adhd.listener.mode.gifts.PickupListener(), instance)
        Bukkit.getPluginManager().registerEvents(ru.joutak.adhd.listener.mode.gifts.BuildListener(), instance)
        Bukkit.getPluginManager().registerEvents(ru.joutak.adhd.listener.mode.parkour.FallListener(), instance)
        Bukkit.getPluginManager().registerEvents(ru.joutak.adhd.listener.mode.parkour.CheckpointListener(), instance)
        Bukkit.getPluginManager().registerEvents(ru.joutak.adhd.listener.mode.math.ChatListener(), instance)


        lifecycleManager.registerEventHandler(LifecycleEvents.COMMANDS) { event ->
            event.registrar().register(
                ADHDCommand.create(),
                "ADHD commands",
                setOf("ad")
            )
        }

        Bukkit.getScheduler().runTaskTimer(instance, Runnable {
            val gInstance = MatchmakingManager.pollReady()

            if (gInstance != null) {
                TournamentManager.createTournament(gInstance)
            }
        }, 20L, 20L)

        instance.logger.info("Плагин ${instance.pluginMeta.name} версии ${instance.pluginMeta.version} включён!")
    }

    override fun onDisable() {
        TournamentManager.shutdown()
        MiniGamesCore.shutdown()
    }
}
