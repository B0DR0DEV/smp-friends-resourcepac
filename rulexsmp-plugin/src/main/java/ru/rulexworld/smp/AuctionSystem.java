package ru.rulexworld.smp;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.sql.*;
import java.util.*;

final class AuctionSystem implements Listener {
    private static final String TITLE = "&0✦ RULEX SMP &8/ &bАУКЦИОН";
    private final RulexSMP plugin;
    private final Connection db;
    private final Map<UUID, Integer> pages = new HashMap<>();
    private final Map<UUID,Long> pendingBuys = new HashMap<>();

    AuctionSystem(RulexSMP plugin) throws SQLException {
        this.plugin = plugin;
        this.db = plugin.database();
        try (Statement st = db.createStatement()) {
            st.executeUpdate("CREATE TABLE IF NOT EXISTS auction_listings(id INTEGER PRIMARY KEY AUTOINCREMENT, seller TEXT NOT NULL, seller_name TEXT NOT NULL, price INTEGER NOT NULL, item BLOB NOT NULL, created_at INTEGER NOT NULL, expires_at INTEGER NOT NULL)");
            st.executeUpdate("CREATE INDEX IF NOT EXISTS idx_auction_expiry ON auction_listings(expires_at)");
            st.executeUpdate("CREATE TABLE IF NOT EXISTS auction_mail(id INTEGER PRIMARY KEY AUTOINCREMENT, owner TEXT NOT NULL, item BLOB NOT NULL, created_at INTEGER NOT NULL)");
        }
        plugin.getConfig().addDefault("auction.expire-days", 7);
        plugin.getConfig().addDefault("auction.max-listings-per-player", 5);
        plugin.getConfig().addDefault("auction.max-price", 1000000000L);
        plugin.getConfig().options().copyDefaults(true);
        plugin.saveConfig();
        expireListings();
    }

    void register() { Bukkit.getPluginManager().registerEvents(this, plugin); }

    void handleCommand(Player player, String[] args) {
        if (args.length > 0 && args[0].equalsIgnoreCase("sell")) {
            if (args.length < 2) {
                player.sendMessage(plugin.col("&eИспользование: /ah sell <цена>"));
                return;
            }
            try { createListing(player, Long.parseLong(args[1])); }
            catch (NumberFormatException ex) { player.sendMessage(plugin.col("&cУкажи целую цену в коинах.")); }
            return;
        }
        if (args.length > 0 && args[0].equalsIgnoreCase("help")) {
            player.sendMessage(plugin.col("&b/ah &7— открыть аукцион"));
            player.sendMessage(plugin.col("&b/ah sell <цена> &7— выставить предмет в руке"));
            return;
        }
        open(player);
    }

