package ru.rulexworld.smp;

import org.bukkit.*;
import org.bukkit.command.*;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.*;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.NamespacedKey;
import org.bukkit.event.*;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.enchantment.EnchantItemEvent;
import org.bukkit.event.inventory.*;
import org.bukkit.event.player.*;
import org.bukkit.event.player.PlayerFishEvent;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.BookMeta;
import org.bukkit.inventory.meta.Damageable;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import org.bukkit.inventory.meta.FireworkMeta;
import org.bukkit.plugin.java.JavaPlugin;
import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.OfflinePlayer;
import org.bukkit.scoreboard.*;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;
import java.io.File;
import java.awt.Color;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.sql.*;
import java.util.*;
import java.time.*;
import java.util.concurrent.ConcurrentHashMap;

public final class RulexSMP extends JavaPlugin implements Listener, CommandExecutor {
    private Connection db;
    private final Map<UUID,Long> balances = new ConcurrentHashMap<>();
    private final Map<UUID,Map<String,Integer>> progress = new ConcurrentHashMap<>();
    private final Set<String> claimedQuests = ConcurrentHashMap.newKeySet();
    private final Map<UUID,Integer> shopPages = new ConcurrentHashMap<>();
    private final Map<UUID,String> shopCategories = new ConcurrentHashMap<>();
    private final Map<UUID,Integer> questPages = new ConcurrentHashMap<>();
    private final Map<UUID,Material> pendingShopPrice = new ConcurrentHashMap<>();
    private final Map<UUID,BukkitTask> snowmanTrackers = new ConcurrentHashMap<>();
    private final String[] categories = {"blocks","ores","armor","weapons","tools","food","mob_drops","misc","claims"};
    private BukkitTask sidebarTask;
    private BukkitTask holidayTask;
    private BukkitTask announcementTask;
    private BukkitTask winterFireworkTask;
    private final List<TextDisplay> countdownClocks = new ArrayList<>();
    private final List<TextDisplay> coinHolograms = new ArrayList<>();
    private BukkitTask coinHologramTask;
    private WinterSnowmen winterSnowmen;
    CaseSystem caseSystem;
    ClaimSystem claimSystem;
    AuctionSystem auctionSystem;
    ClanSystem clanSystem;
    PrivilegeSystem privilegeSystem;
    TravelSystem travelSystem;
    NewPlayerProtection newPlayerProtection;
    DuelSystem duelSystem;
    ItemCooldownSystem itemCooldownSystem;
    KitSystem kitSystem;
    BuyerSystem buyerSystem;
    SafeZoneProtection safeZoneProtection;
    EventSystem eventSystem;
    CustomItemSystem customItemSystem;
    private boolean newYearCelebrated = false;
    private boolean spawnInviteSent = false;

    @Override public void onEnable() {
        saveDefaultConfig();
        applyWinterDefaults();
        newYearCelebrated = ZonedDateTime.now(ZoneId.of("Europe/Moscow")).isAfter(newYearTarget());
        prepareQuestHud();
        try { openDatabase(); loadPlayers(); } catch (Exception ex) { getLogger().severe("Database startup failed: "+ex.getMessage()); getServer().getPluginManager().disablePlugin(this); return; }
        getServer().getPluginManager().registerEvents(this,this);
        try { travelSystem = new TravelSystem(this); travelSystem.register(); }
        catch (SQLException ex) { getLogger().severe("Travel system startup failed: " + ex.getMessage()); }
        newPlayerProtection = new NewPlayerProtection(this);
        newPlayerProtection.register();
        duelSystem = new DuelSystem(this);
        duelSystem.register();
        itemCooldownSystem = new ItemCooldownSystem(this);
        itemCooldownSystem.register();
        for (String cmd : List.of("balance","shop","quests","rulesmp","upgrader","cases","spawn","ah","clan","kit","grant","customitem","custompotion","setwarp","warp","fix","tg","killer","ec")) {
            PluginCommand c=getCommand(cmd); if(c!=null)c.setExecutor(this);
        }
        kitSystem = new KitSystem(this);
        if (getCommand("kit") != null) getCommand("kit").setExecutor(kitSystem);
        if (getCommand("free") != null) getCommand("free").setExecutor(kitSystem);
        getServer().getPluginManager().registerEvents(kitSystem, this);
        buyerSystem = new BuyerSystem(this);
        if (getCommand("buyer") != null) getCommand("buyer").setExecutor(buyerSystem);
        getServer().getPluginManager().registerEvents(buyerSystem, this);
        safeZoneProtection = new SafeZoneProtection(this);
        getServer().getPluginManager().registerEvents(safeZoneProtection, this);
        customItemSystem = new CustomItemSystem(this);
        if (getCommand("customitem") != null) getCommand("customitem").setExecutor(customItemSystem);
        if (getCommand("custompotion") != null) getCommand("custompotion").setExecutor(customItemSystem);
        long sidebarTicks=Math.max(20,getConfig().getLong("settings.sidebar-update-ticks",40));
        long updateTicks=Math.max(20,getConfig().getLong("settings.sidebar-update-ticks",40));
        sidebarTask=Bukkit.getScheduler().runTaskTimer(this,()->Bukkit.getOnlinePlayers().forEach(this::updateSidebar),updateTicks,updateTicks);
        startHolidayCountdown();
        startAnnouncements();
        startWinterFireworks();
        loadCountdownClocks();
        loadCoinHolograms();
        caseSystem = new CaseSystem(this);
        caseSystem.start();
        try { claimSystem = new ClaimSystem(this); getServer().getPluginManager().registerEvents(claimSystem, this); }
        catch (SQLException ex) { getLogger().severe("Claim system startup failed: " + ex.getMessage()); }
        try { auctionSystem = new AuctionSystem(this); auctionSystem.register(); }
        catch (SQLException ex) { getLogger().severe("Auction system startup failed: " + ex.getMessage()); }
        try { clanSystem = new ClanSystem(this); getServer().getPluginManager().registerEvents(clanSystem, this); }
        catch (SQLException ex) { getLogger().severe("Clan system startup failed: " + ex.getMessage()); }
        try {
            privilegeSystem = new PrivilegeSystem(this);
            Bukkit.getPluginManager().registerEvents(privilegeSystem, this);
            for (Player online : Bukkit.getOnlinePlayers()) privilegeSystem.applyNameTags(online.getScoreboard());
        } catch (SQLException ex) { getLogger().severe("Privilege system startup failed: " + ex.getMessage()); }
        eventSystem = new EventSystem(this);
        PluginCommand eventCommand = getCommand("ivent");
        if (eventCommand != null) eventCommand.setExecutor(eventSystem);
        else getLogger().severe("Command /ivent is missing from plugin.yml!");
        getServer().getPluginManager().registerEvents(eventSystem, this);
        winterSnowmen = new WinterSnowmen(this);
        winterSnowmen.start();
        if (Bukkit.getPluginManager().getPlugin("PlaceholderAPI") != null) new QuestPlaceholders().register();
        Bukkit.getOnlinePlayers().forEach(this::updateSidebar);
        getLogger().info("RulexSMP enabled.");
    }

    @Override public void onDisable() {
        if(sidebarTask!=null)sidebarTask.cancel();
        if(holidayTask!=null)holidayTask.cancel();
        if(announcementTask!=null)announcementTask.cancel();
        if(winterFireworkTask!=null)winterFireworkTask.cancel();
        if(coinHologramTask!=null)coinHologramTask.cancel();
        if(winterSnowmen!=null)winterSnowmen.stop();
        snowmanTrackers.values().forEach(BukkitTask::cancel);snowmanTrackers.clear();
        if(caseSystem!=null)caseSystem.stop();
        if(claimSystem!=null)claimSystem.close();
        if(db!=null)try{db.close();}catch(SQLException ignored){}
    }

    private void prepareQuestHud() {
        try {
            File betterHud = new File(getDataFolder().getParentFile(), "BetterHud");
            File root = new File(betterHud, "default");
            File assets = new File(root, "assets");
            File images = new File(root, "images");
            File layouts = new File(root, "layouts");
            File huds = new File(root, "huds");
            File texts = new File(root, "texts");
            for (File folder : List.of(assets, images, layouts, huds, texts)) {
                if (!folder.exists() && !folder.mkdirs()) throw new IllegalStateException("Cannot create " + folder);
            }

            writeQuestHudImage(new File(assets, "rulexsmp_quest_panel.png"), "panel", 0);
            String[] iconNames = {"coal", "raw_iron", "diamond", "rotten_flesh", "bone", "iron_ingot", "cod", "barrier", "player_head", "enchanted_book"};
            for (String icon : iconNames) writeQuestHudImage(new File(assets, "rulexsmp_icon_" + icon + ".png"), icon, 0);
            writeQuestHudImage(new File(assets, "rulexsmp_bar_bg.png"), "barbg", 0);
            for (int i = 1; i <= 10; i++) writeQuestHudImage(new File(assets, "rulexsmp_bar_" + (i * 10) + ".png"), "barfill", i);

            StringBuilder imageYaml = new StringBuilder();
            imageYaml.append("rulexsmp_quest_panel:\n  type: single\n  file: rulexsmp_quest_panel.png\n");
            for (String icon : iconNames) imageYaml.append("rulexsmp_icon_").append(icon).append(":\n  type: single\n  file: rulexsmp_icon_").append(icon).append(".png\n");
            imageYaml.append("rulexsmp_bar_bg:\n  type: single\n  file: rulexsmp_bar_bg.png\n");
            for (int i = 1; i <= 10; i++) imageYaml.append("rulexsmp_bar_").append(i * 10).append(":\n  type: single\n  file: rulexsmp_bar_").append(i * 10).append(".png\n");
            Files.writeString(new File(images, "rulexsmp-quest-images.yml").toPath(), imageYaml.toString(), StandardCharsets.UTF_8);

            StringBuilder layout = new StringBuilder();
            layout.append("rulexsmp_quest_card:\n  images:\n    1:\n      name: rulexsmp_quest_panel\n      x: 0\n      y: 0\n");
            String[][] iconConditions = {
                {"coal","minecraft:coal"},{"raw_iron","minecraft:raw_iron"},{"diamond","minecraft:diamond"},
                {"rotten_flesh","minecraft:rotten_flesh"},{"bone","minecraft:bone"},{"iron_ingot","minecraft:iron_ingot"},
                {"cod","minecraft:cod"},{"barrier","minecraft:barrier"},{"player_head","minecraft:player_head"},{"enchanted_book","minecraft:enchanted_book"}
            };
            int slot = 2;
            for (String[] icon : iconConditions) {
                layout.append("    ").append(slot++).append(":\n      name: rulexsmp_icon_").append(icon[0])
                    .append("\n      x: 15\n      y: 27\n      conditions:\n        1:\n          first: \"papi:rulexsmp_material\"\n          second: \"'").append(icon[1]).append("'\"\n          operation: \"==\"\n");
            }
            layout.append("    ").append(slot++).append(":\n      name: rulexsmp_bar_bg\n      x: 104\n      y: 65\n");
            for (int i = 1; i <= 10; i++) {
                int lower = (i - 1) * 10;
                int upper = i * 10;
                layout.append("    ").append(slot++).append(":\n      name: rulexsmp_bar_").append(upper)
                    .append("\n      x: 104\n      y: 65\n      conditions:\n        1:\n          first: \"(number)papi:rulexsmp_percent\"\n          second: ").append(lower).append("\n          operation: \">\"\n        2:\n          first: \"papi:rulexsmp_percent\"\n          second: ").append(upper).append("\n          operation: \"<=\"\n");
            }
            layout.append("  texts:\n    1:\n      name: rulexsmp_quest_font\n      pattern: \"ЗАДАНИЕ\"\n      x: 61\n      y: 14\n      scale: 0.72\n      color: \"#5DEBFF\"\n      align: left\n");
            layout.append("    2:\n      name: rulexsmp_quest_font\n      pattern: \"[papi:rulexsmp_name]\"\n      x: 61\n      y: 31\n      scale: 1.12\n      color: \"#F2FAFF\"\n      align: left\n");
            layout.append("    3:\n      name: rulexsmp_quest_font\n      pattern: \"[papi:rulexsmp_progress] / [papi:rulexsmp_amount]\"\n      x: 61\n      y: 52\n      scale: 0.82\n      color: \"#B9D2E5\"\n      align: left\n");
            layout.append("    4:\n      name: rulexsmp_quest_font\n      pattern: \"НАГРАДА  [papi:rulexsmp_reward] COINS\"\n      x: 153\n      y: 52\n      scale: 0.72\n      color: \"#FFD47A\"\n      align: left\n");
            Files.writeString(new File(layouts, "rulexsmp-quest-layout.yml").toPath(), layout.toString(), StandardCharsets.UTF_8);

            Files.writeString(new File(huds, "rulexsmp-quest-hud.yml").toPath(),
                "rulexsmp_quest_hud:\n  tick: 2\n  layouts:\n    1:\n      name: rulexsmp_quest_card\n      gui:\n        x: 0\n        y: 0\n      pixel:\n        x: 8\n        y: 8\n", StandardCharsets.UTF_8);
            Files.writeString(new File(texts, "rulexsmp-quest-font.yml").toPath(),
                "rulexsmp_quest_font:\n  merge-default-bitmap: true\n  use-unifont: true\n  include: []\n", StandardCharsets.UTF_8);

            File configFile = new File(betterHud, "config.yml");
            org.bukkit.configuration.file.YamlConfiguration bh = org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(configFile);
            List<String> defaults = new ArrayList<>(bh.getStringList("default-hud"));
            defaults.removeIf(name -> name.equalsIgnoreCase("test_hud"));
            if (!defaults.contains("rulexsmp_quest_hud")) defaults.add("rulexsmp_quest_hud");
            bh.set("default-hud", defaults);
            if (!bh.contains("namespace")) bh.set("namespace", "rulexsmp");
            if (!bh.contains("pack-type")) bh.set("pack-type", "zip");
            if (!bh.contains("minecraft-jar-version")) bh.set("minecraft-jar-version", "bukkit");
            if (!bh.contains("load-minecraft-default-textures")) bh.set("load-minecraft-default-textures", true);
            if (!bh.contains("included-minecraft-list")) bh.set("included-minecraft-list", List.of("block", "item"));
            File existingPack = new File(betterHud.getParentFile(), "RULEX_SMP_Challenger_Edition_V4_1.21.11.zip");
            if (existingPack.isFile()) bh.set("merge-other-folders", List.of(existingPack.getName()));
            bh.save(configFile);
            getLogger().info("Prepared the permanent RulexSMP quest card for BetterHud.");
        } catch (Exception ex) {
            getLogger().warning("Could not prepare BetterHud quest card: " + ex.getMessage());
        }
    }

