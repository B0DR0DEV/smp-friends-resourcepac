package ru.rulexworld.smp;

import org.bukkit.*;
import org.bukkit.boss.*;
import org.bukkit.command.*;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.*;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.NamespacedKey;
import org.bukkit.event.*;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.inventory.*;
import org.bukkit.event.player.*;
import org.bukkit.event.player.PlayerFishEvent;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scoreboard.*;
import org.bukkit.scheduler.BukkitTask;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import java.io.File;
import java.sql.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public final class RulexSMP extends JavaPlugin implements Listener, CommandExecutor {
    private Connection db;
    private final Map<UUID,Long> balances = new ConcurrentHashMap<>();
    private final Map<UUID,Map<String,Integer>> progress = new ConcurrentHashMap<>();
    private final Set<String> claimedQuests = ConcurrentHashMap.newKeySet();
    private final Map<UUID,Integer> shopPages = new ConcurrentHashMap<>();
    private final String[] categories = {"armor","weapons","pickaxes","misc"};
    private BukkitTask sidebarTask; private final Map<UUID,BossBar> questBars = new ConcurrentHashMap<>();

    @Override public void onEnable() {
        saveDefaultConfig();
        try { openDatabase(); loadPlayers(); } catch (Exception ex) { getLogger().severe("Database startup failed: "+ex.getMessage()); getServer().getPluginManager().disablePlugin(this); return; }
        getServer().getPluginManager().registerEvents(this,this);
        for (String cmd : List.of("balance","shop","quests","rulesmp","upgrader","idea")) {
            PluginCommand c=getCommand(cmd); if(c!=null)c.setExecutor(this);
        }
        long s=Math.max(20,getConfig().getLong("settings.sidebar-update-ticks",40));
        sidebarTask=Bukkit.getScheduler().runTaskTimer(this,()->Bukkit.getOnlinePlayers().forEach(this::updateSidebar),20,s);
        startAnnouncements();
        Bukkit.getOnlinePlayers().forEach(this::showQuestBar);
        getLogger().info("RulexSMP enabled.");
    }

    @Override public void onDisable() {
        if(sidebarTask!=null)sidebarTask.cancel(); questBars.values().forEach(BossBar::removeAll);
        if(db!=null)try{db.close();}catch(SQLException ignored){}
    }

    private void openDatabase() throws Exception {
        if(!getDataFolder().exists()&&!getDataFolder().mkdirs())throw new IllegalStateException("Cannot create plugin folder");
        db=DriverManager.getConnection("jdbc:sqlite:"+new File(getDataFolder(),"rulexsmp.db").getAbsolutePath());
        try(Statement st=db.createStatement()){
            st.executeUpdate("CREATE TABLE IF NOT EXISTS players(uuid TEXT PRIMARY KEY, coins INTEGER NOT NULL DEFAULT 0)");
            st.executeUpdate("CREATE TABLE IF NOT EXISTS quest_progress(uuid TEXT NOT NULL, quest TEXT NOT NULL, amount INTEGER NOT NULL DEFAULT 0, claimed INTEGER NOT NULL DEFAULT 0, PRIMARY KEY(uuid,quest))");
            st.executeUpdate("CREATE TABLE IF NOT EXISTS ideas(id INTEGER PRIMARY KEY AUTOINCREMENT, uuid TEXT NOT NULL, player_name TEXT NOT NULL, idea TEXT NOT NULL, created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP)");
        }
    }
    private void loadPlayers() throws SQLException {
        try(Statement st=db.createStatement();ResultSet rs=st.executeQuery("SELECT uuid,coins FROM players")){while(rs.next())balances.put(UUID.fromString(rs.getString(1)),rs.getLong(2));}
        try(Statement st=db.createStatement();ResultSet rs=st.executeQuery("SELECT uuid,quest,amount,claimed FROM quest_progress")){while(rs.next()){ UUID id=UUID.fromString(rs.getString(1)); progress.computeIfAbsent(id,k->new ConcurrentHashMap<>()).put(rs.getString(2),rs.getInt(3)); if(rs.getInt(4)==1)claimedQuests.add(id+":"+rs.getString(2)); }}
    }
    private long balance(UUID id){return balances.getOrDefault(id,(long)getConfig().getInt("settings.starting-coins",0));}
    private void setBalance(UUID id,long value){
        long v=Math.max(0,value); balances.put(id,v);
        Bukkit.getScheduler().runTaskAsynchronously(this,()->{try(PreparedStatement p=db.prepareStatement("INSERT INTO players(uuid,coins) VALUES(?,?) ON CONFLICT(uuid) DO UPDATE SET coins=excluded.coins")){p.setString(1,id.toString());p.setLong(2,v);p.executeUpdate();}catch(SQLException e){getLogger().warning("Could not save balance: "+e.getMessage());}});
    }
    private void addProgress(UUID id,String key,int amount){
        ConfigurationSection q=getConfig().getConfigurationSection("quests."+key); if(q==null||!key.equals(activeQuest(id)))return;
        Map<String,Integer> map=progress.computeIfAbsent(id,k->new ConcurrentHashMap<>());
        int max=q.getInt("amount",1), old=map.getOrDefault(key,0); if(old>=max)return;
        int now=Math.min(max,old+amount); map.put(key,now);
        Bukkit.getScheduler().runTaskAsynchronously(this,()->{try(PreparedStatement p=db.prepareStatement("INSERT INTO quest_progress(uuid,quest,amount,claimed) VALUES(?,?,?,0) ON CONFLICT(uuid,quest) DO UPDATE SET amount=excluded.amount")){p.setString(1,id.toString());p.setString(2,key);p.setInt(3,now);p.executeUpdate();}catch(SQLException e){getLogger().warning("Could not save quest: "+e.getMessage());}});
        Player pl=Bukkit.getPlayer(id);if(pl!=null){showQuestBar(pl);if(old<max&&now>=max)pl.sendMessage(col("&b&lRULEX SMP &8» &aЗадание выполнено: &f"+q.getString("name",key)+" &7— открой /quests, чтобы забрать награду."));}
    }
    private String activeQuest(UUID id){
        ConfigurationSection qs=getConfig().getConfigurationSection("quests");
        if(qs==null)return null;
        for(String key:qs.getKeys(false))if(!claimedQuests.contains(id+":"+key))return key;
        return null;
    }
    private void showQuestBar(Player p){
        UUID id=p.getUniqueId();
        BossBar bar=questBars.computeIfAbsent(id,k->Bukkit.createBossBar("",BarColor.BLUE,BarStyle.SOLID));
        String key=activeQuest(id);
        if(key==null){bar.setTitle(col("&aВсе задания выполнены!"));bar.setProgress(1.0);bar.addPlayer(p);return;}
        ConfigurationSection q=getConfig().getConfigurationSection("quests."+key);
        int need=Math.max(1,q.getInt("amount",1));
        int have=progress.getOrDefault(id,Map.of()).getOrDefault(key,0);
        bar.setTitle(col("&bЗАДАНИЕ &8» &f"+q.getString("name",key)+" &7"+have+"/"+need));
        bar.setProgress(Math.max(0,Math.min(1,(double)have/need)));bar.addPlayer(p);
    }
    private String col(String s){return ChatColor.translateAlternateColorCodes('&',s);}
    private ItemStack item(Material m,String name,String... lore){
        ItemStack it=new ItemStack(m);ItemMeta meta=it.getItemMeta();meta.setDisplayName(col(name));
        if(lore.length>0){List<String> l=new ArrayList<>();for(String x:lore)l.add(col(x));meta.setLore(l);}
        it.setItemMeta(meta);return it;
    }
    private void updateSidebar(Player p){
        Scoreboard board=Bukkit.getScoreboardManager().getNewScoreboard();
        Objective obj=board.registerNewObjective("rulex","dummy",col("&b&lRULEX &f&lSMP"));obj.setDisplaySlot(DisplaySlot.SIDEBAR);
        String[] lines={col("&8&m----------------"),col("&fИгрок: &b"+p.getName()),col("&fБаланс: &a"+balance(p.getUniqueId())+" coins"),col("&7 "),col("&bplay.rulexworld.ru"),col("&8&m----------------")};
        int score=lines.length;for(String line:lines){String unique=line;while(board.getEntries().contains(unique))unique+="§r";obj.getScore(unique).setScore(score--);}
        p.setScoreboard(board);
    }
    private void updateActionbar(Player p){
        ConfigurationSection qs=getConfig().getConfigurationSection("quests");if(qs==null)return;
        List<String> keys=new ArrayList<>(qs.getKeys(false));if(keys.isEmpty())return;
        int idx=Math.floorMod((int)(System.currentTimeMillis()/5000),keys.size());String key=keys.get(idx);ConfigurationSection q=qs.getConfigurationSection(key);
        int have=progress.getOrDefault(p.getUniqueId(),Map.of()).getOrDefault(key,0),need=q.getInt("amount",1);
        p.sendActionBar(col("&bЗАДАНИЕ &8» &f"+q.getString("name",key)+" &7"+have+"/"+need+" &8| &a+"+q.getLong("reward")+" coins"));
    }
    @Override public boolean onCommand(CommandSender sender,Command command,String label,String[] args){
        String c=command.getName().toLowerCase(Locale.ROOT);
        if(c.equals("rulesmp")){if(!(sender instanceof Player p)||!p.hasPermission("rulexsmp.admin")){sender.sendMessage(col("&cНет прав."));return true;}return admin(p,args);}
        if(!(sender instanceof Player p)){sender.sendMessage("Only players can use this command.");return true;}
        switch(c){
            case "balance" -> p.sendMessage(col("&b&lRULEX SMP &8» &fБаланс: &a"+balance(p.getUniqueId())+" coins"));
            case "shop" -> openShop(p,"armor");
            case "quests" -> {if(args.length>0&&args[0].equalsIgnoreCase("top"))showTop(p);else openQuests(p);}
            case "upgrader" -> openUpgrader(p);
            case "idea" -> { if(args.length==0) openIdeaMenu(p); else submitIdea(p,args); }
        }return true;
    }
    private void openQuests(Player p){
        Inventory inv=Bukkit.createInventory(null,54,col("&0RULEX SMP &8| &bЗадания"));
        ConfigurationSection qs=getConfig().getConfigurationSection("quests");if(qs==null)return;
        String active=activeQuest(p.getUniqueId());int slot=10;
        for(String key:qs.getKeys(false)){
            if(slot>43)break;
            ConfigurationSection q=qs.getConfigurationSection(key);
            boolean claimed=claimedQuests.contains(p.getUniqueId()+":"+key);
            int need=Math.max(1,q.getInt("amount",1));
            int have=progress.getOrDefault(p.getUniqueId(),Map.of()).getOrDefault(key,0);
            boolean unlocked=key.equals(active),done=unlocked&&have>=need;
            Material icon=claimed?Material.LIME_DYE:unlocked?(done?Material.EMERALD:Material.PAPER):Material.GRAY_DYE;
            String state=claimed?"&aПолучено":done?"&eНажми, чтобы забрать":unlocked?"&bАктивно":"&8Закрыто — выполни предыдущее";
            inv.setItem(slot,item(icon,(claimed?"&a":unlocked?"&b":"&8")+q.getString("name",key),"&7Прогресс: &f"+(unlocked?have:0)+"/"+need,"&7Награда: &6"+q.getLong("reward")+" coins",state,"&0quest:"+key));
            slot+=2;
        }
        inv.setItem(49,item(Material.PLAYER_HEAD,"&bТвой баланс","&a"+balance(p.getUniqueId())+" coins"));p.openInventory(inv);
    }
    private void openUpgrader(Player p){
        Inventory inv=Bukkit.createInventory(null,27,col("&0RULEX SMP &8| &bАпгрейдер"));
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
        int page=Arrays.asList(categories).indexOf(category);if(page<0)page=0;shopPages.put(p.getUniqueId(),page);
        Inventory inv=Bukkit.createInventory(null,54,col("&0RULEX SMP &8| &bМагазин"));
        for(int i=0;i<4;i++){Material m=Material.matchMaterial(i==0?"DIAMOND_CHESTPLATE":i==1?"DIAMOND_SWORD":i==2?"DIAMOND_PICKAXE":"ENDER_PEARL");inv.setItem(45+i,item(m,(i==page?"&b➤ ":"&7")+categoryName(categories[i]),"&8Нажми, чтобы открыть"));}
        ConfigurationSection sec=getConfig().getConfigurationSection("shop."+category);if(sec!=null){int slot=0;for(String raw:sec.getKeys(false)){if(slot>=36)break;Material m=Material.matchMaterial(raw.toUpperCase(Locale.ROOT));if(m==null)continue;long price=sec.getLong(raw);inv.setItem(slot++,item(m,"&f"+pretty(raw),"&7Цена: &6"+price+" coins","&aНажми, чтобы купить","&0buy:"+raw));}}
        inv.setItem(49,item(Material.BARRIER,"&cЗакрыть"));p.openInventory(inv);
    }
    private String categoryName(String s){return switch(s){case "armor"->"Броня";case "weapons"->"Оружие";case "pickaxes"->"Кирки";default->"Разное";};}
    private String pretty(String s){String[] a=s.split("_");StringJoiner j=new StringJoiner(" ");for(String x:a)j.add(Character.toUpperCase(x.charAt(0))+x.substring(1));return j.toString();}
    @EventHandler public void onClick(InventoryClickEvent e){
        if(!(e.getWhoClicked() instanceof Player p))return;String title=ChatColor.stripColor(e.getView().getTitle());if(title==null||!title.startsWith("RULEX SMP"))return;
        e.setCancelled(true);ItemStack it=e.getCurrentItem();if(it==null||!it.hasItemMeta())return;List<String> lore=it.getItemMeta().getLore();if(lore==null)return;
        for(String l:lore){String clean=ChatColor.stripColor(l);if(clean.startsWith("quest:")){String key=clean.substring(6);claimQuest(p,key);openQuests(p);return;}if(clean.startsWith("upgrade:")){applyUpgrade(p,clean.substring(8));return;}if(clean.startsWith("buy:")){buy(p,clean.substring(4));return;}}
        if(title.contains("Предложение")){if(e.getRawSlot()==13){p.closeInventory();p.sendMessage(Component.text("✦ Напиши предложение: ",NamedTextColor.AQUA).append(Component.text("/idea ",NamedTextColor.GREEN).clickEvent(ClickEvent.suggestCommand("/idea ")).hoverEvent(net.kyori.adventure.text.event.HoverEvent.showText(Component.text("Нажми, чтобы заполнить команду")))));}if(e.getRawSlot()==22)p.closeInventory();return;}
        if(title.contains("Магазин")&&e.getRawSlot()>=45&&e.getRawSlot()<=48){openShop(p,categories[e.getRawSlot()-45]);return;}
        if(e.getRawSlot()==49)p.closeInventory();
    }
    private void claimQuest(Player p,String key){
        ConfigurationSection q=getConfig().getConfigurationSection("quests."+key);if(q==null)return;
        if(!key.equals(activeQuest(p.getUniqueId()))){p.sendMessage(col("&cЭто задание пока закрыто."));return;}
        int have=progress.getOrDefault(p.getUniqueId(),Map.of()).getOrDefault(key,0);
        if(have<q.getInt("amount",1)){p.sendMessage(col("&cЗадание ещё не выполнено."));return;}
        String marker=p.getUniqueId()+":"+key; if(claimedQuests.contains(marker)){p.sendMessage(col("&cНаграда уже получена."));return;}
        claimedQuests.add(marker); try(PreparedStatement ps=db.prepareStatement("INSERT INTO quest_progress(uuid,quest,amount,claimed) VALUES(?,?,?,1) ON CONFLICT(uuid,quest) DO UPDATE SET amount=excluded.amount,claimed=1")){ps.setString(1,p.getUniqueId().toString());ps.setString(2,key);ps.setInt(3,have);ps.executeUpdate();}catch(SQLException ex){getLogger().severe("Quest claim save failed: "+ex.getMessage());claimedQuests.remove(marker);p.sendMessage(col("&cНе удалось сохранить награду."));return;} long reward=q.getLong("reward");setBalance(p.getUniqueId(),balance(p.getUniqueId())+reward);p.sendMessage(col("&aПолучено "+reward+" coins!"));showQuestBar(p);
    }
    private void buy(Player p,String key){
        String category=null;for(String cat:categories)if(getConfig().contains("shop."+cat+"."+key)){category=cat;break;}if(category==null)return;
        long price=getConfig().getLong("shop."+category+"."+key);if(balance(p.getUniqueId())<price){p.sendMessage(col("&cНедостаточно coins. Нужно: "+price));return;}
        Material mat=Material.matchMaterial(key.toUpperCase(Locale.ROOT));if(mat==null)return;ItemStack reward=new ItemStack(mat);
        if(p.getInventory().firstEmpty()==-1){p.sendMessage(col("&cИнвентарь заполнен."));return;}
        setBalance(p.getUniqueId(),balance(p.getUniqueId())-price);p.getInventory().addItem(reward);p.sendMessage(col("&aПокупка успешна: &f"+pretty(key)+" &7за &6"+price+" coins"));p.playSound(p.getLocation(),Sound.ENTITY_EXPERIENCE_ORB_PICKUP,0.7f,1.3f);
    }
    private boolean admin(Player p,String[] a){
        if(a.length==0){p.sendMessage(col("&b/rulesmp ideas &7— последние предложения игроков"));p.sendMessage(col("&b/rulesmp give <ник> <coins>"));p.sendMessage(col("&b/rulesmp set <ник> <coins>"));p.sendMessage(col("&b/rulesmp reload"));return true;}
        if(a[0].equalsIgnoreCase("reload")){reloadConfig();p.sendMessage(col("&aКонфиг RulexSMP перезагружен."));return true;}
        if(a[0].equalsIgnoreCase("ideas")){showIdeas(p);return true;}
        if(a.length<3){p.sendMessage(col("&cНедостаточно аргументов."));return true;}
        Player target=Bukkit.getPlayerExact(a[1]);if(target==null){p.sendMessage(col("&cИгрок должен быть онлайн."));return true;}
        try{long n=Long.parseLong(a[2]);if(n<0)throw new NumberFormatException();if(a[0].equalsIgnoreCase("set"))setBalance(target.getUniqueId(),n);else if(a[0].equalsIgnoreCase("give"))setBalance(target.getUniqueId(),balance(target.getUniqueId())+n);else return true;p.sendMessage(col("&aБаланс "+target.getName()+" обновлён."));}catch(NumberFormatException ex){p.sendMessage(col("&cУкажи корректное неотрицательное число."));}return true;
    }

    private void openIdeaMenu(Player p){
        Inventory inv=Bukkit.createInventory(null,27,col("&0RULEX SMP &8| &bПредложение"));
        inv.setItem(13,item(Material.WRITABLE_BOOK,"&bПредложить идею","&7Есть идея для RulexSMP?","&7Нажми, чтобы написать предложение","&aКоманда: /idea <текст>"));
        inv.setItem(22,item(Material.BARRIER,"&cЗакрыть"));
        p.openInventory(inv);
    }
    private void submitIdea(Player p,String[] args){
        String idea=String.join(" ",args).trim();
        if(idea.length()<8){p.sendMessage(col("&cОпиши идею подробнее (минимум 8 символов)."));return;}
        if(idea.length()>500){p.sendMessage(col("&cСлишком длинное предложение. Максимум 500 символов."));return;}
        try(PreparedStatement ps=db.prepareStatement("INSERT INTO ideas(uuid,player_name,idea) VALUES(?,?,?)")){
            ps.setString(1,p.getUniqueId().toString());ps.setString(2,p.getName());ps.setString(3,idea);ps.executeUpdate();
            p.sendMessage(col("&b&lRULEX SMP &8» &aСпасибо! Твоё предложение сохранено и будет рассмотрено."));
        }catch(SQLException ex){getLogger().warning("Could not save player idea: "+ex.getMessage());p.sendMessage(col("&cНе удалось сохранить предложение. Попробуй позже."));}
    }
    private void showIdeas(Player p){
        p.sendMessage(col("&b&lRULEX SMP &8» &fПоследние предложения игроков:"));
        try(PreparedStatement ps=db.prepareStatement("SELECT player_name,idea,created_at FROM ideas ORDER BY id DESC LIMIT 10");ResultSet rs=ps.executeQuery()){
            int n=0;while(rs.next()){n++;p.sendMessage(col("&7"+n+". &b"+rs.getString("player_name")+" &8— &f"+rs.getString("idea")+" &8("+rs.getString("created_at")+")"));}
            if(n==0)p.sendMessage(col("&7Пока предложений нет."));
        }catch(SQLException ex){p.sendMessage(col("&cНе удалось прочитать предложения."));getLogger().warning("Could not read ideas: "+ex.getMessage());}
    }
    private void startAnnouncements(){
        if(!getConfig().getBoolean("announcements.enabled",true))return;
        long seconds=Math.max(60,getConfig().getLong("announcements.interval-seconds",600));
        List<String> messages=getConfig().getStringList("announcements.messages");
        if(messages.isEmpty())return;
        Bukkit.getScheduler().runTaskTimer(this,new Runnable(){int index=0;public void run(){
            String raw=messages.get(index++%messages.size());
            for(Player online:Bukkit.getOnlinePlayers()){
                for(String line:raw.split("\\n"))online.sendMessage(col(line));
                String lower=raw.toLowerCase(Locale.ROOT);
                String command=lower.contains("/idea")?"/idea":lower.contains("/quests")?"/quests":lower.contains("/shop")?"/shop":lower.contains("/balance")?"/balance":null;
                if(command!=null)online.sendMessage(Component.text("  ➜ Нажми, чтобы открыть команду",NamedTextColor.GRAY).clickEvent(ClickEvent.suggestCommand(command)).hoverEvent(net.kyori.adventure.text.event.HoverEvent.showText(Component.text("Подставить команду в чат"))));
            }
        }},20L,seconds*20L);
    }

    private void showTop(Player p){
        List<Map.Entry<UUID,Long>> list=new ArrayList<>(balances.entrySet());list.sort(Map.Entry.<UUID,Long>comparingByValue().reversed());p.sendMessage(col("&b&lRULEX SMP &8» &fТоп балансов"));
        for(int i=0;i<Math.min(10,list.size());i++){OfflinePlayer op=Bukkit.getOfflinePlayer(list.get(i).getKey());p.sendMessage(col("&7"+(i+1)+". &f"+(op.getName()==null?"Unknown":op.getName())+" &8— &a"+list.get(i).getValue()+" coins"));}
    }
    private Set<String> questKeys(){ConfigurationSection qs=getConfig().getConfigurationSection("quests");return qs==null?Collections.emptySet():qs.getKeys(false);}
    @EventHandler public void onBreak(BlockBreakEvent e){Material m=e.getBlock().getType();String key=m.name();for(String q:questKeys()){ConfigurationSection s=getConfig().getConfigurationSection("quests."+q);if("mine".equalsIgnoreCase(s.getString("type"))&&s.getString("material","").equalsIgnoreCase(key))addProgress(e.getPlayer().getUniqueId(),q,1);}}
    @EventHandler public void onKill(EntityDeathEvent e){Player p=e.getEntity().getKiller();if(p==null)return;String type=e.getEntity().getType().name();for(String q:questKeys()){ConfigurationSection s=getConfig().getConfigurationSection("quests."+q);if("kill".equalsIgnoreCase(s.getString("type"))&&s.getString("entity","").equalsIgnoreCase(type))addProgress(p.getUniqueId(),q,1);}}
    @EventHandler public void onCraft(CraftItemEvent e){if(!(e.getWhoClicked() instanceof Player p))return;String mat=e.getRecipe().getResult().getType().name();for(String q:questKeys()){ConfigurationSection s=getConfig().getConfigurationSection("quests."+q);if("craft".equalsIgnoreCase(s.getString("type"))&&s.getString("material","").equalsIgnoreCase(mat))addProgress(p.getUniqueId(),q,e.isShiftClick()?(e.getCurrentItem()==null?1:e.getCurrentItem().getAmount()):1);}}
    @EventHandler public void onFish(PlayerFishEvent e){if(e.getState()!=PlayerFishEvent.State.CAUGHT_FISH||!(e.getCaught() instanceof Item item))return;String mat=item.getItemStack().getType().name();for(String q:questKeys()){ConfigurationSection s=getConfig().getConfigurationSection("quests."+q);if("fish".equalsIgnoreCase(s.getString("type"))&&s.getString("material","").equalsIgnoreCase(mat))addProgress(e.getPlayer().getUniqueId(),q,item.getItemStack().getAmount());}}
    @EventHandler public void onJoin(PlayerJoinEvent e){Bukkit.getScheduler().runTaskLater(this,()->{updateSidebar(e.getPlayer());showQuestBar(e.getPlayer());},20);}
}