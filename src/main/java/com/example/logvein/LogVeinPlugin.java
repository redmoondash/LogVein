package com.example.logvein;

import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.LinkedHashSet;
import java.util.Set;

public class LogVeinPlugin extends JavaPlugin implements Listener {

    private static final int MAX_BLOCKS = 64;

    @Override
    public void onEnable() {
        getServer().getPluginManager().registerEvents(this, this);
    }

    @EventHandler
    public void onBreak(BlockBreakEvent event) {
        Player player = event.getPlayer();
        Block origin = event.getBlock();

        if (!Tag.LOGS.isTagged(origin.getType())) return;

        ItemStack tool = player.getInventory().getItemInMainHand();
        if (!tool.getType().name().endsWith("_AXE")) return;

        Set<Block> vein = findVein(origin);
        vein.remove(origin);

        for (Block block : vein) {
            if (player.getGameMode() != GameMode.CREATIVE) {
                if (!damageTool(player, tool)) break;
            }
            block.breakNaturally(tool);
        }
    }

    private Set<Block> findVein(Block origin) {
        Set<Block> result = new LinkedHashSet<>();
        Set<Block> visited = new LinkedHashSet<>();
        Deque<Block> queue = new ArrayDeque<>();

        Material type = origin.getType();
        queue.add(origin);
        visited.add(origin);

        while (!queue.isEmpty() && result.size() < MAX_BLOCKS) {
            Block current = queue.poll();
            result.add(current);

            for (Block next : neighbors(current)) {
                if (next.getType() != type) continue;
                if (visited.add(next)) {
                    queue.add(next);
                }
            }
        }
        return result;
    }

    private Block[] neighbors(Block b) {
        return new Block[]{
                b.getRelative(1, 0, 0),
                b.getRelative(-1, 0, 0),
                b.getRelative(0, 1, 0),
                b.getRelative(0, -1, 0),
                b.getRelative(0, 0, 1),
                b.getRelative(0, 0, -1)
        };
    }

    private boolean damageTool(Player player, ItemStack tool) {
        if (!(tool.getItemMeta() instanceof Damageable meta)) return true;

        int newDamage = meta.getDamage() + 1;
        if (newDamage >= tool.getType().getMaxDurability()) {
            return false;
        }

        meta.setDamage(newDamage);
        tool.setItemMeta(meta);
        player.getInventory().setItemInMainHand(tool);
        return true;
    }
}