    private void writeQuestHudImage(File file, String kind, int level) throws Exception {
        int width = kind.equals("panel") ? 276 : kind.equals("barbg") ? 146 : kind.equals("barfill") ? Math.max(2, 146 * level / 10) : 32;
        int height = kind.equals("panel") ? 88 : kind.startsWith("bar") ? 7 : 32;
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = image.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        if (kind.equals("panel")) {
            g.setColor(new Color(2, 8, 19, 185));
            g.fill(new RoundRectangle2D.Double(1, 2, width - 2, height - 3, 12, 12));
            g.setPaint(new GradientPaint(0, 0, new Color(14, 31, 53, 246), 0, height, new Color(5, 14, 29, 246)));
            g.fill(new RoundRectangle2D.Double(2, 1, width - 4, height - 4, 10, 10));
            g.setColor(new Color(57, 214, 235, 220));
            g.draw(new RoundRectangle2D.Double(2, 1, width - 5, height - 5, 10, 10));
            g.setColor(new Color(69, 225, 245, 180));
            g.fillRoundRect(8, 9, 3, height - 21, 2, 2);
            g.setColor(new Color(58, 103, 133, 95));
            g.drawLine(18, 15, width - 13, 15);
            g.setColor(new Color(31, 62, 86, 150));
            g.drawLine(58, 57, width - 14, 57);
            g.setColor(new Color(255, 255, 255, 12));
            g.drawLine(15, 5, width - 15, 5);
        } else if (kind.equals("barbg")) {
            g.setColor(new Color(4, 10, 22, 240));
            g.fillRoundRect(0, 0, width, height, 5, 5);
            g.setColor(new Color(59, 91, 116, 220));
            g.drawRoundRect(0, 0, width - 1, height - 1, 5, 5);
        } else if (kind.equals("barfill")) {
            g.setPaint(new GradientPaint(0, 0, new Color(85, 240, 249), width, 0, new Color(32, 167, 219)));
            g.fillRoundRect(0, 0, width, height, 5, 5);
            g.setColor(new Color(218, 255, 255, 180));
            g.drawLine(2, 1, Math.max(2, width - 3), 1);
        } else {
            drawQuestIcon(g, kind);
        }
        g.dispose();
        ImageIO.write(image, "png", file);
    }

    private void drawQuestIcon(Graphics2D g, String kind) {
        String[] pattern = switch (kind) {
            case "coal" -> new String[]{"........","...kk...","..kggk..",".kgdggk.",".kgkgdk.", "..kggk..","...kk...","........"};
            case "raw_iron" -> new String[]{"........","..rrrr..",".rllrrr.",".rllrrr.",".rrllrr.", "..rrrr..","...rr...","........"};
            case "diamond" -> new String[]{"........","...cc...","..cbbc..",".cbbbc..",".cbbbc..","..cbbc..","...cc...","........"};
            case "rotten_flesh" -> new String[]{"........","..ppp..."," .prrp..",".pprrp..",".prppp..","..ppp...","...p....","........"};
            case "bone" -> new String[]{"........","..ww....",".ww.....","..ww....","...ww...","....ww..",".....ww.","........"};
            case "iron_ingot" -> new String[]{"........","..ssss..",".swwwws.",".swwwws.",".swwwws.","..ssss..","........","........"};
            case "cod" -> new String[]{"........","...bb...","..bwwb..",".bwwwbb.",".bwwbb..","..bbb...","...b....","........"};
            case "player_head" -> new String[]{"........","..ssss..",".swwwws.",".swwwws.",".swwwws.","..ssss..","...ss...","........"};
            case "enchanted_book" -> new String[]{"........","..pppp..",".pbbbp..",".pbebp..",".pbbbp..",".ppppp..","...p....","........"};
            default -> new String[]{"........","..rrrr..",".rwwrrr.",".rwwrrr.",".rrrrr..","..rrr...","........","........"};
        };
        java.util.Map<Character,Color> colors = Map.ofEntries(
            Map.entry('k', new Color(22,28,38)), Map.entry('g', new Color(65,75,88)), Map.entry('d', new Color(105,115,128)),
            Map.entry('r', new Color(139,91,67)), Map.entry('l', new Color(185,132,91)), Map.entry('c', new Color(76,226,240)),
            Map.entry('b', new Color(26,107,177)), Map.entry('w', new Color(220,236,241)), Map.entry('s', new Color(164,181,194)),
            Map.entry('p', new Color(137,65,66)), Map.entry('e', new Color(100,190,245))
        );
        for (int y = 0; y < pattern.length; y++) {
            String row = pattern[y];
            for (int x = 0; x < row.length(); x++) {
                char c = row.charAt(x);
                Color color = colors.get(c);
                if (color != null) {
                    g.setColor(color);
                    g.fillRect(2 + x * 4, 2 + y * 4, 4, 4);
                }
            }
        }
        g.setColor(new Color(255,255,255,70));
        g.drawRect(1, 1, 29, 29);
    }

