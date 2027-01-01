package ru.rulexworld.smp;

import org.bukkit.*;
import org.bukkit.command.*;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.inventory.*;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.ItemMeta;
import java.sql.*;
import java.util.*;

final class KitSystem implements CommandExecutor, Listener {
    private static final String MENU = "§0✦ RULEX SMP / ПРИВИЛЕГИИ";
    private static final String VIEW_PREFIX = "§0KIT_VIEW:";
    private static final String EDIT_PREFIX = "§0KIT_EDIT:";
    private static final List<String> RANKS = List.of("vip","media","tiktoker","silver","bronze","gold","owner");
    private static final long FREE_COOLDOWN = 12L * 60L * 60L * 1000L;
    private final RulexSMP plugin;
    private final Map<UUID, Map<String, Long>> cooldowns = new HashMap<>();
    private final Map<UUID,String> editing = new HashMap<>();

    KitSystem(RulexSMP plugin) {
        this.plugin = plugin;
        ensureDefaultKits();
        try (Statement st = plugin.database().createStatement()) {
            st.executeUpdate("CREATE TABLE IF NOT EXISTS free_kit_claims (uuid TEXT PRIMARY KEY, claimed_at INTEGER NOT NULL)");
        } catch (SQLException ex) { plugin.getLogger().severe("Could not initialize free kit cooldown: " + ex.getMessage()); }
    }

    private void ensureDefaultKits() {
        for (String rank : RANKS) {
            String path = "kits." + rank;
            if (!plugin.getConfig().contains(path + ".privilege")) plugin.getConfig().set(path + ".privilege", rank);
            if (!plugin.getConfig().contains(path + ".cooldown-seconds")) plugin.getConfig().set(path + ".cooldown-seconds", 86400);
            if (!plugin.getConfig().contains(path + ".items")) plugin.getConfig().set(path + ".items", new ArrayList<ItemStack>());
        }
        plugin.saveConfig();
    }
    private boolean moderator(Player p) { String id=plugin.privilegeSystem==null?"":plugin.privilegeSystem.id(p.getUniqueId()); return p.isOp()||id.equalsIgnoreCase("moderator")||id.equalsIgnoreCase("mod")||id.equalsIgnoreCase("admin"); }\n    private boolean owner(Player p) {
        return p.isOp() || (plugin.privilegeSystem != null && plugin.privilegeSystem.id(p.getUniqueId()).equalsIgnoreCase("owner"));
    }
    private ItemStack icon(Material mat, String name, String... lore) {
        ItemStack it=new ItemStack(mat); ItemMeta m=it.getItemMeta(); m.setDisplayName(name);
        if(lore.length>0)m.setLore(Arrays.asList(lore)); it.setItemMeta(m); return it;
    }

    @Override public boolean onCommand(CommandSender sender, Command command, String label, String[] a) {
        if(!(sender instanceof Player p)){sender.sendMessage("Команда доступна игроку.");return true;}
        if (command.getName().equalsIgnoreCase("free")) { claimFree(p); return true; }
        if(a.length>0 && a[0].equalsIgnoreCase("create")) {
            if(!owner(p)){p.sendMessage("§cТолько Owner может создавать наборы.");return true;}
            if(a.length<3){p.sendMessage("§e/kit create <название> <vip|media|tiktoker|silver|bronze|gold|owner>");return true;}
            String key=a[1].toLowerCase(Locale.ROOT), rank=a[2].toLowerCase(Locale.ROOT);
            if(!key.matches("[a-z0-9_-]{2,24}")||!RANKS.contains(rank)){p.sendMessage("§cНеверное имя или ранг.");return true;}
            plugin.getConfig().set("kits."+key+".privilege",rank);plugin.getConfig().set("kits."+key+".cooldown-seconds",86400);
            saveFromPlayer(p,key);p.sendMessage("§aКит сохранён.");return true;
        }
        if(a.length>0 && a[0].equalsIgnoreCase("delete")){
            if(!owner(p)||a.length<2){p.sendMessage("§cИспользование: /kit delete <название> (Owner)");return true;}
            plugin.getConfig().set("kits."+a[1].toLowerCase(Locale.ROOT),null);plugin.saveConfig();openMenu(p);return true;
        }
        openMenu(p); return true;
    }

