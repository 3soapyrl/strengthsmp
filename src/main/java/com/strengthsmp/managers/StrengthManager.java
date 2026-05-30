package com.strengthsmp.managers;

import com.strengthsmp.StrengthSMP;
import org.bukkit.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.ShapedRecipe;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.io.File;
import java.io.IOException;
import java.util.*;
import java.util.logging.Level;

public class StrengthManager {

    private final StrengthSMP plugin;

    /** In-memory strength table. UUID → strength value */
    private final Map<UUID, Integer> strengthMap = new HashMap<>();

    /** Anti-farm cooldown map. killer UUID → victim UUID → last kill millis */
    private final Map<UUID, Map<UUID, Long>> farmCooldowns = new HashMap<>();

    private File dataFile;
    private FileConfiguration dataConfig;

    // Unique key for the attack-damage attribute modifier
    private static final String MODIFIER_NAME = "strengthsmp.bonus";

    public static final NamespacedKey TOKEN_KEY = new NamespacedKey("strengthsmp", "strength_token");

    // ----------------------------------------------------------------
    public StrengthManager(StrengthSMP plugin) {
        this.plugin = plugin;
        loadData();
    }

    // ================================================================
    // Persistence
    // ================================================================

    private void loadData() {
        dataFile = new File(plugin.getDataFolder(), "data.yml");
        if (!dataFile.exists()) {
            plugin.getDataFolder().mkdirs();
            try { dataFile.createNewFile(); }
            catch (IOException e) { plugin.getLogger().log(Level.SEVERE, "Cannot create data.yml", e); }
        }
        dataConfig = YamlConfiguration.loadConfiguration(dataFile);

        if (dataConfig.contains("players")) {
            for (String key : dataConfig.getConfigurationSection("players").getKeys(false)) {
                try {
                    strengthMap.put(UUID.fromString(key), dataConfig.getInt("players." + key));
                } catch (IllegalArgumentException ignored) {}
            }
        }
        plugin.getLogger().info("Loaded strength data for " + strengthMap.size() + " player(s).");
    }

    public void saveAll() {
        strengthMap.forEach((uuid, str) -> dataConfig.set("players." + uuid, str));
        try { dataConfig.save(dataFile); }
        catch (IOException e) { plugin.getLogger().log(Level.SEVERE, "Cannot save data.yml", e); }
    }

    private void savePlayer(UUID uuid) {
        dataConfig.set("players." + uuid, strengthMap.getOrDefault(uuid, startingStrength()));
        try { dataConfig.save(dataFile); }
        catch (IOException e) { plugin.getLogger().log(Level.SEVERE, "Cannot save data.yml", e); }
    }

    // ================================================================
    // Config helpers
    // ================================================================

    private int startingStrength() { return plugin.getConfig().getInt("starting-strength", 0); }
    public  int maxStrength()       { return plugin.getConfig().getInt("max-strength", 5); }
    public  int minStrength()       { return plugin.getConfig().getInt("min-strength", -5); }

    // ================================================================
    // Core get / set
    // ================================================================

    public int getStrength(Player player)  { return getStrength(player.getUniqueId()); }
    public int getStrength(UUID uuid)      { return strengthMap.getOrDefault(uuid, startingStrength()); }

    /**
     * Directly set a player's strength.
     * Clamps to [min, max] THEN checks for ban condition.
     */
    public void setStrength(Player player, int amount) {
        int max = maxStrength();
        int min = minStrength();
        int clamped = Math.max(min, Math.min(max, amount));
        strengthMap.put(player.getUniqueId(), clamped);
        applyAttribute(player, clamped);
        savePlayer(player.getUniqueId());

        // Ban check: if the raw requested amount went BELOW the minimum limit
        if (amount < min && plugin.getConfig().getBoolean("ban-on-negative-limit.enabled", true)) {
            banPlayer(player);
        }
    }

    /**
     * Modify by delta. Returns the actual new value (after clamping).
     * The raw (unclamped) value is passed to setStrength so the ban can trigger.
     */
    public int modifyStrength(Player player, int delta) {
        int rawNew = getStrength(player) + delta;
        setStrength(player, rawNew);
        return getStrength(player);
    }

    /** Called when a player first joins. Initialises data and re-applies their attribute. */
    public void initPlayer(Player player) {
        if (!strengthMap.containsKey(player.getUniqueId())) {
            strengthMap.put(player.getUniqueId(), startingStrength());
            savePlayer(player.getUniqueId());
        }
        applyAttribute(player, getStrength(player));
    }