    private void openDatabase() throws Exception {
        if(!getDataFolder().exists()&&!getDataFolder().mkdirs())throw new IllegalStateException("Cannot create plugin folder");
        db=DriverManager.getConnection("jdbc:sqlite:"+new File(getDataFolder(),"rulexsmp.db").getAbsolutePath());
        try(Statement st=db.createStatement()){
            st.executeUpdate("CREATE TABLE IF NOT EXISTS players(uuid TEXT PRIMARY KEY, coins INTEGER NOT NULL DEFAULT 0)");
            st.executeUpdate("CREATE TABLE IF NOT EXISTS quest_progress(uuid TEXT NOT NULL, quest TEXT NOT NULL, amount INTEGER NOT NULL DEFAULT 0, claimed INTEGER NOT NULL DEFAULT 0, PRIMARY KEY(uuid,quest))");
            st.executeUpdate("CREATE TABLE IF NOT EXISTS first_joins(uuid TEXT PRIMARY KEY, joined_at INTEGER NOT NULL)");
            st.executeUpdate("CREATE TABLE IF NOT EXISTS killer_contracts(id INTEGER PRIMARY KEY AUTOINCREMENT, requester_uuid TEXT NOT NULL, requester_name TEXT NOT NULL, target_uuid TEXT NOT NULL, target_name TEXT NOT NULL, reward INTEGER NOT NULL)");
        }
    }
    private void loadPlayers() throws SQLException {
        try(Statement st=db.createStatement();ResultSet rs=st.executeQuery("SELECT uuid,coins FROM players")){while(rs.next())balances.put(UUID.fromString(rs.getString(1)),rs.getLong(2));}
        try(Statement st=db.createStatement();ResultSet rs=st.executeQuery("SELECT uuid,quest,amount,claimed FROM quest_progress")){while(rs.next()){ UUID id=UUID.fromString(rs.getString(1)); progress.computeIfAbsent(id,k->new ConcurrentHashMap<>()).put(rs.getString(2),rs.getInt(3)); if(rs.getInt(4)==1)claimedQuests.add(id+":"+rs.getString(2)); }}
    }
    long balance(UUID id){return balances.getOrDefault(id,(long)getConfig().getInt("settings.starting-coins",0));}
    void setBalance(UUID id,long value){
        long v=Math.max(0,value);
        synchronized(db){
            try(PreparedStatement p=db.prepareStatement("INSERT INTO players(uuid,coins) VALUES(?,?) ON CONFLICT(uuid) DO UPDATE SET coins=excluded.coins")){
                p.setString(1,id.toString());p.setLong(2,v);p.executeUpdate();balances.put(id,v);
            }catch(SQLException e){getLogger().warning("Could not save balance: "+e.getMessage());}
        }
    }
    Connection database(){return db;}
    void cacheBalance(UUID id,long value){balances.put(id,Math.max(0,value));}
    private void addProgress(UUID id,String key,int amount){
        ConfigurationSection q=getConfig().getConfigurationSection("quests."+key); if(q==null||!key.equals(activeQuest(id)))return;
        Map<String,Integer> map=progress.computeIfAbsent(id,k->new ConcurrentHashMap<>());
        int max=q.getInt("amount",1), old=map.getOrDefault(key,0); if(old>=max)return;
        int now=Math.min(max,old+amount); map.put(key,now);
        Bukkit.getScheduler().runTaskAsynchronously(this,()->{try(PreparedStatement p=db.prepareStatement("INSERT INTO quest_progress(uuid,quest,amount,claimed) VALUES(?,?,?,0) ON CONFLICT(uuid,quest) DO UPDATE SET amount=excluded.amount")){p.setString(1,id.toString());p.setString(2,key);p.setInt(3,now);p.executeUpdate();}catch(SQLException e){getLogger().warning("Could not save quest: "+e.getMessage());}});
        Player pl=Bukkit.getPlayer(id);
        if(pl!=null && old<max && now>=max){
            pl.sendMessage(col("&b&lRULEX SMP &8» &aЗадание выполнено: &f"+q.getString("name",key)));
            claimQuest(pl,key);
            String next=activeQuest(id);
            if(next!=null){
                ConfigurationSection nextQuest=getConfig().getConfigurationSection("quests."+next);
                pl.sendMessage(col("&bНовое задание: &f"+nextQuest.getString("name",next)+" &7— прогресс уже отображается в HUD."));
            }else{
                pl.sendMessage(col("&6Ты выполнил все доступные задания! Скоро появятся новые."));
            }
            if(pl.getOpenInventory().getTitle()!=null && ChatColor.stripColor(pl.getOpenInventory().getTitle()).contains("ЗАДАНИЯ")) openQuests(pl);
        }
    }
    private String activeQuest(UUID id){
        ConfigurationSection qs=getConfig().getConfigurationSection("quests");
        if(qs==null)return null;
        for(String key:qs.getKeys(false))if(!claimedQuests.contains(id+":"+key))return key;
        return null;
    }
    String col(String s){return ChatColor.translateAlternateColorCodes('&',s);}
    private ItemStack item(Material m,String name,String... lore){
        ItemStack it=new ItemStack(m);ItemMeta meta=it.getItemMeta();meta.setDisplayName(col(name));
        if(m==Material.BLACK_STAINED_GLASS_PANE && name.trim().isEmpty()) meta.setItemModel(new NamespacedKey("rulexsmp","ui/panel_tile"));
        if(lore.length>0){List<String> l=new ArrayList<>();for(String x:lore)l.add(col(x));meta.setLore(l);}
        it.setItemMeta(meta);return it;
    }
    private void applyWinterDefaults(){
        getConfig().addDefault("holiday.world","world");
        getConfig().addDefault("holiday.use-custom-location",false);
        getConfig().addDefault("holiday.x",0);
        getConfig().addDefault("holiday.y",80);
        getConfig().addDefault("holiday.z",0);
        getConfig().addDefault("snowmen.enabled",true);
        getConfig().addDefault("snowmen.world","world");
        getConfig().addDefault("snowmen.count",14);
        getConfig().addDefault("snowmen.radius",300);
        getConfig().addDefault("snowmen.detection-radius",14.0);
        getConfig().addDefault("snowmen.cooldown-seconds",6);
        getConfig().addDefault("snowmen.gifts-per-cycle",50);
        getConfig().addDefault("snowmen.vip-gifts-per-cycle",70);
        getConfig().addDefault("snowmen.player-cooldown-seconds",600);
        getConfig().addDefault("holiday.fireworks.enabled",true);
        getConfig().addDefault("holiday.fireworks.interval-seconds",240);
        getConfig().addDefault("announcements.enabled",true);
        getConfig().addDefault("announcements.interval-minutes",10);
        getConfig().addDefault("announcements.messages",List.of(
            "&b&lRULEX SMP &8» &fСнеговики разбросаны по миру! Найди их и получи ключи от кейсов. &b/cases",
            "&b&lRULEX SMP &8» &fКлючи бывают четырёх видов: коины, киты, донат-предметы и привилегии. Удачи!",
            "&b&lRULEX SMP &8» &fОткрывай кейсы и забирай награды! Проверить свои ключи: &b/cases",
            "&b&lRULEX SMP &8» &fВыполняй задания, зарабатывай коины и открывай новые возможности. &b/quests",
            "&b&lRULEX SMP &8» &fНужны ресурсы или экипировка? Загляни в магазин. &b/shop",
            "&b&lRULEX SMP &8» &fСоздай собственный клан, зови друзей и играйте вместе! &b/clan",
            "&b&lRULEX SMP &8» &fПродавай ненужные предметы и покупай полезные у игроков. &b/ah",
            "&b&lRULEX SMP &8» &fПроверить свой баланс можно командой &b/balance",
            "&b&lRULEX SMP &8» &fЗащити свою базу приватным блоком из раздела «Приваты». &b/shop",
            "&b&lRULEX SMP &8» &fЕсть идея для сервера? Предложи, что добавить администрации!",
            "&b&lRULEX SMP &8» &fПодписывайся на TikTok RulexSMP: новости, ролики и жизнь сервера. &b@b0dr0dev"
        ));
        List<String> mergedAnnouncements=new ArrayList<>(getConfig().getStringList("announcements.messages"));
        for(String message:List.of(
            "&b&lRULEX SMP &8» &fСнеговики разбросаны по миру! Найди их и получи ключи от кейсов. &b/cases",
            "&b&lRULEX SMP &8» &fКлючи бывают четырёх видов: коины, киты, донат-предметы и привилегии. Удачи!",
            "&b&lRULEX SMP &8» &fОткрывай кейсы и забирай награды! Проверить свои ключи: &b/cases",
            "&b&lRULEX SMP &8» &fСоздай собственный клан, зови друзей и играйте вместе! &b/clan",
            "&b&lRULEX SMP &8» &fПродавай ненужные предметы и покупай полезные у игроков. &b/ah",
            "&b&lRULEX SMP &8» &fЗащити свою базу приватным блоком из раздела «Приваты». &b/shop",
            "&b&lRULEX SMP &8» &fСледи за кейсами: среди наград могут быть особые привилегии!"
        ))if(!mergedAnnouncements.contains(message))mergedAnnouncements.add(message);
        getConfig().set("announcements.messages",mergedAnnouncements);

        getConfig().addDefault("holiday.clocks",new ArrayList<String>());
        getConfig().options().copyDefaults(true);
        saveConfig();
    }

    private void loadCoinHolograms(){
        for(World world:Bukkit.getWorlds())for(Entity entity:new ArrayList<>(world.getEntities()))if(entity instanceof TextDisplay display&&display.getScoreboardTags().contains("rulexsmp_coin_leaderboard"))display.remove();
        coinHolograms.clear();
        for(String raw:getConfig().getStringList("leaderboard.coin-holograms")){
            String[] parts=raw.split(",");if(parts.length!=4)continue;World world=Bukkit.getWorld(parts[0]);if(world==null)continue;
            try{spawnCoinHologram(new Location(world,Double.parseDouble(parts[1]),Double.parseDouble(parts[2]),Double.parseDouble(parts[3])));}catch(NumberFormatException ignored){}
        }
        if(coinHologramTask!=null)coinHologramTask.cancel();
        coinHologramTask=Bukkit.getScheduler().runTaskTimer(this,()->refreshCoinHolograms(),40L,100L);
    }
    private void spawnCoinHologram(Location location){
        TextDisplay display=(TextDisplay)location.getWorld().spawnEntity(location,EntityType.TEXT_DISPLAY);display.addScoreboardTag("rulexsmp_coin_leaderboard");display.setPersistent(true);display.setGravity(false);display.setBillboard(Display.Billboard.CENTER);display.setSeeThrough(true);display.setShadowed(true);display.setAlignment(TextDisplay.TextAlignment.CENTER);coinHolograms.add(display);refreshCoinHolograms();
    }
    private void refreshCoinHolograms(){
        List<Map.Entry<UUID,Long>> list=new ArrayList<>(balances.entrySet());
        list.removeIf(entry->privilegeSystem!=null&&privilegeSystem.id(entry.getKey()).equalsIgnoreCase("owner"));
        list.sort(Map.Entry.<UUID,Long>comparingByValue().reversed());
        StringBuilder out=new StringBuilder("§b§lRULEXSMP §8| §6ТОП МОНЕТ\n§7──────────────\n");
        if(list.isEmpty())out.append("§7Пока нет игроков");
        else for(int i=0;i<Math.min(10,list.size());i++){OfflinePlayer op=Bukkit.getOfflinePlayer(list.get(i).getKey());out.append("§e").append(i+1).append(". §f").append(op.getName()==null?"Игрок":op.getName()).append(" §8— §a").append(list.get(i).getValue()).append(" coins");if(i<Math.min(10,list.size())-1)out.append('\n');}
        for(TextDisplay display:new ArrayList<>(coinHolograms))if(display!=null&&display.isValid())display.text(net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer.legacySection().deserialize(out.toString()));
    }

    private void updateSidebar(Player p){
        Scoreboard board=Bukkit.getScoreboardManager().getNewScoreboard();
        Objective obj=board.registerNewObjective("rulex","dummy",col("&b&lRULEX &f&lSMP"));obj.setDisplaySlot(DisplaySlot.SIDEBAR);
        String timer = newYearCelebrated ? "&aСнеговики ещё месяц!" : holidayTimeText();
        String rank=privilegeSystem==null?"&7Игрок":privilegeSystem.sidebar(p.getUniqueId());
        String holidayTitle = newYearCelebrated ? "&6✦ С НОВЫМ ГОДОМ! ✦" : "&b✦ НОВЫЙ ГОД ✦";
        String holidayLabel = newYearCelebrated ? "&fЗабирай подарки:" : "&fДо праздника:";
        String[] lines={col("&8&m----------------"),col("&fИгрок: &b"+p.getName()),col("&fРанг: "+rank),col("&fБаланс: &a"+balance(p.getUniqueId())+" coins"),col("&7 "),col(holidayTitle),col(holidayLabel),col("&e"+timer),col("&7 "),col("&brulexsmp.myserver.best"),col("&8&m----------------")};
        int score=lines.length;for(String line:lines){String unique=line;while(board.getEntries().contains(unique))unique+="§r";obj.getScore(unique).setScore(score--);}
        if(privilegeSystem!=null)privilegeSystem.applyNameTags(board);
        p.setScoreboard(board);
    }
    private ZonedDateTime newYearTarget(){
        return ZonedDateTime.of(2027,1,1,0,0,0,0,ZoneId.of("Europe/Moscow"));
    }
    private String holidayTimeText(){
        Duration d=Duration.between(ZonedDateTime.now(ZoneId.of("Europe/Moscow")),newYearTarget());
        if(d.isNegative()||d.isZero())return "00:00:00";
        long sec=d.getSeconds();
        return String.format(Locale.ROOT,"%02d:%02d:%02d",sec/3600,(sec%3600)/60,sec%60);
    }
    private void startAnnouncements(){
        if(announcementTask!=null)announcementTask.cancel();
        if(!getConfig().getBoolean("announcements.enabled",true))return;
        long interval=Math.max(1,getConfig().getLong("announcements.interval-minutes",10))*60L*20L;
        announcementTask=Bukkit.getScheduler().runTaskTimer(this,()->{
            List<String> messages=getConfig().getStringList("announcements.messages");
            if(messages.isEmpty())return;
            int index=getConfig().getInt("announcements.next-index",0);
            if(index<0||index>=messages.size())index=0;
            Bukkit.broadcastMessage(col(messages.get(index)));
            getConfig().set("announcements.next-index",(index+1)%messages.size());
            saveConfig();
        },interval,interval);
    }

    private void loadCountdownClocks(){
        removeCountdownDisplays();
        countdownClocks.clear();
        for(String raw:getConfig().getStringList("holiday.clocks")){
            String[] parts=raw.split(",");
            if(parts.length!=4)continue;
            World world=Bukkit.getWorld(parts[0]);
            if(world==null)continue;
            try{
                Location location=new Location(world,Double.parseDouble(parts[1]),Double.parseDouble(parts[2]),Double.parseDouble(parts[3]));
                spawnCountdownClock(location);
            }catch(NumberFormatException ex){getLogger().warning("Invalid holiday clock location: "+raw);}
        }
    }

