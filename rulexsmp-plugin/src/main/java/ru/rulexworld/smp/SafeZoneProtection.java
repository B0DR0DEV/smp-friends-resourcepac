package ru.rulexworld.smp;

import org.bukkit.*;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.block.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.player.*;
import org.bukkit.projectiles.ProjectileSource;

final class SafeZoneProtection implements Listener {
    private final RulexSMP plugin;
    SafeZoneProtection(RulexSMP plugin) {
        this.plugin=plugin;
        plugin.getConfig().addDefault("safezone.enabled",true);
        plugin.getConfig().addDefault("safezone.world","world");
        plugin.getConfig().addDefault("safezone.min-x",237);
        plugin.getConfig().addDefault("safezone.max-x",410);
        plugin.getConfig().addDefault("safezone.min-y",-64);
        plugin.getConfig().addDefault("safezone.max-y",319);
        plugin.getConfig().addDefault("safezone.min-z",-984);
        plugin.getConfig().addDefault("safezone.max-z",-767);
        plugin.getConfig().options().copyDefaults(true);
        plugin.saveConfig();
    }
    private boolean staff(Player p) {
        if(p==null)return false;
        String id=plugin.privilegeSystem==null?"":plugin.privilegeSystem.id(p.getUniqueId());
        return p.isOp()||id.equalsIgnoreCase("owner")||id.equalsIgnoreCase("moderator")||id.equalsIgnoreCase("mod")||id.equalsIgnoreCase("admin");
    }
    private boolean inside(Location loc) {
        if(loc==null||loc.getWorld()==null||!plugin.getConfig().getBoolean("safezone.enabled",true))return false;
        if(!loc.getWorld().getName().equalsIgnoreCase(plugin.getConfig().getString("safezone.world","world")))return false;
        double x=loc.getX(),y=loc.getY(),z=loc.getZ();
        return x>=plugin.getConfig().getDouble("safezone.min-x",237)&&x<=plugin.getConfig().getDouble("safezone.max-x",410)
            &&y>=plugin.getConfig().getDouble("safezone.min-y",-64)&&y<=plugin.getConfig().getDouble("safezone.max-y",319)
            &&z>=plugin.getConfig().getDouble("safezone.min-z",-984)&&z<=plugin.getConfig().getDouble("safezone.max-z",-767);
    }
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true)
    public void blockBreak(BlockBreakEvent e){if(inside(e.getBlock().getLocation())&&!staff(e.getPlayer())){e.setCancelled(true);e.getPlayer().sendActionBar(net.kyori.adventure.text.Component.text("§cЗдесь нельзя ломать блоки."));}}
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true)
    public void blockPlace(BlockPlaceEvent e){if(inside(e.getBlock().getLocation())&&!staff(e.getPlayer())){e.setCancelled(true);e.getPlayer().sendActionBar(net.kyori.adventure.text.Component.text("§cЗдесь нельзя ставить блоки."));}}
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true)
    public void bucketEmpty(PlayerBucketEmptyEvent e){if(inside(e.getBlock().getLocation())&&!staff(e.getPlayer()))e.setCancelled(true);}
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true)
    public void bucketFill(PlayerBucketFillEvent e){if(inside(e.getBlock().getLocation())&&!staff(e.getPlayer()))e.setCancelled(true);}
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true)
    public void ignite(BlockIgniteEvent e){if(inside(e.getBlock().getLocation()))e.setCancelled(true);}
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true)
    public void entityExplode(EntityExplodeEvent e){if(inside(e.getLocation()))e.setCancelled(true);}
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true)
    public void blockExplode(BlockExplodeEvent e){if(inside(e.getBlock().getLocation()))e.setCancelled(true);}
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true)
    public void mobSpawn(CreatureSpawnEvent e){if(inside(e.getLocation()))e.setCancelled(true);}
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true)
    public void entityDamage(EntityDamageByEntityEvent e){
        Player attacker=null;
        if(e.getDamager() instanceof Player p)attacker=p;
        else if(e.getDamager() instanceof Projectile projectile&&projectile.getShooter() instanceof Player p)attacker=p;
        if(attacker!=null&&staff(attacker))return;
        if(e.getEntity() instanceof Player victim&&staff(victim))return;
        if(inside(e.getEntity().getLocation())||(attacker!=null&&inside(attacker.getLocation())))e.setCancelled(true);
    }
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true)
    public void projectileLaunch(ProjectileLaunchEvent e){
        ProjectileSource shooter=e.getEntity().getShooter();
        if(shooter instanceof Player p&&inside(p.getLocation())&&!staff(p))e.setCancelled(true);
    }
    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true)
    public void interact(PlayerInteractEvent e){
        if(!staff(e.getPlayer())&&inside(e.getClickedBlock()==null?e.getPlayer().getLocation():e.getClickedBlock().getLocation())
            &&(e.getMaterial()==Material.FLINT_AND_STEEL||e.getMaterial()==Material.FIRE_CHARGE))e.setCancelled(true);
    }
}