    // ================================================================
    // Attribute application  (attack damage modifier)
    // ================================================================

    @SuppressWarnings("deprecation")
    private void applyAttribute(Player player, int strength) {
        var attr = player.getAttribute(Attribute.GENERIC_ATTACK_DAMAGE);
        if (attr == null) return;

        // Remove old modifier
        UUID modUUID = UUID.nameUUIDFromBytes(MODIFIER_NAME.getBytes());
        attr.getModifiers().stream()
                .filter(m -> modUUID.equals(m.getUniqueId()) || MODIFIER_NAME.equals(m.getName()))
                .toList()
                .forEach(attr::removeModifier);

        if (strength != 0) {
            AttributeModifier mod = new AttributeModifier(
                    modUUID,
                    MODIFIER_NAME,
                    strength,
                    AttributeModifier.Operation.ADD_NUMBER
            );
            attr.addModifier(mod);
        }
    }

    // ================================================================
    // Anti-farming
    // ================================================================

    public boolean isOnCooldown(UUID killer, UUID victim) {
        if (killer.equals(victim)) return true;
        if (!plugin.getConfig().getBoolean("anti-farming.enabled", true)) return false;
        long cooldownMs = plugin.getConfig().getLong("anti-farming.cooldown-seconds", 300) * 1000L;
        Map<UUID, Long> map = farmCooldowns.getOrDefault(killer, Collections.emptyMap());
        Long last = map.get(victim);
        return last != null && (System.currentTimeMillis() - last) < cooldownMs;
    }

    public void recordKill(UUID killer, UUID victim) {
        farmCooldowns.computeIfAbsent(killer, k -> new HashMap<>())
                     .put(victim, System.currentTimeMillis());
    }

    // ================================================================
    // Banning
    // ================================================================

    private void banPlayer(Player player) {
        String message = plugin.getConfig().getString(
                "ban-on-negative-limit.message",
                "Your strength dropped below the minimum. You have been banned."
        );
        // Run synchronously on next tick so it doesn't fire mid-event
        Bukkit.getScheduler().runTask(plugin, () -> {
            player.banPlayer(message);
            player.kickPlayer(StrengthSMP.color("&c" + message));
        });
    }

    // ================================================================
    // Leaderboard
    // ================================================================

    public List<Map.Entry<UUID, Integer>> getLeaderboard() {
        List<Map.Entry<UUID, Integer>> list = new ArrayList<>(strengthMap.entrySet());
        list.sort((a, b) -> b.getValue() - a.getValue());
        return list;
    }

    // ================================================================
    // Strength Token item
    // ================================================================

    public ItemStack createToken(int amount) {
        ItemStack token = new ItemStack(Material.NETHER_STAR, amount);
        ItemMeta meta = token.getItemMeta();
        meta.setDisplayName(StrengthSMP.color("&6&lStrength Token"));
        meta.setLore(List.of(
                StrengthSMP.color("&7Right-click to consume"),
                StrengthSMP.color("&7and gain &c+1 Strength&7."),
                StrengthSMP.color("&8(StrengthSMP)")
        ));
        meta.setCustomModelData(7331);
        meta.getPersistentDataContainer().set(TOKEN_KEY, PersistentDataType.BYTE, (byte) 1);
        token.setItemMeta(meta);
        return token;
    }

    public boolean isToken(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return false;
        return item.getItemMeta().getPersistentDataContainer()
                   .has(TOKEN_KEY, PersistentDataType.BYTE);
    }

    /** Registers the crafting recipe for the Strength Token. */
    public void registerTokenRecipe() {
        NamespacedKey recipeKey = new NamespacedKey(plugin, "strength_token");
        Bukkit.removeRecipe(recipeKey);

        ShapedRecipe recipe = new ShapedRecipe(recipeKey, createToken(1));

        List<String> shape = plugin.getConfig().getStringList("strength-token.recipe.shape");
        recipe.shape(shape.get(0), shape.get(1), shape.get(2));

        var section = plugin.getConfig().getConfigurationSection("strength-token.recipe.ingredients");
        if (section != null) {
            for (String key : section.getKeys(false)) {
                Material mat = Material.matchMaterial(section.getString(key, "DIAMOND"));
                if (mat != null) recipe.setIngredient(key.charAt(0), mat);
            }
        }

        Bukkit.addRecipe(recipe);
        plugin.getLogger().info("Strength Token recipe registered.");
    }
}
