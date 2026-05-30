package com.strengthsmp.listeners;

import com.strengthsmp.StrengthSMP;
import com.strengthsmp.managers.StrengthManager;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

public class TokenListener implements Listener {

    private final StrengthSMP plugin;

    public TokenListener(StrengthSMP plugin) {
        this.plugin = plugin;
    }

    @EventHandler
    public void onRightClick(PlayerInteractEvent event) {
        // Ignore off-hand duplicate events
        if (event.getHand() == EquipmentSlot.OFF_HAND) return;

        Player player = event.getPlayer();
        ItemStack item = player.getInventory().getItemInMainHand();
        StrengthManager sm = plugin.getStrengthManager();

        if (!sm.isToken(item)) return;
        event.setCancelled(true);

        int gainPerToken = plugin.getConfig().getInt("strength-token.strength-per-token", 1);
        int currentStrength = sm.getStrength(player);
        int max = sm.maxStrength();

        if (currentStrength >= max) {
            player.sendMessage(plugin.msg("token-at-max"));
            return;
        }

        // Consume one token from the stack
        if (item.getAmount() > 1) {
            item.setAmount(item.getAmount() - 1);
        } else {
            player.getInventory().setItemInMainHand(null);
        }

        int oldStrength = currentStrength;
        sm.modifyStrength(player, gainPerToken);
        int newStrength = sm.getStrength(player);

        player.sendMessage(plugin.msg("token-used",
                "{old}", String.valueOf(oldStrength),
                "{new}", String.valueOf(newStrength)));

        plugin.getBoardManager().update(player);
    }
}
