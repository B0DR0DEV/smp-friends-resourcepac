package ru.rulexworld.smp;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.ChatColor;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.sql.*;
import java.util.*;

final class CaseSystem implements Listener {
    private static final List<String> TYPES = List.of("coins", "kits", "donate", "privileges");
    private final RulexSMP plugin;
    private Connection db;
    private final Map<UUID, BukkitTask> activeSpins = new HashMap<>();

    CaseSystem(RulexSMP plugin) { this.plugin = plugin; }

    void start() {
        plugin.getConfig().addDefault("cases.coins.min", 100);
        plugin.getConfig().addDefault("cases.coins.max", 1200);
        plugin.getConfig().addDefault("cases.kits.rewards", List.of("IRON_INGOT:16", "GOLDEN_CARROT:12", "DIAMOND:2", "IRON_PICKAXE:1", "GOLDEN_APPLE:2"));
        plugin.getConfig().addDefault("cases.donate.rewards", List.of("NAME_TAG:2", "ENDER_CHEST:1", "SHULKER_BOX:1", "FIREWORK_ROCKET:16"));
        plugin.getConfig().addDefault("cases.privileges.commands", List.of("lp user %player% parent addtemp vip 7d", "lp user %player% parent addtemp premium 3d"));
        plugin.getConfig().options().copyDefaults(true);
        plugin.saveConfig();
        try {
            File file = new File(plugin.getDataFolder(), "cases.db");
            db = DriverManager.getConnection("jdbc:sqlite:" + file.getAbsolutePath());
            try (Statement st = db.createStatement()) {
                st.executeUpdate("CREATE TABLE IF NOT EXISTS case_keys(uuid TEXT NOT NULL, type TEXT NOT NULL, amount INTEGER NOT NULL DEFAULT 0, PRIMARY KEY(uuid,type))");
            }
        } catch (SQLException ex) {
            plugin.getLogger().severe("Could not open case database: " + ex.getMessage());
            return;
        }
        Bukkit.getPluginManager().registerEvents(this, plugin);
    }

    void stop() {
        if (db != null) try { db.close(); } catch (SQLException ignored) {}
    }

    private String normalize(String type) {
        String t = type.toLowerCase(Locale.ROOT);
        return switch (t) {
            case "coin", "money", "коины", "монеты" -> "coins";
            case "kit", "наборы", "киты" -> "kits";
            case "donate", "donation", "донат", "донатпредметы" -> "donate";
            case "privilege", "priv", "привилегия", "привилегии" -> "privileges";
            default -> t;
        };
    }

    private int count(UUID uuid, String type) {
        if (db == null) return 0;
        try (PreparedStatement ps = db.prepareStatement("SELECT amount FROM case_keys WHERE uuid=? AND type=?")) {
            ps.setString(1, uuid.toString()); ps.setString(2, type);
            try (ResultSet rs = ps.executeQuery()) { return rs.next() ? rs.getInt(1) : 0; }
        } catch (SQLException ex) { plugin.getLogger().warning("Case key read failed: " + ex.getMessage()); return 0; }
    }

    private void addKeys(UUID uuid, String type, int amount) throws SQLException {
        try (PreparedStatement ps = db.prepareStatement("INSERT INTO case_keys(uuid,type,amount) VALUES(?,?,?) ON CONFLICT(uuid,type) DO UPDATE SET amount=amount+excluded.amount")) {
            ps.setString(1, uuid.toString()); ps.setString(2, type); ps.setInt(3, amount); ps.executeUpdate();
        }
    }