    private void removeCountdownDisplays(){
        for(World world:Bukkit.getWorlds()){
            for(Entity entity:new ArrayList<>(world.getEntities())){
                if(entity instanceof TextDisplay display){
                    String plain=net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText().serialize(display.text());
                    if(display.getScoreboardTags().contains("rulexsmp_countdown_clock") || plain.contains("До Нового года") || plain.contains("С НАСТУПИВШИМ НОВЫМ")) display.remove();
                }
            }
        }
    }

    private void spawnCountdownClock(Location location){
        TextDisplay display=(TextDisplay)location.getWorld().spawnEntity(location,EntityType.TEXT_DISPLAY);
        display.addScoreboardTag("rulexsmp_countdown_clock");
        display.setPersistent(true);
        display.setGravity(false);
        display.setBillboard(Display.Billboard.CENTER);
        display.setSeeThrough(true);
        display.setShadowed(true);
        display.setAlignment(TextDisplay.TextAlignment.CENTER);
        display.setText(col(holidayDisplayText()));
        countdownClocks.add(display);
    }

    private String holidayDisplayText() {
        return newYearCelebrated
                ? "&6&lС НАСТУПИВШИМ НОВЫМ 2027 ГОДОМ!\n&fСнеговики дарят подарки ещё &e1 месяц!"
                : "&b&lRULEXSMP\n&fДо Нового года: &e" + holidayTimeText();
    }

    private void startWinterFireworks() {
        if (!getConfig().getBoolean("holiday.fireworks.enabled", true)) return;
        long interval = Math.max(60, getConfig().getLong("holiday.fireworks.interval-seconds", 240)) * 20L;
        winterFireworkTask = Bukkit.getScheduler().runTaskTimer(this, () -> {
            World world = Bukkit.getWorld(getConfig().getString("holiday.world", "world"));
            if (world == null) return;
            Location tree = world.getSpawnLocation();
            if (getConfig().getBoolean("holiday.use-custom-location", false)) {
                tree = new Location(world, getConfig().getDouble("holiday.x", 0),
                        getConfig().getDouble("holiday.y", 80), getConfig().getDouble("holiday.z", 0));
            }
            launchWinterFirework(world, tree.clone().add(3, 0, 2));
            launchWinterFirework(world, tree.clone().add(-3, 0, -2));
            for (Player player : Bukkit.getOnlinePlayers()) {
                if (player.getWorld().equals(world)) {
                    launchWinterFirework(world, player.getLocation().clone().add(2, 0, 2));
                }
            }
        }, interval, interval);
    }

    private void launchWinterFirework(World world, Location location) {
        Firework firework = (Firework) world.spawnEntity(location, EntityType.FIREWORK_ROCKET);
        FireworkMeta meta = firework.getFireworkMeta();
        meta.addEffect(FireworkEffect.builder()
                .withColor(org.bukkit.Color.AQUA, org.bukkit.Color.FUCHSIA, org.bukkit.Color.WHITE)
                .withFade(org.bukkit.Color.YELLOW)
                .with(FireworkEffect.Type.BALL)
                .trail(true).flicker(true).build());
        meta.setPower(1);
        firework.setFireworkMeta(meta);
    }

    private void startHolidayCountdown(){
        holidayTask=Bukkit.getScheduler().runTaskTimer(this,()->{
            ZonedDateTime now=ZonedDateTime.now(ZoneId.of("Europe/Moscow"));
            long seconds=Duration.between(now,newYearTarget()).getSeconds();
            for(TextDisplay display:new ArrayList<>(countdownClocks)){
                if(display==null||!display.isValid())continue;
                display.setText(col("&b&lRULEXSMP\n&fДо Нового года: &e"+holidayTimeText()));
            }
            for(Player p:Bukkit.getOnlinePlayers()){
                updateSidebar(p);
                if(seconds<=60 && seconds>0 && !spawnInviteSent){
                    net.kyori.adventure.text.Component msg=net.kyori.adventure.text.Component.text("✦ До Нового года меньше минуты! ").color(net.kyori.adventure.text.format.NamedTextColor.GOLD)
                      .append(net.kyori.adventure.text.Component.text("[ТЕЛЕПОРТИРОВАТЬСЯ НА СПАВН]").color(net.kyori.adventure.text.format.NamedTextColor.GREEN).decorate(net.kyori.adventure.text.format.TextDecoration.BOLD).clickEvent(net.kyori.adventure.text.event.ClickEvent.runCommand("/spawn")));
                    p.sendMessage(msg);
                }
            }
            if(seconds<=60 && seconds>0)spawnInviteSent=true;
            if(seconds<=0 && !newYearCelebrated){
                newYearCelebrated=true;
                Bukkit.broadcastMessage(col("&6&l✦ С НОВЫМ 2027 ГОДОМ, RULEXSMP! ✦"));
                World w=Bukkit.getWorld(getConfig().getString("holiday.world","world"));
                if(w==null)w=Bukkit.getWorlds().get(0);
                Location center=w.getSpawnLocation();
                if(getConfig().getBoolean("holiday.use-custom-location",false)){
                    center=new Location(w,getConfig().getDouble("holiday.x",0),getConfig().getDouble("holiday.y",80),getConfig().getDouble("holiday.z",0));
                }
                for(int i=0;i<8;i++){
                    Location at=center.clone().add((Math.random()-0.5)*18,0,(Math.random()-0.5)*18);
                    Firework fw=(Firework)w.spawnEntity(at,EntityType.FIREWORK_ROCKET);
                    FireworkMeta fm=fw.getFireworkMeta();
                    fm.addEffect(FireworkEffect.builder().withColor(org.bukkit.Color.AQUA,org.bukkit.Color.FUCHSIA,org.bukkit.Color.YELLOW).withFade(org.bukkit.Color.WHITE).with(FireworkEffect.Type.BALL_LARGE).trail(true).flicker(true).build());
                    fm.setPower(1+i%2);fw.setFireworkMeta(fm);
                }
                w.playSound(center,Sound.UI_TOAST_CHALLENGE_COMPLETE,1f,1f);
                w.spawnParticle(Particle.FIREWORK,center.clone().add(0,3,0),120,5,4,5,0.08);
            }
        },1L,20L);
    }
    @Override public boolean onCommand(CommandSender sender,Command command,String label,String[] args){
        String c=command.getName().toLowerCase(Locale.ROOT);
        if(c.equals("rulesmp")){if(!(sender instanceof Player p)||!p.hasPermission("rulexsmp.admin")){sender.sendMessage(col("&cНет прав."));return true;}if(caseSystem!=null&&caseSystem.handleAdmin(p,args))return true;return admin(p,args);}
        if(c.equals("grant")){
            if(sender instanceof Player actor && !actor.isOp() && (privilegeSystem==null || !privilegeSystem.id(actor.getUniqueId()).equalsIgnoreCase("owner"))){
                sender.sendMessage(col("&cКоманда доступна только Owner."));return true;
            }
            if(args.length!=2){sender.sendMessage(col("&e/grant <ник> <vip|media|tiktoker|silver|bronze|gold|owner>"));return true;}
            String rank=args[1].toLowerCase(Locale.ROOT);
            if(!Set.of("vip","media","tiktoker","silver","bronze","gold","owner").contains(rank)){sender.sendMessage(col("&cНеизвестная привилегия."));return true;}
            OfflinePlayer target=Bukkit.getOfflinePlayer(args[0]);
            if(!target.isOnline()&&!target.hasPlayedBefore()){sender.sendMessage(col("&cИгрок не найден."));return true;}
            try{boolean ok=privilegeSystem!=null&&privilegeSystem.give(target.getUniqueId(),rank);sender.sendMessage(col(ok?"&aПривилегия "+rank+" выдана игроку "+args[0]+".":"&cНе удалось выдать привилегию."));}
            catch(SQLException ex){sender.sendMessage(col("&cОшибка сохранения привилегии."));}
            return true;
        }
        if(c.equals("killer")){
            if(!(sender instanceof Player p)){sender.sendMessage("Only players can use this command.");return true;}
            if(args.length!=2){p.sendMessage(col("&eИспользование: /killer <ник> <сумма>"));return true;}
            Player target=Bukkit.getPlayerExact(args[0]);
            if(target==null){p.sendMessage(col("&cЦель должна быть онлайн, чтобы оформить заказ."));return true;}
            if(target.getUniqueId().equals(p.getUniqueId())){p.sendMessage(col("&cНельзя выбрать самого себя."));return true;}
            long reward;
            try{reward=Long.parseLong(args[1]);if(reward<=0||reward>1_000_000_000L)throw new NumberFormatException();}
            catch(NumberFormatException ex){p.sendMessage(col("&cУкажи сумму от 1 до 1 000 000 000 coins."));return true;}
            if(balance(p.getUniqueId())<reward){p.sendMessage(col("&cНедостаточно coins. Твой баланс: "+balance(p.getUniqueId())));return true;}
            synchronized(db){
                try(PreparedStatement ps=db.prepareStatement("INSERT INTO killer_contracts(requester_uuid,requester_name,target_uuid,target_name,reward) VALUES(?,?,?,?,?)")){
                    ps.setString(1,p.getUniqueId().toString());ps.setString(2,p.getName());ps.setString(3,target.getUniqueId().toString());ps.setString(4,target.getName());ps.setLong(5,reward);ps.executeUpdate();
                    setBalance(p.getUniqueId(),balance(p.getUniqueId())-reward);
                }catch(SQLException ex){getLogger().warning("Could not create killer contract: "+ex.getMessage());p.sendMessage(col("&cНе удалось создать заказ. Деньги не списаны."));return true;}
            }
            Bukkit.broadcastMessage(col("&c☠ &fИгрок &e"+p.getName()+" &fзаказал устранение игрока &e"+target.getName()+" &fза &6"+reward+" coins&f!"));
            p.sendMessage(col("&aЗаказ создан. Награда зарезервирована до убийства цели."));
            return true;
        }
        if(c.equals("rank")){
            if(!sender.hasPermission("rulexsmp.admin")){sender.sendMessage(col("&cНет прав."));return true;}
            if(args.length!=2){sender.sendMessage(col("&e/rank <ник> <id_ранга>"));return true;}
            if(privilegeSystem==null){sender.sendMessage(col("&cСистема рангов недоступна."));return true;}
            OfflinePlayer target=Bukkit.getOfflinePlayer(args[0]);
            if(!target.isOnline()&&!target.hasPlayedBefore()){sender.sendMessage(col("&cИгрок не найден."));return true;}
            try{boolean ok=privilegeSystem.give(target.getUniqueId(),args[1].toLowerCase(Locale.ROOT));sender.sendMessage(col(ok?"&aРанг "+args[1]+" выдан игроку "+args[0]+".":"&cТакого ранга нет."));}
            catch(SQLException ex){sender.sendMessage(col("&cНе удалось сохранить ранг."));}
            return true;
        }
        if(c.equals("clan")){if(!(sender instanceof Player p)){sender.sendMessage("Only players can use this command.");return true;}if(clanSystem!=null)clanSystem.handle(p,args);else p.sendMessage(col("&cСистема кланов временно недоступна."));return true;}
        if(c.equals("cases")){if(!(sender instanceof Player p)){sender.sendMessage("Only players can use this command.");return true;}caseSystem.openCases(p);return true;}
        if(c.equals("buyer")){if(!(sender instanceof Player p)){sender.sendMessage("Only players can use this command.");return true;}if(buyerSystem!=null)buyerSystem.onCommand(sender,command,label,args);return true;}
        if(c.equals("ivent")){if(eventSystem!=null)eventSystem.onCommand(sender,command,label,args);return true;}
        if(c.equals("snowmannear")){if(!(sender instanceof Player p)){sender.sendMessage("Команда доступна игроку.");return true;}showNearestSnowman(p);return true;}
        if(!(sender instanceof Player p)){sender.sendMessage("Only players can use this command.");return true;}
        switch(c){
            case "ec" -> p.openInventory(p.getEnderChest());
            case "spawn" -> {
                World spawnWorld = Bukkit.getWorld(getConfig().getString("settings.spawn-world", "world"));
                if (spawnWorld == null) spawnWorld = Bukkit.getWorlds().isEmpty() ? null : Bukkit.getWorlds().get(0);
                if (spawnWorld == null) {
                    p.sendMessage(col("&cМир спавна недоступен. Сообщи администрации."));
                } else {
                    Location target = spawnWorld.getSpawnLocation();
                    p.teleportAsync(target).thenAccept(ok -> Bukkit.getScheduler().runTask(this, () -> {
                        if (p.isOnline()) p.sendMessage(col(ok ? "&b✦ &aТы телепортирован на спавн RulexSMP!" : "&cНе удалось телепортироваться на спавн."));
                    }));
                }
            }
            case "balance" -> p.sendMessage(col("&b&lRULEX SMP &8» &fБаланс: &a"+balance(p.getUniqueId())+" coins"));
            case "setwarp" -> {
                if(args.length!=1){p.sendMessage(col("&eИспользование: /setwarp <название>"));break;}
                String key=args[0].toLowerCase(Locale.ROOT);
                if(!key.matches("[a-z0-9_-]{2,24}")){p.sendMessage(col("&cНазвание: 2-24 символа, латиница/цифры/_/-."));break;}
                Location at=p.getLocation(); String path="warps."+key;
                getConfig().set(path+".world",at.getWorld().getName());
                getConfig().set(path+".x",at.getX());getConfig().set(path+".y",at.getY());getConfig().set(path+".z",at.getZ());
                getConfig().set(path+".yaw",at.getYaw());getConfig().set(path+".pitch",at.getPitch());
                saveConfig();p.sendMessage(col("&aВарп &f"+key+"&a установлен."));
            }
            case "warp" -> {
                if(args.length!=1){p.sendMessage(col("&eИспользование: /warp <название>"));break;}
                String path="warps."+args[0].toLowerCase(Locale.ROOT);
                World w=Bukkit.getWorld(getConfig().getString(path+".world",""));
                if(w==null||!getConfig().contains(path+".x")){p.sendMessage(col("&cВарп не найден."));break;}
                Location at=new Location(w,getConfig().getDouble(path+".x"),getConfig().getDouble(path+".y"),getConfig().getDouble(path+".z"),(float)getConfig().getDouble(path+".yaw"),(float)getConfig().getDouble(path+".pitch"));
                p.teleportAsync(at).thenAccept(ok->Bukkit.getScheduler().runTask(this,()->{if(p.isOnline())p.sendMessage(col(ok?"&aТелепортация на варп выполнена.":"&cНе удалось телепортироваться."));}));
            }
            case "fix" -> {
                if(args.length>0&&args[0].equalsIgnoreCase("all")){
                    int fixed=0;
                    for(ItemStack item:p.getInventory().getStorageContents())if(repairItem(item))fixed++;
                    for(ItemStack item:p.getInventory().getArmorContents())if(repairItem(item))fixed++;
                    if(repairItem(p.getInventory().getItemInOffHand()))fixed++;
                    p.sendMessage(col("&aПочинено предметов: &f"+fixed));
                }else if(repairItem(p.getInventory().getItemInMainHand()))p.sendMessage(col("&aПредмет в руке починен."));
                else p.sendMessage(col("&cВ руке нет повреждённого ремонтируемого предмета."));
            }
            case "tg" -> {
                ItemStack book=new ItemStack(Material.WRITTEN_BOOK);
                BookMeta meta=(BookMeta)book.getItemMeta();
                meta.setTitle("RulexSMP — Telegram");meta.setAuthor("RulexSMP");
                meta.addPages(Component.text("RULEXSMP • TELEGRAM\n\n")
                    .append(Component.text("Наш Telegram-канал: @rulexsmp\n",net.kyori.adventure.text.format.NamedTextColor.AQUA))
                    .append(Component.text("Нажми сюда, чтобы открыть канал.",net.kyori.adventure.text.format.NamedTextColor.GREEN)
                    .clickEvent(ClickEvent.openUrl("https://t.me/rulexsmp"))));
                book.setItemMeta(meta);p.openBook(book);
            }
            case "ah" -> {
                if (auctionSystem != null) auctionSystem.handleCommand(p, args);
                else p.sendMessage(col("&cАукцион временно недоступен. Проверь консоль сервера."));
            }
            case "shop" -> openShop(p,"armor");

            case "quests" -> {if(args.length>0&&args[0].equalsIgnoreCase("top"))showTop(p);else openQuests(p);}
            case "upgrader" -> openUpgrader(p);
        }return true;
    }

