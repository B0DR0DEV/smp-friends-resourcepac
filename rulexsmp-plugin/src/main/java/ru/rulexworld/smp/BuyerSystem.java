package ru.rulexworld.smp;

import org.bukkit.*;
import org.bukkit.command.*;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.ItemMeta;
import java.util.*;

final class BuyerSystem implements CommandExecutor, Listener {
    private static final String TITLE = "§0✦ RULEX SMP / СКУПЩИК";
    private final RulexSMP plugin;
    BuyerSystem(RulexSMP plugin) { this.plugin = plugin; }

    private boolean owner(Player p) {
        return p.isOp() || (plugin.privilegeSystem != null && plugin.privilegeSystem.id(p.getUniqueId()).equalsIgnoreCase("owner"));
    }
    private ItemStack icon(Material type, String name, String... lore) {
        ItemStack item = new ItemStack(type);
        ItemMeta meta = item.getItemMeta();
        meta.setDisplayName(plugin.col(name));
        if (lore.length > 0) { List<String> lines = new ArrayList<>(); for (String line : lore) lines.add(plugin.col(line)); meta.setLore(lines); }
        item.setItemMeta(meta); return item;
    }
    @Override public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player p)) { sender.sendMessage("Команда доступна игроку."); return true; }
        if (args.length > 0) {
            if (!owner(p)) { p.sendMessage(plugin.col("&cУправлять скупщиком может только Owner.")); return true; }
            String sub = args[0].toLowerCase(Locale.ROOT);
            if (sub.equals("add")) {
                if (args.length != 2) { p.sendMessage(plugin.col("&e/buyer add <цена-за-1-предмет> — предмет должен быть в руке.")); return true; }
                ItemStack held = p.getInventory().getItemInMainHand();
                long price;
                try { price = Long.parseLong(args[1]); } catch (NumberFormatException ex) { price = 0; }
                if (held.getType().isAir() || price < 1 || price > 1000000000L) { p.sendMessage(plugin.col("&cВозьми предмет в руку и укажи цену от 1 до 1 000 000 000.")); return true; }
                String id = held.getType().name().toLowerCase(Locale.ROOT) + "_" + UUID.randomUUID().toString().substring(0, 8);
                String path = "buyer.catalog." + id;
                plugin.getConfig().set(path + ".item", held.clone());
                plugin.getConfig().set(path + ".price", price);
                plugin.saveConfig();
                p.sendMessage(plugin.col("&aДобавлено в скупщик: &f" + id + " &7— &6" + price + " coins за предмет."));
                return true;
            }
            if (sub.equals("remove")) {
                if (args.length != 2) { p.sendMessage(plugin.col("&e/buyer remove <id>")); return true; }
                String path = "buyer.catalog." + args[1];
                if (!plugin.getConfig().contains(path)) { p.sendMessage(plugin.col("&cПозиция не найдена. Открой /buyer и посмотри ID в подсказке или консоли.")); return true; }
                plugin.getConfig().set(path, null); plugin.saveConfig(); p.sendMessage(plugin.col("&aПозиция удалена.")); return true;
            }
            if (sub.equals("price")) {
                if (args.length != 3) { p.sendMessage(plugin.col("&e/buyer price <id> <новая-цена>")); return true; }
                String path = "buyer.catalog." + args[1]; long price;
                try { price = Long.parseLong(args[2]); } catch (NumberFormatException ex) { price = 0; }
                if (!plugin.getConfig().contains(path + ".item") || price < 1 || price > 1000000000L) { p.sendMessage(plugin.col("&cПозиция не найдена или цена некорректна.")); return true; }
                plugin.getConfig().set(path + ".price", price); plugin.saveConfig(); p.sendMessage(plugin.col("&aЦена обновлена: &6" + price + " coins.")); return true;
            }
            p.sendMessage(plugin.col("&eКоманды Owner: /buyer add <цена>, /buyer remove <id>, /buyer price <id> <цена>")); return true;
        }
        open(p); return true;
    }
    private void open(Player p) {
        Inventory inv = Bukkit.createInventory(null, 54, TITLE);
        for (int i=0;i<54;i++) inv.setItem(i, icon(Material.BLACK_STAINED_GLASS_PANE, " "));
        inv.setItem(4, icon(Material.EMERALD, "&b&lRULEX BUYER", "&7Выбери товар — скупщик заберёт", "&7все подходящие предметы из инвентаря.", "&7Баланс: &a" + plugin.balance(p.getUniqueId()) + " coins"));
        ConfigurationSection section = plugin.getConfig().getConfigurationSection("buyer.catalog");
        if (section != null) {
            int slot=10;
            for (String id : section.getKeys(false)) {
                ItemStack configured = section.getItemStack(id + ".item");
                long price = section.getLong(id + ".price", 0);
                if (configured == null || configured.getType().isAir() || price < 1) continue;
                if (slot >= 44) break;
                ItemStack display = configured.clone(); ItemMeta meta = display.getItemMeta();
                List<String> lore = meta.hasLore() && meta.getLore()!=null ? new ArrayList<>(meta.getLore()) : new ArrayList<>();
                lore.add(plugin.col("&8━━━━━━━━━━━━"));
                lore.add(plugin.col("&7Скупщик платит: &6" + price + " coins &7/ шт."));
                lore.add(plugin.col("&aНажми — продать все подходящие."));
                if (owner(p)) lore.add(plugin.col("&8ID: &7" + id));
                lore.add(plugin.col("&0buyer:" + id));
                meta.setLore(lore); display.setItemMeta(meta); inv.setItem(slot++, display);
                if (slot % 9 == 8) slot += 2;
            }
        }
        inv.setItem(49, icon(Material.BARRIER, "&cЗакрыть"));
        if (owner(p)) inv.setItem(45, icon(Material.WRITABLE_BOOK, "&e&lУПРАВЛЕНИЕ СКУПЩИКОМ", "&7/buyer add <цена> — добавить предмет из руки", "&7/buyer price <id> <цена> — изменить цену", "&7/buyer remove <id> — убрать позицию"));
        p.openInventory(inv);
    }
    @EventHandler public void click(InventoryClickEvent e) {
        if (!(e.getWhoClicked() instanceof Player p) || !TITLE.equals(e.getView().getTitle())) return;
        e.setCancelled(true);
        if (e.getClickedInventory() != e.getView().getTopInventory()) return;
        ItemStack clicked = e.getCurrentItem();
        if (clicked == null || !clicked.hasItemMeta() || clicked.getItemMeta().getLore() == null) return;
        for (String line : clicked.getItemMeta().getLore()) {
            String plain = ChatColor.stripColor(line);
            if (plain != null && plain.startsWith("buyer:")) { sell(p, plain.substring(6)); open(p); return; }
        }
        if (e.getRawSlot() == 49) p.closeInventory();
    }
    private void sell(Player p, String id) {
        String path = "buyer.catalog." + id;
        ItemStack wanted = plugin.getConfig().getItemStack(path + ".item");
        long price = plugin.getConfig().getLong(path + ".price", 0);
        if (wanted == null || wanted.getType().isAir() || price < 1) { p.sendMessage(plugin.col("&cЭта позиция больше не доступна.")); return; }
        int sold = 0;
        PlayerInventory inv = p.getInventory();
        for (int i=0; i<inv.getStorageContents().length; i++) {
            ItemStack stack = inv.getItem(i);
            if (stack == null || stack.getType().isAir() || !stack.isSimilar(wanted)) continue;
            sold += stack.getAmount(); inv.setItem(i, null);
        }
        if (sold == 0) { p.sendMessage(plugin.col("&cУ тебя нет подходящего предмета.")); return; }
        long payout;
        try { payout = Math.multiplyExact(price, sold); } catch (ArithmeticException ex) { payout = Long.MAX_VALUE; }
        long current = plugin.balance(p.getUniqueId());
        long next = current > Long.MAX_VALUE - payout ? Long.MAX_VALUE : current + payout;
        plugin.setBalance(p.getUniqueId(), next);
        p.sendMessage(plugin.col("&aСкупщик купил &f" + sold + " &aшт. за &6" + payout + " coins&a."));
        p.playSound(p.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.8f, 1.3f);
    }
}
