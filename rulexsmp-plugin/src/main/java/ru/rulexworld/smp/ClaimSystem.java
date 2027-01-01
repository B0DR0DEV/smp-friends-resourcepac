package ru.rulexworld.smp;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.entity.TNTPrimed;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.block.BlockPistonExtendEvent;
import org.bukkit.event.block.BlockPistonRetractEvent;
import org.bukkit.event.block.BlockBurnEvent;
import org.bukkit.event.block.BlockFromToEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.sql.*;
import java.util.*;

final class ClaimSystem implements Listener {
    private final RulexSMP plugin;
    private final Connection db;
    private final NamespacedKey claimItemKey;
    private final Map<Material, Integer> radii = new LinkedHashMap<>();
    private final Map<Material, Long> prices = new LinkedHashMap<>();

    ClaimSystem(RulexSMP plugin) throws SQLException {
        this.plugin = plugin;
        this.claimItemKey = new NamespacedKey(plugin, "claim_radius");
        File file = new File(plugin.getDataFolder(), "claims.db");
        this.db = DriverManager.getConnection("jdbc:sqlite:" + file.getAbsolutePath());
        try (Statement st = db.createStatement()) {
            st.executeUpdate("CREATE TABLE IF NOT EXISTS claims(id INTEGER PRIMARY KEY AUTOINCREMENT, owner TEXT NOT NULL, world TEXT NOT NULL, x INTEGER NOT NULL, y INTEGER NOT NULL, z INTEGER NOT NULL, radius INTEGER NOT NULL, material TEXT NOT NULL)");
            st.executeUpdate("CREATE INDEX IF NOT EXISTS idx_claims_world ON claims(world)");
        }
        configureDefaults();
        plugin.getConfig().options().copyDefaults(true);
        plugin.saveConfig();
    }

    private void configureDefaults() {
        add(Material.IRON_BLOCK, 8, 500);
        add(Material.GOLD_BLOCK, 16, 1500);
        add(Material.DIAMOND_BLOCK, 24, 4000);
        add(Material.EMERALD_BLOCK, 32, 8000);
        add(Material.NETHERITE_BLOCK, 48, 20000);
    }

    private void add(Material material, int radius, long price) {
        String path = "claims.blocks." + material.name().toLowerCase(Locale.ROOT);
        plugin.getConfig().addDefault(path + ".radius", radius);
        plugin.getConfig().addDefault(path + ".price", price);
        radii.put(material, plugin.getConfig().getInt(path + ".radius", radius));
        prices.put(material, plugin.getConfig().getLong(path + ".price", price));
    }

    List<Material> materials() { return new ArrayList<>(radii.keySet()); }
    int radius(Material material) { return radii.getOrDefault(material, 0); }
    long price(Material material) { return prices.getOrDefault(material, 0L); }

    ItemStack createClaimItem(Material material) {
        ItemStack stack = new ItemStack(material);
        ItemMeta meta = stack.getItemMeta();
        meta.setDisplayName(plugin.col("&b&lБлок привата &8• &f" + pretty(material)));
        meta.setLore(List.of(plugin.col("&7Защита: &b" + radius(material) + " блоков"),
                plugin.col("&7Цена: &6" + price(material) + " coins"),
                plugin.col("&eПоставь блок, чтобы создать приват.")));
        meta.getPersistentDataContainer().set(claimItemKey, PersistentDataType.INTEGER, radius(material));
        stack.setItemMeta(meta);
        return stack;
    }

    boolean buyClaimBlock(Player player, Material material) {
        if (!radii.containsKey(material)) return false;
        long cost = price(material);
        if (plugin.balance(player.getUniqueId()) < cost) {
            player.sendMessage(plugin.col("&cНедостаточно coins. Нужно: " + cost));
            return true;
        }
        if (player.getInventory().firstEmpty() == -1) {
            player.sendMessage(plugin.col("&cОсвободи слот в инвентаре."));
            return true;
        }
        plugin.setBalance(player.getUniqueId(), plugin.balance(player.getUniqueId()) - cost);
        player.getInventory().addItem(createClaimItem(material));
        player.sendMessage(plugin.col("&aКуплен блок привата: &f" + pretty(material) + " &7(" + radius(material) + " блоков)."));
        return true;
    }