    private void claimFree(Player p) {
        long now=System.currentTimeMillis(), last=0;
        try (PreparedStatement ps=plugin.database().prepareStatement("SELECT claimed_at FROM free_kit_claims WHERE uuid=?")) {
            ps.setString(1,p.getUniqueId().toString());
            try(ResultSet rs=ps.executeQuery()){if(rs.next())last=rs.getLong(1);}
        } catch(SQLException ex){p.sendMessage("§cНе удалось проверить перезарядку. Сообщи администрации.");return;}
        if(last>0 && now-last<FREE_COOLDOWN){
            long left=(FREE_COOLDOWN-(now-last)+999)/1000;
            p.sendMessage("§c/free будет доступна через §e"+(left/3600)+" ч. "+((left%3600)/60)+" мин.");
            return;
        }
        if(plugin.caseSystem==null){p.sendMessage("§cСистема кейсов временно недоступна.");return;}
        try(PreparedStatement ps=plugin.database().prepareStatement("INSERT INTO free_kit_claims(uuid,claimed_at) VALUES(?,?) ON CONFLICT(uuid) DO UPDATE SET claimed_at=excluded.claimed_at")){
            ps.setString(1,p.getUniqueId().toString());ps.setLong(2,now);ps.executeUpdate();
        }catch(SQLException ex){p.sendMessage("§cНе удалось сохранить перезарядку.");return;}
        plugin.caseSystem.giveKeys(p,"coins",1);
        plugin.caseSystem.giveKeys(p,"donate",1);
        p.sendMessage("§aТы получил 1 ключ от кейса с монетами и 1 ключ от кейса с донат-предметами!");
        p.sendMessage("§7Следующее получение через 12 часов. Открой кейсы: §f/cases");
    }

    private void saveFromPlayer(Player p,String key){
        List<ItemStack> contents=new ArrayList<>();
        for(ItemStack it:p.getInventory().getStorageContents())if(it!=null&&!it.getType().isAir())contents.add(it.clone());
        plugin.getConfig().set("kits."+key+".items",contents);plugin.saveConfig();
    }
    private void openMenu(Player p){
        Inventory inv=Bukkit.createInventory(null,54,MENU);
        for(int i=0;i<54;i++)inv.setItem(i,icon(Material.BLACK_STAINED_GLASS_PANE," "));
        inv.setItem(4,icon(Material.CHEST,"§b§lRULEX KITS","§7ЛКМ — получить свой набор","§7ПКМ — посмотреть состав","§8Owner может редактировать из просмотра"));
        int[] slots={10,12,14,16,28,30,32};
        String actual=plugin.privilegeSystem==null?"member":plugin.privilegeSystem.id(p.getUniqueId());
        for(int i=0;i<RANKS.size();i++){
            String rank=RANKS.get(i);ConfigurationSection k=plugin.getConfig().getConfigurationSection("kits."+rank);
            List<?> items=k==null?List.of():k.getList("items",List.of());
            boolean allowed=owner(p)||actual.equalsIgnoreCase(rank);
            Material mat=items.isEmpty()?Material.CHEST:items.get(0) instanceof ItemStack st?st.getType():Material.CHEST;
            inv.setItem(slots[i],icon(mat,"§e§l"+rank.toUpperCase(Locale.ROOT),"§7Привилегия: §f"+rank,"§7Предметов: §f"+items.size(),allowed?"§aЛКМ — получить":"§cТолько для ранга "+rank,"§bПКМ — посмотреть","§0kit:"+rank));
        }
        inv.setItem(49,icon(Material.TRIPWIRE_HOOK,"§a§lБЕСПЛАТНЫЕ КЕЙСЫ","§7Получить: §f/free","§7Перезарядка: §f12 часов"));
        inv.setItem(53,icon(Material.BARRIER,"§cЗакрыть"));p.openInventory(inv);
    }

    private void openKit(Player p,String key,boolean edit){
        ConfigurationSection k=plugin.getConfig().getConfigurationSection("kits."+key);
        Inventory inv=Bukkit.createInventory(null,54,(edit?EDIT_PREFIX:VIEW_PREFIX)+key);
        List<?> items=k==null?List.of():k.getList("items",List.of());
        for(int i=0;i<Math.min(45,items.size());i++)if(items.get(i) instanceof ItemStack it)inv.setItem(i,it.clone());
        if(edit){
            editing.put(p.getUniqueId(),key);
            inv.setItem(49,icon(Material.LIME_DYE,"§a§lРЕЖИМ РЕДАКТИРОВАНИЯ","§7Перемещай предметы в меню.","§7Закрой меню, чтобы сохранить."));
            p.sendMessage("§eРедактирование Owner: изменения сохранятся при закрытии.");
        } else {
            inv.setItem(49,icon(Material.BOOK,"§b§lПРОСМОТР КИТА","§7Состав набора."));
            if(owner(p))inv.setItem(53,icon(Material.ANVIL,"§e§lРЕДАКТИРОВАТЬ","§7Нажми, чтобы включить редактирование."));
        }
        p.openInventory(inv);
    }

