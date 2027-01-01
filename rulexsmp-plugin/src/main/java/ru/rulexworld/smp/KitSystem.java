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
    private static final String EDIT_PREFIX = "§0KIT_EDIT:";
    private static final List<String> RANKS = List.of("vip","media","tiktoker","silver","bronze","gold","owner");
    private final RulexSMP plugin;
    private final Map<UUID, Map<String, Long>> cooldowns = new HashMap<>();
    private final Map<UUID,String> editing = new HashMap<>();

    KitSystem(RulexSMP plugin) {
        this.plugin = plugin;
        ensureDefaultKits();
        try (Statement st = plugin.database().createStatement()) {
            st.executeUpdate("CREATE TABLE IF NOT EXISTS free_kit_claims (uuid TEXT PRIMARY KEY, claimed_at INTEGER NOT NULL)");
        } catch (SQLException ex) {
            plugin.getLogger().severe("Could not initialize free kit claims: " + ex.getMessage());
        }
    }

    private void ensureDefaultKits() {
        for (String rank : RANKS) {
            String path = "kits." + rank;
            if (!plugin.getConfig().contains(path + ".privilege")) plugin.getConfig().set(path + ".privilege", rank);
            if (!plugin.getConfig().contains(path + ".cooldown-seconds")) plugin.getConfig().set(path + ".cooldown-seconds", 86400);
            if (!plugin.getConfig().contains(path + ".items")) plugin.getConfig().set(path + ".items", new ArrayList<ItemStack>());
        }
        if (!plugin.getConfig().contains("kits.free.cooldown-seconds")) plugin.getConfig().set("kits.free.cooldown-seconds", 0);
        if (!plugin.getConfig().contains("kits.free.items")) plugin.getConfig().set("kits.free.items", new ArrayList<ItemStack>());
        plugin.saveConfig();
    }

    private boolean owner(Player p) {
        return p.isOp() || (plugin.privilegeSystem != null && plugin.privilegeSystem.id(p.getUniqueId()).equalsIgnoreCase("owner"));
    }
    private ItemStack icon(Material mat, String name, String... lore) {
        ItemStack it=new ItemStack(mat); ItemMeta m=it.getItemMeta(); m.setDisplayName(name);
        if(lore.length>0)m.setLore(Arrays.asList(lore)); it.setItemMeta(m); return it;
    }

    @Override public boolean onCommand(CommandSender sender, Command command, String label, String[] a) {
        if(!(sender instanceof Player p)){sender.sendMessage("Команда доступна игроку.");return true;}
        if (command.getName().equalsIgnoreCase("free")) {
            if (a.length > 0 && a[0].equalsIgnoreCase("edit")) {
                if (!owner(p)) { p.sendMessage("§cТолько Owner может редактировать бесплатный кит."); return true; }
                openKit(p, "free", true); return true;
            }
            claimFree(p); return true;
        }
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
        try (PreparedStatement ps = plugin.database().prepareStatement("SELECT 1 FROM free_kit_claims WHERE uuid=?")) {
            ps.setString(1, p.getUniqueId().toString());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) { p.sendMessage("§cБесплатный кит уже был получен этим аккаунтом."); return; }
            }
        } catch (SQLException ex) { p.sendMessage("§cНе удалось проверить получение кита. Сообщи администрации."); return; }
        ConfigurationSection kit = plugin.getConfig().getConfigurationSection("kits.free");
        List<?> items = kit == null ? List.of() : kit.getList("items", List.of());
        if (items.isEmpty()) { p.sendMessage("§cБесплатный кит пока не настроен администрацией."); return; }
        try (PreparedStatement ps = plugin.database().prepareStatement("INSERT INTO free_kit_claims(uuid,claimed_at) VALUES(?,?)")) {
            ps.setString(1, p.getUniqueId().toString()); ps.setLong(2, System.currentTimeMillis()); ps.executeUpdate();
        } catch (SQLException ex) { p.sendMessage("§cБесплатный кит уже получен или не удалось сохранить получение."); return; }
        giveItems(p, items);
        p.sendMessage("§aТы получил бесплатный кит! Повторно получить его нельзя.");
    }

    private void giveItems(Player p, List<?> items) {
        for (Object value : items) if (value instanceof ItemStack item && !item.getType().isAir()) {
            Map<Integer,ItemStack> overflow=p.getInventory().addItem(item.clone());
            overflow.values().forEach(x->p.getWorld().dropItemNaturally(p.getLocation(),x));
        }
    }

    private void saveFromPlayer(Player p,String key){
        List<ItemStack> contents=new ArrayList<>();
        for(ItemStack it:p.getInventory().getStorageContents())if(it!=null&&!it.getType().isAir())contents.add(it.clone());
        plugin.getConfig().set("kits."+key+".items",contents);plugin.saveConfig();
    }

    private void openMenu(Player p){
        Inventory inv=Bukkit.createInventory(null,54,MENU);
        for(int i=0;i<54;i++)inv.setItem(i,icon(Material.BLACK_STAINED_GLASS_PANE," "));
        inv.setItem(4,icon(Material.CHEST,"§b§lRULEX KITS","§7ЛКМ — получить доступный набор","§7ПКМ — посмотреть состав","§8Owner: ПКМ — редактировать"));
        int[] slots={10,12,14,16,28,30,32};
        for(int i=0;i<RANKS.size();i++){
            String rank=RANKS.get(i);
            ConfigurationSection k=plugin.getConfig().getConfigurationSection("kits."+rank);
            List<?> items=k==null?List.of():k.getList("items",List.of());
            String actual=plugin.privilegeSystem==null?"member":plugin.privilegeSystem.id(p.getUniqueId());
            boolean allowed=actual.equalsIgnoreCase("owner")||actual.equalsIgnoreCase(rank);
            Material mat=items.isEmpty()?Material.CHEST:items.get(0) instanceof ItemStack st?st.getType():Material.CHEST;
            inv.setItem(slots[i],icon(mat,"§e§l"+rank.toUpperCase(Locale.ROOT),"§7Привилегия: §f"+rank,"§7Предметов: §f"+items.size(),allowed?"§aЛКМ — получить":"§cТолько для ранга "+rank,"§bПКМ — посмотреть","§8Owner: ПКМ — редактировать","§0kit:"+rank));
        }
        inv.setItem(49,icon(Material.PAPER,"§a§lБЕСПЛАТНЫЙ КИТ","§7Получить: §f/free","§7Один раз на аккаунт","§8Owner: ПКМ — редактировать","§0kit:free"));
        inv.setItem(53,icon(Material.BARRIER,"§cЗакрыть"));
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
                String key=l.substring(5);
                if(e.isRightClick()){openKit(p,key,owner(p));return;}
                if(e.isLeftClick()){if(key.equals("free")){claimFree(p);}else claim(p,key);openMenu(p);return;}
            }return;
        }
        if(title.startsWith(EDIT_PREFIX)){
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
        String required=kit.getString("privilege",key),actual=plugin.privilegeSystem==null?"member":plugin.privilegeSystem.id(p.getUniqueId());
        if(!actual.equalsIgnoreCase("owner")&&!actual.equalsIgnoreCase(required)){p.sendMessage("§cЭтот кит доступен рангу "+required+".");return;}
        long wait=kit.getLong("cooldown-seconds",86400),now=System.currentTimeMillis(),next=cooldowns.getOrDefault(p.getUniqueId(),Map.of()).getOrDefault(key,0L);
        if(next>now){p.sendMessage("§cКит будет доступен через "+((next-now+999)/1000)+" сек.");return;}
        List<?> items=kit.getList("items",List.of());if(items.isEmpty()){p.sendMessage("§cКит пуст. Owner может настроить его через /kits.");return;}
        giveItems(p,items);
        cooldowns.computeIfAbsent(p.getUniqueId(),x->new HashMap<>()).put(key,now+wait*1000L);p.sendMessage("§aКит "+key+" получен.");
    }
}
