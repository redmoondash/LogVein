package com.example.logvein;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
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
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffectType;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

public class LogVeinPlugin extends JavaPlugin implements Listener, CommandExecutor, TabCompleter {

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
    private static final String BOT_NAME = "afk";
    private static final String BOT_TAG = "logvein_afk";
    private static final String AFK_MESSAGE = "<afk> by habiba";
    private static final long ONE_MINUTE_TICKS = 1200L;

    // =====================================================
    // Enable / bot management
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

    private void ensureBot() {
        // إذا الأدمن حذفه بالأمر، ما نرجعه تلقائياً
        if (!getConfig().getBoolean(CONFIG_ENABLED, true)) return;

        World world = getServer().getWorlds().get(0);
        Location spawn = world.getSpawnLocation();
        world.addPluginChunkTicket(spawn.getBlockX() >> 4, spawn.getBlockZ() >> 4, this);
        world.getChunkAt(spawn);

        Entity existing = findBot();
        if (existing instanceof Mannequin m) {
            // نعيد تطبيق الإعدادات على البوت الموجود (يشيل الشفافية القديمة مثلاً)
            applyBotSettings(m);
            return;
        }
        spawnBot(spawn);
    }

    private Entity findBot() {
        // أولاً: نجرب بالـ UUID المحفوظ
        String id = getConfig().getString(CONFIG_UUID);
        if (id != null) {
            try {
                Entity e = getServer().getEntity(UUID.fromString(id));
                if (e != null && e.isValid()) return e;
            } catch (IllegalArgumentException ignored) {
            }
        }

        // احتياط: نفتش بالـ spawn chunk عن البوت بالـ tag
        World world = getServer().getWorlds().get(0);
        Location spawn = world.getSpawnLocation();
        for (Entity e : spawn.getChunk().getEntities()) {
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
        saveConfig();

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
    // Commands: /afkbot spawn | remove | status
    // =====================================================

    @Override
    public boolean onCommand(CommandSender sender, Command cmd, String label, String[] args) {
        if (args.length == 0) {
            sender.sendMessage("الاستعمال: /afkbot <spawn|remove|status>");
            return true;
        }

        switch (args[0].toLowerCase()) {
            case "spawn" -> {
                if (!sender.hasPermission("logvein.afkbot.spawn")) {
                    sender.sendMessage("ما عندك صلاحية.");
                    return true;
                }
                getConfig().set(CONFIG_ENABLED, true);
                saveConfig();
                ensureBot();
                sender.sendMessage("البوت موجود الحين.");
            }
            case "remove" -> {
                if (!sender.hasPermission("logvein.afkbot.remove")) {
                    sender.sendMessage("هذا الأمر للأدمن بس.");
                    return true;
                }
                getConfig().set(CONFIG_ENABLED, false);
                Entity bot = findBot();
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
            default -> sender.sendMessage("أمر غير معروف. الاستعمال: /afkbot <spawn|remove|status>");
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command cmd, String alias, String[] args) {
        if (args.length == 1) return List.of("spawn", "remove", "status");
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
package com.example.logvein;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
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
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffectType;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

public class LogVeinPlugin extends JavaPlugin implements Listener, CommandExecutor, TabCompleter {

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
    private static final String BOT_NAME = "afk";
    private static final String BOT_TAG = "logvein_afk";
    private static final String AFK_MESSAGE = "<afk> by habiba";
    private static final long ONE_MINUTE_TICKS = 1200L;

    // =====================================================
    // Enable / bot management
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

    private void ensureBot() {
        // إذا الأدمن حذفه بالأمر، ما نرجعه تلقائياً
        if (!getConfig().getBoolean(CONFIG_ENABLED, true)) return;

        World world = getServer().getWorlds().get(0);
        Location spawn = world.getSpawnLocation();
        world.addPluginChunkTicket(spawn.getBlockX() >> 4, spawn.getBlockZ() >> 4, this);
        world.getChunkAt(spawn);

        Entity existing = findBot();
        if (existing instanceof Mannequin m) {
            // نعيد تطبيق الإعدادات على البوت الموجود (يشيل الشفافية القديمة مثلاً)
            applyBotSettings(m);
            return;
        }
        spawnBot(spawn);
    }

    private Entity findBot() {
        // أولاً: نجرب بالـ UUID المحفوظ
        String id = getConfig().getString(CONFIG_UUID);
        if (id != null) {
            try {
                Entity e = getServer().getEntity(UUID.fromString(id));
                if (e != null && e.isValid()) return e;
            } catch (IllegalArgumentException ignored) {
            }
        }

        // احتياط: نفتش بالـ spawn chunk عن البوت بالـ tag
        World world = getServer().getWorlds().get(0);
        Location spawn = world.getSpawnLocation();
        for (Entity e : spawn.getChunk().getEntities()) {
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
        saveConfig();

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
    // Commands: /afkbot spawn | remove | status
    // =====================================================

    @Override
    public boolean onCommand(CommandSender sender, Command cmd, String label, String[] args) {
        if (args.length == 0) {
            sender.sendMessage("الاستعمال: /afkbot <spawn|remove|status>");
            return true;
        }

        switch (args[0].toLowerCase()) {
            case "spawn" -> {
                if (!sender.hasPermission("logvein.afkbot.spawn")) {
                    sender.sendMessage("ما عندك صلاحية.");
                    return true;
                }
                getConfig().set(CONFIG_ENABLED, true);
                saveConfig();
                ensureBot();
                sender.sendMessage("البوت موجود الحين.");
            }
            case "remove" -> {
                if (!sender.hasPermission("logvein.afkbot.remove")) {
                    sender.sendMessage("هذا الأمر للأدمن بس.");
                    return true;
                }
                getConfig().set(CONFIG_ENABLED, false);
                Entity bot = findBot();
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
            default -> sender.sendMessage("أمر غير معروف. الاستعمال: /afkbot <spawn|remove|status>");
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command cmd, String alias, String[] args) {
        if (args.length == 1) return List.of("spawn", "remove", "status");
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
