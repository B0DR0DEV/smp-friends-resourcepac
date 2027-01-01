package ru.rulexworld.smp;

import org.bukkit.*;
import org.bukkit.command.*;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.inventory.*;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.ItemMeta;
import java.util.*;

final class KitSystem implements CommandExecutor, Listener {
    private static final String MENU = "§0✦ RULEX SMP / НАБОРЫ";
    private static final String EDIT_PREFIX = "§0KIT_EDIT:";
    private final RulexSMP plugin;
    private final Map<UUID, Map<String, Long>> cooldowns = new HashMap<>();
    private final Map<UUID,String> editing = new HashMap<>();
    KitSystem(RulexSMP plugin) { this.plugin = plugin; }

    private boolean owner(Player p) {
        return p.isOp() || (plugin.privilegeSystem != null && plugin.privilegeSystem.id(p.getUniqueId()).equalsIgnoreCase("owner"));
    }
    private ItemStack icon(Material mat, String name, String... lore) {
        ItemStack it=new ItemStack(mat); ItemMeta m=it.getItemMeta(); m.setDisplayName(name);
        if(lore.length>0)m.setLore(Arrays.asList(lore)); it.setItemMeta(m); return it;
    }
    @Override public boolean onCommand(CommandSender sender, Command command, String label, String[] a) {
        if(!(sender instanceof Player p)){sender.sendMessage("Команда доступна игроку.");return true;}
        if(a.length>0 && a[0].equalsIgnoreCase("create")) {
            if(!owner(p)){p.sendMessage("§cТолько Owner может создавать наборы.");return true;}
            if(a.length<3){p.sendMessage("§e/kit create <название> <vip|media|tiktoker|silver|bronze|gold|owner>");return true;}
            String key=a[1].toLowerCase(Locale.ROOT), rank=a[2].toLowerCase(Locale.ROOT);
            if(!key.matches("[a-z0-9_-]{2,24}")||!plugin.getConfig().isConfigurationSection("privileges.definitions."+rank)){p.sendMessage("§cНеверное имя или ранг.");return true;}
            plugin.getConfig().set("kits."+key+".privilege",rank);plugin.getConfig().set("kits."+key+".cooldown-seconds",86400);
            saveFromPlayer(p,key);p.sendMessage("§aКит сохранён.");return true;
        }
        if(a.length>0 && a[0].equalsIgnoreCase("delete")){
            if(!owner(p)||a.length<2){p.sendMessage("§cИспользование: /kit delete <название> (Owner)");return true;}
            plugin.getConfig().set("kits."+a[1].toLowerCase(Locale.ROOT),null);plugin.saveConfig();openMenu(p);return true;
        }
        openMenu(p); return true;
    }
    private void saveFromPlayer(Player p,String key){
        List<ItemStack> contents=new ArrayList<>();
        for(ItemStack it:p.getInventory().getStorageContents())if(it!=null&&!it.getType().isAir())contents.add(it.clone());
        plugin.getConfig().set("kits."+key+".items",contents);plugin.saveConfig();
    }
    private void openMenu(Player p){
        Inventory inv=Bukkit.createInventory(null,54,MENU);
        for(int i=0;i<54;i++)inv.setItem(i,icon(Material.BLACK_STAINED_GLASS_PANE," "));
        inv.setItem(4,icon(Material.CHEST,"§b§lRULEX KITS","§7ЛКМ — получить набор","§7ПКМ — посмотреть состав"));
        ConfigurationSection kits=plugin.getConfig().getConfigurationSection("kits");
        if(kits!=null){int slot=10;for(String key:kits.getKeys(false)){
            if(slot>=44)break; ConfigurationSection k=kits.getConfigurationSection(key);if(k==null)continue;
            String rank=k.getString("privilege","member"), actual=plugin.privilegeSystem==null?"member":plugin.privilegeSystem.id(p.getUniqueId());
            boolean allowed=actual.equalsIgnoreCase("owner")||actual.equalsIgnoreCase(rank);
            List<?> items=k.getList("items",List.of()); Material mat=items.isEmpty()?Material.BARRIER:items.get(0) instanceof ItemStack st?st.getType():Material.CHEST;
            inv.setItem(slot,icon(mat,"§e§l"+key,"§7Привилегия: §f"+rank,"§7Предметов: §f"+items.size(),allowed?"§aЛКМ — получить":"§cНедоступно для твоего ранга","§bПКМ — посмотреть","§0kit:"+key));slot+=2;
        }}
        p.openInventory(inv);
    }
    private void openKit(Player p,String key,boolean edit){
        ConfigurationSection k=plugin.getConfig().getConfigurationSection("kits."+key);if(k==null)return;
        List<?> items=k.getList("items",List.of());Inventory inv=Bukkit.createInventory(null,54,EDIT_PREFIX+key);
        for(int i=0;i<Math.min(54,items.size());i++)if(items.get(i) instanceof ItemStack it)inv.setItem(i,it.clone());
        if(edit){editing.put(p.getUniqueId(),key);p.sendMessage("§eРежим редактирования Owner: перетаскивай предметы. Закрой меню, чтобы сохранить.");}
        else {for(int i=0;i<54;i++){ItemStack it=inv.getItem(i);if(it!=null){ItemMeta m=it.getItemMeta();List<String> lore=m.hasLore()?new ArrayList<>(m.getLore()):new ArrayList<>();lore.add("§8Только просмотр");m.setLore(lore);it.setItemMeta(m);}}}
        p.openInventory(inv);
    }
    @EventHandler public void click(InventoryClickEvent e){
        if(!(e.getWhoClicked() instanceof Player p))return;String title=e.getView().getTitle();
        if(title.equals(MENU)){
            e.setCancelled(true);ItemStack it=e.getCurrentItem();if(it==null||!it.hasItemMeta()||it.getItemMeta().getLore()==null)return;
            for(String l:it.getItemMeta().getLore())if(l.startsWith("§0kit:")){
                String key=l.substring(5);if(e.isRightClick()){openKit(p,key,owner(p));return;}if(e.isLeftClick()){claim(p,key);openMenu(p);return;}
            }return;
        }
        if(title.startsWith(EDIT_PREFIX)){
            String key=title.substring(EDIT_PREFIX.length());
            if(!owner(p)||!editing.containsKey(p.getUniqueId())){e.setCancelled(true);return;}
            if(e.getClickedInventory()!=e.getView().getTopInventory())e.setCancelled(true);
        }
    }
    @EventHandler public void drag(InventoryDragEvent e){
        if(!(e.getWhoClicked() instanceof Player p))return;
        if(e.getView().getTitle().startsWith(EDIT_PREFIX)&&!owner(p))e.setCancelled(true);
    }
    @EventHandler public void close(InventoryCloseEvent e){
        if(!(e.getPlayer() instanceof Player p))return;String title=e.getView().getTitle();
        if(!title.startsWith(EDIT_PREFIX)||!editing.containsKey(p.getUniqueId()))return;
        String key=editing.remove(p.getUniqueId());List<ItemStack> items=new ArrayList<>();
        for(ItemStack it:e.getInventory().getContents())if(it!=null&&!it.getType().isAir())items.add(it.clone());
        plugin.getConfig().set("kits."+key+".items",items);plugin.saveConfig();p.sendMessage("§aСостав кита "+key+" сохранён.");
    }
    private void claim(Player p,String key){
        ConfigurationSection kit=plugin.getConfig().getConfigurationSection("kits."+key);if(kit==null)return;
        String required=kit.getString("privilege","member"),actual=plugin.privilegeSystem==null?"member":plugin.privilegeSystem.id(p.getUniqueId());
        if(!actual.equalsIgnoreCase("owner")&&!actual.equalsIgnoreCase(required)){p.sendMessage("§cЭтот кит доступен рангу "+required+".");return;}
        long wait=kit.getLong("cooldown-seconds",86400),now=System.currentTimeMillis(),next=cooldowns.getOrDefault(p.getUniqueId(),Map.of()).getOrDefault(key,0L);
        if(next>now){p.sendMessage("§cКит будет доступен через "+((next-now+999)/1000)+" сек.");return;}
        List<?> items=kit.getList("items");if(items==null||items.isEmpty()){p.sendMessage("§cКит пуст.");return;}
        for(Object value:items)if(value instanceof ItemStack item){Map<Integer,ItemStack> overflow=p.getInventory().addItem(item.clone());overflow.values().forEach(x->p.getWorld().dropItemNaturally(p.getLocation(),x));}
        cooldowns.computeIfAbsent(p.getUniqueId(),x->new HashMap<>()).put(key,now+wait*1000L);p.sendMessage("§aКит "+key+" получен.");
    }
}
