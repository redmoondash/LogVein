package com.yuna;

import com.comphenix.protocol.PacketType;
import com.comphenix.protocol.ProtocolLibrary;
import com.comphenix.protocol.events.PacketContainer;
import com.comphenix.protocol.wrappers.EnumWrappers;
import com.comphenix.protocol.wrappers.EnumWrappers.PlayerInfoAction;
import com.comphenix.protocol.wrappers.PlayerInfoData;
import com.comphenix.protocol.wrappers.WrappedGameProfile;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Chunk;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.type.Leaves;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Mannequin;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffectType;

import java.lang.reflect.InvocationTargetException;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

public class AFKBot extends JavaPlugin implements Listener, CommandExecutor, TabCompleter {

    // ===== Vein mining =====
    private static final int MAX_BLOCKS = 64;
    private static final int MAX_LEAVES = 256;
    private static final int LEAF_RANGE = 4;

    private static final List<Tag<Material>> ORE_TAGS = List.of(
            Tag.COAL_ORES, Tag.IRON_ORES, Tag.COPPER_ORES, Tag.GOLD_ORES,
            Tag.REDSTONE_ORES, Tag.EMERALD_ORES, Tag.LAPIS_ORES, Tag.DIAMOND_ORES
    );

    // ===== AFK bot =====
    private static final String CONFIG_UUID = "afk-bot";
    private static final String CONFIG_ENABLED = "afk-bot-enabled";
    private static final String CONFIG_HOME = "afk-bot-home";
    private static final String BOT_NAME = "afk";
    private static final String BOT_TAG = "afkbot_npc";
    private static final String AFK_MESSAGE = "<afk> by habiba";
    private static final long ONE_MINUTE_TICKS = 1200L;

    // =====================================================
    // Enable
    // =====================================================

    @Override
    public void onEnable() {
        getServer().getPluginManager().registerEvents(this, this);

        getCommand("afkbot").setExecutor(this);
        getCommand("afkbot").setTabCompleter(this);

        getServer().getScheduler().runTask(this, this::keepAlive);
        getServer().getScheduler().runTaskTimer(this, this::keepAlive, ONE_MINUTE_TICKS, ONE_MINUTE_TICKS);
    }

    private void keepAlive() {
        ensureBot();
        if (!getServer().getOnlinePlayers().isEmpty()) {
            getServer().broadcast(Component.text(AFK_MESSAGE));
        }
    }

