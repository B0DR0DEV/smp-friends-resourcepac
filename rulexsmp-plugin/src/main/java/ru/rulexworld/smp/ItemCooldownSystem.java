package ru.rulexworld.smp;

import net.kyori.adventure.text.Component;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

final class ItemCooldownSystem implements Listener {
    private final JavaPlugin plugin;
    private final Map<UUID, Map<Material, Long>> ends = new ConcurrentHashMap<>();
    private final Map<UUID, BukkitTask> bars = new ConcurrentHashMap<>();
    ItemCooldownSystem(JavaPlugin plugin) { this.plugin = plugin; }

    void register() { plugin.getServer().getPluginManager().registerEvents(this, plugin); }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPearl(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND || event.getItem() == null ||
                event.getItem().getType() != Material.ENDER_PEARL) return;
        Player p = event.getPlayer();
        if (blocked(p, Material.ENDER_PEARL)) { event.setCancelled(true); return; }
        start(p, Material.ENDER_PEARL, 20);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onConsume(PlayerItemConsumeEvent event) {
        Material type = event.getItem().getType();
        int seconds = type == Material.ENCHANTED_GOLDEN_APPLE ? 60 :
                type == Material.GOLDEN_APPLE ? 10 : 0;
        if (seconds == 0) return;
        Player p = event.getPlayer();
        if (blocked(p, type)) { event.setCancelled(true); return; }
        start(p, type, seconds);
    }

    private boolean blocked(Player p, Material type) {
        long left = ends.getOrDefault(p.getUniqueId(), Map.of()).getOrDefault(type, 0L) - System.currentTimeMillis();
        if (left <= 0) return false;
        p.sendActionBar(Component.text("⏳ " + label(type) + ": " + ((left + 999) / 1000) + " сек."));
        return true;
    }

    private void start(Player p, Material type, int seconds) {
        ends.computeIfAbsent(p.getUniqueId(), k -> new ConcurrentHashMap<>())
                .put(type, System.currentTimeMillis() + seconds * 1000L);
        p.setCooldown(type, seconds * 20);
        BukkitTask old = bars.remove(p.getUniqueId());
        if (old != null) old.cancel();
        UUID id = p.getUniqueId();
        BukkitTask task = plugin.getServer().getScheduler().runTaskTimer(plugin, () -> {
            Player online = plugin.getServer().getPlayer(id);
            if (online == null) return;
            long left = ends.getOrDefault(id, Map.of()).values().stream()
                    .mapToLong(v -> v - System.currentTimeMillis()).max().orElse(0);
            if (left <= 0) {
                BukkitTask current = bars.remove(id);
                if (current != null) current.cancel();
                online.sendActionBar(Component.text("✓ КД предметов завершён"));
            } else online.sendActionBar(Component.text("⏳ КД предметов: " + ((left + 999) / 1000) + " сек."));
        }, 0L, 20L);
        bars.put(id, task);
    }

    private String label(Material type) {
        return switch (type) {
            case ENDER_PEARL -> "Эндер-жемчуг";
            case ENCHANTED_GOLDEN_APPLE -> "Зачарованное яблоко";
            case GOLDEN_APPLE -> "Золотое яблоко";
            default -> type.name();
        };
    }
}