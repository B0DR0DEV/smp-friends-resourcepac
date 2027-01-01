package ru.rulexworld.smp;

import net.kyori.adventure.text.Component;
import org.bukkit.*;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.*;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.scheduler.BukkitTask;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

final class DuelSystem implements Listener, CommandExecutor {
    private static final long REQUEST_MS = 60_000L;
    private static final long COMBAT_MS = 30_000L;
    private final RulexSMP plugin;
    private final Map<UUID, Request> requests = new ConcurrentHashMap<>();
    private final Map<UUID, Long> taggedUntil = new ConcurrentHashMap<>();
    private final Map<UUID, UUID> opponents = new ConcurrentHashMap<>();
    private final Map<UUID, BukkitTask> expiryTasks = new ConcurrentHashMap<>();
    private final Map<UUID, BukkitTask> countdownTasks = new ConcurrentHashMap<>();
    private final Set<UUID> quitProcessed = ConcurrentHashMap.newKeySet();
    private final Random random = new Random();

    DuelSystem(RulexSMP plugin) { this.plugin = plugin; }

    void register() {
        Bukkit.getPluginManager().registerEvents(this, plugin);
        if (plugin.getCommand("duel") != null) plugin.getCommand("duel").setExecutor(this);
    }

    @Override public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) { sender.sendMessage("Эту команду может использовать только игрок."); return true; }
        if (args.length == 1 && (args[0].equalsIgnoreCase("accept") || args[0].equalsIgnoreCase("deny") || args[0].equalsIgnoreCase("reject"))) {
            Request request = requests.remove(player.getUniqueId());
            if (request == null || request.expiresAt < System.currentTimeMillis()) {
                player.sendMessage(ChatColor.RED + "У тебя нет активных приглашений на дуэль."); return true;
            }
            BukkitTask task = expiryTasks.remove(player.getUniqueId()); if (task != null) task.cancel();
            Player challenger = Bukkit.getPlayer(request.from);
            if (args[0].equalsIgnoreCase("deny") || args[0].equalsIgnoreCase("reject")) {
                if (challenger != null) challenger.sendMessage(ChatColor.RED + player.getName() + " отклонил дуэль.");
                player.sendMessage(ChatColor.YELLOW + "Ты отклонил дуэль."); return true;
            }
            if (challenger == null || !challenger.isOnline()) { player.sendMessage(ChatColor.RED + "Игрок, отправивший дуэль, уже вышел."); return true; }
            if (isTagged(player) || isTagged(challenger)) { player.sendMessage(ChatColor.RED + "Нельзя начать дуэль во время PvP-кд."); return true; }
            Location center = findLocation(player.getWorld());
            if (center == null) { player.sendMessage(ChatColor.RED + "Не удалось найти безопасное место для дуэли."); challenger.sendMessage(ChatColor.RED + "Не удалось найти место для дуэли."); return true; }
            opponents.put(player.getUniqueId(), challenger.getUniqueId());
            opponents.put(challenger.getUniqueId(), player.getUniqueId());
            Location a = center.clone().add(-2, 0, 0), b = center.clone().add(2, 0, 0);
            challenger.teleportAsync(a); player.teleportAsync(b);
            Bukkit.broadcastMessage(ChatColor.GOLD + "⚔ " + challenger.getName() + " и " + player.getName() + " начали дуэль!");
            challenger.sendMessage(ChatColor.GREEN + "Дуэль началась. Сражайтесь с собственными предметами!");
            player.sendMessage(ChatColor.GREEN + "Дуэль началась. Сражайтесь с собственными предметами!");
            return true;
        }
        if (args.length != 1) {
            player.sendMessage(ChatColor.YELLOW + "/duel <ник> — отправить вызов");
            player.sendMessage(ChatColor.YELLOW + "/duel accept — принять");
            player.sendMessage(ChatColor.YELLOW + "/duel deny — отклонить");
            return true;
        }
        Player target = Bukkit.getPlayerExact(args[0]);
        if (target == null || target.equals(player)) { player.sendMessage(ChatColor.RED + "Игрок не найден или это ты сам."); return true; }
        if (isTagged(player) || isTagged(target)) { player.sendMessage(ChatColor.RED + "Нельзя отправить дуэль во время PvP-кд."); return true; }
        Request old = requests.put(target.getUniqueId(), new Request(player.getUniqueId(), System.currentTimeMillis() + REQUEST_MS));
        BukkitTask oldTask = expiryTasks.remove(target.getUniqueId()); if (oldTask != null) oldTask.cancel();
        BukkitTask task = Bukkit.getScheduler().runTaskLater(plugin, () -> {
            Request current = requests.get(target.getUniqueId());
            if (current != null && current.from.equals(player.getUniqueId())) {
                requests.remove(target.getUniqueId()); expiryTasks.remove(target.getUniqueId());
                if (player.isOnline()) player.sendMessage(ChatColor.GRAY + "Приглашение на дуэль истекло.");
                if (target.isOnline()) target.sendMessage(ChatColor.GRAY + "Приглашение на дуэль истекло.");
            }
        }, 20L * 60L);
        expiryTasks.put(target.getUniqueId(), task);
        target.sendMessage(ChatColor.GOLD + "⚔ " + player.getName() + " вызывает тебя на дуэль!");
        target.sendMessage(ChatColor.GREEN + "/duel accept" + ChatColor.GRAY + " — принять, " + ChatColor.RED + "/duel deny" + ChatColor.GRAY + " — отклонить.");
        player.sendMessage(ChatColor.GREEN + "Вызов отправлен игроку " + target.getName() + ".");
        return true;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onCombatChat(io.papermc.paper.event.player.AsyncChatEvent event) {
        Player p = event.getPlayer();
        if (isTagged(p) && (plugin.privilegeSystem == null || !plugin.privilegeSystem.id(p.getUniqueId()).equalsIgnoreCase("owner"))) {
            event.setCancelled(true);
            p.sendMessage(ChatColor.RED + "Во время PvP писать в чат нельзя.");
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onCombatCommand(org.bukkit.event.player.PlayerCommandPreprocessEvent event) {
        Player p = event.getPlayer();
        if (isTagged(p) && (plugin.privilegeSystem == null || !plugin.privilegeSystem.id(p.getUniqueId()).equalsIgnoreCase("owner"))) {
            event.setCancelled(true);
            p.sendMessage(ChatColor.RED + "Во время PvP команды недоступны.");
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDamage(EntityDamageByEntityEvent event) {
        if (!(event.getEntity() instanceof Player victim)) return;
        Player attacker = event.getDamager() instanceof Player p ? p :
            event.getDamager() instanceof Projectile projectile && projectile.getShooter() instanceof Player p ? p : null;
        if (attacker == null || attacker.equals(victim)) return;
        tag(attacker); tag(victim);
    }

    private void tag(Player player) {
        UUID id = player.getUniqueId();
        taggedUntil.put(id, System.currentTimeMillis() + COMBAT_MS);
        BukkitTask old = countdownTasks.remove(id);
        if (old != null) old.cancel();
        BukkitTask task = Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            Player online = Bukkit.getPlayer(id);
            Long end = taggedUntil.get(id);
            if (online == null || end == null) return;
            long seconds = Math.max(0L, (end - System.currentTimeMillis() + 999L) / 1000L);
            if (seconds <= 0) {
                taggedUntil.remove(id);
                BukkitTask current = countdownTasks.remove(id);
                if (current != null) current.cancel();
                online.sendActionBar(Component.text("✓ PvP-кд завершён"));
            } else online.sendActionBar(Component.text("⚔ Не выходи! До конца PvP-кд: " + seconds + " сек."));
        }, 0L, 20L);
        countdownTasks.put(id, task);
    }
    boolean isTagged(Player p) {
        Long until = taggedUntil.get(p.getUniqueId());
        return until != null && until > System.currentTimeMillis();
    }

    @EventHandler public void onQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        UUID id = player.getUniqueId();
        if (isTagged(player) && quitProcessed.add(id)) {
            Location at = player.getLocation();
            List<org.bukkit.inventory.ItemStack> drops = new ArrayList<>();
            for (var item : player.getInventory().getStorageContents())
                if (item != null && !item.getType().isAir()) drops.add(item.clone());
            for (var item : player.getInventory().getArmorContents())
                if (item != null && !item.getType().isAir()) drops.add(item.clone());
            var offhand = player.getInventory().getItemInOffHand();
            if (offhand != null && !offhand.getType().isAir()) drops.add(offhand.clone());
            player.getInventory().clear();
            player.getInventory().setArmorContents(new org.bukkit.inventory.ItemStack[4]);
            player.getInventory().setItemInOffHand(null);
            player.saveData();
            for (var item : drops) at.getWorld().dropItemNaturally(at, item);
            Bukkit.broadcastMessage(ChatColor.RED + player.getName() + " вышел во время PvP и потерял вещи из инвентаря.");
        }
        BukkitTask countdown = countdownTasks.remove(id);
        if (countdown != null) countdown.cancel();
        taggedUntil.remove(id);
        UUID opponent = opponents.remove(player.getUniqueId());
        if (opponent != null) opponents.remove(opponent);
        requests.remove(player.getUniqueId());
        BukkitTask task = expiryTasks.remove(player.getUniqueId()); if (task != null) task.cancel();
    }

    private Location findLocation(World world) {
        int radius = Math.max(100, plugin.getConfig().getInt("duel.rtp-radius", 2500));
        Location spawn = world.getSpawnLocation();
        for (int i = 0; i < 80; i++) {
            int x = spawn.getBlockX() + random.nextInt(radius * 2 + 1) - radius;
            int z = spawn.getBlockZ() + random.nextInt(radius * 2 + 1) - radius;
            int y = world.getHighestBlockYAt(x, z) + 1;
            if (y < world.getMinHeight() + 1 || y >= world.getMaxHeight() - 2) continue;
            Material floor = world.getBlockAt(x, y - 1, z).getType();
            if (!floor.isSolid() || floor == Material.LAVA || floor == Material.MAGMA_BLOCK || floor == Material.CACTUS) continue;
            if (!world.getBlockAt(x, y, z).isPassable() || !world.getBlockAt(x, y + 1, z).isPassable()) continue;
            return new Location(world, x + 0.5, y, z + 0.5);
        }
        return null;
    }
    private record Request(UUID from, long expiresAt) {}
}