    // =====================================================
    // Join: نضيف البوت لقائمة Tab لأي لاعب يدخل
    // =====================================================

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        // نستنى شوي عشان الـ client يكون جاهز يستقبل الحزم
        getServer().getScheduler().runTaskLater(this, () -> {
            UUID id = botUuid();
            if (id != null && player.isOnline()) {
                tabAdd(player, id);
            }
        }, 20L);
    }

    // =====================================================
    // Bot management
    // =====================================================

    private void ensureBot() {
        // إذا الأدمن حذفه بالأمر، ما نرجعه تلقائياً
        if (!getConfig().getBoolean(CONFIG_ENABLED, true)) return;

        Location home = loadHome();
        World world = home.getWorld();
        world.addPluginChunkTicket(home.getBlockX() >> 4, home.getBlockZ() >> 4, this);
        world.getChunkAt(home);

        Entity existing = findBot();
        if (existing instanceof Mannequin m) {
            // نعيد تطبيق الإعدادات على البوت الموجود
            applyBotSettings(m);
            return;
        }
        spawnBot(home);
    }

    private Location loadHome() {
        String name = getConfig().getString(CONFIG_HOME + ".world");
        World w = name == null ? null : getServer().getWorld(name);
        if (w == null) {
            return getServer().getWorlds().get(0).getSpawnLocation();
        }
        return new Location(
                w,
                getConfig().getDouble(CONFIG_HOME + ".x"),
                getConfig().getDouble(CONFIG_HOME + ".y"),
                getConfig().getDouble(CONFIG_HOME + ".z")
        );
    }

    private void saveHome(Location loc) {
        getConfig().set(CONFIG_HOME + ".world", loc.getWorld().getName());
        getConfig().set(CONFIG_HOME + ".x", loc.getX());
        getConfig().set(CONFIG_HOME + ".y", loc.getY());
        getConfig().set(CONFIG_HOME + ".z", loc.getZ());
        saveConfig();
    }

    private void setHome(Location newLoc) {
        Location old = loadHome();
        old.getWorld().removePluginChunkTicket(old.getBlockX() >> 4, old.getBlockZ() >> 4, this);

        saveHome(newLoc);
        newLoc.getWorld().addPluginChunkTicket(newLoc.getBlockX() >> 4, newLoc.getBlockZ() >> 4, this);
        newLoc.getWorld().getChunkAt(newLoc);
    }

    private UUID botUuid() {
        String id = getConfig().getString(CONFIG_UUID);
        if (id == null) return null;
        try {
            return UUID.fromString(id);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private Entity findBot() {
        // أولاً: نجرب بالـ UUID المحفوظ
        UUID id = botUuid();
        if (id != null) {
            Entity e = getServer().getEntity(id);
            if (e != null && e.isValid()) return e;
        }

        // احتياط: نفتش بالـ chunk حق البوت عن الـ tag
        Chunk chunk = loadHome().getChunk();
        for (Entity e : chunk.getEntities()) {
            if (e instanceof Mannequin && e.getScoreboardTags().contains(BOT_TAG) && e.isValid()) {
                getConfig().set(CONFIG_UUID, e.getUniqueId().toString());
                saveConfig();
                return e;
            }
        }
        return null;
    }

    private void spawnBot(Location loc) {
        Mannequin bot = loc.getWorld().spawn(loc, Mannequin.class, this::applyBotSettings);

        getConfig().set(CONFIG_UUID, bot.getUniqueId().toString());
        saveHome(loc);

        tabAddAll(bot.getUniqueId());
        getServer().broadcast(Component.text(BOT_NAME + " joined the game", NamedTextColor.YELLOW));
    }

    private void applyBotSettings(Mannequin m) {
        m.customName(Component.text(BOT_NAME));
        m.setCustomNameVisible(true);
        m.setInvulnerable(true);
        m.setPersistent(true);
        m.setGravity(false);
        m.setRemoveWhenFarAway(false);
        m.addScoreboardTag(BOT_TAG);
        m.removePotionEffect(PotionEffectType.INVISIBILITY);
    }

    // البوت ما يتضرب من أي أحد (حتى كريتيف)
    @EventHandler
    public void onBotDamage(EntityDamageEvent event) {
        if (event.getEntity() instanceof Mannequin m && m.getScoreboardTags().contains(BOT_TAG)) {
            event.setCancelled(true);
        }
    }

    // =====================================================
    // Tab list (يظهر البوت في قائمة اللاعبين)
    // =====================================================

    private void tabAdd(Player viewer, UUID uuid) {
        try {
            WrappedGameProfile profile = new WrappedGameProfile(uuid, BOT_NAME);
            PlayerInfoData data = new PlayerInfoData(profile, 0, EnumWrappers.NativeGameMode.SURVIVAL, null);

            PacketContainer packet = new PacketContainer(PacketType.Play.Server.PLAYER_INFO);
            packet.getPlayerInfoActions().write(0, EnumSet.of(
                    PlayerInfoAction.ADD_PLAYER,
                    PlayerInfoAction.UPDATE_LISTED,
                    PlayerInfoAction.UPDATE_LATENCY
            ));
            packet.getPlayerInfoDataLists().write(0, List.of(data));

            ProtocolLibrary.getProtocolManager().sendServerPacket(viewer, packet);
        } catch (InvocationTargetException e) {
            getLogger().warning("ما قدرت أرسل حزمة إضافة Tab: " + e.getMessage());
        }
    }

    private void tabRemove(Player viewer, UUID uuid) {
        try {
            PacketContainer packet = new PacketContainer(PacketType.Play.Server.PLAYER_INFO_REMOVE);
            packet.getUUIDLists().write(0, List.of(uuid));

            ProtocolLibrary.getProtocolManager().sendServerPacket(viewer, packet);
        } catch (InvocationTargetException e) {
            getLogger().warning("ما قدرت أرسل حزمة إزالة Tab: " + e.getMessage());
        }
    }

    private void tabAddAll(UUID uuid) {
        for (Player p : getServer().getOnlinePlayers()) {
            tabAdd(p, uuid);
        }
    }

    private void tabRemoveAll(UUID uuid) {
        for (Player p : getServer().getOnlinePlayers()) {
            tabRemove(p, uuid);
        }
    }

    // =====================================================
    // Commands: /afkbot spawn | come | remove | status
    // =====================================================

    @Override
    public boolean onCommand(CommandSender sender, Command cmd, String label, String[] args) {
        if (args.length == 0) {
            sender.sendMessage("الاستعمال: /afkbot <spawn|come|remove|status>");
            return true;
        }

        switch (args[0].toLowerCase()) {
            case "spawn" -> {
                if (!sender.hasPermission("afkbot.spawn")) {
                    sender.sendMessage("ما عندك صلاحية.");
                    return true;
                }
                getConfig().set(CONFIG_ENABLED, true);
                saveConfig();
                ensureBot();
                sender.sendMessage("البوت موجود الحين.");
            }
            case "come" -> {
                if (!(sender instanceof Player player)) {
                    sender.sendMessage("هذا الأمر للاعب بس.");
                    return true;
                }
                if (!sender.hasPermission("afkbot.come")) {
                    sender.sendMessage("ما عندك صلاحية.");
                    return true;
                }
                ensureBot();
                Entity bot = findBot();
                if (bot == null) {
                    sender.sendMessage("ما قدرت ألقى البوت. جرب /afkbot spawn.");
                    return true;
                }
                Location target = player.getLocation();
                setHome(target);
                bot.teleport(target);
                sender.sendMessage("البوت جاي لك.");
            }
            case "remove" -> {
                if (!sender.hasPermission("afkbot.remove")) {
                    sender.sendMessage("هذا الأمر للأدمن بس.");
                    return true;
                }
                getConfig().set(CONFIG_ENABLED, false);
                UUID id = botUuid();
                Entity bot = findBot();
                if (id != null) tabRemoveAll(id);
                if (bot != null) bot.remove();
                getConfig().set(CONFIG_UUID, null);
                saveConfig();

                getServer().broadcast(Component.text(BOT_NAME + " left the game", NamedTextColor.YELLOW));
                sender.sendMessage("تم حذف البوت. ما راح يرجع إلا بـ /afkbot spawn.");
            }
            case "status" -> {
                boolean enabled = getConfig().getBoolean(CONFIG_ENABLED, true);
                boolean alive = findBot() != null;
                sender.sendMessage("مفعّل: " + enabled + " | موجود: " + alive);
            }
            default -> sender.sendMessage("أمر غير معروف. الاستعمال: /afkbot <spawn|come|remove|status>");
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command cmd, String alias, String[] args) {
        if (args.length == 1) return List.of("spawn", "come", "remove", "status");
        return List.of();
    }

    // =====================================================
    // Vein mining
    // =====================================================

    @EventHandler(ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        Player player = event.getPlayer();
        Block origin = event.getBlock();
        ItemStack tool = player.getInventory().getItemInMainHand();
        String toolName = tool.getType().name();

        boolean isLog = Tag.LOGS.isTagged(origin.getType());
        boolean isOre = isOre(origin.getType());

        if (isLog && !toolName.endsWith("_AXE")) return;
        if (isOre && !toolName.endsWith("_PICKAXE")) return;
        if (!isLog && !isOre) return;
        if (isOre && !origin.isPreferredTool(tool)) return;

        boolean creative = player.getGameMode() == GameMode.CREATIVE;

        Set<Block> vein = findVein(origin);
        vein.remove(origin);

        for (Block b : vein) {
            if (creative) {
                b.setType(Material.AIR);
                continue;
            }
            if (!damageTool(player, tool)) break;
            b.breakNaturally(tool);
        }

        if (isLog) {
            for (Block leaf : findLeaves(vein, origin)) {
                if (creative) leaf.setType(Material.AIR);
                else leaf.breakNaturally(tool);
            }
        }
    }

    private Set<Block> findVein(Block origin) {
        Set<Block> found = new LinkedHashSet<>();
        Deque<Block> queue = new ArrayDeque<>();
        Material type = origin.getType();

        queue.add(origin);
        found.add(origin);

        while (!queue.isEmpty() && found.size() < MAX_BLOCKS) {
            Block cur = queue.poll();
            for (int dx = -1; dx <= 1; dx++) {
                for (int dy = -1; dy <= 1; dy++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        if (dx == 0 && dy == 0 && dz == 0) continue;
                        Block nb = cur.getRelative(dx, dy, dz);
                        if (sameKind(type, nb.getType()) && found.add(nb)) {
                            queue.add(nb);
                        }
                    }
                }
            }
        }
        return found;
    }

    private Set<Block> findLeaves(Set<Block> logs, Block origin) {
        Set<Block> result = new LinkedHashSet<>();
        Deque<Block> queue = new ArrayDeque<>();
        Deque<Integer> depth = new ArrayDeque<>();
        Set<Block> seen = new LinkedHashSet<>();

        Set<Block> sources = new LinkedHashSet<>(logs);
        sources.add(origin);
        for (Block b : sources) {
            queue.add(b);
            depth.add(0);
            seen.add(b);
        }

        BlockFace[] faces = {
                BlockFace.UP, BlockFace.DOWN, BlockFace.NORTH,
                BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST
        };

        while (!queue.isEmpty() && result.size() < MAX_LEAVES) {
            Block cur = queue.poll();
            int d = depth.poll();
            if (d >= LEAF_RANGE) continue;

            for (BlockFace face : faces) {
                Block nb = cur.getRelative(face);
                if (!seen.add(nb)) continue;
                if (!Tag.LEAVES.isTagged(nb.getType())) continue;

                BlockData data = nb.getBlockData();
                if (data instanceof Leaves leaves && leaves.isPersistent()) continue;

                result.add(nb);
                queue.add(nb);
                depth.add(d + 1);
            }
        }
        return result;
    }

    private boolean damageTool(Player player, ItemStack tool) {
        if (!(tool.getItemMeta() instanceof Damageable meta)) return true;

        int level = tool.getEnchantmentLevel(Enchantment.UNBREAKING);
        if (level > 0 && Math.random() >= 1.0 / (level + 1)) return true;

        int damage = meta.getDamage() + 1;
        if (damage >= tool.getType().getMaxDurability()) return false;

        meta.setDamage(damage);
        tool.setItemMeta(meta);
        player.getInventory().setItemInMainHand(tool);
        return true;
    }

    private boolean isOre(Material m) {
        return oreFamily(m) != null
                || m == Material.NETHER_QUARTZ_ORE
                || m == Material.NETHER_GOLD_ORE
                || m == Material.ANCIENT_DEBRIS;
    }

    private Tag<Material> oreFamily(Material m) {
        for (Tag<Material> tag : ORE_TAGS) {
            if (tag.isTagged(m)) return tag;
        }
        return null;
    }

    private boolean sameKind(Material a, Material b) {
        if (a == b) return true;
        Tag<Material> family = oreFamily(a);
        return family != null && family.isTagged(b);
    }
}
