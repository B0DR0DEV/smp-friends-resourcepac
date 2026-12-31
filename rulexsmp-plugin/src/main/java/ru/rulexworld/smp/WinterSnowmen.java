package ru.rulexworld.smp;

import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.entity.Snowman;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class WinterSnowmen implements Listener {
    private static final String SNOWMAN_TAG = "rulexsmp_winter_snowman";
    private static final String GIFT_TAG = "rulexsmp_winter_gift";

    private final JavaPlugin plugin;
    private final Map<UUID, Long> nextShotAt = new ConcurrentHashMap<>();
    private BukkitTask task;

    public WinterSnowmen(JavaPlugin plugin) {
        this.plugin = plugin;
    }

    public void start() {
        Bukkit.getPluginManager().registerEvents(this, plugin);
        if (!plugin.getConfig().getBoolean("snowmen.enabled", true)) {
            plugin.getLogger().info("Winter snowmen are disabled in config.");
            return;
        }

        String worldName = plugin.getConfig().getString("snowmen.world",
                plugin.getConfig().getString("holiday.world", "world"));
        World world = Bukkit.getWorld(worldName);
        if (world == null) {
            plugin.getLogger().warning("Snowmen world '" + worldName + "' is not loaded.");
            return;
        }

        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            spawnMissingSnowmen(world);
            task = Bukkit.getScheduler().runTaskTimer(plugin, this::tickSnowmen, 20L, 10L);
        }, 40L);
    }

    public void stop() {
        if (task != null) {
            task.cancel();
            task = null;
        }
        nextShotAt.clear();
    }

    private void spawnMissingSnowmen(World world) {
        int wanted = Math.max(0, Math.min(40, plugin.getConfig().getInt("snowmen.count", 14)));
        List<String> recordedLocations = new java.util.ArrayList<>(
                plugin.getConfig().getStringList("snowmen.spawned"));
        List<Snowman> loadedSnowmen = world.getEntitiesByClass(Snowman.class).stream()
                .filter(snowman -> snowman.getScoreboardTags().contains(SNOWMAN_TAG))
                .toList();
        if (recordedLocations.isEmpty()) {
            for (Snowman snowman : loadedSnowmen) {
                Location at = snowman.getLocation();
                recordedLocations.add(world.getName() + "," + at.getBlockX() + "," + at.getBlockY() + "," + at.getBlockZ());
            }
        }
        int existing = Math.max(loadedSnowmen.size(), recordedLocations.size());
        if (existing >= wanted) {
            plugin.getConfig().set("snowmen.spawned", recordedLocations);
            plugin.saveConfig();
            return;
        }

        int radius = Math.max(32, Math.min(1500, plugin.getConfig().getInt("snowmen.radius", 300)));
        Location center = world.getSpawnLocation();
        Random random = new Random();
        int created = 0;
        int attempts = 0;
        int maxAttempts = Math.max(60, (wanted - (int) existing) * 12);

        while (existing + created < wanted && attempts++ < maxAttempts) {
            int x = center.getBlockX() + random.nextInt(radius * 2 + 1) - radius;
            int z = center.getBlockZ() + random.nextInt(radius * 2 + 1) - radius;
            // Load only candidate chunks; the attempt limit keeps startup work bounded.
            world.getChunkAt(x >> 4, z >> 4);
            Block ground = world.getHighestBlockAt(x, z);
            if (!ground.getType().isSolid() || ground.isLiquid()) continue;
            if (!ground.getRelative(0, 1, 0).isEmpty()
                    || !ground.getRelative(0, 2, 0).isEmpty()) continue;

            Location spawnAt = ground.getLocation().add(0.5, 1.0, 0.5);
            boolean occupied = world.getNearbyEntities(spawnAt, 3.0, 3.0, 3.0).stream()
                    .anyMatch(entity -> entity instanceof Snowman);
            if (occupied) continue;

            world.spawn(spawnAt, Snowman.class, snowman -> {
                snowman.setAI(false);
                snowman.setGravity(false);
                snowman.setCollidable(false);
                snowman.setInvulnerable(true);
                snowman.setPersistent(true);
                snowman.setRemoveWhenFarAway(false);
                snowman.setCanPickupItems(false);
                snowman.addScoreboardTag(SNOWMAN_TAG);
                snowman.setCustomName("§b❄ §fСнеговик §8• §6Подарок");
                snowman.setCustomNameVisible(true);
            });
            recordedLocations.add(world.getName() + "," + x + "," + ground.getY() + "," + z);
            created++;
        }

        if (created > 0 || !recordedLocations.isEmpty()) {
            plugin.getConfig().set("snowmen.spawned", recordedLocations);
            plugin.saveConfig();
        }
        plugin.getLogger().info("Winter event: " + created
                + " stationary snowmen spawned in " + world.getName() + ".");
    }

    private ItemStack createGift() {
        ItemStack gift = new ItemStack(Material.CHEST);
        ItemMeta meta = gift.getItemMeta();
        meta.setDisplayName("§6§lПОДАРОК ОТ СНЕГОВИКА");
        meta.setLore(List.of("§7С Новым годом от RULEXSMP!", "§8Зимний сувенир"));
        gift.setItemMeta(meta);
        return gift;
    }

    private void tickSnowmen() {
        long now = System.currentTimeMillis();
        double range = Math.max(4.0, plugin.getConfig().getDouble("snowmen.detection-radius", 14.0));
        long cooldown = Math.max(1000L,
                plugin.getConfig().getLong("snowmen.cooldown-seconds", 6) * 1000L);

        for (World world : Bukkit.getWorlds()) {
            for (Snowman snowman : world.getEntitiesByClass(Snowman.class)) {
                if (!snowman.getScoreboardTags().contains(SNOWMAN_TAG) || !snowman.isValid()) continue;

                Player target = world.getPlayers().stream()
                        .filter(player -> player.getGameMode() != GameMode.SPECTATOR)
                        .filter(player -> player.getLocation().distanceSquared(snowman.getLocation()) <= range * range)
                        .filter(snowman::hasLineOfSight)
                        .min(Comparator.comparingDouble(player ->
                                player.getLocation().distanceSquared(snowman.getLocation())))
                        .orElse(null);

                if (target == null || now < nextShotAt.getOrDefault(snowman.getUniqueId(), 0L)) continue;

                Vector velocity = target.getEyeLocation().toVector()
                        .subtract(snowman.getEyeLocation().toVector())
                        .normalize().multiply(0.85);
                Item gift = world.dropItem(snowman.getEyeLocation(), createGift());
                gift.setVelocity(velocity);
                gift.setPickupDelay(10);
                gift.addScoreboardTag(GIFT_TAG);
                nextShotAt.put(snowman.getUniqueId(), now + cooldown);
            }
        }
        nextShotAt.keySet().removeIf(id -> Bukkit.getEntity(id) == null);
    }

    @EventHandler
    public void onGiftPickup(EntityPickupItemEvent event) {
        Item gift = event.getItem();
        if (!gift.getScoreboardTags().contains(GIFT_TAG)) return;
        if (!(event.getEntity() instanceof Player player)) {
            event.setCancelled(true);
            return;
        }

        event.setCancelled(true);
        gift.remove();
        player.playSound(player.getLocation(), Sound.ENTITY_ITEM_PICKUP, 0.9f, 1.4f);
        player.spawnParticle(Particle.SNOWFLAKE,
                player.getLocation().add(0, 1, 0), 18, 0.45, 0.5, 0.45, 0.02);
        if (plugin instanceof RulexSMP rulex && rulex.caseSystem != null) {
            rulex.caseSystem.giveRandomKey(player);
        } else {
            player.sendMessage("§b❄ §fСнеговик подарил тебе зимний подарок!");
        }
    }
}
