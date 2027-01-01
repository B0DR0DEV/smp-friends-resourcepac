package ru.rulexworld.smp;

import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.*;
import org.bukkit.command.*;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.sql.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

final class DuelSystem implements Listener, CommandExecutor {
    private static final long REQUEST_MS = 60_000L;
    private static final long COMBAT_MS = 30_000L;
    private static final long NEWBIE_MS = 30 * 60_000L;
    private final RulexSMP plugin;
    private final Map<UUID, DuelRequest> requests = new ConcurrentHashMap<>();
    private final Map<UUID, Long> combat = new ConcurrentHashMap<>();
    private final Map<UUID, UUID> opponents = new ConcurrentHashMap<>();
    private final Map<UUID, Long> protectionEnds = new ConcurrentHashMap<>();
    private record DuelRequest(UUID sender, long expiresAt) {}

    DuelSystem(RulexSMP plugin) { this.plugin = plugin; }

    void register() {
        Bukkit.getPluginManager().registerEvents(this, plugin);
        PluginCommand command = plugin.getCommand("duel");
        if (command != null) command.setExecutor(this);
        else plugin.getLogger().warning("Command is missing from plugin.yml: duel");
        for (Player p : Bukkit.getOnlinePlayers()) refreshListName(p);
    }

    @Override public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player p)) { sender.sendMessage("Only players can use this command."); return true; }
        if (args.length == 1 && args[0].equalsIgnoreCase("accept")) { accept(p); return true; }
        if (args.length == 1 && (args[0].equalsIgnoreCase("deny") || args[0].equalsIgnoreCase("reject"))) { deny(p); return true; }
        if (args.length != 1) {
            p.sendMessage(col("&e/duel <ник> &7— вызвать игрока"));
            p.sendMessage(col("&e/duel accept &7— принять вызов"));
            p.sendMessage(col("&e/duel deny &7— отклонить вызов"));
            return true;
        }
        Player target = Bukkit.getPlayerExact(args[0]);
        if (target == null || target.equals(p)) { p.sendMessage(col("&cИгрок не найден или указан неверно.")); return true; }
        if (combat.containsKey(p.getUniqueId()) || combat.containsKey(target.getUniqueId()) ||
            opponents.containsKey(p.getUniqueId()) || opponents.containsKey(target.getUniqueId())) {
            p.sendMessage(col("&cОдин из игроков сейчас участвует в бою.")); return true;
        }
        DuelRequest request = new DuelRequest(p.getUniqueId(), System.currentTimeMillis() + REQUEST_MS);
        requests.put(target.getUniqueId(), request);
        p.sendMessage(col("&aВызов отправлен игроку &f" + target.getName() + "&a."));
        target.sendMessage(col("&c⚔ &fИгрок &e" + p.getName() + " &fвызывает тебя на дуэль!"));
        target.sendMessage(col("&a/duel accept &7— принять   &c/duel deny &7— отклонить &8(60 сек.)"));
        target.playSound(target.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 1f, 1.4f);
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (requests.get(target.getUniqueId()) == request) {
                requests.remove(target.getUniqueId());
                Player from = Bukkit.getPlayer(request.sender());
                if (from != null) from.sendMessage(col("&7Вызов игроку " + target.getName() + " истёк."));
                if (target.isOnline()) target.sendMessage(col("&7Вызов истёк."));
            }
        }, 20L * 60L);
        return true;
    }

    private void accept(Player target) {
        DuelRequest request = requests.remove(target.getUniqueId());
        if (request == null || request.expiresAt() < System.currentTimeMillis()) { target.sendMessage(col("&cНет активного вызова.")); return; }
        Player from = Bukkit.getPlayer(request.sender());
        if (from == null) { target.sendMessage(col("&cИгрок уже вышел.")); return; }
        if (combat.containsKey(from.getUniqueId()) || combat.containsKey(target.getUniqueId()) ||
            opponents.containsKey(from.getUniqueId()) || opponents.containsKey(target.getUniqueId())) {
            target.sendMessage(col("&cОдин из игроков уже участвует в бою.")); return;
        }
        World world = from.getWorld();
        Location first = findSafe(world);
        if (first == null) { target.sendMessage(col("&cНе удалось найти безопасное место. Попробуйте позже.")); return; }
        Location second = first.clone().add(4, 0, 0);
        if (!safe(second)) second = first.clone().add(-4, 0, 0);
        if (!safe(second)) { target.sendMessage(col("&cНе удалось подготовить место для дуэли.")); return; }
        from.sendMessage(col("&c⚔ &fДуэль принята! Перемещаем вас на арену..."));
        target.sendMessage(col("&c⚔ &fДуэль принята! Перемещаем вас на арену..."));
        Location finalSecond = second;
        from.teleportAsync(first).thenCombine(target.teleportAsync(finalSecond), (a,b) -> a && b)
            .thenAccept(ok -> Bukkit.getScheduler().runTask(plugin, () -> {
                if (!from.isOnline() || !target.isOnline()) return;
                if (!ok) { from.sendMessage(col("&cНе удалось начать дуэль.")); target.sendMessage(col("&cНе удалось начать дуэль.")); return; }
                opponents.put(from.getUniqueId(), target.getUniqueId());
                opponents.put(target.getUniqueId(), from.getUniqueId());
                from.sendMessage(col("&c&lДУЭЛЬ &7» &fБейся честно! Вещи остаются при вас."));
                target.sendMessage(col("&c&lДУЭЛЬ &7» &fБейся честно! Вещи остаются при вас."));
                from.playSound(from.getLocation(), Sound.ENTITY_ENDER_DRAGON_GROWL, .4f, 1.5f);
                target.playSound(target.getLocation(), Sound.ENTITY_ENDER_DRAGON_GROWL, .4f, 1.5f);
            }));
    }

    private void deny(Player target) {
        DuelRequest request = requests.remove(target.getUniqueId());
        if (request == null) { target.sendMessage(col("&cНет активного вызова.")); return; }
        Player from = Bukkit.getPlayer(request.sender());
        target.sendMessage(col("&7Вызов отклонён."));
        if (from != null) from.sendMessage(col("&cИгрок " + target.getName() + " отклонил дуэль."));
    }

    private Location findSafe(World world) {
        int radius = 2500;
        for (int i=0;i<60;i++) {
            int x=ThreadLocalRandom.current().nextInt(-radius,radius+1);
            int z=ThreadLocalRandom.current().nextInt(-radius,radius+1);
            int y=world.getHighestBlockYAt(x,z);
            Location loc=new Location(world,x+.5,y+1,z+.5);
            if (safe(loc)) return loc;
        }
        return null;
    }
    private boolean safe(Location l) {
        if (l.getWorld()==null || l.getY()<=l.getWorld().getMinHeight() || l.getY()+1>=l.getWorld().getMaxHeight()) return false;
        Material floor=l.clone().subtract(0,1,0).getBlock().getType();
        return floor.isSolid() && floor!=Material.MAGMA_BLOCK && floor!=Material.CACTUS &&
            floor!=Material.CAMPFIRE && floor!=Material.SOUL_CAMPFIRE &&
            l.getBlock().isPassable() && l.clone().add(0,1,0).getBlock().isPassable();
    }

    @EventHandler public void onJoin(PlayerJoinEvent e) {
        Player p=e.getPlayer();
        try (PreparedStatement ps=plugin.database().prepareStatement("SELECT joined_at FROM first_joins WHERE uuid=?")) {
            ps.setString(1,p.getUniqueId().toString());
            try(ResultSet rs=ps.executeQuery()) {
                if(rs.next()) {
                    long end=rs.getLong(1)+NEWBIE_MS;
                    if(end>System.currentTimeMillis()) protectionEnds.put(p.getUniqueId(),end);
                }
            }
        } catch(SQLException ex) { plugin.getLogger().warning("New player protection lookup failed: "+ex.getMessage()); }
        Bukkit.getScheduler().runTask(plugin,()->refreshListName(p));
    }

    @EventHandler(priority=EventPriority.HIGHEST, ignoreCancelled=true)
    public void onPvP(EntityDamageByEntityEvent e) {
        if (!(e.getEntity() instanceof Player victim)) return;
        Player attacker = e.getDamager() instanceof Player p ? p :
            e.getDamager() instanceof org.bukkit.entity.Projectile projectile && projectile.getShooter() instanceof Player p ? p : null;
        if(attacker==null || attacker.equals(victim)) return;
        long now=System.currentTimeMillis();
        if (protectedNow(victim,now) || protectedNow(attacker,now)) {
            e.setCancelled(true);
            if(protectedNow(attacker,now)) {
                protectionEnds.remove(attacker.getUniqueId());
                attacker.sendMessage(col("&cТы начал PvP — защита новичка отключена."));
            } else attacker.sendMessage(col("&eУ этого игрока ещё действует защита новичка."));
            return;
        }
        tag(attacker,victim,now);
    }

    private boolean protectedNow(Player p,long now) {
        Long end=protectionEnds.get(p.getUniqueId());
        if(end==null)return false;
        if(end<=now){protectionEnds.remove(p.getUniqueId());return false;}
        return true;
    }
    private void tag(Player a,Player b,long now) {
        combat.put(a.getUniqueId(),now+COMBAT_MS); combat.put(b.getUniqueId(),now+COMBAT_MS);
        a.sendActionBar(Component.text("⚔ PvP: 30 сек. не выходи с сервера"));
        b.sendActionBar(Component.text("⚔ PvP: 30 сек. не выходи с сервера"));
        Bukkit.getScheduler().runTaskLater(plugin,()->{
            Long ae=combat.get(a.getUniqueId()), be=combat.get(b.getUniqueId());
            long t=System.currentTimeMillis();
            if(ae!=null && ae<=t) combat.remove(a.getUniqueId(),ae);
            if(be!=null && be<=t) combat.remove(b.getUniqueId(),be);
        },20L*30L);
    }

    @EventHandler public void onDeath(PlayerDeathEvent e) {
        Player p=e.getEntity(); UUID id=p.getUniqueId();
        combat.remove(id);
        UUID other=opponents.remove(id);
        if(other!=null) {
            opponents.remove(other,id);
            Player winner=Bukkit.getPlayer(other);
            if(winner!=null) winner.sendMessage(col("&aТы выиграл дуэль!"));
            p.sendMessage(col("&cТы проиграл дуэль."));
        }
    }

    @EventHandler public void onQuit(PlayerQuitEvent e) {
        Player p=e.getPlayer(); UUID id=p.getUniqueId();
        requests.remove(id);
        requests.entrySet().removeIf(entry->entry.getValue().sender().equals(id));
        Long until=combat.remove(id);
        UUID other=opponents.remove(id);
        if(until!=null && until>System.currentTimeMillis()) {
            Location at=p.getLocation();
            for(ItemStack item:p.getInventory().getContents()) if(item!=null && !item.getType().isAir()) at.getWorld().dropItemNaturally(at,item);
            for(ItemStack item:p.getInventory().getArmorContents()) if(item!=null && !item.getType().isAir()) at.getWorld().dropItemNaturally(at,item);
            ItemStack off=p.getInventory().getItemInOffHand();
            if(off!=null && !off.getType().isAir()) at.getWorld().dropItemNaturally(at,off);
            p.getInventory().clear(); p.getInventory().setArmorContents(null); p.getInventory().setItemInOffHand(null);
            if(other!=null) {
                opponents.remove(other,id);
                Player winner=Bukkit.getPlayer(other);
                if(winner!=null) winner.sendMessage(col("&aСоперник вышел во время PvP. Ты победил!"));
            }
        } else if(other!=null) {
            opponents.remove(other,id);
            Player opponent=Bukkit.getPlayer(other);
            if(opponent!=null) opponent.sendMessage(col("&cДуэль завершена: соперник вышел."));
        }
        combat.remove(id);
        protectionEnds.remove(id);
    }

    @EventHandler public void onChat(AsyncChatEvent e) {
        Player p=e.getPlayer();
        String rank=plugin.privilegeSystem==null?"member":plugin.privilegeSystem.id(p.getUniqueId());
        if(rank.equalsIgnoreCase("admin") || rank.equalsIgnoreCase("owner")) {
            Component prefix=LegacyComponentSerializer.legacyAmpersand().deserialize("&c["+rank.toUpperCase(Locale.ROOT)+"] ");
            e.renderer((source,displayName,message,viewer)->prefix.append(Component.text(p.getName()+": ")).append(message.color(net.kyori.adventure.text.format.NamedTextColor.RED)));
        }
    }

    private void refreshListName(Player p) {
        if(!p.isOnline() || plugin.privilegeSystem==null)return;
        String id=plugin.privilegeSystem.id(p.getUniqueId());
        if(id.equalsIgnoreCase("admin") || id.equalsIgnoreCase("owner"))
            p.setPlayerListName(col("&c["+id.toUpperCase(Locale.ROOT)+"] "+p.getName()));
        else p.setPlayerListName(plugin.privilegeSystem.prefix(p.getUniqueId())+p.getName());
    }
    void refresh(Player p){refreshListName(p);}
    private String col(String s){return ChatColor.translateAlternateColorCodes('&',s);}
}
