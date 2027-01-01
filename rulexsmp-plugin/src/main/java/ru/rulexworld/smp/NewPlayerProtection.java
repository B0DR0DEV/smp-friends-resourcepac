package ru.rulexworld.smp;

import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.*;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.player.PlayerJoinEvent;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

final class NewPlayerProtection implements Listener {
    private final RulexSMP plugin;
    private final Map<UUID,Long> protectedUntil = new ConcurrentHashMap<>();
    private final long duration = 30L * 60L * 1000L;

    NewPlayerProtection(RulexSMP plugin) { this.plugin = plugin; }

    void register() {
        Bukkit.getPluginManager().registerEvents(this, plugin);
        for (Player p : Bukkit.getOnlinePlayers()) loadProtection(p);
    }

    @EventHandler public void onJoin(PlayerJoinEvent event) {
        Bukkit.getScheduler().runTask(plugin, () -> loadProtection(event.getPlayer()));
    }

    private void loadProtection(Player p) {
        if (!p.isOnline()) return;
        try (PreparedStatement ps = plugin.database().prepareStatement("SELECT joined_at FROM first_joins WHERE uuid=?")) {
            ps.setString(1, p.getUniqueId().toString());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    long end = rs.getLong(1) + duration;
                    if (end > System.currentTimeMillis()) {
                        protectedUntil.put(p.getUniqueId(), end);
                        long minutes = Math.max(1, (end - System.currentTimeMillis() + 59_999L) / 60_000L);
                        p.sendMessage(ChatColor.translateAlternateColorCodes('&',
                            "&aЗащита новичка активна ещё &f" + minutes + " мин. &aТебя нельзя атаковать, но и ты не можешь атаковать других."));
                    } else protectedUntil.remove(p.getUniqueId());
                }
            }
        } catch (SQLException ex) {
            plugin.getLogger().warning("New player protection lookup failed: " + ex.getMessage());
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPlayerDamage(EntityDamageByEntityEvent event) {
        if (!(event.getEntity() instanceof Player victim)) return;
        Player attacker = event.getDamager() instanceof Player p ? p :
            event.getDamager() instanceof Projectile projectile && projectile.getShooter() instanceof Player p ? p : null;
        if (attacker == null) return;
        long now = System.currentTimeMillis();
        boolean victimProtected = active(victim, now);
        boolean attackerProtected = active(attacker, now);
        if (victimProtected || attackerProtected) {
            event.setCancelled(true);
            if (attackerProtected) attacker.sendActionBar(Component.text("Защита новичка: атаки игроков отключены"));
            else attacker.sendActionBar(Component.text("У игрока действует защита новичка"));
        }
    }

    private boolean active(Player player, long now) {
        Long end = protectedUntil.get(player.getUniqueId());
        if (end == null) return false;
        if (end <= now) { protectedUntil.remove(player.getUniqueId()); return false; }
        return true;
    }
}