    private boolean repairItem(ItemStack item){
        if(item==null||item.getType().isAir()||!(item.getItemMeta() instanceof Damageable damageable))return false;
        if(damageable.getDamage()<=0)return false;
        damageable.setDamage(0);item.setItemMeta((ItemMeta)damageable);return true;
    }

    @EventHandler(priority=EventPriority.HIGHEST,ignoreCancelled=true)
    public void onOwnerCoinsCommand(PlayerCommandPreprocessEvent event){
        String[] parts=event.getMessage().trim().split("\\s+");
        if(parts.length<2||!parts[0].equalsIgnoreCase("/give")||!parts[1].equalsIgnoreCase("coins"))return;
        event.setCancelled(true);
        Player p=event.getPlayer();
        if(privilegeSystem==null||!privilegeSystem.id(p.getUniqueId()).equalsIgnoreCase("owner")){
            p.sendMessage(col("&cКоманда доступна только Owner."));return;
        }
        if(parts.length!=4){p.sendMessage(col("&e/give coins <ник> <количество>"));return;}
        OfflinePlayer target=Bukkit.getOfflinePlayer(parts[2]);
        if(!target.isOnline()&&!target.hasPlayedBefore()){p.sendMessage(col("&cИгрок не найден."));return;}
        try{
            long amount=Long.parseLong(parts[3]);
            if(amount<=0)throw new NumberFormatException();
            setBalance(target.getUniqueId(),balance(target.getUniqueId())+amount);
            p.sendMessage(col("&aВыдано &f"+amount+" coins &aигроку &f"+parts[2]+"."));
            if(target.isOnline())target.getPlayer().sendMessage(col("&aТебе начислено &f"+amount+" coins&a."));
        }catch(NumberFormatException ex){p.sendMessage(col("&cКоличество должно быть положительным целым числом."));}
    }

