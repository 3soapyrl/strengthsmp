package com.strengthsmp.listeners;

import com.strengthsmp.StrengthSMP;
import com.strengthsmp.managers.StrengthManager;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.inventory.ItemStack;

public class CombatListener implements Listener {

    private final StrengthSMP plugin;

    public CombatListener(StrengthSMP plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onPlayerDeath(PlayerDeathEvent event) {
        Player victim = event.getEntity();
        Player killer = victim.getKiller(); // null if not killed by a player

        StrengthManager sm = plugin.getStrengthManager();
        int lostPerDeath = plugin.getConfig().getInt("strength-lost-on-pvp-death", 1);

        if (killer != null && !killer.equals(victim)) {
            // ── PvP death ───────────────────────────────────────────────────
            // Check anti-farm cooldown
            if (sm.isOnCooldown(killer.getUniqueId(), victim.getUniqueId())
                    && !killer.hasPermission("strengthsmp.bypass.antifarm")) {
                String victimName = victim.getName();
                killer.sendMessage(plugin.msg("anti-farm", "{victim}", victimName));
                // Victim still loses strength
                int victimOld = sm.getStrength(victim);
                sm.modifyStrength(victim, -lostPerDeath);
                int victimNew = sm.getStrength(victim);
                victim.sendMessage(plugin.msg("death-pvp",
                        "{killer}", killer.getName(),
                        "{old}", String.valueOf(victimOld),
                        "{new}", String.valueOf(victimNew)));
                return;
            }

            // Killer gains +strength
            int gainPerKill = plugin.getConfig().getInt("strength-per-kill", 1);
            int killerOld = sm.getStrength(killer);
            sm.modifyStrength(killer, gainPerKill);
            int killerNew = sm.getStrength(killer);

            killer.sendMessage(plugin.msg("kill",
                    "{victim}", victim.getName(),
                    "{old}",   String.valueOf(killerOld),
                    "{new}",   String.valueOf(killerNew)));

            sm.recordKill(killer.getUniqueId(), victim.getUniqueId());

            // Victim loses strength
            int victimOld = sm.getStrength(victim);
            sm.modifyStrength(victim, -lostPerDeath);
            int victimNew = sm.getStrength(victim);

            victim.sendMessage(plugin.msg("death-pvp",
                    "{killer}", killer.getName(),
                    "{old}",   String.valueOf(victimOld),
                    "{new}",   String.valueOf(victimNew)));

        } else {
            // ── Environmental death (mob, fall, lava, drowning, etc.) ────────
            if (!plugin.getConfig().getBoolean("env-death.enabled", true)) return;

            int toDrop = plugin.getConfig().getInt("env-death.strength-dropped", 1);
            int victimStrength = sm.getStrength(victim);

            if (victimStrength <= sm.minStrength() || toDrop <= 0) {
                // Nothing to drop (already at floor or config says 0)
                victim.sendMessage(plugin.msg("death-env-none"));
                return;
            }

            // Clamp toDrop so we don't go below the minimum
            int maxCanDrop = victimStrength - sm.minStrength();
            int actualDrop = Math.min(toDrop, maxCanDrop);

            if (actualDrop <= 0) {
                victim.sendMessage(plugin.msg("death-env-none"));
                return;
            }

            // Deduct strength from victim
            sm.modifyStrength(victim, -actualDrop);

            // Drop the lost strength as physical tokens at the death location
            ItemStack tokenDrop = sm.createToken(actualDrop);
            victim.getWorld().dropItemNaturally(victim.getLocation(), tokenDrop);

            victim.sendMessage(plugin.msg("death-env",
                    "{dropped}", String.valueOf(actualDrop)));
        }

        // Refresh scoreboard for all involved players
        plugin.getBoardManager().update(victim);
        if (killer != null) plugin.getBoardManager().update(killer);
    }
}
