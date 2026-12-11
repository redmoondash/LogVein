package com.example.logvein;

import net.kyori.adventure.text.Component;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.type.Leaves;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Mannequin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import java.util.UUID;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

public class LogVeinPlugin extends JavaPlugin implements Listener {

    private static final int MAX_BLOCKS = 64;
    private static final int MAX_LEAVES = 256;
    private static final int LEAF_RANGE = 4;
    private static final long ONE_MINUTE_TICKS = 20L * 60L;
    private static final String AFK_MESSAGE = "<afk> by habiba";

    /** Ore families: stone and deepslate variants count as one vein. */
    private static final List<Tag<Material>> ORE_TAGS = List.of(
            Tag.COAL_ORES, Tag.IRON_ORES, Tag.COPPER_ORES, Tag.GOLD_ORES,
            Tag.REDSTONE_ORES, Tag.EMERALD_ORES, Tag.LAPIS_ORES, Tag.DIAMOND_ORES);

    @Override
    public void onEnable() {
        getServer().getPluginManager().registerEvents(this, this);
        // spawn the bot once the worlds are loaded, then keep checking it every minute
        getServer().getScheduler().runTask(this, this::ensureBot);
        getServer().getScheduler().runTaskTimer(this, () -> {
            ensureBot();
            getServer().broadcast(Component.text(AFK_MESSAGE));
        }, ONE_MINUTE_TICKS, ONE_MINUTE_TICKS);
    }

    /** Makes sure exactly one invulnerable, invisible "afk" body exists at the main world spawn. */
    private void ensureBot() {
        World world = getServer().getWorlds().get(0);
        Location loc = world.getSpawnLocation();
        world.addPluginChunkTicket(loc.getBlockX() >> 4, loc.getBlockZ() >> 4, this);
        world.getChunkAt(loc); // load it so an existing bot can be found

        String id = getConfig().getString("afk-bot");
        if (id != null) {
            try {
                Entity existing = getServer().getEntity(UUID.fromString(id));
                if (existing != null && existing.isValid()) return;
            } catch (IllegalArgumentException ignored) {
            }
        }
        Mannequin bot = world.spawn(loc, Mannequin.class, m -> {
            m.customName(Component.text("afk"));
            m.setCustomNameVisible(false);
            m.setInvulnerable(true);
            m.setPersistent(true);
            m.setGravity(false);
            m.setRemoveWhenFarAway(false);
            m.addPotionEffect(new PotionEffect(PotionEffectType.INVISIBILITY,
                    PotionEffect.INFINITE_DURATION, 0, false, false));
        });
        getConfig().set("afk-bot", bot.getUniqueId().toString());
        saveConfig();
    }

    @EventHandler(ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        Player player = event.getPlayer();
        Block origin = event.getBlock();
        ItemStack tool = player.getInventory().getItemInMainHand();
        String toolName = tool.getType().name();

        boolean log = Tag.LOGS.isTagged(origin.getType());
        boolean ore = isOre(origin.getType());
        if (log && !toolName.endsWith("_AXE")) return;
        if (ore && !toolName.endsWith("_PICKAXE")) return;
        if (!log && !ore) return;

        // Wrong tool tier (e.g. diamond with a stone pickaxe) -> no drops, so don't vein-break.
        if (ore && !origin.isPreferredTool(tool)) return;

        boolean creative = player.getGameMode() == GameMode.CREATIVE;
        Set<Block> vein = findVein(origin);
        vein.remove(origin);

        for (Block block : vein) {
            if (creative) {
                block.setType(Material.AIR);
                continue;
            }
            if (!damageTool(player, tool)) break;
            block.breakNaturally(tool);
        }

        // Leaves: break them with normal drops, but never damage the axe for them.
        if (log) {
            for (Block leaf : findLeaves(vein, origin)) {
                if (creative) {
                    leaf.setType(Material.AIR);
                } else {
                    leaf.breakNaturally(tool);
                }
            }
        }
    }

    /** Natural (non player-placed) leaves connected to the broken logs, within LEAF_RANGE blocks. */
    private Set<Block> findLeaves(Set<Block> logs, Block origin) {
        Set<Block> result = new LinkedHashSet<>();
        Deque<Block> queue = new ArrayDeque<>();
        Deque<Integer> depth = new ArrayDeque<>();
        Set<Block> seen = new LinkedHashSet<>();
        Set<Block> sources = new LinkedHashSet<>(logs);
        sources.add(origin);
        for (Block log : sources) {
            queue.add(log);
            depth.add(0);
            seen.add(log);
        }
        while (!queue.isEmpty() && result.size() < MAX_LEAVES) {
            Block current = queue.poll();
            int d = depth.poll();
            if (d >= LEAF_RANGE) continue;
            for (BlockFace face : new BlockFace[]{BlockFace.UP, BlockFace.DOWN, BlockFace.NORTH,
                    BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST}) {
                Block next = current.getRelative(face);
                if (!seen.add(next)) continue;
                if (!Tag.LEAVES.isTagged(next.getType())) continue;
                if (next.getBlockData() instanceof Leaves data && data.isPersistent()) continue;
                result.add(next);
                queue.add(next);
                depth.add(d + 1);
            }
        }
        return result;
    }

    private boolean isOre(Material m) {
        return oreFamily(m) != null || m == Material.NETHER_QUARTZ_ORE
                || m == Material.NETHER_GOLD_ORE || m == Material.ANCIENT_DEBRIS;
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

    private Set<Block> findVein(Block start) {
        Set<Block> result = new LinkedHashSet<>();
        Set<Block> seen = new LinkedHashSet<>();
        Deque<Block> queue = new ArrayDeque<>();
        Material type = start.getType();
        queue.add(start);
        seen.add(start);
        while (!queue.isEmpty() && result.size() < MAX_BLOCKS) {
            Block current = queue.poll();
            result.add(current);
            for (int dx = -1; dx <= 1; dx++) {
                for (int dy = -1; dy <= 1; dy++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        if (dx == 0 && dy == 0 && dz == 0) continue;
                        Block next = current.getRelative(dx, dy, dz);
                        if (sameKind(type, next.getType()) && seen.add(next)) {
                            queue.add(next);
                        }
                    }
                }
            }
        }
        return result;
    }

    /** Applies one point of durability (respecting Unbreaking). Returns false if the tool must stop here. */
    private boolean damageTool(Player player, ItemStack tool) {
        ItemMeta meta = tool.getItemMeta();
        if (!(meta instanceof Damageable damageable)) return true;
        int unbreaking = tool.getEnchantmentLevel(Enchantment.UNBREAKING);
        if (unbreaking > 0 && Math.random() >= 1.0 / (unbreaking + 1)) return true;
        int damage = damageable.getDamage() + 1;
        if (damage >= tool.getType().getMaxDurability()) return false; // keep the tool alive
        damageable.setDamage(damage);
        tool.setItemMeta(damageable);
        player.getInventory().setItemInMainHand(tool);
        return true;
    }
}
