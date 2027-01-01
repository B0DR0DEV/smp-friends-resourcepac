package ru.rulexworld.smp;

import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.*;
import org.bukkit.command.*;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import java.util.*;

final class CustomItemSystem implements CommandExecutor {
    private final RulexSMP plugin;
    CustomItemSystem(RulexSMP plugin) { this.plugin = plugin; }
    private boolean staff(Player p) {
        String rank = plugin.privilegeSystem == null ? "" : plugin.privilegeSystem.id(p.getUniqueId());
        return p.isOp() || rank.equalsIgnoreCase("admin") || rank.equalsIgnoreCase("owner");
    }
    @Override public boolean onCommand(CommandSender sender, Command command, String label, String[] a) {
        if (!(sender instanceof Player p)) { sender.sendMessage("Команда доступна игроку."); return true; }
        if (!staff(p)) { p.sendMessage(ChatColor.RED + "Только Admin/Owner могут создавать предметы."); return true; }
        if (command.getName().equalsIgnoreCase("customitem")) {
            if (a.length < 1 || p.getInventory().getItemInMainHand().getType().isAir()) {
                p.sendMessage(ChatColor.YELLOW + "Возьми предмет в руку и напиши /customitem <название_с_&_цветами>"); return true;
            }
            ItemStack item = p.getInventory().getItemInMainHand();
            ItemMeta meta = item.getItemMeta();
            meta.displayName(LegacyComponentSerializer.legacyAmpersand().deserialize(String.join(" ", a).replace('_',' ')));
            meta.setLore(List.of(ChatColor.DARK_GRAY + "Кастомный предмет RulexSMP"));
            item.setItemMeta(meta);
            p.sendMessage(ChatColor.GREEN + "Кастомный предмет создан в руке.");
            return true;
        }
        if (a.length < 4) {
            p.sendMessage(ChatColor.YELLOW + "/custompotion <EFFECT> <секунды> <уровень> <название>");
            return true;
        }
        PotionEffectType type = PotionEffectType.getByName(a[0].toUpperCase(Locale.ROOT));
        if (type == null) { p.sendMessage(ChatColor.RED + "Неизвестный эффект. Пример: SPEED, STRENGTH, REGENERATION."); return true; }
        try {
            int seconds = Math.max(1, Math.min(3600, Integer.parseInt(a[1])));
            int level = Math.max(1, Math.min(10, Integer.parseInt(a[2])));
            ItemStack potion = new ItemStack(Material.POTION);
            PotionMeta meta = (PotionMeta) potion.getItemMeta();
            meta.addCustomEffect(new PotionEffect(type, seconds*20, level-1), true);
            meta.displayName(LegacyComponentSerializer.legacyAmpersand().deserialize(String.join(" ", Arrays.copyOfRange(a,3,a.length)).replace('_',' ')));
            meta.setLore(List.of(ChatColor.DARK_GRAY + "Кастомное зелье RulexSMP"));
            potion.setItemMeta(meta);
            Map<Integer, ItemStack> overflow = p.getInventory().addItem(potion);
            overflow.values().forEach(x -> p.getWorld().dropItemNaturally(p.getLocation(), x));
            p.sendMessage(ChatColor.GREEN + "Кастомное зелье создано.");
        } catch (NumberFormatException ex) { p.sendMessage(ChatColor.RED + "Секунды и уровень должны быть числами."); }
        return true;
    }
}