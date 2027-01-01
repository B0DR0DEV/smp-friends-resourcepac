package ru.rulexworld.smp;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.entity.Player;
import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.scoreboard.Team;
import java.sql.*;
import java.util.*;

final class PrivilegeSystem implements Listener {
    private final RulexSMP plugin;
    private final Connection db;
    PrivilegeSystem(RulexSMP plugin)throws SQLException{
        this.plugin=plugin;db=plugin.database();
        try(Statement st=db.createStatement()){st.executeUpdate("CREATE TABLE IF NOT EXISTS player_privileges(uuid TEXT PRIMARY KEY,privilege_id TEXT NOT NULL,granted_at INTEGER NOT NULL)");}
        plugin.getConfig().addDefault("privileges.definitions.member.name","Игрок");
        plugin.getConfig().addDefault("privileges.definitions.member.prefix","&7");
        plugin.getConfig().addDefault("privileges.definitions.member.sidebar","&7Игрок");
        plugin.getConfig().addDefault("privileges.definitions.vip.name","VIP");
        plugin.getConfig().addDefault("privileges.definitions.vip.prefix","&a[VIP] ");
        plugin.getConfig().addDefault("privileges.definitions.vip.sidebar","&aVIP");
        plugin.getConfig().addDefault("privileges.definitions.media.name","Media");
        plugin.getConfig().addDefault("privileges.definitions.media.prefix","&d[MEDIA] ");
        plugin.getConfig().addDefault("privileges.definitions.media.sidebar","&dMedia");
        plugin.getConfig().addDefault("privileges.definitions.tiktoker.name","Tiktoker");
        plugin.getConfig().addDefault("privileges.definitions.tiktoker.prefix","&5[TIKTOKER] ");
        plugin.getConfig().addDefault("privileges.definitions.tiktoker.sidebar","&5Tiktoker");
        plugin.getConfig().addDefault("privileges.definitions.silver.name","Silver");
        plugin.getConfig().addDefault("privileges.definitions.silver.prefix","&f[SILVER] ");
        plugin.getConfig().addDefault("privileges.definitions.silver.sidebar","&fSilver");
        plugin.getConfig().addDefault("privileges.definitions.bronze.name","Bronze");
        plugin.getConfig().addDefault("privileges.definitions.bronze.prefix","&6[BRONZE] ");
        plugin.getConfig().addDefault("privileges.definitions.bronze.sidebar","&6Bronze");
        plugin.getConfig().addDefault("privileges.definitions.gold.name","Gold");
        plugin.getConfig().addDefault("privileges.definitions.gold.prefix","&e[GOLD] ");
        plugin.getConfig().addDefault("privileges.definitions.gold.sidebar","&eGold");
        plugin.getConfig().addDefault("privileges.definitions.owner.name","Owner");
        plugin.getConfig().addDefault("privileges.definitions.owner.prefix","&c&l[OWNER] ");
        plugin.getConfig().addDefault("privileges.definitions.owner.sidebar","&cOwner");
        plugin.getConfig().addDefault("privileges.default","member");
        plugin.getConfig().options().copyDefaults(true);plugin.saveConfig();
    }
    String id(UUID uuid){synchronized(db){try(PreparedStatement ps=db.prepareStatement("SELECT privilege_id FROM player_privileges WHERE uuid=?")){ps.setString(1,uuid.toString());try(ResultSet rs=ps.executeQuery()){if(rs.next())return rs.getString(1);}}catch(SQLException ex){plugin.getLogger().warning("Privilege lookup: "+ex.getMessage());}}return plugin.getConfig().getString("privileges.default","member");}
    String name(UUID uuid){return plugin.getConfig().getString("privileges.definitions."+id(uuid)+".name",id(uuid));}
    String prefix(UUID uuid){return plugin.col(plugin.getConfig().getString("privileges.definitions."+id(uuid)+".prefix","&7"));}
    String sidebar(UUID uuid){return plugin.col(plugin.getConfig().getString("privileges.definitions."+id(uuid)+".sidebar",name(uuid)));}
    boolean create(String id,String name,String prefix,String sidebar){
        if(!id.matches("[a-z0-9_-]{2,20}"))return false;
        String path="privileges.definitions."+id;
        plugin.getConfig().set(path+".name",name);plugin.getConfig().set(path+".prefix",prefix);plugin.getConfig().set(path+".sidebar",sidebar);plugin.saveConfig();return true;
    }
    boolean give(UUID uuid,String id)throws SQLException{
        if(!plugin.getConfig().isConfigurationSection("privileges.definitions."+id))return false;
        synchronized(db){try(PreparedStatement ps=db.prepareStatement("INSERT INTO player_privileges(uuid,privilege_id,granted_at) VALUES(?,?,?) ON CONFLICT(uuid) DO UPDATE SET privilege_id=excluded.privilege_id,granted_at=excluded.granted_at")){ps.setString(1,uuid.toString());ps.setString(2,id);ps.setLong(3,System.currentTimeMillis());ps.executeUpdate();}}
        Player p=Bukkit.getPlayer(uuid);if(p!=null){plugin.updatePlayerPresentation(p);refreshPlayerListName(p);}return true;
    }
    private void refreshPlayerListName(Player player){
        String rank=id(player.getUniqueId());
        Component prefixComponent=LegacyComponentSerializer.legacyAmpersand().deserialize(
                plugin.getConfig().getString("privileges.definitions."+rank+".prefix","&7"));
        boolean staff=rank.equalsIgnoreCase("owner");
        Component name=Component.text(player.getName());
        if(staff) { prefixComponent=prefixComponent.color(NamedTextColor.RED).decorate(net.kyori.adventure.text.format.TextDecoration.BOLD); name=name.color(NamedTextColor.RED).decorate(net.kyori.adventure.text.format.TextDecoration.BOLD); }
        player.playerListName(prefixComponent.append(name));
    }
    @EventHandler(priority=org.bukkit.event.EventPriority.MONITOR)
    public void onJoin(org.bukkit.event.player.PlayerJoinEvent event){
        Player player=event.getPlayer();
        Bukkit.getScheduler().runTask(plugin,()->{if(player.isOnline())refreshPlayerListName(player);});
        Bukkit.getScheduler().runTaskLater(plugin,()->{if(player.isOnline())refreshPlayerListName(player);},20L);
    }
    @EventHandler(priority=org.bukkit.event.EventPriority.HIGHEST)
    public void onChat(AsyncChatEvent event){
        Player player=event.getPlayer();
        String rank=id(player.getUniqueId());
        Component prefixComponent=LegacyComponentSerializer.legacyAmpersand().deserialize(
                plugin.getConfig().getString("privileges.definitions."+rank+".prefix","&7"));
        boolean staff=rank.equalsIgnoreCase("admin")||rank.equalsIgnoreCase("owner");
        Component name=Component.text(player.getName());
        if(staff) {
            prefixComponent=prefixComponent.color(NamedTextColor.RED).decorate(net.kyori.adventure.text.format.TextDecoration.BOLD);
            name=name.color(NamedTextColor.RED).decorate(net.kyori.adventure.text.format.TextDecoration.BOLD);
        }
        Component finalPrefix=prefixComponent;
        Component finalName=name;
        event.renderer((source,displayName,message,viewer)->
                finalPrefix.append(finalName).append(Component.text(": ",NamedTextColor.DARK_GRAY)).append(message));
    }
    void applyNameTags(Scoreboard board){
        for(Player player:Bukkit.getOnlinePlayers()){
            String rank=id(player.getUniqueId());
            String teamName=("rx_"+rank).substring(0,Math.min(16,("rx_"+rank).length()));
            Team team=board.getTeam(teamName);
            if(team==null)team=board.registerNewTeam(teamName);
            Component tag=LegacyComponentSerializer.legacyAmpersand().deserialize(
                    plugin.getConfig().getString("privileges.definitions."+rank+".prefix","&7"));
            if(rank.equalsIgnoreCase("owner")) {
                tag=tag.color(NamedTextColor.RED).decorate(net.kyori.adventure.text.format.TextDecoration.BOLD);
                team.setColor(org.bukkit.ChatColor.RED);
            }
            team.prefix(tag);
            team.addEntry(player.getName());
        }
    }
    List<String> rewardIds(){
        var section=plugin.getConfig().getConfigurationSection("privileges.definitions");if(section==null)return List.of();
        List<String> out=new ArrayList<>(section.getKeys(false));out.remove("member");out.removeIf(id -> !id.equalsIgnoreCase("silver") && !id.equalsIgnoreCase("bronze"));return out;
    }
    boolean grantRandom(Player player){
        List<String> ids=rewardIds();if(ids.isEmpty())return false;
        String chosen=ids.get(new Random().nextInt(ids.size()));
        try{return give(player.getUniqueId(),chosen);}catch(SQLException ex){plugin.getLogger().warning("Case privilege grant failed: "+ex.getMessage());return false;}
    }
}
