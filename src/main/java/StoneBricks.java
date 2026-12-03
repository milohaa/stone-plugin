import io.papermc.paper.event.packet.PlayerChunkLoadEvent;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.block.*;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.plugin.java.JavaPlugin;
import java.util.*;

public class StoneBricks extends JavaPlugin implements Listener {
    private record Job(Player player, World world, int cx, int cz) {}
    private final ArrayDeque<Job> queue = new ArrayDeque<>();
    private BlockData fake;
    private int tick;

    @Override
    public void onEnable() {
        fake = Material.STONE_BRICKS.createBlockData();
        getServer().getPluginManager().registerEvents(this, this);
        getServer().getScheduler().runTaskTimer(this, () -> {
            // kilka chunkow na tick, zeby nie lagowac serwera
            long end = System.nanoTime() + 10_000_000L;
            while (!queue.isEmpty() && System.nanoTime() < end) chunk(queue.poll());
            // odswiezanie okolicy gracza co 2 sekundy
            if (++tick % 40 == 0) {
                for (Player p : getServer().getOnlinePlayers()) {
                    Location l = p.getLocation();
                    area(p, p.getWorld(), l.getBlockX(), l.getBlockY(), l.getBlockZ(), 6);
                }
            }
        }, 1L, 1L);
    }

    @EventHandler
    public void onChunk(PlayerChunkLoadEvent e) {
        if (e.getPlayer().isOp()) return;
        Chunk c = e.getChunk();
        queue.add(new Job(e.getPlayer(), c.getWorld(), c.getX(), c.getZ()));
    }

    @EventHandler public void onBreak(BlockBreakEvent e) { later(e.getBlock()); }
    @EventHandler public void onPlace(BlockPlaceEvent e) { later(e.getBlock()); }
    @EventHandler public void onDamage(BlockDamageEvent e) { later(e.getBlock()); }
    @EventHandler public void onInteract(PlayerInteractEvent e) {
        if (e.getClickedBlock() != null) later(e.getClickedBlock());
    }

    private void later(Block b) {
        World w = b.getWorld();
        int x = b.getX(), y = b.getY(), z = b.getZ();
        getServer().getScheduler().runTaskLater(this, () -> {
            for (Player p : getServer().getOnlinePlayers())
                if (p.getWorld().equals(w)) area(p, w, x, y, z, 2);
        }, 2L);
    }

    private void chunk(Job j) {
        Player p = j.player();
        if (!p.isOnline() || p.isOp() || !p.getWorld().equals(j.world())
                || !j.world().isChunkLoaded(j.cx(), j.cz())) return;
        Map<Location, BlockData> changes = new HashMap<>();
        for (int x = j.cx() << 4; x < (j.cx() << 4) + 16; x++)
            for (int z = j.cz() << 4; z < (j.cz() << 4) + 16; z++)
                for (int y = j.world().getMinHeight(); y < j.world().getMaxHeight(); y++)
                    add(changes, j.world(), x, y, z);
        if (!changes.isEmpty()) p.sendMultiBlockChange(changes);
    }

    private void area(Player p, World w, int cx, int cy, int cz, int r) {
        if (p.isOp()) return;
        Map<Location, BlockData> changes = new HashMap<>();
        for (int x = cx - r; x <= cx + r; x++)
            for (int z = cz - r; z <= cz + r; z++)
                for (int y = Math.max(cy - r, w.getMinHeight()); y <= Math.min(cy + r, w.getMaxHeight() - 1); y++)
                    if (w.isChunkLoaded(x >> 4, z >> 4)) add(changes, w, x, y, z);
        if (!changes.isEmpty()) p.sendMultiBlockChange(changes);
    }

    // zamieniamy tylko pelne bloki, ktore maja odslonieta jakas strone
    private void add(Map<Location, BlockData> m, World w, int x, int y, int z) {
        Block b = w.getBlockAt(x, y, z);
        Material type = b.getType();
        String suffix = type.name().endsWith("_STAIRS") ? "_stairs"
                : type.name().endsWith("_WALL") ? "_wall" : null;
        if (suffix != null) {
            // zostaje ksztalt i obrot, zmienia sie tylko material
            String data = b.getBlockData().getAsString();
            int i = data.indexOf('[');
            String props = i < 0 ? "" : data.substring(i);
            m.put(new Location(w, x, y, z),
                    getServer().createBlockData("minecraft:stone_brick" + suffix + props));
            return;
        }
        if (!type.isOccluding()) return;
        if (open(w, x + 1, y, z) || open(w, x - 1, y, z) || open(w, x, y + 1, z)
                || open(w, x, y - 1, z) || open(w, x, y, z + 1) || open(w, x, y, z - 1))
            m.put(new Location(w, x, y, z), fake);
    }

    private boolean open(World w, int x, int y, int z) {
        if (y < w.getMinHeight()) return false;
        if (y >= w.getMaxHeight()) return true;
        if (!w.isChunkLoaded(x >> 4, z >> 4)) return false;
        return !w.getBlockAt(x, y, z).getType().isOccluding();
    }
}
