package ru.rulexworld.smp;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import java.sql.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

final class ClanSystem {
    private final RulexSMP plugin;
    private final Connection db;
    private final Map<UUID,String> invites = new ConcurrentHashMap<>();
    ClanSystem(RulexSMP plugin) throws SQLException {
        this.plugin=plugin; this.db=plugin.database();
        try(Statement st=db.createStatement()){
            st.executeUpdate("CREATE TABLE IF NOT EXISTS clans(id INTEGER PRIMARY KEY AUTOINCREMENT,name TEXT NOT NULL COLLATE NOCASE UNIQUE,tag TEXT NOT NULL COLLATE NOCASE UNIQUE,owner TEXT NOT NULL,created_at INTEGER NOT NULL)");
            st.executeUpdate("CREATE TABLE IF NOT EXISTS clan_members(uuid TEXT PRIMARY KEY,clan_id INTEGER NOT NULL,role TEXT NOT NULL DEFAULT 'MEMBER',joined_at INTEGER NOT NULL,FOREIGN KEY(clan_id) REFERENCES clans(id) ON DELETE CASCADE)");
        }
    }
    void handle(Player p,String[] a){
        if(a.length==0){help(p);return;}
        switch(a[0].toLowerCase(Locale.ROOT)){
            case "create" -> create(p,a);
            case "invite" -> invite(p,a);
            case "accept" -> accept(p);
            case "leave" -> leave(p);
            case "info" -> info(p);
            case "kick" -> kick(p,a);
            case "disband" -> disband(p);
            default -> help(p);
        }
    }
    private void create(Player p,String[] a){
        if(a.length<3){p.sendMessage(plugin.col("&e/clan create <название> <тег>"));return;}
        String name=a[1].trim(),tag=a[2].trim().toUpperCase(Locale.ROOT);
        if(name.length()<3||name.length()>16||!name.matches("[A-Za-zА-Яа-яЁё0-9_]+")||tag.length()<2||tag.length()>5||!tag.matches("[A-ZА-ЯЁ0-9]+")){p.sendMessage(plugin.col("&cНазвание: 3–16 символов, тег: 2–5 букв/цифр."));return;}
        try{synchronized(db){
            if(clanOf(p.getUniqueId())!=0){p.sendMessage(plugin.col("&cТы уже состоишь в клане."));return;}
            try(PreparedStatement ps=db.prepareStatement("INSERT INTO clans(name,tag,owner,created_at) VALUES(?,?,?,?)",Statement.RETURN_GENERATED_KEYS)){
                ps.setString(1,name);ps.setString(2,tag);ps.setString(3,p.getUniqueId().toString());ps.setLong(4,System.currentTimeMillis());ps.executeUpdate();
                try(ResultSet rs=ps.getGeneratedKeys()){if(rs.next())try(PreparedStatement m=db.prepareStatement("INSERT INTO clan_members(uuid,clan_id,role,joined_at) VALUES(?,?,'OWNER',?)")){m.setString(1,p.getUniqueId().toString());m.setLong(2,rs.getLong(1));m.setLong(3,System.currentTimeMillis());m.executeUpdate();}}
            }
        }p.sendMessage(plugin.col("&aКлан &b"+name+" &aсоздан! Тег: &f["+tag+"&f]"));}catch(SQLException ex){p.sendMessage(plugin.col("&cТакое название или тег уже заняты."));}
    }
    private void invite(Player p,String[] a){
        if(a.length<2){p.sendMessage(plugin.col("&e/clan invite <игрок>"));return;}
        Player target=Bukkit.getPlayerExact(a[1]);if(target==null){p.sendMessage(plugin.col("&cИгрок должен быть онлайн."));return;}
        try{long id=ownedClan(p.getUniqueId());if(id==0){p.sendMessage(plugin.col("&cПриглашать может только владелец клана."));return;}
            if(clanOf(target.getUniqueId())!=0){p.sendMessage(plugin.col("&cИгрок уже состоит в клане."));return;}
            invites.put(target.getUniqueId(),Long.toString(id));
            target.sendMessage(plugin.col("&bТебя пригласили в клан &f"+clanName(id)+"&b. Напиши &f/clan accept"));
            p.sendMessage(plugin.col("&aПриглашение отправлено игроку &f"+target.getName()));
        }catch(SQLException ex){p.sendMessage(plugin.col("&cОшибка базы кланов."));}
    }
    private void accept(Player p){
        String raw=invites.remove(p.getUniqueId());if(raw==null){p.sendMessage(plugin.col("&cУ тебя нет активных приглашений."));return;}
        try{synchronized(db){if(clanOf(p.getUniqueId())!=0){p.sendMessage(plugin.col("&cТы уже в клане."));return;}
            try(PreparedStatement ps=db.prepareStatement("INSERT INTO clan_members(uuid,clan_id,role,joined_at) VALUES(?,?,'MEMBER',?)")){ps.setString(1,p.getUniqueId().toString());ps.setLong(2,Long.parseLong(raw));ps.setLong(3,System.currentTimeMillis());ps.executeUpdate();}
        }p.sendMessage(plugin.col("&aТы вступил в клан &b"+clanName(Long.parseLong(raw))));}catch(SQLException ex){p.sendMessage(plugin.col("&cНе удалось вступить в клан."));}
    }
    private void leave(Player p){
        try{synchronized(db){long id=clanOf(p.getUniqueId());if(id==0){p.sendMessage(plugin.col("&cТы не состоишь в клане."));return;}
            if(ownedClan(p.getUniqueId())==id){p.sendMessage(plugin.col("&cВладелец должен распустить клан командой /clan disband."));return;}
            try(PreparedStatement ps=db.prepareStatement("DELETE FROM clan_members WHERE uuid=?")){ps.setString(1,p.getUniqueId().toString());ps.executeUpdate();}
        }p.sendMessage(plugin.col("&aТы покинул клан."));}catch(SQLException ex){p.sendMessage(plugin.col("&cОшибка выхода из клана."));}
    }
    private void disband(Player p){
        try{synchronized(db){
            long id=ownedClan(p.getUniqueId());
            if(id==0){p.sendMessage(plugin.col("&cРаспустить клан может только его владелец."));return;}
            try(PreparedStatement members=db.prepareStatement("DELETE FROM clan_members WHERE clan_id=?");PreparedStatement clan=db.prepareStatement("DELETE FROM clans WHERE id=?")){
                members.setLong(1,id);members.executeUpdate();clan.setLong(1,id);clan.executeUpdate();
            }
        }p.sendMessage(plugin.col("&cКлан распущен."));}catch(SQLException ex){p.sendMessage(plugin.col("&cНе удалось распустить клан."));}
    }
    private void kick(Player p,String[] a){
        if(a.length<2)return;Player target=Bukkit.getPlayerExact(a[1]);if(target==null){p.sendMessage(plugin.col("&cИгрок должен быть онлайн."));return;}
        try{long id=ownedClan(p.getUniqueId());if(id==0||clanOf(target.getUniqueId())!=id){p.sendMessage(plugin.col("&cНет прав или игрок не в твоём клане."));return;}
            try(PreparedStatement ps=db.prepareStatement("DELETE FROM clan_members WHERE uuid=? AND role='MEMBER'")){ps.setString(1,target.getUniqueId().toString());if(ps.executeUpdate()==0){p.sendMessage(plugin.col("&cНельзя исключить владельца."));return;}}
            p.sendMessage(plugin.col("&aИгрок исключён."));target.sendMessage(plugin.col("&cТебя исключили из клана."));
        }catch(SQLException ex){p.sendMessage(plugin.col("&cОшибка базы кланов."));}
    }
    private void info(Player p){
        try{long id=clanOf(p.getUniqueId());if(id==0){p.sendMessage(plugin.col("&7Ты пока без клана. Создай его: /clan create <название> <тег>"));return;}
            try(PreparedStatement ps=db.prepareStatement("SELECT name,tag,owner FROM clans WHERE id=?")){ps.setLong(1,id);try(ResultSet rs=ps.executeQuery()){if(!rs.next())return;p.sendMessage(plugin.col("&b&lКЛАН &8» &f"+rs.getString(1)+" &7["+rs.getString(2)+"]"));p.sendMessage(plugin.col("&7Владелец: &f"+Bukkit.getOfflinePlayer(UUID.fromString(rs.getString(3))).getName()));}}
            try(PreparedStatement ps=db.prepareStatement("SELECT COUNT(*) FROM clan_members WHERE clan_id=?")){ps.setLong(1,id);try(ResultSet rs=ps.executeQuery()){if(rs.next())p.sendMessage(plugin.col("&7Участников: &f"+rs.getInt(1)));}}
        }catch(SQLException ex){p.sendMessage(plugin.col("&cНе удалось получить информацию."));}
    }
    private long clanOf(UUID u)throws SQLException{try(PreparedStatement ps=db.prepareStatement("SELECT clan_id FROM clan_members WHERE uuid=?")){ps.setString(1,u.toString());try(ResultSet rs=ps.executeQuery()){return rs.next()?rs.getLong(1):0;}}}
    private long ownedClan(UUID u)throws SQLException{try(PreparedStatement ps=db.prepareStatement("SELECT clan_id FROM clan_members WHERE uuid=? AND role='OWNER'")){ps.setString(1,u.toString());try(ResultSet rs=ps.executeQuery()){return rs.next()?rs.getLong(1):0;}}}
    private String clanName(long id)throws SQLException{try(PreparedStatement ps=db.prepareStatement("SELECT name FROM clans WHERE id=?")){ps.setLong(1,id);try(ResultSet rs=ps.executeQuery()){return rs.next()?rs.getString(1):"Клан";}}}
    private void help(Player p){p.sendMessage(plugin.col("&b/clan create <название> <тег> &7— создать клан"));p.sendMessage(plugin.col("&b/clan invite <игрок> &7— пригласить"));p.sendMessage(plugin.col("&b/clan accept &7— принять приглашение"));p.sendMessage(plugin.col("&b/clan info &7— информация"));p.sendMessage(plugin.col("&b/clan leave &7— выйти"));p.sendMessage(plugin.col("&b/clan kick <игрок> &7— исключить (владелец)"));p.sendMessage(plugin.col("&b/clan disband &7— распустить свой клан"));}
}
