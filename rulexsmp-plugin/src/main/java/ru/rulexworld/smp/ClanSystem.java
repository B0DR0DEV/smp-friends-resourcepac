package ru.rulexworld.smp;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.sql.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

final class ClanSystem implements Listener {
    private static final String MENU = "§0✦ RULEX SMP / КЛАН";
    private final RulexSMP plugin;
    private final Connection db;
    private final Map<UUID,String> invites = new ConcurrentHashMap<>();

    ClanSystem(RulexSMP plugin) throws SQLException {
        this.plugin=plugin; this.db=plugin.database();
        try(Statement st=db.createStatement()){
            st.executeUpdate("CREATE TABLE IF NOT EXISTS clans(id INTEGER PRIMARY KEY AUTOINCREMENT,name TEXT NOT NULL COLLATE NOCASE UNIQUE,tag TEXT NOT NULL COLLATE NOCASE UNIQUE,owner TEXT NOT NULL,created_at INTEGER NOT NULL)");
            st.executeUpdate("CREATE TABLE IF NOT EXISTS clan_members(uuid TEXT PRIMARY KEY,clan_id INTEGER NOT NULL,role TEXT NOT NULL DEFAULT 'MEMBER',joined_at INTEGER NOT NULL,FOREIGN KEY(clan_id) REFERENCES clans(id) ON DELETE CASCADE)");
        }
        ensureColumn("friendly_fire","INTEGER NOT NULL DEFAULT 0");
        ensureColumn("home_world","TEXT");
        ensureColumn("home_x","DOUBLE");
        ensureColumn("home_y","DOUBLE");
        ensureColumn("home_z","DOUBLE");
        ensureColumn("home_yaw","FLOAT");
        ensureColumn("home_pitch","FLOAT");
    }
    private void ensureColumn(String column,String definition)throws SQLException{
        boolean found=false;
        try(Statement st=db.createStatement();ResultSet rs=st.executeQuery("PRAGMA table_info(clans)")){
            while(rs.next())if(column.equalsIgnoreCase(rs.getString("name")))found=true;
        }
        if(!found)try(Statement st=db.createStatement()){st.executeUpdate("ALTER TABLE clans ADD COLUMN "+column+" "+definition);}
    }
    void handle(Player p,String[] a){
        if(a.length==0){openMenu(p);return;}
        switch(a[0].toLowerCase(Locale.ROOT)){
            case "create" -> create(p,a);
            case "invite","add" -> invite(p,a);
            case "accept" -> accept(p);
            case "leave" -> leave(p);
            case "info" -> info(p);
            case "kick" -> kick(p,a);
            case "disband" -> disband(p);
            case "home" -> home(p);
            case "sethome" -> setHome(p);
            case "pvp" -> togglePvp(p);
            default -> help(p);
        }
    }
    private void openMenu(Player p){
        Inventory inv=Bukkit.createInventory(null,27,MENU);
        try{
            long id=clanOf(p.getUniqueId());
            if(id==0){
                inv.setItem(11,item(Material.NAME_TAG,"§bСоздать клан","§7/clan create <название> <тег>"));
                inv.setItem(15,item(Material.WRITABLE_BOOK,"§eПринять приглашение","§7/clan accept"));
            }else{
                boolean ff=friendlyFire(id);
                inv.setItem(10,item(Material.PLAYER_HEAD,"§bУчастники и приглашения","§7Пригласить: /clan add <ник>","§7Исключить: /clan kick <ник>"));
                inv.setItem(12,item(Material.IRON_SWORD,ff?"§cPvP между кланом: ВКЛ":"§aPvP между кланом: ВЫКЛ","§7Нажми, чтобы переключить"));
                inv.setItem(14,item(Material.RED_BED,"§dКлановый дом","§7Телепорт: /clan home","§7Установить: /clan sethome (глава)"));
                inv.setItem(16,item(Material.BOOK,"§eИнформация о клане","§7Посмотреть состав и данные"));
                inv.setItem(22,item(Material.BARRIER,"§cВыйти из клана","§7Глава должен распустить клан"));
            }
            inv.setItem(26,item(Material.GRAY_DYE,"§7Закрыть"));
        }catch(SQLException ex){p.sendMessage(plugin.col("&cОшибка базы кланов."));return;}
        p.openInventory(inv);
    }
    private ItemStack item(Material m,String name,String... lore){
        ItemStack it=new ItemStack(m);ItemMeta meta=it.getItemMeta();meta.setDisplayName(name);meta.setLore(Arrays.asList(lore));it.setItemMeta(meta);return it;
    }
    @EventHandler public void onMenuClick(InventoryClickEvent e){
        if(!(e.getWhoClicked() instanceof Player p)||!MENU.equals(e.getView().getTitle()))return;
        e.setCancelled(true);if(e.getClickedInventory()!=e.getView().getTopInventory())return;
        switch(e.getRawSlot()){
            case 10 -> p.sendMessage(plugin.col("&eПриглашение: &f/clan add <ник>"));
            case 11 -> p.sendMessage(plugin.col("&eСоздание: &f/clan create <название> <тег>"));
            case 12 -> togglePvp(p);
            case 14 -> home(p);
            case 15 -> accept(p);
            case 16 -> info(p);
            case 22 -> leave(p);
            case 26 -> p.closeInventory();
            default -> {return;}
        }
        if(e.getRawSlot()!=26)openMenu(p);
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
        if(a.length<2){p.sendMessage(plugin.col("&e/clan add <игрок>"));return;}
        Player target=Bukkit.getPlayerExact(a[1]);if(target==null){p.sendMessage(plugin.col("&cИгрок должен быть онлайн."));return;}
        try{long id=ownedClan(p.getUniqueId());if(id==0){p.sendMessage(plugin.col("&cПриглашать может только глава клана."));return;}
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
            if(ownedClan(p.getUniqueId())==id){p.sendMessage(plugin.col("&cГлава должен распустить клан командой /clan disband."));return;}
            try(PreparedStatement ps=db.prepareStatement("DELETE FROM clan_members WHERE uuid=?")){ps.setString(1,p.getUniqueId().toString());ps.executeUpdate();}
        }p.sendMessage(plugin.col("&aТы покинул клан."));}catch(SQLException ex){p.sendMessage(plugin.col("&cОшибка выхода из клана."));}
    }
    private void disband(Player p){
        try{synchronized(db){long id=ownedClan(p.getUniqueId());if(id==0){p.sendMessage(plugin.col("&cРаспустить клан может только глава."));return;}
            try(PreparedStatement m=db.prepareStatement("DELETE FROM clan_members WHERE clan_id=?");PreparedStatement c=db.prepareStatement("DELETE FROM clans WHERE id=?")){m.setLong(1,id);m.executeUpdate();c.setLong(1,id);c.executeUpdate();}
        }p.sendMessage(plugin.col("&cКлан распущен."));}catch(SQLException ex){p.sendMessage(plugin.col("&cНе удалось распустить клан."));}
    }
    private void kick(Player p,String[] a){
        if(a.length<2)return;Player target=Bukkit.getPlayerExact(a[1]);if(target==null){p.sendMessage(plugin.col("&cИгрок должен быть онлайн."));return;}
        try{long id=ownedClan(p.getUniqueId());if(id==0||clanOf(target.getUniqueId())!=id){p.sendMessage(plugin.col("&cНет прав или игрок не в твоём клане."));return;}
            try(PreparedStatement ps=db.prepareStatement("DELETE FROM clan_members WHERE uuid=? AND role='MEMBER'")){ps.setString(1,target.getUniqueId().toString());if(ps.executeUpdate()==0){p.sendMessage(plugin.col("&cНельзя исключить главу."));return;}}
            p.sendMessage(plugin.col("&aИгрок исключён."));target.sendMessage(plugin.col("&cТебя исключили из клана."));
        }catch(SQLException ex){p.sendMessage(plugin.col("&cОшибка базы кланов."));}
    }
    private void info(Player p){
        try{long id=clanOf(p.getUniqueId());if(id==0){p.sendMessage(plugin.col("&7Ты пока без клана. Создай его: /clan create <название> <тег>"));return;}
            try(PreparedStatement ps=db.prepareStatement("SELECT name,tag,owner FROM clans WHERE id=?")){ps.setLong(1,id);try(ResultSet rs=ps.executeQuery()){if(!rs.next())return;p.sendMessage(plugin.col("&b&lКЛАН &8» &f"+rs.getString(1)+" &7["+rs.getString(2)+"]"));p.sendMessage(plugin.col("&7Глава: &f"+Bukkit.getOfflinePlayer(UUID.fromString(rs.getString(3))).getName()));}}
            try(PreparedStatement ps=db.prepareStatement("SELECT COUNT(*) FROM clan_members WHERE clan_id=?")){ps.setLong(1,id);try(ResultSet rs=ps.executeQuery()){if(rs.next())p.sendMessage(plugin.col("&7Участников: &f"+rs.getInt(1)));}}
        }catch(SQLException ex){p.sendMessage(plugin.col("&cНе удалось получить информацию."));}
    }
    private void setHome(Player p){
        try{long id=ownedClan(p.getUniqueId());if(id==0){p.sendMessage(plugin.col("&cКлановый дом может установить только глава."));return;}
            Location l=p.getLocation();try(PreparedStatement ps=db.prepareStatement("UPDATE clans SET home_world=?,home_x=?,home_y=?,home_z=?,home_yaw=?,home_pitch=? WHERE id=?")){
                ps.setString(1,l.getWorld().getName());ps.setDouble(2,l.getX());ps.setDouble(3,l.getY());ps.setDouble(4,l.getZ());ps.setFloat(5,l.getYaw());ps.setFloat(6,l.getPitch());ps.setLong(7,id);ps.executeUpdate();}
            p.sendMessage(plugin.col("&aКлановый дом установлен."));
        }catch(SQLException ex){p.sendMessage(plugin.col("&cНе удалось сохранить клановый дом."));}
    }
    private void home(Player p){
        try{long id=clanOf(p.getUniqueId());if(id==0){p.sendMessage(plugin.col("&cТы не состоишь в клане."));return;}
            try(PreparedStatement ps=db.prepareStatement("SELECT home_world,home_x,home_y,home_z,home_yaw,home_pitch FROM clans WHERE id=?")){
                ps.setLong(1,id);try(ResultSet rs=ps.executeQuery()){if(!rs.next()||rs.getString(1)==null){p.sendMessage(plugin.col("&cГлава ещё не установил клановый дом."));return;}
                    var world=Bukkit.getWorld(rs.getString(1));if(world==null){p.sendMessage(plugin.col("&cМир кланового дома сейчас недоступен."));return;}
                    p.teleport(new Location(world,rs.getDouble(2),rs.getDouble(3),rs.getDouble(4),rs.getFloat(5),rs.getFloat(6)));p.sendMessage(plugin.col("&aТелепортация к клановому дому."));
                }}
        }catch(SQLException ex){p.sendMessage(plugin.col("&cНе удалось найти клановый дом."));}
    }
    private void togglePvp(Player p){
        try{long id=ownedClan(p.getUniqueId());if(id==0){p.sendMessage(plugin.col("&cПереключать PvP может только глава клана."));return;}
            boolean next=!friendlyFire(id);try(PreparedStatement ps=db.prepareStatement("UPDATE clans SET friendly_fire=? WHERE id=?")){ps.setInt(1,next?1:0);ps.setLong(2,id);ps.executeUpdate();}
            p.sendMessage(plugin.col(next?"&cPvP между соклановцами включено.":"&aPvP между соклановцами выключено."));
        }catch(SQLException ex){p.sendMessage(plugin.col("&cНе удалось изменить настройку PvP."));}
    }
    private boolean friendlyFire(long id)throws SQLException{try(PreparedStatement ps=db.prepareStatement("SELECT friendly_fire FROM clans WHERE id=?")){ps.setLong(1,id);try(ResultSet rs=ps.executeQuery()){return rs.next()&&rs.getInt(1)==1;}}}
    @EventHandler public void onClanDamage(EntityDamageByEntityEvent e){
        if(!(e.getEntity() instanceof Player victim))return;
        Player attacker=e.getDamager() instanceof Player direct?direct:e.getDamager() instanceof org.bukkit.entity.Projectile projectile&&projectile.getShooter() instanceof Player shooterPlayer?shooterPlayer:null;
        if(attacker==null)return;
        try{long a=clanOf(attacker.getUniqueId()),v=clanOf(victim.getUniqueId());if(a!=0&&a==v&&!friendlyFire(a))e.setCancelled(true);}
        catch(SQLException ex){plugin.getLogger().warning("Clan PvP check failed: "+ex.getMessage());}
    }
    private long clanOf(UUID u)throws SQLException{try(PreparedStatement ps=db.prepareStatement("SELECT clan_id FROM clan_members WHERE uuid=?")){ps.setString(1,u.toString());try(ResultSet rs=ps.executeQuery()){return rs.next()?rs.getLong(1):0;}}}
    private long ownedClan(UUID u)throws SQLException{try(PreparedStatement ps=db.prepareStatement("SELECT clan_id FROM clan_members WHERE uuid=? AND role='OWNER'")){ps.setString(1,u.toString());try(ResultSet rs=ps.executeQuery()){return rs.next()?rs.getLong(1):0;}}}
    private String clanName(long id)throws SQLException{try(PreparedStatement ps=db.prepareStatement("SELECT name FROM clans WHERE id=?")){ps.setLong(1,id);try(ResultSet rs=ps.executeQuery()){return rs.next()?rs.getString(1):"Клан";}}}
    private void help(Player p){p.sendMessage(plugin.col("&b/clan &7— открыть меню"));p.sendMessage(plugin.col("&b/clan create <название> <тег> &7— создать клан"));p.sendMessage(plugin.col("&b/clan add <игрок> &7— пригласить (глава)"));p.sendMessage(plugin.col("&b/clan accept &7— принять приглашение"));p.sendMessage(plugin.col("&b/clan home &7— клановый дом"));p.sendMessage(plugin.col("&b/clan sethome &7— установить дом (глава)"));p.sendMessage(plugin.col("&b/clan pvp &7— переключить PvP (глава)"));p.sendMessage(plugin.col("&b/clan info, leave, kick, disband"));}
}