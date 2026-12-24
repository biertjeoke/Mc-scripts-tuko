package nl.mcscripts.terugblik;

import nl.mcscripts.terugblik.Database.Plek;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.block.Barrel;
import org.bukkit.block.Chest;
import org.bukkit.block.DoubleChest;
import org.bukkit.block.ShulkerBox;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryMoveItemEvent;
import org.bukkit.event.world.ChunkUnloadEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Vat samen wat hoppers in en uit kisten halen: een regel per kist per vijf minuten.
 * Een regel per item zou bij een farm de database vullen.
 */
final class Hoppers implements Listener {
    private static final class Venster { List<ItemStack> voor; }

    private final Terugblik plugin;
    private final Map<Plek, Venster> vensters = new HashMap<>();

    Hoppers(Terugblik plugin) { this.plugin = plugin; }

    private static boolean isKist(InventoryHolder h) { return h instanceof Chest || h instanceof DoubleChest || h instanceof Barrel || h instanceof ShulkerBox; }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void schuift(InventoryMoveItemEvent e) {
        volg(e.getDestination(), null);
        volg(e.getSource(), e.getItem());
    }

    /** eruit is het item dat nu weggaat. Tijdens dit event klopt de inhoud van de bron niet, dus die wordt een tick later gelezen. */
    private void volg(Inventory inv, ItemStack eruit) {
        if (!isKist(Kisten.houder.apply(inv))) return;
        Plek p = Kisten.plek(inv);
        if (p == null || vensters.containsKey(p) || plugin.kisten().isOpen(p)) return;
        Venster v = new Venster();
        vensters.put(p, v);
        if (eruit == null) { v.voor = inhoud(inv); return; }
        ItemStack weg = eruit.clone();
        Bukkit.getScheduler().runTask(plugin, () -> { v.voor = inhoud(inv); v.voor.add(weg); });
    }

    private static List<ItemStack> inhoud(Inventory inv) { return new ArrayList<>(Arrays.asList(Items.kopie(inv.getContents()))); }

    void schrijf(Plek p) {
        Venster v = vensters.remove(p);
        World w = Bukkit.getWorld(p.wereld());
        if (v == null || v.voor == null || w == null || !w.isChunkLoaded(p.x() >> 4, p.z() >> 4)) return;
        Inventory inv = Kisten.inventory(p);
        if (inv == null) return;
        ItemStack[] voor = v.voor.toArray(ItemStack[]::new), na = Items.kopie(inv.getContents());
        var a = Items.stapels(voor);
        var b = Items.stapels(na);
        if (!Items.verschil(a, b).isEmpty() || !Items.verschil(b, a).isEmpty()) plugin.kisten().log(System.currentTimeMillis(), "#hopper", p, voor, na);
    }

    void allesWegschrijven() { List.copyOf(vensters.keySet()).forEach(this::schrijf); }

    @EventHandler
    public void chunkWeg(ChunkUnloadEvent e) {
        String w = e.getWorld().getName();
        List.copyOf(vensters.keySet()).stream().filter(p -> p.x() >> 4 == e.getChunk().getX() && p.z() >> 4 == e.getChunk().getZ() && p.wereld().equals(w)).forEach(this::schrijf);
    }
}
