package ru.rulexworld.smp;

import org.bukkit.*;
import org.bukkit.command.*;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.sql.*;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

public final class TravelSystem implements CommandExecutor {
    private final RulexSMP plugin;
    private final Map<UUID, Long> rtpCooldowns = new HashMap<>();

    public TravelSystem(RulexSMP plugin) throws SQLException {
        this.plugin = plugin;
        try (Statement st = plugin.database().createStatement()) {
            st.executeUpdate("CREATE TABLE IF NOT EXISTS homes (uuid TEXT NOT NULL, name TEXT NOT NULL, world TEXT NOT NULL, x REAL NOT NULL, y REAL NOT NULL, z REAL NOT NULL, yaw REAL NOT NULL, pitch REAL NOT NULL, PRIMARY KEY(uuid,name))");
        }
    }

    public void register() {
        for (String name : List.of("rtp", "sethome", "home", "delhome", "homes")) {
            PluginCommand command = plugin.getCommand(name);
            if (command != null) command.setExecutor(this);
            else plugin.getLogger().warning("Command is missing from plugin.yml: " + name);
        }
    }

    @Override public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("Only players can use this command.");
            return true;
        }
        switch (command.getName().toLowerCase(Locale.ROOT)) {
            case "rtp" -> randomTeleport(player);
            case "sethome" -> setHome(player, args.length == 0 ? "home" : args[0]);
            case "home" -> teleportHome(player, args.length == 0 ? "home" : args[0]);
            case "delhome" -> deleteHome(player, args.length == 0 ? "home" : args[0]);
            case "homes" -> listHomes(player);
            default -> { return false; }
        }
        return true;
    }

    private String normalizeName(String name) {
        String value = name.toLowerCase(Locale.ROOT);
        return value.matches("[a-z0-9_-]{1,16}") ? value : null;
    }

    private int homeLimit() {
        return Math.max(1, Math.min(20, plugin.getConfig().getInt("travel.max-homes", 3)));
    }

    private void setHome(Player player, String rawName) {
        String name = normalizeName(rawName);
        if (name == null) {
            player.sendMessage(color("&cИмя дома: 1–16 символов, латиница, цифры, _ или -."));
            return;
        }
        Location loc = player.getLocation();
        try {
            int count;
            try (PreparedStatement ps = plugin.database().prepareStatement("SELECT COUNT(*) FROM homes WHERE uuid=?")) {
                ps.setString(1, player.getUniqueId().toString());
                try (ResultSet rs = ps.executeQuery()) { count = rs.next() ? rs.getInt(1) : 0; }
            }
            boolean exists;
            try (PreparedStatement ps = plugin.database().prepareStatement("SELECT 1 FROM homes WHERE uuid=? AND name=?")) {
                ps.setString(1, player.getUniqueId().toString()); ps.setString(2, name);
                try (ResultSet rs = ps.executeQuery()) { exists = rs.next(); }
            }
            if (!exists && count >= homeLimit()) {
                player.sendMessage(color("&cДостигнут лимит домов: &f" + homeLimit() + "&c. Удали один через /delhome."));
                return;
            }
            try (PreparedStatement ps = plugin.database().prepareStatement("INSERT INTO homes(uuid,name,world,x,y,z,yaw,pitch) VALUES(?,?,?,?,?,?,?,?) ON CONFLICT(uuid,name) DO UPDATE SET world=excluded.world,x=excluded.x,y=excluded.y,z=excluded.z,yaw=excluded.yaw,pitch=excluded.pitch")) {
                ps.setString(1, player.getUniqueId().toString()); ps.setString(2, name);
                ps.setString(3, loc.getWorld().getName()); ps.setDouble(4, loc.getX()); ps.setDouble(5, loc.getY());
                ps.setDouble(6, loc.getZ()); ps.setFloat(7, loc.getYaw()); ps.setFloat(8, loc.getPitch()); ps.executeUpdate();
            }
            player.sendMessage(color("&aДом &f" + name + " &aсохранён!"));
            player.playSound(loc, Sound.BLOCK_AMETHYST_BLOCK_CHIME, 0.7f, 1.4f);
        } catch (SQLException ex) {
            plugin.getLogger().warning("Could not save home: " + ex.getMessage());
            player.sendMessage(color("&cНе удалось сохранить дом. Попробуй позже."));
        }
    }

    private void teleportHome(Player player, String rawName) {
        String name = normalizeName(rawName);
        if (name == null) { player.sendMessage(color("&cНекорректное имя дома.")); return; }
        try (PreparedStatement ps = plugin.database().prepareStatement("SELECT world,x,y,z,yaw,pitch FROM homes WHERE uuid=? AND name=?")) {
            ps.setString(1, player.getUniqueId().toString()); ps.setString(2, name);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) { player.sendMessage(color("&cДом не найден. Создай его: &f/sethome " + name)); return; }
                World world = Bukkit.getWorld(rs.getString("world"));
                if (world == null) { player.sendMessage(color("&cМир этого дома сейчас недоступен.")); return; }
                Location loc = new Location(world, rs.getDouble("x"), rs.getDouble("y"), rs.getDouble("z"), rs.getFloat("yaw"), rs.getFloat("pitch"));
                player.teleportAsync(loc).thenAccept(ok -> Bukkit.getScheduler().runTask(plugin, () -> {
                    if (player.isOnline()) player.sendMessage(color(ok ? "&aТелепортация домой: &f" + name : "&cНе удалось телепортироваться."));
                }));
            }
        } catch (SQLException ex) {
            plugin.getLogger().warning("Could not load home: " + ex.getMessage());
            player.sendMessage(color("&cНе удалось загрузить дом."));
        }
    }

    private void deleteHome(Player player, String rawName) {
        String name = normalizeName(rawName);
        if (name == null) { player.sendMessage(color("&cНекорректное имя дома.")); return; }
        try (PreparedStatement ps = plugin.database().prepareStatement("DELETE FROM homes WHERE uuid=? AND name=?")) {
            ps.setString(1, player.getUniqueId().toString()); ps.setString(2, name);
            if (ps.executeUpdate() == 0) player.sendMessage(color("&cДом &f" + name + " &cне найден."));
            else player.sendMessage(color("&aДом &f" + name + " &aудалён."));
        } catch (SQLException ex) { player.sendMessage(color("&cНе удалось удалить дом.")); }
    }

    private void listHomes(Player player) {
        try (PreparedStatement ps = plugin.database().prepareStatement("SELECT name FROM homes WHERE uuid=? ORDER BY name")) {
            ps.setString(1, player.getUniqueId().toString());
            List<String> names = new ArrayList<>();
            try (ResultSet rs = ps.executeQuery()) { while (rs.next()) names.add(rs.getString(1)); }
            player.sendMessage(color("&b&lRULEXSMP &8» &fТвои дома: " + (names.isEmpty() ? "&7пока нет" : "&a" + String.join("&7, &a", names))));
            player.sendMessage(color("&7Создать: &f/sethome <имя> &8| &7Телепорт: &f/home <имя> &8| &7Удалить: &f/delhome <имя>"));
            player.sendMessage(color("&7Лимит: &f" + names.size() + "/" + homeLimit()));
        } catch (SQLException ex) { player.sendMessage(color("&cНе удалось получить список домов.")); }
    }

    private void randomTeleport(Player player) {
        long now = System.currentTimeMillis();
        long next = rtpCooldowns.getOrDefault(player.getUniqueId(), 0L);
        if (now < next) {
            player.sendMessage(color("&cПодожди ещё &f" + Math.max(1, (next - now + 999) / 1000) + " сек. &cперед следующим RTP."));
            return;
        }
        World world = player.getWorld();
        int radius = Math.max(500, Math.min(10000, plugin.getConfig().getInt("travel.rtp-radius", 3000)));
        player.sendMessage(color("&bИщем безопасное место для телепортации..."));
        for (int attempt = 0; attempt < 50; attempt++) {
            int x = ThreadLocalRandom.current().nextInt(-radius, radius + 1);
            int z = ThreadLocalRandom.current().nextInt(-radius, radius + 1);
            int y = world.getHighestBlockYAt(x, z);
            if (y <= world.getMinHeight() || y + 2 >= world.getMaxHeight()) continue;
            Location feet = new Location(world, x + 0.5, y + 1, z + 0.5);
            if (!feet.getBlock().isPassable() || !feet.clone().add(0, 1, 0).getBlock().isPassable()) continue;
            Material floor = feet.clone().subtract(0, 1, 0).getBlock().getType();
            if (!floor.isSolid() || floor == Material.MAGMA_BLOCK || floor == Material.CACTUS || floor == Material.CAMPFIRE || floor == Material.SOUL_CAMPFIRE) continue;
            rtpCooldowns.put(player.getUniqueId(), now + 60_000L);
            player.teleportAsync(feet).thenAccept(ok -> Bukkit.getScheduler().runTask(plugin, () -> {
                if (player.isOnline()) player.sendMessage(color(ok ? "&aТы телепортирован в случайное место! &7Координаты: &f" + x + ", " + (y + 1) + ", " + z : "&cТелепортация не удалась."));
            }));
            return;
        }
        player.sendMessage(color("&cНе удалось найти безопасное место. Попробуй ещё раз."));
    }

    private String color(String text) { return ChatColor.translateAlternateColorCodes('&', text); }
}