    private boolean takeKey(UUID uuid, String type) {
        if (db == null) return false;
        try {
            db.setAutoCommit(false);
            try (PreparedStatement ps = db.prepareStatement("UPDATE case_keys SET amount=amount-1 WHERE uuid=? AND type=? AND amount>0")) {
                ps.setString(1, uuid.toString()); ps.setString(2, type);
                if (ps.executeUpdate() != 1) { db.rollback(); return false; }
            }
            try (PreparedStatement ps = db.prepareStatement("DELETE FROM case_keys WHERE uuid=? AND type=? AND amount<=0")) {
                ps.setString(1, uuid.toString()); ps.setString(2, type); ps.executeUpdate();
            }
            db.commit();
            return true;
        } catch (SQLException ex) {
            try { db.rollback(); } catch (SQLException ignored) {}
            plugin.getLogger().warning("Case key consume failed: " + ex.getMessage());
            return false;
        } finally {
            try { db.setAutoCommit(true); } catch (SQLException ignored) {}
        }
    }

    void giveRandomKey(Player player) {
        String type = TYPES.get(new Random().nextInt(TYPES.size()));
        try {
            addKeys(player.getUniqueId(), type, 1);
            player.sendMessage(plugin.col("&b❄ Снеговик подарил тебе ключ от кейса: &f" + name(type) + "&b! Напиши &f/cases"));
            player.playSound(player.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.8f, 1.5f);
        } catch (SQLException ex) {
            plugin.getLogger().warning("Snowman case key grant failed: " + ex.getMessage());
            player.sendMessage(plugin.col("&cПодарок не удалось сохранить. Сообщи администрации."));
        }
    }

    void giveKeys(Player player, String type, int amount) {
        if (!TYPES.contains(type) || amount < 1) return;
        try { addKeys(player.getUniqueId(), type, amount); }
        catch (SQLException ex) { plugin.getLogger().warning("Case key grant failed: " + ex.getMessage()); player.sendMessage(plugin.col("&cНе удалось выдать ключи кейса.")); }
    }

    void openCases(Player player) {
        Inventory inv = Bukkit.createInventory(null, 27, plugin.col("&0✦ RULEX SMP &8/ &bКЕЙСЫ"));
        for (int i = 0; i < 27; i++) inv.setItem(i, item(Material.BLACK_STAINED_GLASS_PANE, " "));
        Material[] icons = {Material.GOLD_INGOT, Material.CHEST, Material.NETHER_STAR, Material.EMERALD};
        int[] slots = {10, 12, 14, 16};
        for (int i = 0; i < TYPES.size(); i++) {
            String type = TYPES.get(i);
            inv.setItem(slots[i], item(icons[i], "&b&l" + name(type),
                    "&7Ключей: &f" + count(player.getUniqueId(), type),
                    "&aНажми, чтобы открыть",
                    "&0open_case:" + type));
        }
        inv.setItem(22, item(Material.BARRIER, "&cЗакрыть"));
        player.openInventory(inv);
    }

