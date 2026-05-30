package com.strengthsmp.commands;

import com.strengthsmp.StrengthSMP;
import com.strengthsmp.managers.StrengthManager;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

public class WithdrawCommand implements CommandExecutor {

    private final StrengthSMP plugin;

    public WithdrawCommand(StrengthSMP plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        // Must be a player
        if (!(sender instanceof Player player)) {
            sender.sendMessage(StrengthSMP.color("&cOnly players can use /withdraw."));
            return true;
        }
        if (!player.hasPermission("strengthsmp.use")) {
            player.sendMessage(plugin.msg("no-permission"));
            return true;
        }

        // Usage: /withdraw strength <amount>
        if (args.length < 2 || !args[0].equalsIgnoreCase("strength")) {
            player.sendMessage(plugin.msg("withdraw-usage"));
            return true;
        }

        int amount;
        try {
            amount = Integer.parseInt(args[1]);
        } catch (NumberFormatException e) {
            player.sendMessage(plugin.msg("withdraw-usage"));
            return true;
        }

        if (amount < 1) {
            player.sendMessage(plugin.msg("withdraw-min"));
            return true;
        }

        StrengthManager sm = plugin.getStrengthManager();
        int currentStrength = sm.getStrength(player);
        int minStrength = sm.minStrength();

        // Cannot withdraw more than what would keep them at or above the minimum
        int maxWithdrawable = currentStrength - minStrength;
        if (amount > maxWithdrawable) {
            player.sendMessage(plugin.msg("withdraw-too-much",
                    "{amount}", String.valueOf(amount)));
            return true;
        }

        int oldStrength = currentStrength;
        sm.modifyStrength(player, -amount);
        int newStrength = sm.getStrength(player);

        // Give the physical tokens to the player (or drop if inventory full)
        ItemStack tokens = sm.createToken(amount);
        var leftover = player.getInventory().addItem(tokens);
        leftover.values().forEach(item ->
                player.getWorld().dropItemNaturally(player.getLocation(), item));

        player.sendMessage(plugin.msg("withdraw-done",
                "{amount}", String.valueOf(amount),
                "{old}",   String.valueOf(oldStrength),
                "{new}",   String.valueOf(newStrength)));

        plugin.getBoardManager().update(player);
        return true;
    }
}