    private void openQuests(Player p){
        List<String> keys=new ArrayList<>(questKeys());int pages=Math.max(1,(keys.size()+15)/16);
        int page=Math.max(0,Math.min(questPages.getOrDefault(p.getUniqueId(),0),pages-1));questPages.put(p.getUniqueId(),page);
        Inventory inv=Bukkit.createInventory(null,54,col("&0✦ RULEX SMP &8/ &bЗАДАНИЯ"));
        for(int i=0;i<54;i++)inv.setItem(i,item(Material.BLACK_STAINED_GLASS_PANE," "));
        inv.setItem(4,item(Material.WRITABLE_BOOK,"&b&lRULEX QUESTS","&8━━━━━━━━━━━━","&7Выполняй цели по порядку.","&7Всего заданий: &f"+keys.size(),"&7Страница: &f"+(page+1)+"&7/&f"+pages,"&7Баланс: &a"+balance(p.getUniqueId())+" coins"));
        String active=activeQuest(p.getUniqueId());int from=page*16,to=Math.min(keys.size(),from+16),slot=10;
        for(int index=from;index<to;index++){
            String key=keys.get(index);ConfigurationSection q=getConfig().getConfigurationSection("quests."+key);
            boolean claimed=claimedQuests.contains(p.getUniqueId()+":"+key);int need=Math.max(1,q.getInt("amount",1));
            int have=progress.getOrDefault(p.getUniqueId(),Map.of()).getOrDefault(key,0);
            boolean unlocked=key.equals(active),done=unlocked&&have>=need;
            Material icon=claimed?Material.LIME_DYE:unlocked?(done?Material.EMERALD:Material.PAPER):Material.GRAY_DYE;
            String state=claimed?"&aПолучено":done?"&eВыполнено":unlocked?"&bАктивно":"&8Закрыто — выполни предыдущее";
            inv.setItem(slot,item(icon,(claimed?"&a":unlocked?"&b":"&8")+q.getString("name",key),"&7Прогресс: &f"+(unlocked?have:claimed?need:0)+"/"+need,"&7Награда: &6"+q.getLong("reward")+" coins",state,"&0quest:"+key));slot+=2;
        }
        inv.setItem(45,item(Material.ARROW,"&b← Предыдущие задания","&0quest_prev"));
        inv.setItem(49,item(Material.PLAYER_HEAD,"&bТвой баланс","&a"+balance(p.getUniqueId())+" coins"));
        inv.setItem(53,item(Material.ARROW,"&bСледующие задания →","&0quest_next"));
        p.openInventory(inv);
    }
    private void openUpgrader(Player p){
        Inventory inv=Bukkit.createInventory(null,27,col("&0✦ RULEX SMP &8/ &bUPGRADER"));
        for(int i=0;i<9;i++)inv.setItem(i,item(Material.BLACK_STAINED_GLASS_PANE," "));
        for(int i=18;i<27;i++)inv.setItem(i,item(Material.BLACK_STAINED_GLASS_PANE," "));
        inv.setItem(4,item(Material.NETHER_STAR,"&b&lUPGRADER","&8━━━━━━━━━━━━","&7Гарантированное улучшение предметов.","&7Баланс: &a"+balance(p.getUniqueId())+" coins"));
        inv.setItem(10,item(Material.ENCHANTED_BOOK,"&bОстрота +1","&7Для мечей и топоров","&7Цена: &6"+getConfig().getLong("upgrader.enchantments.sharpness.price",250)+" coins","&aГарантированное улучшение","&0upgrade:sharpness"));
        inv.setItem(13,item(Material.ENCHANTED_BOOK,"&bПрочность +1","&7Для предметов с прочностью","&7Цена: &6"+getConfig().getLong("upgrader.enchantments.unbreaking.price",200)+" coins","&aГарантированное улучшение","&0upgrade:unbreaking"));
        inv.setItem(16,item(Material.ENCHANTED_BOOK,"&bЭффективность +1","&7Для инструментов","&7Цена: &6"+getConfig().getLong("upgrader.enchantments.efficiency.price",250)+" coins","&aГарантированное улучшение","&0upgrade:efficiency"));
        inv.setItem(22,item(Material.BARRIER,"&cЗакрыть"));
        p.openInventory(inv);
    }
    private void applyUpgrade(Player p,String key){
        ItemStack held=p.getInventory().getItemInMainHand();
        if(held.getType().isAir()){p.sendMessage(col("&cВозьми предмет в основную руку."));return;}
        Enchantment enchant=Enchantment.getByKey(NamespacedKey.minecraft(key));
        if(enchant==null||!enchant.canEnchantItem(held)){p.sendMessage(col("&cЭто зачарование не подходит предмету в руке."));return;}
        int current=held.getEnchantmentLevel(enchant);
        if(current>=enchant.getMaxLevel()){p.sendMessage(col("&eНа предмете уже максимальный уровень этого зачарования."));return;}
        long price=getConfig().getLong("upgrader.enchantments."+key+".price",250);
        if(balance(p.getUniqueId())<price){p.sendMessage(col("&cНедостаточно coins. Нужно: "+price));return;}
        setBalance(p.getUniqueId(),balance(p.getUniqueId())-price);
        held.addUnsafeEnchantment(enchant,current+1);
        p.getInventory().setItemInMainHand(held);
        p.sendMessage(col("&aГотово! &f"+pretty(key)+" &aулучшено до уровня "+(current+1)+"."));
        p.playSound(p.getLocation(),Sound.BLOCK_ENCHANTMENT_TABLE_USE,0.8f,1.2f);
        openUpgrader(p);
    }
    private void openShop(Player p,String category){
        if(!Arrays.asList(categories).contains(category))category=categories[0];
        if (category.equals("claims") && claimSystem == null) {
            p.sendMessage(col("&cМагазин приватов не загрузился. Проверь ошибку Claim system startup failed в консоли."));
            return;
        }
        shopCategories.put(p.getUniqueId(),category);
        int page=shopPages.getOrDefault(p.getUniqueId(),0);
        List<Material> entries=shopMaterials(category);
        int pages=Math.max(1,(entries.size()+27)/28);
        page=Math.max(0,Math.min(page,pages-1));shopPages.put(p.getUniqueId(),page);
        Inventory inv=Bukkit.createInventory(null,54,col("&0✦ RULEX SMP &8/ &bМАГАЗИН"));
        for(int slot=0;slot<54;slot++)inv.setItem(slot,item(Material.BLACK_STAINED_GLASS_PANE," "));
        inv.setItem(4,item(Material.NETHER_STAR,"&b&lRULEX MARKET","&8━━━━━━━━━━━━━━━━","&7Предметов в каталоге: &f"+entries.size(),"&7Баланс: &a"+balance(p.getUniqueId())+" coins","&7Страница: &f"+(page+1)+"&7/&f"+pages));
        for(int k=0;k<categories.length-1;k++){
            boolean selected=categories[k].equals(category);
            Material icon=switch(categories[k]){
                case "blocks"->Material.BRICKS;case "ores"->Material.DIAMOND;case "armor"->Material.DIAMOND_CHESTPLATE;case "weapons"->Material.DIAMOND_SWORD;
                case "tools"->Material.DIAMOND_PICKAXE;case "food"->Material.GOLDEN_CARROT;case "mob_drops"->Material.ROTTEN_FLESH;case "claims"->Material.IRON_BLOCK;default->Material.ENDER_PEARL;
            };
            inv.setItem(45+k,item(selected?Material.LIGHT_BLUE_STAINED_GLASS_PANE:icon,(selected?"&b&l◆ ":"&7")+categoryName(categories[k]),"&8Нажми, чтобы открыть"));
        }
        inv.setItem(44,item(category.equals("claims")?Material.LIGHT_BLUE_STAINED_GLASS_PANE:Material.IRON_BLOCK,(category.equals("claims")?"&b&l◆ ":"&7")+"Приваты","&8Нажми, чтобы открыть"));
        int from=page*28,to=Math.min(entries.size(),from+28),slot=10;
        for(int k=from;k<to;k++){while(slot%9==0||slot%9==8)slot++;Material m=entries.get(k);
            if(category.equals("claims") && claimSystem!=null){
                inv.setItem(slot,item(m,"&f&lПриват: "+pretty(m.name().toLowerCase(Locale.ROOT)),"&8━━━━━━━━━━━━","&7Радиус: &b"+claimSystem.radius(m)+" блоков","&7Цена: &6"+claimSystem.price(m)+" coins","&a▶ Нажми, чтобы купить","&8━━━━━━━━━━━━","&0claim_buy:"+m.name().toLowerCase(Locale.ROOT)));
            } else {
                long price=shopPrice(m);
                inv.setItem(slot,item(m,"&f&l"+pretty(m.name().toLowerCase(Locale.ROOT)),"&8━━━━━━━━━━━━","&7Цена: &b&l"+price+" coins","&aЛКМ — купить","&eПКМ — изменить цену (Owner)","&8━━━━━━━━━━━━","&0buy:"+m.name().toLowerCase(Locale.ROOT)));
            }
            slot++;
        }
        inv.setItem(0,item(Material.ARROW,"&b← Назад","&7Предыдущая страница","&0shop_prev"));
        inv.setItem(8,item(Material.ARROW,"&bВперёд →","&7Следующая страница","&0shop_next"));
        inv.setItem(53,item(Material.BARRIER,"&cЗакрыть магазин"));p.openInventory(inv);
    }
    private List<Material> shopMaterials(String category){
        if (category.equals("claims")) {
            return claimSystem == null ? new ArrayList<>() : claimSystem.materials();
        }
        List<Material> result=new ArrayList<>();
        for(Material m:Material.values()){if(!m.isItem()||m.isAir()||isBlockedShopItem(m))continue;String n=m.name();
            boolean match=switch(category){
                case "claims"->claimSystem!=null&&claimSystem.materials().contains(m);
                case "blocks"->m.isBlock()&&!isOre(n)&&!isEquipment(n)&&!isFood(n);
                case "ores"->isOre(n);
                case "armor"->n.endsWith("_HELMET")||n.endsWith("_CHESTPLATE")||n.endsWith("_LEGGINGS")||n.endsWith("_BOOTS")||n.equals("ELYTRA")||n.equals("SHIELD");
                case "weapons"->n.endsWith("_SWORD")||n.equals("BOW")||n.equals("CROSSBOW")||n.equals("TRIDENT")||n.equals("MACE")||n.equals("ARROW")||n.equals("SPECTRAL_ARROW")||n.equals("TIPPED_ARROW");
                case "tools"->n.endsWith("_PICKAXE")||n.endsWith("_AXE")||n.endsWith("_SHOVEL")||n.endsWith("_HOE")||n.equals("SHEARS")||n.equals("FISHING_ROD")||n.equals("FLINT_AND_STEEL")||n.equals("COMPASS")||n.equals("CLOCK")||n.equals("SPYGLASS");
                case "food"->isFood(n);
                case "mob_drops"->n.contains("ROTTEN_FLESH")||n.contains("BONE")||n.contains("STRING")||n.contains("GUNPOWDER")||n.contains("ENDER_PEARL")||n.contains("SLIME_BALL")||n.contains("BLAZE_ROD")||n.contains("GHAST_TEAR")||n.contains("PHANTOM_MEMBRANE")||n.contains("PRISMARINE_SHARD")||n.contains("SHULKER_SHELL");
                default->!m.isBlock()&&!isOre(n)&&!isEquipment(n)&&!isFood(n);
            };if(match)result.add(m);
        }result.sort(Comparator.comparing(Material::name));return result;
    }
    private boolean isBlockedShopItem(Material m){String n=m.name();return n.contains("COMMAND_BLOCK")||n.equals("BEDROCK")||n.equals("BARRIER")||n.equals("STRUCTURE_VOID")||n.equals("JIGSAW")||n.equals("STRUCTURE_BLOCK")||n.equals("LIGHT")||n.equals("DEBUG_STICK")||n.equals("KNOWLEDGE_BOOK")||n.equals("SPAWNER")||n.equals("END_PORTAL_FRAME")||n.equals("REINFORCED_DEEPSLATE")||n.equals("PLAYER_HEAD")||n.equals("PLAYER_WALL_HEAD")||n.equals("VAULT")||n.equals("TRIAL_SPAWNER");}
    private boolean isOre(String n){return n.contains("ORE")||n.startsWith("RAW_")||n.endsWith("_INGOT")||n.endsWith("_NUGGET")||n.equals("DIAMOND")||n.equals("EMERALD")||n.equals("LAPIS_LAZULI")||n.equals("QUARTZ")||n.equals("AMETHYST_SHARD");}
    private boolean isFood(String n){return n.equals("APPLE")||n.contains("GOLDEN_APPLE")||n.equals("BREAD")||n.equals("COOKIE")||n.equals("CAKE")||n.equals("PUMPKIN_PIE")||n.endsWith("_MEAT")||n.endsWith("_CHOP")||n.endsWith("_FISH")||n.equals("COD")||n.equals("SALMON")||n.equals("TROPICAL_FISH")||n.equals("PUFFERFISH")||n.equals("CARROT")||n.equals("GOLDEN_CARROT")||n.equals("POTATO")||n.equals("BAKED_POTATO")||n.equals("BEETROOT")||n.equals("BEETROOT_SOUP")||n.equals("MUSHROOM_STEW")||n.equals("RABBIT_STEW")||n.equals("MELON_SLICE")||n.equals("SWEET_BERRIES")||n.equals("GLOW_BERRIES")||n.equals("CHORUS_FRUIT")||n.equals("HONEY_BOTTLE")||n.equals("MILK_BUCKET")||n.equals("ROTTEN_FLESH");}
    private boolean isEquipment(String n){return n.endsWith("_HELMET")||n.endsWith("_CHESTPLATE")||n.endsWith("_LEGGINGS")||n.endsWith("_BOOTS")||n.endsWith("_SWORD")||n.endsWith("_PICKAXE")||n.endsWith("_AXE")||n.endsWith("_SHOVEL")||n.endsWith("_HOE");}
    private long shopPrice(Material m){String n=m.name();String key=n.toLowerCase(Locale.ROOT);if(getConfig().contains("shop.custom."+key))return Math.max(0,getConfig().getLong("shop.custom."+key));ConfigurationSection configured=getConfig().getConfigurationSection("shop");if(configured!=null)for(String cat:configured.getKeys(false))if(configured.isConfigurationSection(cat)&&configured.getConfigurationSection(cat).contains(key))return Math.max(0,configured.getLong(cat+"."+key));long base=80;if(n.contains("NETHERITE")||n.contains("ELYTRA")||n.contains("TOTEM"))base=12000;else if(n.contains("DIAMOND")||n.contains("ANCIENT_DEBRIS")||n.contains("TRIDENT")||n.contains("MACE"))base=2500;else if(n.contains("GOLD")||n.contains("EMERALD")||n.contains("ENDER"))base=900;else if(n.contains("IRON")||n.contains("COPPER")||n.contains("LAPIS"))base=350;else if(n.contains("WOOD")||n.contains("STONE")||n.contains("DIRT")||n.contains("SAND"))base=25;if(n.contains("ENCHANTED")||n.contains("TOTEM")||n.contains("HEART_OF_THE_SEA"))base*=3;return base;}
    private String categoryName(String s){return switch(s){case "blocks"->"Блоки";case "ores"->"Руды";case "armor"->"Броня";case "weapons"->"Оружие";case "tools"->"Инструменты";case "food"->"Еда";case "mob_drops"->"Дроп";case "claims"->"Приваты";default->"Разное";};}
    private String pretty(String s){String[] a=s.split("_");StringJoiner j=new StringJoiner(" ");for(String x:a)j.add(Character.toUpperCase(x.charAt(0))+x.substring(1));return j.toString();}
    @EventHandler public void onShopPriceChat(AsyncPlayerChatEvent event){
        Material material=pendingShopPrice.remove(event.getPlayer().getUniqueId());
        if(material==null)return;
        event.setCancelled(true);
        String message=event.getMessage().trim();
        Bukkit.getScheduler().runTask(this,()->{
            Player player=event.getPlayer();
            if(message.equalsIgnoreCase("cancel")){player.sendMessage(col("&7Изменение цены отменено."));return;}
            try{
                long price=Long.parseLong(message);
                if(price<0||price>1_000_000_000L)throw new NumberFormatException();
                String key=material.name().toLowerCase(Locale.ROOT),found=null;
                ConfigurationSection section=getConfig().getConfigurationSection("shop");
                if(section!=null)for(String cat:section.getKeys(false))if(section.isConfigurationSection(cat)&&section.getConfigurationSection(cat).contains(key))found="shop."+cat+"."+key;
                if(found==null)found="shop.custom."+key;
                getConfig().set(found,price);saveConfig();
                player.sendMessage(col("&aЦена "+pretty(key)+" изменена на "+price+" coins."));
                openShop(player,shopCategories.getOrDefault(player.getUniqueId(),"armor"));
            }catch(NumberFormatException ex){player.sendMessage(col("&cВведи целое число от 0 до 1 000 000 000. Повтори ПКМ по предмету."));}
        });
    }