    @EventHandler
    public void onClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        String title = ChatColor.stripColor(event.getView().getTitle());
        if (title == null || !title.contains("RULEX SMP")) return;
        if (title.contains("ПРОКРУТКА КЕЙСА")) { event.setCancelled(true); return; }
        if (!title.contains("КЕЙСЫ")) return;
        event.setCancelled(true);
        ItemStack clicked = event.getCurrentItem();
        if (clicked == null || !clicked.hasItemMeta() || clicked.getItemMeta().getLore() == null) return;
        for (String line : clicked.getItemMeta().getLore()) {
            String plain = ChatColor.stripColor(line);
            if (plain.startsWith("open_case:")) {
                openCase(player, normalize(plain.substring("open_case:".length())));
                return;
            }
        }
        if (event.getRawSlot() == 22) player.closeInventory();
    }

    private void openCase(Player player, String type) {
        if (!TYPES.contains(type)) return;
        if (!takeKey(player.getUniqueId(), type)) {
            player.sendMessage(plugin.col("&cУ тебя нет ключа от этого кейса."));
            openCases(player);
            return;
        }
        startSpin(player, type);
    }

    private record RewardChoice(Material material, String display, String payload) {}

    private RewardChoice chooseReward(String type) {
        Random random = new Random();
        if (type.equals("coins")) {
            int min = Math.max(1, plugin.getConfig().getInt("cases.coins.min", 100));
            int max = Math.max(min, plugin.getConfig().getInt("cases.coins.max", 1200));
            long amount = min + random.nextInt(max - min + 1);
            return new RewardChoice(Material.GOLD_INGOT, amount + " coins", Long.toString(amount));
        }
        if (type.equals("privileges")) {
            List<String> ids = plugin.privilegeSystem == null ? List.of() : plugin.privilegeSystem.rewardIds();
            if (ids.isEmpty()) return new RewardChoice(Material.BARRIER, "Награды не настроены", "");
            String id = ids.get(random.nextInt(ids.size()));
            return new RewardChoice(Material.NETHER_STAR, "Привилегия: " + id, id);
        }
        List<String> rewards = plugin.getConfig().getStringList(type.equals("kits") ? "cases.kits.rewards" : "cases.donate.rewards");
        if (rewards.isEmpty()) return new RewardChoice(Material.BARRIER, "Награды не настроены", "");
        String raw = rewards.get(random.nextInt(rewards.size()));
        String[] parts = raw.split(":");
        Material material = parts.length > 0 ? Material.matchMaterial(parts[0].trim()) : null;
        int amount = 1;
        if (parts.length > 1) try { amount = Math.max(1, Math.min(64, Integer.parseInt(parts[1].trim()))); } catch (NumberFormatException ignored) {}
        if (material == null || !material.isItem() || material.isAir()) return new RewardChoice(Material.BARRIER, "Ошибка настройки награды", "");
        return new RewardChoice(material, amount + "x " + prettyMaterial(material), raw);
    }

    private String grantChoice(Player player, String type, RewardChoice choice) {
        if (choice.payload().isEmpty()) return choice.display();
        if (type.equals("coins")) {
            long amount = Long.parseLong(choice.payload());
            plugin.setBalance(player.getUniqueId(), plugin.balance(player.getUniqueId()) + amount);
            return choice.display();
        }
        if (type.equals("privileges")) {
            try {
                if (plugin.privilegeSystem == null || !plugin.privilegeSystem.give(player.getUniqueId(), choice.payload()))
                    return "Не удалось выдать привилегию — обратись к администрации.";
                return "Новая привилегия: " + plugin.privilegeSystem.name(player.getUniqueId());
            } catch (SQLException ex) {
                plugin.getLogger().warning("Case privilege grant failed: " + ex.getMessage());
                return "Не удалось сохранить привилегию — обратись к администрации.";
            }
        }
        String[] parts = choice.payload().split(":");
        int amount = 1;
        if (parts.length > 1) try { amount = Math.max(1, Math.min(64, Integer.parseInt(parts[1].trim()))); } catch (NumberFormatException ignored) {}
        ItemStack prize = new ItemStack(choice.material(), amount);
        Map<Integer, ItemStack> overflow = player.getInventory().addItem(prize);
        overflow.values().forEach(item -> player.getWorld().dropItemNaturally(player.getLocation(), item));
        return choice.display();
    }

    private void startSpin(Player player, String type) {
        String title = plugin.col("&0✦ RULEX SMP &8/ &bПРОКРУТКА КЕЙСА");
        Inventory spin = Bukkit.createInventory(null, 27, title);
        for (int i = 0; i < 27; i++) spin.setItem(i, item(Material.BLACK_STAINED_GLASS_PANE, " "));
        int[] slots = {10, 11, 12, 13, 14, 15, 16};
        Material[] pool = previewMaterials(type);
        RewardChoice chosen = chooseReward(type);
        player.openInventory(spin);
        player.playSound(player.getLocation(), Sound.BLOCK_CHEST_OPEN, 1f, 1.1f);
        final int[] ticks = {0};
        final int[] next = {0};
        final Random random = new Random();
        BukkitTask task = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            if (!player.isOnline() || !player.getOpenInventory().getTitle().equals(title)) {
                BukkitTask running = activeSpins.remove(player.getUniqueId());
                if (running != null) running.cancel();
                return;
            }
            ticks[0]++;
            if (ticks[0] >= next[0]) {
                for (int slot : slots) {
                    Material material = pool[random.nextInt(pool.length)];
                    spin.setItem(slot, item(material, "&e✦ " + prettyMaterial(material)));
                }
                player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.5f,
                        Math.max(0.55f, 1.8f - ticks[0] * 0.025f));
                next[0] = ticks[0] < 12 ? ticks[0] + 1 : ticks[0] < 22 ? ticks[0] + 2 : ticks[0] < 34 ? ticks[0] + 4 : ticks[0] + 7;
            }
            if (ticks[0] >= 43) {
                BukkitTask running = activeSpins.remove(player.getUniqueId());
                if (running != null) running.cancel();
                String result = grantChoice(player, type, chosen);
                for (int slot : slots) spin.setItem(slot, item(Material.LIGHT_BLUE_STAINED_GLASS_PANE, "&b✦"));
                spin.setItem(13, item(chosen.material(), "&a&l" + chosen.display(),
                        "&7Кейс: &f" + name(type), "&aНаграда выдана!", "&8Именно этот предмет выпал."));
                player.sendMessage(plugin.col("&b&lRULEX CASES &8» &fКейс открыт: &b" + name(type)));
                player.sendMessage(plugin.col("&aНаграда: &f" + result));
                player.playSound(player.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 1f, 1.2f);
                player.spawnParticle(org.bukkit.Particle.TOTEM_OF_UNDYING, player.getLocation().add(0, 1, 0), 24, .4, .5, .4, .05);
                Bukkit.getScheduler().runTaskLater(plugin, () -> {
                    if (player.isOnline() && player.getOpenInventory().getTitle().equals(title)) openCases(player);
                }, 50L);
            }
        }, 0L, 1L);
        activeSpins.put(player.getUniqueId(), task);
    }

    private Material[] previewMaterials(String type) {
        if (type.equals("coins")) return new Material[]{Material.GOLD_INGOT, Material.GOLD_NUGGET, Material.EMERALD, Material.DIAMOND};
        if (type.equals("privileges")) return new Material[]{Material.NETHER_STAR, Material.EMERALD, Material.DIAMOND, Material.TOTEM_OF_UNDYING};
        String path = type.equals("kits") ? "cases.kits.rewards" : "cases.donate.rewards";
        List<Material> materials = new ArrayList<>();
        for (String raw : plugin.getConfig().getStringList(path)) {
            String[] parts = raw.split(":");
            Material material = parts.length > 0 ? Material.matchMaterial(parts[0].trim()) : null;
            if (material != null && material.isItem() && !material.isAir()) materials.add(material);
        }
        if (materials.isEmpty()) materials.add(Material.CHEST);
        return materials.toArray(new Material[0]);
    }

    private String prettyMaterial(Material material) {
        String raw = material.name().toLowerCase(Locale.ROOT).replace('_', ' ');
        StringBuilder out = new StringBuilder();
        for (String word : raw.split(" ")) {
            if (out.length() > 0) out.append(' ');
            out.append(Character.toUpperCase(word.charAt(0))).append(word.substring(1));
        }
        return out.toString();
    }

    private String reward(Player player, String type) {
        Random random = new Random();
        if (type.equals("coins")) {
            int min = Math.max(1, plugin.getConfig().getInt("cases.coins.min", 100));
            int max = Math.max(min, plugin.getConfig().getInt("cases.coins.max", 1200));
            long amount = min + random.nextInt(max - min + 1);
            plugin.setBalance(player.getUniqueId(), plugin.balance(player.getUniqueId()) + amount);
            return amount + " coins";
        }
        if (type.equals("privileges")) {
            if(plugin.privilegeSystem==null || !plugin.privilegeSystem.grantRandom(player))
                return "Призы не настроены — обратись к администрации.";
            return "Новая привилегия: "+plugin.privilegeSystem.name(player.getUniqueId());
        }
        List<String> rewards = plugin.getConfig().getStringList(type.equals("kits") ? "cases.kits.rewards" : "cases.donate.rewards");
        if (rewards.isEmpty()) return "Призы не настроены — обратись к администрации.";
        List<String> selected = new ArrayList<>(rewards);
        Collections.shuffle(selected, random);
        int prizeCount = type.equals("kits") ? Math.min(3, selected.size()) : 1;
        List<String> granted = new ArrayList<>();
        for (int i = 0; i < prizeCount; i++) {
            String[] parts = selected.get(i).split(":");
            Material material = parts.length > 0 ? Material.matchMaterial(parts[0].trim()) : null;
            int amount = 1;
            if (parts.length > 1) try { amount = Math.max(1, Math.min(64, Integer.parseInt(parts[1].trim()))); } catch (NumberFormatException ignored) {}
            if (material == null || !material.isItem() || material.isAir()) continue;
            ItemStack prize = new ItemStack(material, amount);
            Map<Integer, ItemStack> overflow = player.getInventory().addItem(prize);
            overflow.values().forEach(item -> player.getWorld().dropItemNaturally(player.getLocation(), item));
            granted.add(amount + "x " + material.name().toLowerCase(Locale.ROOT).replace('_', ' '));
        }
        return granted.isEmpty() ? "Ошибка в настройке награды." : (type.equals("kits") ? "Набор: " : "") + String.join(", ", granted);
    }

    boolean handleAdmin(Player admin, String[] args) {
        if (args.length == 0 || !args[0].equalsIgnoreCase("case")) return false;
        if (args.length < 5 || !args[1].equalsIgnoreCase("give")) {
            admin.sendMessage(plugin.col("&eИспользование: /rulesmp case give <ник|me> <coins|kits|donate|privileges> <количество>"));
            return true;
        }
        String targetName = args[2];
        Player online = targetName.equalsIgnoreCase("me") ? admin : Bukkit.getPlayerExact(targetName);
        UUID targetId;
        String displayName;
        if (online != null) { targetId = online.getUniqueId(); displayName = online.getName(); }
        else {
            var offline = Bukkit.getOfflinePlayer(targetName);
            if (!offline.hasPlayedBefore()) {
                admin.sendMessage(plugin.col("&cИгрок не найден. Для первой выдачи он должен хотя бы раз зайти на сервер."));
                return true;
            }
            targetId = offline.getUniqueId(); displayName = offline.getName() == null ? targetName : offline.getName();
        }
        String type = normalize(args[3]);
        if (!TYPES.contains(type)) {
            admin.sendMessage(plugin.col("&cТип: coins, kits, donate или privileges."));
            return true;
        }
        try {
            int amount = Integer.parseInt(args[4]);
            if (amount < 1 || amount > 100000) throw new NumberFormatException();
            addKeys(targetId, type, amount);
            admin.sendMessage(plugin.col("&aВыдано &f" + amount + " &aключ(ей) &f" + name(type) + " &aигроку &f" + displayName + "&a."));
            if (online != null) online.sendMessage(plugin.col("&bТебе выдали &f" + amount + " &bключ(ей) кейса «" + name(type) + "». &f/cases"));
        } catch (NumberFormatException ex) {
            admin.sendMessage(plugin.col("&cКоличество должно быть от 1 до 100000."));
        } catch (SQLException ex) {
            admin.sendMessage(plugin.col("&cНе удалось сохранить ключи."));
            plugin.getLogger().warning("Admin case grant failed: " + ex.getMessage());
        }
        return true;
    }

    private String name(String type) {
        return switch (type) {
            case "coins" -> "Кейс с коинами";
            case "kits" -> "Кейс с китами";
            case "donate" -> "Кейс с донат-предметами";
            case "privileges" -> "Кейс с привилегиями";
            default -> type;
        };
    }

    private ItemStack item(Material material, String display, String... lore) {
        ItemStack stack = new ItemStack(material);
        ItemMeta meta = stack.getItemMeta();
        meta.setDisplayName(plugin.col(display));
        if (lore.length > 0) {
            List<String> lines = new ArrayList<>();
            for (String line : lore) lines.add(plugin.col(line));
            meta.setLore(lines);
        }
        stack.setItemMeta(meta);
        return stack;
    }
}
