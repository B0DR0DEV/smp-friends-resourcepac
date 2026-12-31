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
    private final Map<UUID, Integer> giftCounts = new ConcurrentHashMap<>();
    private final Map<UUID, Long> playerCooldowns = new ConcurrentHashMap<>();
    private BukkitTask task;

    private void initGiftLimits() {
        try (java.sql.Statement st = ((RulexSMP) plugin).database().createStatement()) {
            st.executeUpdate("CREATE TABLE IF NOT EXISTS snowman_limits (uuid TEXT PRIMARY KEY, gift_count INTEGER NOT NULL DEFAULT 0, cooldown_until INTEGER NOT NULL DEFAULT 0)");
        } catch (java.sql.SQLException ex) {
            plugin.getLogger().severe("Could not initialize snowman gift limits: " + ex.getMessage());
        }
    }

    private int giftLimit(Player player) {
        RulexSMP rulex = (RulexSMP) plugin;
        boolean vip = rulex.privilegeSystem != null
                && "vip".equalsIgnoreCase(rulex.privilegeSystem.id(player.getUniqueId()));
        return Math.max(1, plugin.getConfig().getInt(vip
                ? "snowmen.vip-gifts-per-cycle" : "snowmen.gifts-per-cycle", vip ? 70 : 50));
    }

    private long cooldownMillis() {
        return Math.max(60, plugin.getConfig().getLong("snowmen.player-cooldown-seconds", 600)) * 1000L;
    }

    private boolean allowGift(Player player) {
        UUID id = player.getUniqueId();
        long now = System.currentTimeMillis();
        long until = playerCooldowns.getOrDefault(id, 0L);
        if (until > now) {
            long left = Math.max(1, (until - now + 999) / 1000);
            player.sendMessage("§b❄ §fСнеговики отдыхают для тебя ещё §e" + (left / 60) + " мин. " + (left % 60) + " сек.§f.");
            return false;
        }
        if (until != 0L) {
            playerCooldowns.remove(id);
            giftCounts.remove(id);
        }
        int count = giftCounts.getOrDefault(id, 0) + 1;
        int limit = giftLimit(player);
        if (count >= limit) {
            long next = now + cooldownMillis();
            playerCooldowns.put(id, next);
            giftCounts.remove(id);
            player.sendMessage("§b❄ §fТы собрал §e" + limit + " подарков§f! Перерыв у снеговиков — §e"
                    + Math.max(1, cooldownMillis() / 60000) + " минут§f. После него можно собирать снова.");
            saveLimit(id, 0, next);
        } else {
            giftCounts.put(id, count);
            player.sendMessage("§b❄ §7Подарков в этом цикле: §f" + count + "§7/§f" + limit);
            saveLimit(id, count, 0L);
        }
        return true;
    }

    private void saveLimit(UUID id, int count, long until) {
        try (java.sql.PreparedStatement ps = ((RulexSMP) plugin).database().prepareStatement(
                "INSERT INTO snowman_limits(uuid,gift_count,cooldown_until) VALUES(?,?,?) ON CONFLICT(uuid) DO UPDATE SET gift_count=excluded.gift_count,cooldown_until=excluded.cooldown_until")) {
            ps.setString(1, id.toString()); ps.setInt(2, count); ps.setLong(3, until); ps.executeUpdate();
        } catch (java.sql.SQLException ex) {
            plugin.getLogger().warning("Could not save snowman limit for " + id + ": " + ex.getMessage());
        }
    }

    private void loadLimit(UUID id) {
        if (giftCounts.containsKey(id) || playerCooldowns.containsKey(id)) return;
        try (java.sql.PreparedStatement ps = ((RulexSMP) plugin).database().prepareStatement(
                "SELECT gift_count,cooldown_until FROM snowman_limits WHERE uuid=?")) {
            ps.setString(1, id.toString());
            try (java.sql.ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    int count = rs.getInt("gift_count");
                    long until = rs.getLong("cooldown_until");
                    if (until > System.currentTimeMillis()) playerCooldowns.put(id, until);
                    else if (count > 0) giftCounts.put(id, count);
                }
            }
        } catch (java.sql.SQLException ex) {
            plugin.getLogger().warning("Could not load snowman limit for " + id + ": " + ex.getMessage());
        }
    }

    public WinterSnowmen(JavaPlugin plugin) {
        this.plugin = plugin;
        initGiftLimits();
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
        loadLimit(player.getUniqueId());
        if (!allowGift(player)) return;
        player.playSound(player.getLocation(), Sound.ENTITY_ITEM_PICKUP, 0.9f, 1.4f);
        player.spawnParticle(Particle.SNOWFLAKE,
                player.getLocation().add(0, 1, 0), 18, 0.45, 0.5, 0.45, 0.02);
        startRewardRoulette(player);
    }

    private void startRewardRoulette(Player player) {
        final String[] previews = {
                "§e50 coins", "§bЖелезо ×8", "§aЗолотые яблоки ×2",
                "§dАлмаз ×1", "§6КЛЮЧ ОТ КЕЙСА", "§fЕда ×8"
        };
        final Random random = new Random();
        final boolean rareKey = random.nextDouble() < 0.35;
        final int[] step = {0};
        player.sendTitle("§b❄ СНЕГОВИК", "§7Крутится награда...", 0, 30, 5);
        Bukkit.getScheduler().runTaskTimer(plugin, task -> {
            if (!player.isOnline()) {
                task.cancel();
                return;
            }
            int index = random.nextInt(previews.length);
            player.sendTitle("§b❄ ПОДАРОК", previews[index], 0, 8, 0);
            player.playSound(player.getLocation(), Sound.UI_BUTTON_CLICK, 0.45f, 0.8f + step[0] * 0.035f);
            step[0]++;
            if (step[0] >= 18) {
                task.cancel();
                if (rareKey) {
                    if (plugin instanceof RulexSMP rulex && rulex.caseSystem != null) {
                        rulex.caseSystem.giveRandomKey(player);
                        player.sendTitle("§6✦ РЕДКАЯ НАГРАДА!", "§eКлюч от случайного кейса", 5, 45, 10);
                    } else {
                        player.sendMessage("§b❄ §fРедкий подарок: ключи временно недоступны.");
                    }
                } else {
                    grantCommonReward(player, random);
                }
                player.spawnParticle(Particle.FIREWORK, player.getLocation().add(0, 1, 0), 28, .5, .5, .5, .04);
                player.playSound(player.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 0.9f, 1.1f);
            }
        }, 0L, 3L);
    }

    private void grantCommonReward(Player player, Random random) {
        int roll = random.nextInt(4);
        if (roll == 0 && plugin instanceof RulexSMP rulex) {
            int coins = 50 + random.nextInt(151);
            rulex.setBalance(player.getUniqueId(), rulex.balance(player.getUniqueId()) + coins);
            player.sendTitle("§aПОДАРОК!", "§e+" + coins + " coins", 5, 45, 10);
            player.sendMessage("§b❄ §fСнеговик подарил §6" + coins + " coins§f!");
            return;
        }
        Material[] prizes = {Material.IRON_INGOT, Material.GOLDEN_CARROT, Material.COOKED_BEEF, Material.SNOW_BLOCK, Material.EXPERIENCE_BOTTLE};
        Material prize = prizes[random.nextInt(prizes.length)];
        int amount = prize == Material.IRON_INGOT ? 8 : prize == Material.EXPERIENCE_BOTTLE ? 4 : 2 + random.nextInt(5);
        ItemStack stack = new ItemStack(prize, amount);
        Map<Integer, ItemStack> overflow = player.getInventory().addItem(stack);
        overflow.values().forEach(item -> player.getWorld().dropItemNaturally(player.getLocation(), item));
        String label = amount + " × " + prize.name().toLowerCase(java.util.Locale.ROOT).replace('_', ' ');
        player.sendTitle("§aПОДАРОК!", "§f" + label, 5, 45, 10);
        player.sendMessage("§b❄ §fСнеговик подарил: §a" + label + "§f.");
    }
}