    private Location nearestSnowman(Player player){
        List<String> locations=getConfig().getStringList("snowmen.spawned");
        Location nearest=null;double best=Double.MAX_VALUE;
        for(String raw:locations){String[] part=raw.split(",");
            if(part.length<4||!part[0].equalsIgnoreCase(player.getWorld().getName()))continue;
            try{Location at=new Location(player.getWorld(),Double.parseDouble(part[1])+0.5,Double.parseDouble(part[2])+1,Double.parseDouble(part[3])+0.5);double d=player.getLocation().distanceSquared(at);if(d<best){best=d;nearest=at;}}catch(NumberFormatException ignored){}
        }return nearest;
    }
    private void showNearestSnowman(Player player){
        UUID id=player.getUniqueId();BukkitTask old=snowmanTrackers.remove(id);
        if(old!=null){old.cancel();player.sendActionBar(Component.text(""));player.sendMessage(col("&7Указатель выключен."));return;}
        if(nearestSnowman(player)==null){player.sendMessage(col("&cВ этом мире не найдено снеговиков."));return;}
        player.sendMessage(col("&b❄ Указатель включён. Повтори &f/snowmannear &bдля отключения."));
        BukkitTask task=Bukkit.getScheduler().runTaskTimer(this,()->{
            if(!player.isOnline()){BukkitTask t=snowmanTrackers.remove(id);if(t!=null)t.cancel();return;}
            Location target=nearestSnowman(player);if(target==null){player.sendActionBar(Component.text("❄ Снеговик не найден"));BukkitTask t=snowmanTrackers.remove(id);if(t!=null)t.cancel();return;}
            Vector d=target.toVector().subtract(player.getLocation().toVector()).setY(0);double distance=d.length();
            if(distance<1.5){player.sendActionBar(Component.text("❄ Снеговик совсем рядом!"));return;}
            double yaw=Math.toDegrees(Math.atan2(-d.getX(),d.getZ()));double relative=(yaw-player.getLocation().getYaw()+360.0)%360.0;
            String[] arrows={"⬆","⬈","➡","⬊","⬇","⬋","⬅","⬉"};int index=Math.floorMod((int)Math.round(relative/45.0),8);
            player.sendActionBar(Component.text("❄ "+arrows[index]+"  СНЕГОВИК  •  "+Math.round(distance)+" блоков"));
        },0L,2L);snowmanTrackers.put(id,task);
    }

    @EventHandler public void onClick(InventoryClickEvent e){
        if(!(e.getWhoClicked() instanceof Player p))return;String title=ChatColor.stripColor(e.getView().getTitle());if(title==null||!title.contains("RULEX SMP"))return;
        e.setCancelled(true);ItemStack it=e.getCurrentItem();if(it==null||!it.hasItemMeta())return;List<String> lore=it.getItemMeta().getLore();
        if(lore!=null)for(String l:lore){String clean=ChatColor.stripColor(l);if(clean.startsWith("quest:")){claimQuest(p,clean.substring(6));openQuests(p);return;}if(clean.startsWith("upgrade:")){applyUpgrade(p,clean.substring(8));return;}if(clean.startsWith("buy:")){Material selected=Material.matchMaterial(clean.substring(4).toUpperCase(Locale.ROOT));boolean owner=p.isOp()||(privilegeSystem!=null&&privilegeSystem.id(p.getUniqueId()).equalsIgnoreCase("owner"));if(e.isRightClick()&&owner&&selected!=null){pendingShopPrice.put(p.getUniqueId(),selected);p.closeInventory();p.sendMessage(col("&eВведи новую цену для &f"+pretty(selected.name().toLowerCase(Locale.ROOT))+"&e в чат (0–1 000 000 000). Напиши &ccancel&e для отмены."));return;}if(e.isLeftClick())buy(p,clean.substring(4));return;}if(clean.startsWith("claim_buy:")){if(claimSystem!=null){Material m=Material.matchMaterial(clean.substring(10).toUpperCase(Locale.ROOT));if(m!=null)claimSystem.buyClaimBlock(p,m);openShop(p,"claims");}return;}
            if(clean.equals("shop_prev")){shopPages.merge(p.getUniqueId(),-1,Integer::sum);openShop(p,shopCategories.getOrDefault(p.getUniqueId(),categories[0]));return;}
            if(clean.equals("quest_prev")){questPages.merge(p.getUniqueId(),-1,Integer::sum);openQuests(p);return;}if(clean.equals("quest_next")){questPages.merge(p.getUniqueId(),1,Integer::sum);openQuests(p);return;}
            if(clean.equals("shop_next")){shopPages.merge(p.getUniqueId(),1,Integer::sum);openShop(p,shopCategories.getOrDefault(p.getUniqueId(),categories[0]));return;}}
        if(title.toUpperCase(Locale.ROOT).contains("МАГАЗИН")&&e.getRawSlot()==44){shopPages.put(p.getUniqueId(),0);openShop(p,"claims");return;}
        if(title.toUpperCase(Locale.ROOT).contains("МАГАЗИН")&&e.getRawSlot()>=45&&e.getRawSlot()<45+categories.length-1){shopPages.put(p.getUniqueId(),0);openShop(p,categories[e.getRawSlot()-45]);return;}
        if(e.getRawSlot()==53)p.closeInventory();
    }
    private void claimQuest(Player p,String key){
        ConfigurationSection q=getConfig().getConfigurationSection("quests."+key);if(q==null)return;
        if(!key.equals(activeQuest(p.getUniqueId()))){p.sendMessage(col("&cЭто задание пока закрыто."));return;}
        int have=progress.getOrDefault(p.getUniqueId(),Map.of()).getOrDefault(key,0);
        if(have<q.getInt("amount",1)){p.sendMessage(col("&cЗадание ещё не выполнено."));return;}
        String marker=p.getUniqueId()+":"+key;if(claimedQuests.contains(marker)){p.sendMessage(col("&cНаграда уже получена."));return;}
        claimedQuests.add(marker);
        try(PreparedStatement ps=db.prepareStatement("INSERT INTO quest_progress(uuid,quest,amount,claimed) VALUES(?,?,?,1) ON CONFLICT(uuid,quest) DO UPDATE SET amount=excluded.amount,claimed=1")){
            ps.setString(1,p.getUniqueId().toString());ps.setString(2,key);ps.setInt(3,have);ps.executeUpdate();
        }catch(SQLException ex){getLogger().severe("Quest claim save failed: "+ex.getMessage());claimedQuests.remove(marker);p.sendMessage(col("&cНе удалось сохранить награду."));return;}
        long reward=q.getLong("reward");setBalance(p.getUniqueId(),balance(p.getUniqueId())+reward);p.sendMessage(col("&aПолучено "+reward+" coins!"));
    }
    private void buy(Player p,String key){Material mat=Material.matchMaterial(key.toUpperCase(Locale.ROOT));if(mat==null||!mat.isItem()||isBlockedShopItem(mat))return;long price=shopPrice(mat);if(balance(p.getUniqueId())<price){p.sendMessage(col("&cНедостаточно coins. Нужно: "+price));return;}if(p.getInventory().firstEmpty()==-1){p.sendMessage(col("&cИнвентарь заполнен."));return;}setBalance(p.getUniqueId(),balance(p.getUniqueId())-price);p.getInventory().addItem(new ItemStack(mat));p.sendMessage(col("&aПокупка успешна: &f"+pretty(key)+" &7за &6"+price+" coins"));p.playSound(p.getLocation(),Sound.ENTITY_EXPERIENCE_ORB_PICKUP,0.7f,1.3f);}
    private boolean admin(Player p,String[] a){
        if(a.length==0){p.sendMessage(col("&b/rulesmp give <ник> <coins>"));p.sendMessage(col("&b/rulesmp set <ник> <coins>"));p.sendMessage(col("&b/rulesmp clock create|remove"));p.sendMessage(col("&b/rulesmp reload"));return true;}
        if(a[0].equalsIgnoreCase("clock")){
            if(a.length<2){p.sendMessage(col("&eИспользование: /rulesmp clock create или /rulesmp clock remove"));return true;}
            if(a[1].equalsIgnoreCase("create")){
                Location at=p.getLocation().clone().add(0,1.5,0);
                String raw=at.getWorld().getName()+","+at.getX()+","+at.getY()+","+at.getZ();
                List<String> clocks=new ArrayList<>(getConfig().getStringList("holiday.clocks"));
                clocks.add(raw);getConfig().set("holiday.clocks",clocks);saveConfig();
                spawnCountdownClock(at);
                p.sendMessage(col("&aЧасы обратного отсчёта установлены в этой точке."));
            }else if(a[1].equalsIgnoreCase("remove")){
                removeCountdownDisplays();
                countdownClocks.clear();getConfig().set("holiday.clocks",new ArrayList<String>());saveConfig();
                p.sendMessage(col("&aВсе часы обратного отсчёта удалены."));
            }else p.sendMessage(col("&cИспользуй create или remove."));
            return true;
        }
        if(a[0].equalsIgnoreCase("hologram")){
            if(a.length<2){p.sendMessage(col("&e/rulesmp hologram create coins | remove"));return true;}
            if(a[1].equalsIgnoreCase("create") && a.length>=3 && a[2].equalsIgnoreCase("coins")){
                Location at=p.getLocation().clone().add(0,2.2,0);
                List<String> locations=new ArrayList<>(getConfig().getStringList("leaderboard.coin-holograms"));
                locations.add(at.getWorld().getName()+","+at.getX()+","+at.getY()+","+at.getZ());
                getConfig().set("leaderboard.coin-holograms",locations);saveConfig();
                spawnCoinHologram(at);p.sendMessage(col("&aГолограмма топа монет установлена."));return true;
            }
            if(a[1].equalsIgnoreCase("remove")){
                for(World world:Bukkit.getWorlds())for(Entity entity:new ArrayList<>(world.getEntities()))if(entity instanceof TextDisplay display&&display.getScoreboardTags().contains("rulexsmp_coin_leaderboard"))display.remove();
                coinHolograms.clear();getConfig().set("leaderboard.coin-holograms",new ArrayList<String>());saveConfig();p.sendMessage(col("&aГолограммы топа монет удалены."));return true;
            }
            p.sendMessage(col("&e/rulesmp hologram create coins | remove"));return true;
        }
        if(a[0].equalsIgnoreCase("privilege")){
            if(privilegeSystem==null){p.sendMessage(col("&cСистема привилегий недоступна."));return true;}
            if(a.length>=6&&a[1].equalsIgnoreCase("create")){
                boolean ok=privilegeSystem.create(a[2].toLowerCase(Locale.ROOT),a[3].replace('_',' '),a[4].replace('_',' '),a[5].replace('_',' '));
                p.sendMessage(col(ok ? "&aПривилегия создана." : "&cНекорректный ID."));
                return true;
            }
            if(a.length>=4&&a[1].equalsIgnoreCase("give")){
                OfflinePlayer target=a[2].equalsIgnoreCase("me")?p:Bukkit.getOfflinePlayer(a[2]);
                if(!target.isOnline()&&!target.hasPlayedBefore()){p.sendMessage(col("&cИгрок не найден."));return true;}
                try{boolean ok=privilegeSystem.give(target.getUniqueId(),a[3].toLowerCase(Locale.ROOT));p.sendMessage(col(ok ? "&aПривилегия выдана игроку "+a[2] : "&cТакой привилегии нет."));}
                catch(SQLException ex){p.sendMessage(col("&cНе удалось сохранить привилегию."));}
                return true;
            }
            p.sendMessage(col("&e/rulesmp privilege create <id> <название_с_подчёркиваниями> <префикс> <текст_sidebar>"));
            p.sendMessage(col("&e/rulesmp privilege give <ник|me> <id>"));
            return true;
        }
        if(a[0].equalsIgnoreCase("reload")){reloadConfig();p.sendMessage(col("&aКонфиг RulexSMP перезагружен."));return true;}
        if(a.length<3){p.sendMessage(col("&cНедостаточно аргументов."));return true;}
        Player target=a[1].equalsIgnoreCase("me")?p:Bukkit.getPlayerExact(a[1]);if(target==null){p.sendMessage(col("&cИгрок должен быть онлайн. Для выдачи монет офлайн-игроку он должен быть в сети."));return true;}
        try{long n=Long.parseLong(a[2]);if(n<0)throw new NumberFormatException();if(a[0].equalsIgnoreCase("set"))setBalance(target.getUniqueId(),n);else if(a[0].equalsIgnoreCase("give"))setBalance(target.getUniqueId(),balance(target.getUniqueId())+n);else return true;p.sendMessage(col("&aБаланс "+target.getName()+" обновлён."));}catch(NumberFormatException ex){p.sendMessage(col("&cУкажи корректное неотрицательное число."));}return true;
    }
    private void showTop(Player p){
        List<Map.Entry<UUID,Long>> list=new ArrayList<>(balances.entrySet());list.sort(Map.Entry.<UUID,Long>comparingByValue().reversed());p.sendMessage(col("&b&lRULEX SMP &8» &fТоп балансов"));
        for(int i=0;i<Math.min(10,list.size());i++){OfflinePlayer op=Bukkit.getOfflinePlayer(list.get(i).getKey());p.sendMessage(col("&7"+(i+1)+". &f"+(op.getName()==null?"Unknown":op.getName())+" &8— &a"+list.get(i).getValue()+" coins"));}
    }

