package ru.rulexworld.challenger;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.command.*;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.util.*;
import java.io.File;

public final class ChallengerPlugin extends JavaPlugin implements Listener, CommandExecutor {
    private static final String MENU_TITLE = "✦ CHALLENGER";
    private static final List<Material> HUNT_BLOCKS = List.of(
            Material.DIAMOND_ORE, Material.GOLD_ORE, Material.REDSTONE_ORE,
            Material.LAPIS_ORE, Material.EMERALD_ORE, Material.AMETHYST_BLOCK,
            Material.COPPER_ORE, Material.OBSIDIAN, Material.MOSS_BLOCK,
            Material.HONEY_BLOCK, Material.PACKED_ICE, Material.CALCITE
    );

    private Session session;

    @Override
    public void onEnable() {
        // Create the config on disk instead of depending on an embedded resource.
        // This also makes startup resilient to older/remapped jars missing config.yml.
        if (!getDataFolder().exists() && !getDataFolder().mkdirs()) {
            throw new IllegalStateException("Could not create plugin data folder: " + getDataFolder());
        }
        File configFile = new File(getDataFolder(), "config.yml");
        if (!configFile.exists()) {
            getConfig().set("records", new HashMap<String, Object>());
            saveConfig();
        }

        PluginCommand challengerCommand = getCommand("challenger");
        if (challengerCommand == null) {
            throw new IllegalStateException("Command 'challenger' is missing from plugin.yml");
        }
        challengerCommand.setExecutor(this);
        getServer().getPluginManager().registerEvents(this, this);
        getLogger().info("CHALLENGER Paper edition enabled.");
    }

