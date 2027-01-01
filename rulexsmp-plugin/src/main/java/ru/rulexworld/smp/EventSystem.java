package ru.rulexworld.smp;

import org.bukkit.*;
import org.bukkit.block.Barrel;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.inventory.*;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.command.*;
import java.util.*;

final class EventSystem implements CommandExecutor, Listener {
    private static final String MENU="§0✦ RULEX SMP / ИВЕНТЫ";
    private static final String CREATE="§0✦ СОЗДАНИЕ ИВЕНТА";
    private static final String LOOT_PREFIX="§0ЗАГАДОЧНАЯ БОЧКА / ЛУТ:";
    private static final List<String> TIERS=List.of("обычный","редкий","эпический","легендарный","мифический");
    private final RulexSMP plugin;
    private final Map<UUID,String> editing=new HashMap<>();
    private final Map<UUID,String> pendingTier=new HashMap<>();
    EventSystem(RulexSMP plugin){this.plugin=plugin; for(String tier:TIERS) if(!plugin.getConfig().contains("events.mystery_barrel.loot."+tier)) plugin.getConfig().set("events.mystery_barrel.loot."+tier,new ArrayList<ItemStack>()); plugin.saveConfig();}
    private boolean owner(Player p){return p.isOp()||(plugin.privilegeSystem!=null&&plugin.privilegeSystem.id(p.getUniqueId()).equalsIgnoreCase("owner"));}
    private ItemStack icon(Material m,String name,String... lore){ItemStack it=new ItemStack(m);ItemMeta meta=it.getItemMeta();meta.setDisplayName(name);if(lore.length>0)meta.setLore(Arrays.asList(lore));it.setItemMeta(meta);return it;}
    @Override public boolean onCommand(CommandSender sender,Command command,String label,String[] args){
        if(!(sender instanceof Player p)){sender.sendMessage("Only players can use this command.");return true;}
        if(!owner(p)){p.sendMessage("§cКоманда /ivent доступна только Owner.");return true;}
        openMain(p);return true;
    }
    private void openMain(Player p){
        Inventory inv=Bukkit.createInventory(null,27,MENU);
        for(int i=0;i<27;i++)inv.setItem(i,icon(Material.BLACK_STAINED_GLASS_PANE," "));
        inv.setItem(11,icon(Material.BARREL,"§6§lЗАГАДОЧНАЯ БОЧКА","§7Ивент с лутом выбранной редкости.","§7Нажми, чтобы посмотреть настройки."));
        inv.setItem(15,icon(Material.LIME_DYE,"§a§lСОЗДАТЬ ИВЕНТ","§7Выбрать тип и запустить ивент."));
        inv.setItem(22,icon(Material.BARRIER,"§cЗакрыть"));
        p.openInventory(inv);
    }
    private void openCreate(Player p){
        Inventory inv=Bukkit.createInventory(null,27,CREATE);
        for(int i=0;i<27;i++)inv.setItem(i,icon(Material.BLACK_STAINED_GLASS_PANE," "));
        inv.setItem(13,icon(Material.BARREL,"§6§lЗАГАДОЧНАЯ БОЧКА","§7Случайное место в мире вокруг спавна."));
        inv.setItem(22,icon(Material.ARROW,"§eНазад"));
        p.openInventory(inv);
    }
    private void openTiers(Player p){
        Inventory inv=Bukkit.createInventory(null,27,"§0БОЧКА / УРОВЕНЬ ЛУТА");
        for(int i=0;i<27;i++)inv.setItem(i,icon(Material.BLACK_STAINED_GLASS_PANE," "));
        Material[] mats={Material.BARREL,Material.IRON_INGOT,Material.DIAMOND,Material.GOLD_BLOCK,Material.NETHER_STAR};
        for(int i=0;i<TIERS.size();i++){String tier=TIERS.get(i);List<?> items=plugin.getConfig().getList("events.mystery_barrel.loot."+tier,List.of());inv.setItem(10+i,icon(mats[i],"§e§l"+tier.toUpperCase(Locale.ROOT),"§7Предметов в наборе: §f"+items.size(),"§aЛКМ — запустить ивент","§bПКМ — редактировать лут","§0tier:"+tier));}
        inv.setItem(22,icon(Material.ARROW,"§eНазад"));p.openInventory(inv);
    }
    private void openLootEditor(Player p,String tier){
        Inventory inv=Bukkit.createInventory(null,54,LOOT_PREFIX+tier);
        List<?> items=plugin.getConfig().getList("events.mystery_barrel.loot."+tier,List.of());
        for(int i=0;i<Math.min(54,items.size());i++)if(items.get(i) instanceof ItemStack stack)inv.setItem(i,stack.clone());
        editing.put(p.getUniqueId(),tier);
        p.openInventory(inv);
        p.sendMessage("§eПереложи предметы в меню. При закрытии содержимое сохранится.");
    }
    @EventHandler public void click(InventoryClickEvent e){
        if(!(e.getWhoClicked() instanceof Player p)||!owner(p))return;
        String title=e.getView().getTitle();
        if(title.equals(MENU)){e.setCancelled(true);if(e.getRawSlot()==11||e.getRawSlot()==15)openCreate(p);else if(e.getRawSlot()==22)p.closeInventory();return;}
        if(title.equals(CREATE)){e.setCancelled(true);if(e.getRawSlot()==13)openTiers(p);else if(e.getRawSlot()==22)openMain(p);return;}
        if(title.equals("§0БОЧКА / УРОВЕНЬ ЛУТА")){
            e.setCancelled(true);if(e.getRawSlot()==22){openCreate(p);return;}
            ItemStack it=e.getCurrentItem();if(it==null||it.getItemMeta()==null||it.getItemMeta().getLore()==null)return;
            for(String line:it.getItemMeta().getLore())if(line.startsWith("§0tier:")){String tier=line.substring(7);if(e.isRightClick())openLootEditor(p,tier);else startEvent(p,tier);return;}
        }
        if(title.startsWith(LOOT_PREFIX)){
            if(!editing.containsKey(p.getUniqueId()))e.setCancelled(true);
            else if(e.getRawSlot()>=54)e.setCancelled(true);
        }
    }
    @EventHandler public void drag(InventoryDragEvent e){if(!(e.getWhoClicked() instanceof Player p))return;if(e.getView().getTitle().startsWith(LOOT_PREFIX)&&!owner(p))e.setCancelled(true);}
    @EventHandler public void close(InventoryCloseEvent e){
        if(!(e.getPlayer() instanceof Player p))return;
        String tier=editing.get(p.getUniqueId());
        if(tier==null||!e.getView().getTitle().equals(LOOT_PREFIX+tier)||!owner(p))return;
        editing.remove(p.getUniqueId());
        List<ItemStack> contents=new ArrayList<>();for(ItemStack it:e.getInventory().getContents())if(it!=null&&!it.getType().isAir())contents.add(it.clone());
        plugin.getConfig().set("events.mystery_barrel.loot."+tier,contents);plugin.saveConfig();
        p.sendMessage("§aЛут уровня «"+tier+"» сохранён: "+contents.size()+" предметов.");
    }
    private void startEvent(Player owner,String tier){
        World world=owner.getWorld();
        int radius=Math.max(100,plugin.getConfig().getInt("events.mystery_barrel.radius",1500));
        Location center=world.getSpawnLocation();Random random=new Random();Location chosen=null;
        for(int attempt=0;attempt<80;attempt++){
            int x=center.getBlockX()+random.nextInt(radius*2+1)-radius;
            int z=center.getBlockZ()+random.nextInt(radius*2+1)-radius;
            if((long)(x-center.getBlockX())*(x-center.getBlockX())+(long)(z-center.getBlockZ())*(z-center.getBlockZ())>(long)radius*radius)continue;
            int y=world.getHighestBlockYAt(x,z)+1;
            if(y<world.getMinHeight()||y>=world.getMaxHeight()-1)continue;
            Location at=new Location(world,x,y,z);
            if(at.getBlock().getType().isAir()&&at.clone().add(0,1,0).getBlock().getType().isAir()){chosen=at;break;}
        }
        if(chosen==null){owner.sendMessage("§cНе удалось найти безопасное место для бочки.");return;}
        final Location barrelLocation=chosen;
        barrelLocation.getBlock().setType(Material.BARREL);
        Barrel barrel=(Barrel)barrelLocation.getBlock().getState();
        List<?> loot=plugin.getConfig().getList("events.mystery_barrel.loot."+tier,List.of());
        int added=0;for(Object value:loot)if(value instanceof ItemStack stack&&!stack.getType().isAir()){barrel.getInventory().addItem(stack.clone()).values().forEach(extra->world.dropItemNaturally(barrelLocation,extra));added++;}
        barrel.update(true,false);
        String msg="§6§l✦ ЗАГАДОЧНАЯ БОЧКА §8» §fПоявилась бочка с лутом §e"+tier+" §fуровня! §bКоординаты: §f"+world.getName()+" "+barrelLocation.getBlockX()+" "+barrelLocation.getBlockY()+" "+barrelLocation.getBlockZ();
        Bukkit.broadcastMessage(msg);world.playSound(barrelLocation,Sound.BLOCK_ENDER_CHEST_OPEN,1f,0.8f);world.spawnParticle(Particle.END_ROD,barrelLocation.clone().add(.5,1,.5),35,.4,.5,.4,.03);
        owner.sendMessage("§aИвент запущен. Предметов в наборе: "+added+".");
    }
}
