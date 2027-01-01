package ru.rulexworld.smp;

import org.bukkit.*;
import org.bukkit.command.*;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import java.util.*;

final class KitSystem implements CommandExecutor {
    private final RulexSMP plugin;
    private final Map<UUID, Map<String, Long>> cooldowns = new HashMap<>();
    KitSystem(RulexSMP plugin) { this.plugin = plugin; }

    private boolean staff(CommandSender s) {
        if (!(s instanceof Player p)) return true;
        String id = plugin.privilegeSystem == null ? "" : plugin.privilegeSystem.id(p.getUniqueId());
        return p.isOp() || id.equalsIgnoreCase("admin") || id.equalsIgnoreCase("owner");
    }

    @Override public boolean onCommand(CommandSender sender, Command command, String label, String[] a) {
        if (!(sender instanceof Player p)) { sender.sendMessage("Команда доступна игроку."); return true; }
        if (a.length == 0) {
            ConfigurationSection kits = plugin.getConfig().getConfigurationSection("kits");
            p.sendMessage(ChatColor.GOLD + "Доступные наборы:");
            if (kits != null) for (String key : kits.getKeys(false)) p.sendMessage(ChatColor.YELLOW + "/kit " + key);
            p.sendMessage(ChatColor.GRAY + "/kit create <название> <привилегия> — создать из инвентаря");
            return true;
        }
        if (a[0].equalsIgnoreCase("create") || a[0].equalsIgnoreCase("edit") || a[0].equalsIgnoreCase("delete")) {
            if (!staff(sender)) { p.sendMessage(ChatColor.RED + "Только Admin/Owner могут управлять наборами."); return true; }
            if (a.length < (a[0].equalsIgnoreCase("create") ? 3 : 2)) {
                p.sendMessage(ChatColor.YELLOW + "/kit create <название> <id_привилегии> | edit <название> | delete <название>"); return true;
            }
            String key = a[1].toLowerCase(Locale.ROOT);
            if (!key.matches("[a-z0-9_-]{2,24}")) { p.sendMessage(ChatColor.RED + "Некорректное название."); return true; }
            String path = "kits." + key;
            if (a[0].equalsIgnoreCase("delete")) {
                plugin.getConfig().set(path, null); plugin.saveConfig();
                p.sendMessage(ChatColor.GREEN + "Набор удалён."); return true;
            }
            if (a[0].equalsIgnoreCase("create")) {
                String rank = a[2].toLowerCase(Locale.ROOT);
                if (plugin.privilegeSystem == null || !plugin.getConfig().isConfigurationSection("privileges.definitions." + rank)) {
                    p.sendMessage(ChatColor.RED + "Такой привилегии нет."); return true;
                }
                plugin.getConfig().set(path + ".privilege", rank);
                plugin.getConfig().set(path + ".cooldown-seconds", 86400);
            }
            List<ItemStack> contents = new ArrayList<>();
            for (ItemStack item : p.getInventory().getStorageContents()) if (item != null && !item.getType().isAir()) contents.add(item.clone());
            plugin.getConfig().set(path + ".items", contents);
            plugin.saveConfig();
            p.sendMessage(ChatColor.GREEN + "Набор " + key + " сохранён из твоего инвентаря.");
            return true;
        }
        String key = a[0].toLowerCase(Locale.ROOT);
        ConfigurationSection kit = plugin.getConfig().getConfigurationSection("kits." + key);
        if (kit == null) { p.sendMessage(ChatColor.RED + "Набор не найден."); return true; }
        String required = kit.getString("privilege", "member");
        String actual = plugin.privilegeSystem == null ? "member" : plugin.privilegeSystem.id(p.getUniqueId());
        if (!actual.equalsIgnoreCase("owner") && !actual.equalsIgnoreCase("admin") &&
                !actual.equalsIgnoreCase(required)) {
            p.sendMessage(ChatColor.RED + "Этот набор доступен привилегии " + required + "."); return true;
        }
        long wait = kit.getLong("cooldown-seconds", 86400);
        long now = System.currentTimeMillis();
        long next = cooldowns.getOrDefault(p.getUniqueId(), Map.of()).getOrDefault(key, 0L);
        if (next > now) { p.sendMessage(ChatColor.RED + "Набор будет доступен через " + ((next-now+999)/1000) + " сек."); return true; }
        List<?> items = kit.getList("items");
        if (items == null || items.isEmpty()) { p.sendMessage(ChatColor.RED + "В наборе нет предметов."); return true; }
        for (Object value : items) if (value instanceof ItemStack item) {
            Map<Integer, ItemStack> overflow = p.getInventory().addItem(item.clone());
            overflow.values().forEach(x -> p.getWorld().dropItemNaturally(p.getLocation(), x));
        }
        cooldowns.computeIfAbsent(p.getUniqueId(), x -> new HashMap<>()).put(key, now + wait*1000L);
        p.sendMessage(ChatColor.GREEN + "Набор " + key + " получен.");
        return true;
    }
}