    private final class QuestPlaceholders extends PlaceholderExpansion {
        @Override public String getIdentifier() { return "rulexsmp"; }
        @Override public String getAuthor() { return "B0DR0DEV"; }
        @Override public String getVersion() { return RulexSMP.this.getDescription().getVersion(); }
        @Override public boolean persist() { return true; }
        @Override public String onRequest(OfflinePlayer offline, String params) {
            if (offline == null || offline.getUniqueId() == null) return "";
            UUID id = offline.getUniqueId();
            String key = activeQuest(id);
            if (key == null) return switch (params.toLowerCase(Locale.ROOT)) {
                case "name" -> "Все задания выполнены";
                case "progress" -> "0";
                case "amount" -> "0";
                case "reward" -> "0";
                case "material" -> "minecraft:barrier";
                case "percent" -> "100";
                default -> null;
            };
            ConfigurationSection q = getConfig().getConfigurationSection("quests." + key);
            if (q == null) return "";
            int need = Math.max(1, q.getInt("amount", 1));
            int have = Math.min(need, progress.getOrDefault(id, Map.of()).getOrDefault(key, 0));
            return switch (params.toLowerCase(Locale.ROOT)) {
                case "name" -> q.getString("name", key);
                case "progress" -> Integer.toString(have);
                case "amount" -> Integer.toString(need);
                case "reward" -> Long.toString(q.getLong("reward"));
                case "material" -> "minecraft:" + q.getString("display-material", q.getString("material", "paper").toLowerCase(Locale.ROOT)).toLowerCase(Locale.ROOT);
                case "percent" -> Integer.toString((int) Math.round((double) have * 100.0 / need));
                default -> null;
            };
        }
    }

    private Set<String> questKeys(){ConfigurationSection qs=getConfig().getConfigurationSection("quests");return qs==null?Collections.emptySet():qs.getKeys(false);}
    @EventHandler public void onBreak(BlockBreakEvent e){
        if(claimSystem!=null && claimSystem.handleBreak(e))return;
        Material m=e.getBlock().getType();
        for(String q:questKeys()){
            ConfigurationSection section=getConfig().getConfigurationSection("quests."+q);
            if(!"mine".equalsIgnoreCase(section.getString("type")))continue;
            String target=section.getString("material","");
            boolean match=target.equalsIgnoreCase(m.name());
            if("COAL_ORE".equalsIgnoreCase(target))match=match||m==Material.DEEPSLATE_COAL_ORE;
            if(match)addProgress(e.getPlayer().getUniqueId(),q,1);
        }
    }
    @EventHandler public void onKill(EntityDeathEvent e){Player p=e.getEntity().getKiller();if(p==null)return;String type=e.getEntity().getType().name();for(String q:questKeys()){ConfigurationSection s=getConfig().getConfigurationSection("quests."+q);if("kill".equalsIgnoreCase(s.getString("type"))&&s.getString("entity","").equalsIgnoreCase(type))addProgress(p.getUniqueId(),q,1);}}
    @EventHandler public void onCraft(CraftItemEvent e){if(!(e.getWhoClicked() instanceof Player p))return;String mat=e.getRecipe().getResult().getType().name();for(String q:questKeys()){ConfigurationSection s=getConfig().getConfigurationSection("quests."+q);if("craft".equalsIgnoreCase(s.getString("type"))&&s.getString("material","").equalsIgnoreCase(mat))addProgress(p.getUniqueId(),q,e.isShiftClick()?(e.getCurrentItem()==null?1:e.getCurrentItem().getAmount()):1);}}
    @EventHandler public void onFish(PlayerFishEvent e){if(e.getState()!=PlayerFishEvent.State.CAUGHT_FISH||!(e.getCaught() instanceof Item item))return;String mat=item.getItemStack().getType().name();for(String q:questKeys()){ConfigurationSection s=getConfig().getConfigurationSection("quests."+q);if("fish".equalsIgnoreCase(s.getString("type"))&&s.getString("material","").equalsIgnoreCase(mat))addProgress(e.getPlayer().getUniqueId(),q,item.getItemStack().getAmount());}}
    @EventHandler public void onPlayerKill(PlayerDeathEvent e){Player killer=e.getEntity().getKiller();if(killer==null)return;for(String q:questKeys()){ConfigurationSection s=getConfig().getConfigurationSection("quests."+q);if("player_kill".equalsIgnoreCase(s.getString("type")))addProgress(killer.getUniqueId(),q,1);}}
    @EventHandler public void onKillerContract(PlayerDeathEvent e){
        Player killer=e.getEntity().getKiller();
        if(killer==null||killer.getUniqueId().equals(e.getEntity().getUniqueId()))return;
        List<String> completed=new ArrayList<>();
        synchronized(db){
            try(PreparedStatement ps=db.prepareStatement("SELECT id,requester_uuid,requester_name,target_name,reward FROM killer_contracts WHERE target_uuid=?")){
                ps.setString(1,e.getEntity().getUniqueId().toString());
                try(ResultSet rs=ps.executeQuery()){
                    while(rs.next()){
                        long id=rs.getLong("id"),reward=rs.getLong("reward");
                        UUID requester=UUID.fromString(rs.getString("requester_uuid"));
                        setBalance(killer.getUniqueId(),balance(killer.getUniqueId())+reward);
                        completed.add(id+"|"+rs.getString("requester_name")+"|"+rs.getString("target_name")+"|"+reward);
                    }
                }
            }catch(SQLException ex){getLogger().warning("Could not process killer contracts: "+ex.getMessage());return;}
            for(String row:completed){
                try(PreparedStatement ps=db.prepareStatement("DELETE FROM killer_contracts WHERE id=?")){
                    ps.setLong(1,Long.parseLong(row.substring(0,row.indexOf('|'))));ps.executeUpdate();
                }catch(SQLException ex){getLogger().warning("Could not close killer contract: "+ex.getMessage());}
            }
        }
        for(String row:completed){
            String[] parts=row.split("\\|",4);
            killer.sendMessage(col("&a☠ Ты выполнил заказ на &f"+parts[2]+"&a и получил &6"+parts[3]+" coins&a!"));
            Bukkit.broadcastMessage(col("&6☠ &e"+killer.getName()+" &fвыполнил заказ на &e"+parts[2]+"&f и получил награду."));
        }
    }
    @EventHandler public void onEnchant(EnchantItemEvent e){Player p=e.getEnchanter();for(String q:questKeys()){ConfigurationSection s=getConfig().getConfigurationSection("quests."+q);if("enchant".equalsIgnoreCase(s.getString("type")))addProgress(p.getUniqueId(),q,1);}}
    void updatePlayerPresentation(Player p){updateSidebar(p);}
    @EventHandler public void onJoin(PlayerJoinEvent e){
        Player p=e.getPlayer(); boolean first=false;
        synchronized(db){
            try(PreparedStatement ps=db.prepareStatement("INSERT OR IGNORE INTO first_joins(uuid,joined_at) VALUES(?,?)")){
                ps.setString(1,p.getUniqueId().toString());ps.setLong(2,System.currentTimeMillis());first=ps.executeUpdate()==1;
            }catch(SQLException ex){getLogger().warning("First join record failed: "+ex.getMessage());}
        }
        if(first) Bukkit.getScheduler().runTaskLater(this,()->{
            if(!p.isOnline())return;
            p.sendMessage(col("&b&m━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━"));
            p.sendMessage(col("&b&l✦ ДОБРО ПОЖАЛОВАТЬ НА RULEXSMP! ✦"));
            p.sendMessage(col("&fПривет, &b"+p.getName()+"&f! Рады видеть тебя на сервере."));
            p.sendMessage(col("&7Полезные команды:"));
            p.sendMessage(col("&e/spawn &7— вернуться на спавн"));
            p.sendMessage(col("&e/shop &7— магазин за коины"));
            p.sendMessage(col("&e/quests &7— задания и бесплатные коины"));
            p.sendMessage(col("&e/cases &7— открыть кейсы по ключам"));
            p.sendMessage(col("&e/clan &7— создать клан или вступить"));
            p.sendMessage(col("&e/ah &7— аукцион игроков"));
            p.sendMessage(col("&b❄ &fИщи снеговиков: они дарят ключи от разных кейсов!"));
            p.sendMessage(col("&aВыполняй задания и заглядывай к снеговикам за наградами."));
            p.sendMessage(col("&b&m━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━"));
        },40L);
        Bukkit.getScheduler().runTaskLater(this,()->{if(p.isOnline())updateSidebar(p);},20L);
    }
    @EventHandler public void onQuit(PlayerQuitEvent e){ /* HUD lifecycle is managed by BetterHud. */ }
}