    boolean handleBreak(BlockBreakEvent event) {
        Block block = event.getBlock();
        Claim claim = at(block.getWorld().getName(), block.getX(), block.getY(), block.getZ());
        if (claim == null) return false;
        if (block.getX() == claim.x && block.getY() == claim.y && block.getZ() == claim.z) {
            event.setCancelled(true);
            event.getPlayer().sendMessage(plugin.col("&cБлок привата нельзя сломать вручную. Его можно уничтожить динамитом."));
            return true;
        }
        if (!canBuild(event.getPlayer(), claim)) {
            event.setCancelled(true);
            event.getPlayer().sendMessage(plugin.col("&cЭта территория защищена приват-блоком."));
            return true;
        }
        return false;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) {
        Player player = event.getPlayer();
        Block block = event.getBlockPlaced();
        Claim existing = at(block.getWorld().getName(), block.getX(), block.getY(), block.getZ());
        if (existing != null && !canBuild(player, existing)) {
            event.setCancelled(true);
            player.sendMessage(plugin.col("&cЭта территория защищена приват-блоком."));
            return;
        }
        ItemMeta meta = event.getItemInHand().getItemMeta();
        if (meta == null) return;
        Integer radius = meta.getPersistentDataContainer().get(claimItemKey, PersistentDataType.INTEGER);
        if (radius == null) return;
        Material material = block.getType();
        if (!radii.containsKey(material) || radius != radii.get(material)) {
            event.setCancelled(true);
            return;
        }
        if (hasClaim(player.getUniqueId())) {
            event.setCancelled(true);
            player.sendMessage(plugin.col("&cУ тебя уже есть приват. Сначала его нужно уничтожить."));
            return;
        }
        if (overlaps(block.getWorld().getName(), block.getX(), block.getZ(), radius)) {
            event.setCancelled(true);
            player.sendMessage(plugin.col("&cЗдесь нельзя поставить приват: зона пересекается с другим."));
            return;
        }
        try (PreparedStatement ps = db.prepareStatement("INSERT INTO claims(owner,world,x,y,z,radius,material) VALUES(?,?,?,?,?,?,?)")) {
            ps.setString(1, player.getUniqueId().toString());
            ps.setString(2, block.getWorld().getName());
            ps.setInt(3, block.getX()); ps.setInt(4, block.getY()); ps.setInt(5, block.getZ());
            ps.setInt(6, radius); ps.setString(7, material.name()); ps.executeUpdate();
            player.sendMessage(plugin.col("&aПриват создан! &fРадиус: &b" + radius + " блоков."));
        } catch (SQLException ex) {
            block.setType(Material.AIR);
            player.getInventory().addItem(createClaimItem(material));
            plugin.getLogger().severe("Could not save claim: " + ex.getMessage());
            player.sendMessage(plugin.col("&cНе удалось сохранить приват. Предмет возвращён."));
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onInteract(PlayerInteractEvent event) {
        if (event.getClickedBlock() == null) return;
        Block block = event.getClickedBlock();
        Claim claim = at(block.getWorld().getName(), block.getX(), block.getY(), block.getZ());
        if (claim != null && !canBuild(event.getPlayer(), claim)) {
            event.setCancelled(true);
            event.getPlayer().sendMessage(plugin.col("&cЭта территория защищена приват-блоком."));
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onEntityExplode(EntityExplodeEvent event) {
        processExplosion(event.blockList(), event.getEntity() instanceof TNTPrimed);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent event) {
        processExplosion(event.blockList(), event.getBlock().getType() == Material.TNT);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPistonExtend(BlockPistonExtendEvent event) {
        for (Block block : event.getBlocks()) {
            Block destination = block.getRelative(event.getDirection());
            if (isInsideClaim(block) || isInsideClaim(destination)) {
                event.setCancelled(true);
                return;
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPistonRetract(BlockPistonRetractEvent event) {
        for (Block block : event.getBlocks()) {
            Block destination = block.getRelative(event.getDirection().getOppositeFace());
            if (isInsideClaim(block) || isInsideClaim(destination)) {
                event.setCancelled(true);
                return;
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBurn(BlockBurnEvent event) {
        if (isInsideClaim(event.getBlock())) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onFluidFlow(BlockFromToEvent event) {
        Claim sourceClaim = at(event.getBlock().getWorld().getName(),
                event.getBlock().getX(), event.getBlock().getY(), event.getBlock().getZ());
        Claim destinationClaim = at(event.getToBlock().getWorld().getName(),
                event.getToBlock().getX(), event.getToBlock().getY(), event.getToBlock().getZ());

        // Fluids may flow normally inside one claim, but cannot cross a claim boundary.
        if (sourceClaim != null || destinationClaim != null) {
            if (sourceClaim == null || destinationClaim == null || sourceClaim.id != destinationClaim.id) {
                event.setCancelled(true);
            }
        }
    }

    private boolean isInsideClaim(Block block) {
        return at(block.getWorld().getName(), block.getX(), block.getY(), block.getZ()) != null;
    }

    private void processExplosion(List<Block> blocks, boolean allowClaimBreak) {
        Set<Long> removed = new HashSet<>();
        for (Block block : new ArrayList<>(blocks)) {
            Claim claim = at(block.getWorld().getName(), block.getX(), block.getY(), block.getZ());
            if (claim == null) continue;
            boolean marker = block.getX() == claim.x && block.getY() == claim.y && block.getZ() == claim.z;
            if (marker && allowClaimBreak) removed.add(claim.id);
            else blocks.remove(block);
        }
        for (Long id : removed) {
            try (PreparedStatement ps = db.prepareStatement("DELETE FROM claims WHERE id=?")) {
                ps.setLong(1, id); ps.executeUpdate();
            } catch (SQLException ex) {
                plugin.getLogger().warning("Could not remove TNT-destroyed claim: " + ex.getMessage());
            }
        }
    }

    private boolean canBuild(Player player, Claim claim) {
        return player.hasPermission("rulexsmp.admin") || claim.owner.equals(player.getUniqueId());
    }

    private boolean hasClaim(UUID owner) {
        try (PreparedStatement ps = db.prepareStatement("SELECT 1 FROM claims WHERE owner=? LIMIT 1")) {
            ps.setString(1, owner.toString());
            try (ResultSet rs = ps.executeQuery()) { return rs.next(); }
        } catch (SQLException ex) { plugin.getLogger().warning("Claim lookup failed: " + ex.getMessage()); return true; }
    }

    private boolean overlaps(String world, int x, int z, int radius) {
        try (PreparedStatement ps = db.prepareStatement("SELECT x,z,radius FROM claims WHERE world=?")) {
            ps.setString(1, world);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    int otherRadius = rs.getInt("radius");
                    if (Math.abs(x - rs.getInt("x")) <= radius + otherRadius
                            && Math.abs(z - rs.getInt("z")) <= radius + otherRadius) return true;
                }
            }
        } catch (SQLException ex) { plugin.getLogger().warning("Claim overlap lookup failed: " + ex.getMessage()); return true; }
        return false;
    }

    private Claim at(String world, int x, int y, int z) {
        try (PreparedStatement ps = db.prepareStatement("SELECT id,owner,x,y,z,radius,material FROM claims WHERE world=?")) {
            ps.setString(1, world);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    int cx = rs.getInt("x"), cz = rs.getInt("z"), radius = rs.getInt("radius");
                    if (Math.abs(x - cx) <= radius && Math.abs(z - cz) <= radius) {
                        return new Claim(rs.getLong("id"), UUID.fromString(rs.getString("owner")), cx, rs.getInt("y"), cz, radius, rs.getString("material"));
                    }
                }
            }
        } catch (SQLException ex) { plugin.getLogger().warning("Claim lookup failed: " + ex.getMessage()); }
        return null;
    }

    private String pretty(Material material) {
        String[] parts = material.name().toLowerCase(Locale.ROOT).split("_");
        StringJoiner out = new StringJoiner(" ");
        for (String part : parts) out.add(Character.toUpperCase(part.charAt(0)) + part.substring(1));
        return out.toString();
    }

    void close() {
        try { db.close(); } catch (SQLException ignored) {}
    }

    private record Claim(long id, UUID owner, int x, int y, int z, int radius, String material) {}
}