    @Override
    public void onDisable() {
        stopSession("Плагин выключен.", false);
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length > 0 && args[0].equalsIgnoreCase("stop")) {
            if (!sender.hasPermission("challenger.admin")) {
                sender.sendMessage("§cНедостаточно прав.");
                return true;
            }
            if (session == null) sender.sendMessage("§cАктивного испытания нет.");
            else stopSession("Испытание остановлено администратором.", true);
            return true;
        }
        if (!(sender instanceof Player player)) {
            sender.sendMessage("Команда доступна игроку. Для остановки: challenger stop");
            return true;
        }
        openMainMenu(player);
        return true;
    }

    private void openMainMenu(Player player) {
        MenuHolder holder = new MenuHolder(MenuPage.MAIN, null);
        Inventory inv = holder.create(27, Component.text(MENU_TITLE, NamedTextColor.GOLD));
        inv.setItem(10, item(Material.IRON_DOOR, "§eQUICK ESCAPE",
                "§7Сбеги из тюремного лабиринта.", "§8Загадки • Паркур • Таймер", "§aНажми, чтобы настроить"));
        inv.setItem(13, item(Material.FEATHER, "§ePARKOUR",
                "§7Пройди трассу быстрее друзей.", "§8Чекпоинты • Гонка • Таймер", "§aНажми, чтобы настроить"));
        inv.setItem(16, item(Material.COMPASS, "§eBLOCK HUNT",
                "§7Найди выбранный блок первым.", "§8Одна цель для всех игроков", "§aНажми, чтобы начать"));
        inv.setItem(22, item(Material.BOOK, "§fИНФОРМАЦИЯ",
                "§7Играй с друзьями на этом сервере.", "§7Все участники онлайн попадут в раунд."));
        player.openInventory(inv);
    }

    private void openSetup(Player player, Mode mode) {
        MenuHolder holder = new MenuHolder(MenuPage.SETUP, mode);
        Inventory inv = holder.create(27, Component.text("✦ " + mode.title, NamedTextColor.GOLD));
        inv.setItem(11, item(mode.icon, "§e" + mode.title, "§7" + mode.description));
        inv.setItem(13, item(Material.PLAYER_HEAD, "§fУЧАСТНИКИ",
                "§7В испытание попадут все онлайн-игроки."));
        inv.setItem(15, item(Material.LIME_CONCRETE, "§aНАЧАТЬ ИСПЫТАНИЕ",
                "§7Запустить раунд прямо сейчас."));
        inv.setItem(22, item(Material.ARROW, "§fНАЗАД"));
        player.openInventory(inv);
    }

    @EventHandler
    public void onMenuClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        if (!(event.getInventory().getHolder(false) instanceof MenuHolder holder)) return;
        event.setCancelled(true);
        if (event.getClickedInventory() != event.getView().getTopInventory()) return;
        int slot = event.getRawSlot();
        if (holder.page == MenuPage.MAIN) {
            switch (slot) {
                case 10 -> openSetup(player, Mode.ESCAPE);
                case 13 -> openSetup(player, Mode.PARKOUR);
                case 16 -> start(player, Mode.HUNT);
                default -> { }
            }
        } else if (slot == 22) {
            openMainMenu(player);
        } else if (slot == 15 && holder.mode != null) {
            start(player, holder.mode);
        }
    }

    private void start(Player starter, Mode mode) {
        if (session != null) {
            starter.sendMessage("§cСначала завершите текущее испытание: /challenger stop");
            return;
        }
        List<Player> players = new ArrayList<>(Bukkit.getOnlinePlayers());
        if (players.isEmpty()) return;
        if (mode == Mode.HUNT) {
            Material target = HUNT_BLOCKS.get(new Random().nextInt(HUNT_BLOCKS.size()));
            session = Session.hunt(target, players);
            broadcast("§6§lBLOCK HUNT §7Найдите и сломайте блок §e" + nice(target) + "§7! Время пошло.");
        } else {
            Location origin = starter.getLocation().getBlock().getLocation().add(0, 40, 0);
            session = new Session(mode, origin, players);
            buildArena(session);
            for (Player p : players) {
                p.teleport(session.start.clone().add(0.5, 1, 0.5));
                p.setFallDistance(0);
            }
            broadcast("§6§lCHALLENGER §7Началось испытание §e" + mode.title + "§7! Участников: §f" + players.size());
        }
        session.startedAt = System.currentTimeMillis();
        session.task = Bukkit.getScheduler().runTaskTimer(this, this::tick, 20L, 20L);
        starter.closeInventory();
    }

    private void buildArena(Session s) {
        World world = s.start.getWorld();
        int x = s.start.getBlockX(), y = s.start.getBlockY(), z = s.start.getBlockZ();
        // Clear only the compact build volume; every changed block is snapshotted for restoration.
        for (int dx = -4; dx <= 4; dx++) for (int dy = -1; dy <= 5; dy++) for (int dz = -4; dz <= 34; dz++)
            set(s, world.getBlockAt(x + dx, y + dy, z + dz), Material.AIR);

        if (s.mode == Mode.PARKOUR) {
            set(s, world.getBlockAt(x, y - 1, z), Material.SMOOTH_STONE);
            for (int i = 1; i <= 12; i++) {
                int px = x + (i % 3 - 1) * (i < 5 ? 2 : 3);
                int pz = z + i * 2;
                Material platform = i % 4 == 0 ? Material.GOLD_BLOCK : Material.POLISHED_ANDESITE;
                for (int dx = 0; dx < 2; dx++) for (int dz = 0; dz < 2; dz++)
                    set(s, world.getBlockAt(px + dx, y - (i % 3 == 0 ? 1 : 0), pz + dz), platform);
            }
            s.finishZ = z + 27;
            for (int dx = -2; dx <= 3; dx++) set(s, world.getBlockAt(x + dx, y - 1, s.finishZ), Material.EMERALD_BLOCK);
            s.checkpoint = s.start.clone();
        } else {
            // Small enclosed escape room with three colored puzzle targets.
            for (int dx = -4; dx <= 4; dx++) for (int dz = 0; dz <= 18; dz++) {
                set(s, world.getBlockAt(x + dx, y - 1, z + dz), Material.DEEPSLATE_TILES);
                set(s, world.getBlockAt(x + dx, y + 4, z + dz), Material.DEEPSLATE_BRICKS);
            }
            for (int dz = 0; dz <= 18; dz++) for (int dy = 0; dy <= 4; dy++) {
                set(s, world.getBlockAt(x - 4, y + dy, z + dz), Material.DEEPSLATE_BRICKS);
                set(s, world.getBlockAt(x + 4, y + dy, z + dz), Material.DEEPSLATE_BRICKS);
            }
            for (int dx = -4; dx <= 4; dx++) for (int dy = 0; dy <= 4; dy++) {
                set(s, world.getBlockAt(x + dx, y + dy, z), Material.DEEPSLATE_BRICKS);
                if (dx != 0 || dy < 2) set(s, world.getBlockAt(x + dx, y + dy, z + 18), Material.DEEPSLATE_BRICKS);
            }
            set(s, world.getBlockAt(x - 2, y, z + 7), Material.RED_CONCRETE);
            set(s, world.getBlockAt(x, y, z + 7), Material.BLUE_CONCRETE);
            set(s, world.getBlockAt(x + 2, y, z + 7), Material.LIME_CONCRETE);
            for (int dy = 0; dy < 3; dy++) set(s, world.getBlockAt(x, y + dy, z + 18), Material.IRON_BARS);
            s.finishZ = z + 17;
        }
    }

    private void set(Session s, Block block, Material material) {
        s.original.putIfAbsent(block.getLocation(), block.getState());
        block.setType(material, false);
    }

    @EventHandler(ignoreCancelled = true)
    public void onBlockBreak(BlockBreakEvent event) {
        if (session == null) return;
        if (!session.players.contains(event.getPlayer().getUniqueId())) return;
        if (session.mode == Mode.HUNT) {
            if (event.getBlock().getType() == session.target) {
                Player winner = event.getPlayer();
                broadcast("§6§lBLOCK HUNT §e" + winner.getName() + " §7нашёл цель и победил!");
                record(winner, Mode.HUNT, elapsed());
                stopSession("§aРаунд завершён.", true);
            }
            return;
        }
        if (session.mode != Mode.ESCAPE || !insideArena(event.getBlock().getLocation())) return;
        event.setCancelled(true);
        Material[] order = {Material.RED_CONCRETE, Material.BLUE_CONCRETE, Material.LIME_CONCRETE};
        if (session.puzzleStep < order.length && event.getBlock().getType() == order[session.puzzleStep]) {
            event.getBlock().setType(Material.AIR, false);
            session.puzzleStep++;
            event.getPlayer().sendMessage("§aВерно! §7Этап загадки: §e" + session.puzzleStep + "/3");
            if (session.puzzleStep == 3) {
                Location door = session.start.clone().add(0, 0, 18);
                for (int dy = 0; dy < 3; dy++) {
                    Block b = door.clone().add(0, dy, 0).getBlock();
                    session.original.putIfAbsent(b.getLocation(), b.getState());
                    b.setType(Material.AIR, false);
                }
                broadcast("§aЗагадка решена! Выход открыт — бегите к финишу!");
            }
        } else {
            event.getPlayer().sendMessage("§cНеверный символ. Попробуй ещё раз.");
        }
    }

    @EventHandler
    public void onMove(PlayerMoveEvent event) {
        if (session == null || event.getTo() == null || session.mode == Mode.HUNT) return;
        if (!session.players.contains(event.getPlayer().getUniqueId())) return;
        if (event.getTo().getY() < session.start.getY() - 5) {
            event.getPlayer().teleport(session.mode == Mode.PARKOUR ? session.checkpoint : session.start);
            event.getPlayer().setFallDistance(0);
            return;
        }
        if (event.getTo().getBlockZ() >= session.finishZ && event.getTo().getBlockZ() <= session.finishZ + 2) {
            if (session.mode == Mode.ESCAPE && session.puzzleStep < 3) return;
            Player winner = event.getPlayer();
            long time = elapsed();
            broadcast("§6§lCHALLENGER §e" + winner.getName() + " §7прошёл " + session.mode.title + " за §f" + format(time) + "§7!");
            record(winner, session.mode, time);
            stopSession("§aИспытание завершено.", true);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        if (session == null) return;
        session.players.remove(event.getPlayer().getUniqueId());
        if (session.players.isEmpty()) stopSession("Все участники вышли. Раунд завершён.", true);
    }

    private void tick() {
        if (session == null) return;
        long seconds = elapsed() / 1000;
        if (seconds >= 600) {
            stopSession("§cВремя вышло. Испытание завершено.", true);
            return;
        }
        if (seconds % 15 == 0) {
            String objective = session.mode == Mode.HUNT ? "Цель: " + nice(session.target)
                    : session.mode == Mode.ESCAPE ? "Загадка: " + session.puzzleStep + "/3" : "Доберись до финиша!";
            for (UUID id : session.players) {
                Player p = Bukkit.getPlayer(id);
                if (p != null) p.sendActionBar(Component.text(session.mode.title + " • " + format(elapsed()) + " • " + objective, NamedTextColor.GOLD));
            }
        }
    }

    private boolean insideArena(Location loc) {
        if (session == null || session.start.getWorld() != loc.getWorld()) return false;
        Location a = session.start;
        return Math.abs(loc.getBlockX() - a.getBlockX()) <= 5
                && loc.getBlockY() >= a.getBlockY() - 2 && loc.getBlockY() <= a.getBlockY() + 6
                && loc.getBlockZ() >= a.getBlockZ() - 2 && loc.getBlockZ() <= a.getBlockZ() + 35;
    }

    private long elapsed() { return session == null ? 0 : System.currentTimeMillis() - session.startedAt; }

    private void record(Player player, Mode mode, long millis) {
        String key = "records." + mode.name().toLowerCase(Locale.ROOT) + "." + player.getUniqueId();
        long old = getConfig().getLong(key, Long.MAX_VALUE);
        if (millis < old) {
            getConfig().set(key, millis);
            getConfig().set(key + "-name", player.getName());
            saveConfig();
            player.sendMessage("§aНовый личный рекорд: §e" + format(millis));
        }
    }

    private void stopSession(String message, boolean announce) {
        if (session == null) return;
        Session old = session;
        session = null;
        if (old.task != null) old.task.cancel();
        for (Map.Entry<Location, BlockState> entry : old.original.entrySet()) entry.getValue().update(true, false);
        if (announce) broadcast("§6CHALLENGER §7" + message);
    }

    private void broadcast(String message) {
        Bukkit.broadcastMessage(message);
    }

    private ItemStack item(Material material, String name, String... lore) {
        ItemStack stack = new ItemStack(material);
        ItemMeta meta = stack.getItemMeta();
        meta.setDisplayName(name);
        meta.setLore(Arrays.asList(lore));
        stack.setItemMeta(meta);
        return stack;
    }

    private String nice(Material material) {
        return material.name().toLowerCase(Locale.ROOT).replace('_', ' ');
    }

    private String format(long millis) {
        long seconds = millis / 1000;
        return String.format(Locale.ROOT, "%02d:%02d", seconds / 60, seconds % 60);
    }

    private enum Mode {
        ESCAPE(Material.IRON_DOOR, "QUICK ESCAPE", "Реши загадку и доберись до выхода."),
        PARKOUR(Material.FEATHER, "PARKOUR", "Преодолей полосу препятствий."),
        HUNT(Material.COMPASS, "BLOCK HUNT", "Найди и сломай выбранный блок первым.");

        final Material icon;
        final String title;
        final String description;
        Mode(Material icon, String title, String description) {
            this.icon = icon; this.title = title; this.description = description;
        }
    }

    private enum MenuPage { MAIN, SETUP }

    private static final class MenuHolder implements InventoryHolder {
        final MenuPage page;
        final Mode mode;
        Inventory inventory;
        MenuHolder(MenuPage page, Mode mode) { this.page = page; this.mode = mode; }
        Inventory create(int size, Component title) {
            inventory = Bukkit.createInventory(this, size, title);
            return inventory;
        }
        @Override public Inventory getInventory() { return inventory; }
    }

    private static final class Session {
        final Mode mode;
        final Set<UUID> players = new HashSet<>();
        final Map<Location, BlockState> original = new LinkedHashMap<>();
        final Location start;
        Material target;
        int puzzleStep;
        int finishZ;
        Location checkpoint;
        long startedAt;
        BukkitTask task;

        Session(Mode mode, Location start, Collection<Player> players) {
            this.mode = mode; this.start = start.clone();
            for (Player p : players) this.players.add(p.getUniqueId());
            this.checkpoint = start.clone();
        }
        static Session hunt(Material target, Collection<Player> players) {
            Session s = new Session(Mode.HUNT, players.iterator().next().getLocation(), players);
            s.target = target;
            return s;
        }
    }
}