    private void createListing(Player player, long price) {
        if (price < 1 || price > plugin.getConfig().getLong("auction.max-price", 1000000000L)) {
            player.sendMessage(plugin.col("&cЦена должна быть от 1 до 1 000 000 000 coins."));
            return;
        }
        ItemStack held = player.getInventory().getItemInMainHand();
        if (held.getType().isAir()) {
            player.sendMessage(plugin.col("&cВозьми предмет в основную руку."));
            return;
        }
        ItemMeta meta = held.getItemMeta();
        if (meta != null && meta.hasDisplayName() && ChatColor.stripColor(meta.getDisplayName()).toLowerCase(Locale.ROOT).contains("блок привата")) {
            player.sendMessage(plugin.col("&cБлоки привата нельзя выставлять на аукцион."));
            return;
        }
        int limit = Math.max(1, plugin.getConfig().getInt("auction.max-listings-per-player", 5));
        try {
            synchronized (db) {
                try (PreparedStatement ps = db.prepareStatement("SELECT COUNT(*) FROM auction_listings WHERE seller=? AND expires_at>?")) {
                    ps.setString(1, player.getUniqueId().toString()); ps.setLong(2, System.currentTimeMillis());
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next() && rs.getInt(1) >= limit) {
                            player.sendMessage(plugin.col("&cУ тебя уже максимальное количество активных лотов: " + limit));
                            return;
                        }
                    }
                }
                int days = Math.max(1, plugin.getConfig().getInt("auction.expire-days", 7));
                long now = System.currentTimeMillis();
                try (PreparedStatement ps = db.prepareStatement("INSERT INTO auction_listings(seller,seller_name,price,item,created_at,expires_at) VALUES(?,?,?,?,?,?)")) {
                    ps.setString(1, player.getUniqueId().toString());
                    ps.setString(2, player.getName());
                    ps.setLong(3, price);
                    ps.setBytes(4, held.serializeAsBytes());
                    ps.setLong(5, now);
                    ps.setLong(6, now + days * 86400000L);
                    ps.executeUpdate();
                }
            }
            int amount = held.getAmount();
            if (amount <= 1) player.getInventory().setItemInMainHand(null);
            else { held.setAmount(amount - 1); player.getInventory().setItemInMainHand(held); }
            player.sendMessage(plugin.col("&aЛот выставлен на аукцион за &6" + price + " coins&a. Срок: 7 дней."));
            player.playSound(player.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 0.8f, 1.4f);
        } catch (SQLException ex) {
            plugin.getLogger().warning("Auction listing failed: " + ex.getMessage());
            player.sendMessage(plugin.col("&cНе удалось выставить предмет. Он остался у тебя."));
        }
    }

    private void open(Player player) {
        expireListings();
        int page = Math.max(0, pages.getOrDefault(player.getUniqueId(), 0));
        Inventory inv = Bukkit.createInventory(null, 54, plugin.col(TITLE));
        for (int i = 0; i < 54; i++) inv.setItem(i, item(Material.BLACK_STAINED_GLASS_PANE, " "));
        inv.setItem(4, item(Material.GOLD_INGOT, "&b&lRULEX AUCTION",
                "&7Выставляй предметы через &f/ah sell <цена>",
                "&7Срок лота: &f7 дней",
                "&7Баланс: &6" + plugin.balance(player.getUniqueId()) + " coins"));
        int offset = page * 36;
        int found = 0;
        try (PreparedStatement ps = db.prepareStatement("SELECT id,seller,seller_name,price,item,expires_at FROM auction_listings WHERE expires_at>? ORDER BY created_at DESC LIMIT 36 OFFSET ?")) {
            ps.setLong(1, System.currentTimeMillis()); ps.setInt(2, offset);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    long id = rs.getLong("id");
                    UUID seller = UUID.fromString(rs.getString("seller"));
                    ItemStack stack = ItemStack.deserializeBytes(rs.getBytes("item"));
                    ItemStack display = stack.clone();
                    ItemMeta meta = display.getItemMeta();
                    List<String> lore = meta != null && meta.hasLore() ? new ArrayList<>(meta.getLore()) : new ArrayList<>();
                    lore.add(plugin.col("&8━━━━━━━━━━━━"));
                    lore.add(plugin.col("&7Продавец: &f" + rs.getString("seller_name")));
                    lore.add(plugin.col("&7Цена: &6&l" + rs.getLong("price") + " coins"));
                    lore.add(plugin.col(seller.equals(player.getUniqueId()) ? "&eЭто твой лот" : "&aНажми, чтобы купить"));
                    lore.add(plugin.col("&0ah_buy:" + id));
                    if (meta != null) { meta.setLore(lore); display.setItemMeta(meta); }
                    inv.setItem(9 + found++, display);
                }
            }
        } catch (SQLException | IllegalArgumentException ex) {
            plugin.getLogger().warning("Could not load auction page: " + ex.getMessage());
            player.sendMessage(plugin.col("&cНе удалось загрузить аукцион."));
        }
        inv.setItem(45, item(Material.ARROW, "&b← Назад", "&0ah_prev"));
        inv.setItem(46, item(Material.BOOK, "&eМои товары", "&7Посмотреть выставленные лоты", "&0ah_mine"));
        inv.setItem(49, item(Material.BARRIER, "&cЗакрыть"));
        inv.setItem(53, item(Material.ARROW, "&bВперёд →", "&0ah_next"));
        player.openInventory(inv);
    }

    @EventHandler
    public void onClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        String title = ChatColor.stripColor(event.getView().getTitle());
        if (title == null) return;
        title = title.toUpperCase(Locale.ROOT);
        if(title.contains("МОИ ТОВАРЫ")){event.setCancelled(true);ItemStack it=event.getCurrentItem();if(it==null||!it.hasItemMeta()||it.getItemMeta().getLore()==null)return;for(String line:it.getItemMeta().getLore()){String v=ChatColor.stripColor(line);if(v.equals("ah_back")){open(player);return;}if(v.startsWith("ah_return:")){try{returnListing(player,Long.parseLong(v.substring(10)));}catch(NumberFormatException ignored){}return;}}return;}
        if(title.contains("ПОДТВЕРЖДЕНИЕ ПОКУПКИ")){event.setCancelled(true);ItemStack choice=event.getCurrentItem();if(choice==null||!choice.hasItemMeta()||choice.getItemMeta().getLore()==null)return;for(String line:choice.getItemMeta().getLore()){String v=ChatColor.stripColor(line);if(v.equals("ah_confirm_yes")){Long id=pendingBuys.remove(player.getUniqueId());player.closeInventory();if(id!=null)buy(player,id);open(player);return;}if(v.equals("ah_confirm_no")){pendingBuys.remove(player.getUniqueId());open(player);return;}}return;}
        if (!title.contains("АУКЦИОН")) return;
        event.setCancelled(true);
        ItemStack clicked = event.getCurrentItem();
        if (clicked == null || !clicked.hasItemMeta()) return;
        ItemMeta meta = clicked.getItemMeta();
        if (event.getRawSlot() == 49) { player.closeInventory(); return; }
        if (meta == null || meta.getLore() == null) return;
        for (String line : meta.getLore()) {
            String plain = ChatColor.stripColor(line);
            if (plain.equals("ah_prev")) { pages.merge(player.getUniqueId(), -1, Integer::sum); open(player); return; }
            if (plain.equals("ah_next")) { pages.merge(player.getUniqueId(), 1, Integer::sum); open(player); return; }
            if (plain.equals("ah_mine")) { openMine(player); return; }
            if (plain.startsWith("ah_buy:")) {
                try { confirmBuy(player, Long.parseLong(plain.substring(7))); }
                catch (NumberFormatException ignored) {}
                return;
            }
        }
        if (event.getRawSlot() == 49) player.closeInventory();
    }

    @EventHandler
    public void onDrag(InventoryDragEvent event) {
        String title = ChatColor.stripColor(event.getView().getTitle());
        if (title == null) return;
        String normalized = title.toUpperCase(Locale.ROOT);
        if (normalized.contains("АУКЦИОН")
                || normalized.contains("МОИ ТОВАРЫ")
                || normalized.contains("ПОДТВЕРЖДЕНИЕ ПОКУПКИ")) {
            event.setCancelled(true);
        }
    }

    private void confirmBuy(Player player,long id){
        try(PreparedStatement ps=db.prepareStatement("SELECT seller,price,item FROM auction_listings WHERE id=? AND expires_at>?")){
            ps.setLong(1,id);ps.setLong(2,System.currentTimeMillis());try(ResultSet rs=ps.executeQuery()){
                if(!rs.next()){player.sendMessage(plugin.col("&cЛот уже недоступен."));open(player);return;}
                if(rs.getString(1).equals(player.getUniqueId().toString())){player.sendMessage(plugin.col("&cНельзя купить свой лот."));open(player);return;}
                ItemStack stack=ItemStack.deserializeBytes(rs.getBytes(3));long price=rs.getLong(2);pendingBuys.put(player.getUniqueId(),id);
                Inventory inv=Bukkit.createInventory(null,27,plugin.col("&0Подтверждение покупки"));
                inv.setItem(11,item(Material.LIME_WOOL,"&a&lПодтвердить","&7Купить за &6"+price+" coins","&0ah_confirm_yes"));inv.setItem(13,stack);inv.setItem(15,item(Material.RED_WOOL,"&c&lОтмена","&0ah_confirm_no"));player.openInventory(inv);
            }
        }catch(SQLException ex){player.sendMessage(plugin.col("&cНе удалось проверить лот."));open(player);}
    }
    private void openMine(Player player){
        Inventory inv=Bukkit.createInventory(null,54,plugin.col("&0✦ RULEX SMP / МОИ ТОВАРЫ"));
        for(int i=0;i<54;i++)inv.setItem(i,item(Material.BLACK_STAINED_GLASS_PANE," "));
        inv.setItem(4,item(Material.BOOK,"&e&lТвои выставленные товары","&7Нажми на лот, чтобы снять его"));
        try(PreparedStatement ps=db.prepareStatement("SELECT id,price,item FROM auction_listings WHERE seller=? AND expires_at>? ORDER BY created_at DESC LIMIT 36")){
            ps.setString(1,player.getUniqueId().toString());ps.setLong(2,System.currentTimeMillis());try(ResultSet rs=ps.executeQuery()){int slot=9;while(rs.next()&&slot<45){long id=rs.getLong(1),price=rs.getLong(2);ItemStack stack=ItemStack.deserializeBytes(rs.getBytes(3));ItemMeta m=stack.getItemMeta();List<String> lore=m!=null&&m.hasLore()?new ArrayList<>(m.getLore()):new ArrayList<>();lore.add(plugin.col("&7Цена: &6"+price+" coins"));lore.add(plugin.col("&aНажми, чтобы забрать предмет"));lore.add(plugin.col("&0ah_return:"+id));if(m!=null){m.setLore(lore);stack.setItemMeta(m);}inv.setItem(slot++,stack);}}
        }catch(SQLException ex){player.sendMessage(plugin.col("&cНе удалось загрузить твои лоты."));}
        inv.setItem(45,item(Material.ARROW,"&b← Назад","&0ah_back"));player.openInventory(inv);
    }
    private void returnListing(Player player,long id){
        try{synchronized(db){try(PreparedStatement ps=db.prepareStatement("SELECT item FROM auction_listings WHERE id=? AND seller=?")){ps.setLong(1,id);ps.setString(2,player.getUniqueId().toString());try(ResultSet rs=ps.executeQuery()){if(!rs.next()){player.sendMessage(plugin.col("&cЛот не найден."));return;}ItemStack stack=ItemStack.deserializeBytes(rs.getBytes(1));try(PreparedStatement del=db.prepareStatement("DELETE FROM auction_listings WHERE id=? AND seller=?")){del.setLong(1,id);del.setString(2,player.getUniqueId().toString());if(del.executeUpdate()!=1)return;}try(PreparedStatement mail=db.prepareStatement("INSERT INTO auction_mail(owner,item,created_at) VALUES(?,?,?)")){mail.setString(1,player.getUniqueId().toString());mail.setBytes(2,stack.serializeAsBytes());mail.setLong(3,System.currentTimeMillis());mail.executeUpdate();}deliverMail(player);player.sendMessage(plugin.col("&aЛот снят, предмет возвращён."));}}}}catch(SQLException ex){player.sendMessage(plugin.col("&cНе удалось снять лот."));}
        openMine(player);
    }

    private void buy(Player buyer, long id) {
        try {
            synchronized (db) {
                db.setAutoCommit(false);
                try {
                    String sellerRaw, sellerName;
                    long price;
                    ItemStack item;
                    try (PreparedStatement ps = db.prepareStatement("SELECT seller,seller_name,price,item FROM auction_listings WHERE id=? AND expires_at>?")) {
                        ps.setLong(1, id); ps.setLong(2, System.currentTimeMillis());
                        try (ResultSet rs = ps.executeQuery()) {
                            if (!rs.next()) { db.rollback(); buyer.sendMessage(plugin.col("&cЛот уже продан или истёк.")); return; }
                            sellerRaw = rs.getString(1); sellerName = rs.getString(2); price = rs.getLong(3);
                            item = ItemStack.deserializeBytes(rs.getBytes(4));
                        }
                    }
                    UUID seller = UUID.fromString(sellerRaw);
                    if (seller.equals(buyer.getUniqueId())) { db.rollback(); buyer.sendMessage(plugin.col("&cНельзя купить собственный лот.")); return; }
                    if (plugin.balance(buyer.getUniqueId()) < price) { db.rollback(); buyer.sendMessage(plugin.col("&cНедостаточно coins.")); return; }
                    if (!canFit(buyer, item)) { db.rollback(); buyer.sendMessage(plugin.col("&cОсвободи место в инвентаре.")); return; }
                    try (PreparedStatement ps = db.prepareStatement("DELETE FROM auction_listings WHERE id=?")) {
                        ps.setLong(1, id);
                        if (ps.executeUpdate() != 1) { db.rollback(); buyer.sendMessage(plugin.col("&cЛот уже куплен.")); return; }
                    }
                    long buyerBalance = plugin.balance(buyer.getUniqueId()) - price;
                    long sellerBalance = plugin.balance(seller) + price;
                    writeBalance(db, buyer.getUniqueId(), buyerBalance);
                    writeBalance(db, seller, sellerBalance);
                    try (PreparedStatement mail = db.prepareStatement("INSERT INTO auction_mail(owner,item,created_at) VALUES(?,?,?)")) {
                        mail.setString(1, buyer.getUniqueId().toString());
                        mail.setBytes(2, item.serializeAsBytes());
                        mail.setLong(3, System.currentTimeMillis());
                        mail.executeUpdate();
                    }
                    db.commit();
                    plugin.cacheBalance(buyer.getUniqueId(), buyerBalance);
                    plugin.cacheBalance(seller, sellerBalance);
                    deliverMail(buyer);
                    buyer.sendMessage(plugin.col("&aПокупка успешна! &f" + item.getType().name() + " &7за &6" + price + " coins."));
                    Player onlineSeller = Bukkit.getPlayer(seller);
                    if (onlineSeller != null) onlineSeller.sendMessage(plugin.col("&aТвой лот куплен игроком &f" + buyer.getName() + "&a. Получено &6" + price + " coins&a."));
                    buyer.playSound(buyer.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.8f, 1.4f);
                } catch (Exception ex) {
                    db.rollback();
                    throw ex;
                } finally {
                    db.setAutoCommit(true);
                }
            }
        } catch (Exception ex) {
            plugin.getLogger().warning("Auction purchase failed: " + ex.getMessage());
            buyer.sendMessage(plugin.col("&cНе удалось завершить покупку. Попробуй позже."));
        }
    }

    private void writeBalance(Connection connection, UUID uuid, long amount) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement("INSERT INTO players(uuid,coins) VALUES(?,?) ON CONFLICT(uuid) DO UPDATE SET coins=excluded.coins")) {
            ps.setString(1, uuid.toString()); ps.setLong(2, Math.max(0, amount)); ps.executeUpdate();
        }
    }

    private boolean canFit(Player player, ItemStack item) {
        Inventory test = Bukkit.createInventory(null, 36);
        test.setContents(player.getInventory().getStorageContents());
        return test.addItem(item.clone()).isEmpty();
    }

    private void expireListings() {
        if (db == null) return;
        synchronized (db) {
            try {
                db.setAutoCommit(false);
                long now = System.currentTimeMillis();
                try (PreparedStatement ps = db.prepareStatement("SELECT id,seller,item FROM auction_listings WHERE expires_at<=?")) {
                    ps.setLong(1, now);
                    try (ResultSet rs = ps.executeQuery()) {
                        List<long[]> ids = new ArrayList<>();
                        List<String> owners = new ArrayList<>();
                        List<byte[]> items = new ArrayList<>();
                        while (rs.next()) { ids.add(new long[]{rs.getLong(1)}); owners.add(rs.getString(2)); items.add(rs.getBytes(3)); }
                        for (int i = 0; i < ids.size(); i++) {
                            try (PreparedStatement add = db.prepareStatement("INSERT INTO auction_mail(owner,item,created_at) VALUES(?,?,?)")) {
                                add.setString(1, owners.get(i)); add.setBytes(2, items.get(i)); add.setLong(3, now); add.executeUpdate();
                            }
                            try (PreparedStatement del = db.prepareStatement("DELETE FROM auction_listings WHERE id=?")) {
                                del.setLong(1, ids.get(i)[0]); del.executeUpdate();
                            }
                        }
                    }
                }
                db.commit();
            } catch (SQLException ex) {
                try { db.rollback(); } catch (SQLException ignored) {}
                plugin.getLogger().warning("Auction expiry failed: " + ex.getMessage());
            } finally {
                try { db.setAutoCommit(true); } catch (SQLException ignored) {}
            }
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        expireListings();
        Player player = event.getPlayer();
        Bukkit.getScheduler().runTaskLater(plugin, () -> deliverMail(player), 20L);
    }

    private void deliverMail(Player player) {
        try {
            synchronized (db) {
                List<Long> ids = new ArrayList<>();
                List<ItemStack> items = new ArrayList<>();
                try (PreparedStatement ps = db.prepareStatement("SELECT id,item FROM auction_mail WHERE owner=? ORDER BY id")) {
                    ps.setString(1, player.getUniqueId().toString());
                    try (ResultSet rs = ps.executeQuery()) {
                        while (rs.next()) { ids.add(rs.getLong(1)); items.add(ItemStack.deserializeBytes(rs.getBytes(2))); }
                    }
                }
                for (int i = 0; i < ids.size(); i++) {
                    ItemStack item = items.get(i);
                    if (!canFit(player, item)) break;
                    player.getInventory().addItem(item);
                    try (PreparedStatement ps = db.prepareStatement("DELETE FROM auction_mail WHERE id=?")) {
                        ps.setLong(1, ids.get(i)); ps.executeUpdate();
                    }
                    player.sendMessage(plugin.col("&aАукцион: тебе возвращён предмет из истёкшего лота."));
                }
            }
        } catch (SQLException | IllegalArgumentException ex) {
            plugin.getLogger().warning("Auction mailbox delivery failed: " + ex.getMessage());
        }
    }

    private ItemStack item(Material material, String display, String... lore) {
        ItemStack stack = new ItemStack(material);
        ItemMeta meta = stack.getItemMeta();
        meta.setDisplayName(plugin.col(display));
        if (lore.length > 0) {
            List<String> lines = new ArrayList<>();
            for (String line : lore) lines.add(plugin.col(line));
            meta.setLore(lines);
        }
        stack.setItemMeta(meta);
        return stack;
    }
}