    @EventHandler public void click(InventoryClickEvent e){
        if(!(e.getWhoClicked() instanceof Player p))return;String title=e.getView().getTitle();
        if(title.equals(MENU)){
            e.setCancelled(true);ItemStack it=e.getCurrentItem();if(it==null||!it.hasItemMeta()||it.getItemMeta().getLore()==null)return;
            for(String l:it.getItemMeta().getLore())if(l.startsWith("§0kit:")){
                String key=l.substring(6);
                if(e.isRightClick()){openKit(p,key,false);return;}
                if(e.isLeftClick()){if(!key.equals("free"))claim(p,key);openMenu(p);return;}
            }return;
        }
        if(title.startsWith(VIEW_PREFIX)){
            e.setCancelled(true);
            if(owner(p) && e.getRawSlot()==53){String key=title.substring(VIEW_PREFIX.length());openKit(p,key,true);}
            return;
        }
        if(title.startsWith(EDIT_PREFIX)){
            if(!owner(p)||!editing.containsKey(p.getUniqueId())){e.setCancelled(true);return;}
            if(e.getRawSlot() >= 45 && e.getRawSlot() < 54) { e.setCancelled(true); return; }
            if(e.isShiftClick() && e.getClickedInventory() == e.getView().getBottomInventory()) { e.setCancelled(true); return; }
        }
    }
    @EventHandler public void drag(InventoryDragEvent e){
        if(!(e.getWhoClicked() instanceof Player p))return;
        String title=e.getView().getTitle();
        if(title.startsWith(VIEW_PREFIX))e.setCancelled(true);
        if(title.startsWith(EDIT_PREFIX) && (!owner(p) || e.getRawSlots().stream().anyMatch(slot -> slot >= 45 && slot < 54))) e.setCancelled(true);
    }
    @EventHandler public void close(InventoryCloseEvent e){
        if(!(e.getPlayer() instanceof Player p))return;String title=e.getView().getTitle();
        if(!title.startsWith(EDIT_PREFIX) || !editing.containsKey(p.getUniqueId())) return;
        if(!owner(p)) { editing.remove(p.getUniqueId()); return; }
        String key=editing.remove(p.getUniqueId());List<ItemStack> items=new ArrayList<>();
        for(int i=0;i<45;i++){ItemStack it=e.getInventory().getItem(i);if(it!=null&&!it.getType().isAir())items.add(it.clone());}
        plugin.getConfig().set("kits."+key+".items",items);plugin.saveConfig();p.sendMessage("§aСостав кита "+key+" сохранён.");
    }
    private void claim(Player p,String key){
        ConfigurationSection kit=plugin.getConfig().getConfigurationSection("kits."+key);if(kit==null)return;
        String required=kit.getString("privilege",key),actual=plugin.privilegeSystem==null?"member":plugin.privilegeSystem.id(p.getUniqueId());
        if(!owner(p)&&!moderator(p)&&!actual.equalsIgnoreCase(required)){p.sendMessage("§cЭтот кит доступен рангу "+required+".");return;}
        long wait=kit.getLong("cooldown-seconds",86400),now=System.currentTimeMillis(),next=cooldowns.getOrDefault(p.getUniqueId(),Map.of()).getOrDefault(key,0L);
        if(!moderator(p)&&next>now){p.sendMessage("§cКит будет доступен через "+((next-now+999)/1000)+" сек.");return;}
        List<?> items=kit.getList("items",List.of());if(items.isEmpty()){p.sendMessage("§cКит пуст. Owner может настроить его через /kits.");return;}
        for(Object value:items)if(value instanceof ItemStack it&&!it.getType().isAir()){
            Map<Integer,ItemStack> overflow=p.getInventory().addItem(it.clone());overflow.values().forEach(x->p.getWorld().dropItemNaturally(p.getLocation(),x));
        }
        if(!moderator(p))cooldowns.computeIfAbsent(p.getUniqueId(),x->new HashMap<>()).put(key,now+wait*1000L);p.sendMessage("§aКит "+key+" получен.");
    }
}
