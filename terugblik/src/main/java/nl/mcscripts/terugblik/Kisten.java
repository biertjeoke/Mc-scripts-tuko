package nl.mcscripts.terugblik;

import nl.mcscripts.terugblik.Database.Plek;
import nl.mcscripts.terugblik.Database.Regel;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Container;
import org.bukkit.block.DoubleChest;
import org.bukkit.entity.HumanEntity;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Function;

/**
 * Logt per klik wat een speler in een kist, oven, dropper of ander blok met slots verandert.
 * Wat vanzelf verandert terwijl iemand kijkt, zoals smelten of een hopper, heet "#automatisch".
 */
final class Kisten implements Listener {
    static final String AUTOMATISCH = "#automatisch";

    private static final class Open {
        ItemStack[] laatst;
        String klikker;     // wie net klikte, maar nog niet verwerkt is
        String wie;         // van wie de lopende regel is
        ItemStack[] voor;
        long tijd;          // laatste wijziging, zodat een rollback van een minuut hem ook vindt
    }

    /** Zonder kopie, want dit gebeurt heel vaak. MockBukkit kan dat niet, dus de tests vervangen dit. */
    static Function<Inventory, InventoryHolder> houder = inv -> inv.getHolder(false);

    private final Terugblik plugin;
    private final Map<Plek, Open> open = new HashMap<>();

    Kisten(Terugblik plugin) { this.plugin = plugin; }

    static Plek plek(Location l) { return new Plek(l.getWorld().getName(), l.getBlockX(), l.getBlockY(), l.getBlockZ()); }

    /** Een dubbele kist heeft een vaste plek: de linkerhelft. Geeft null als het geen blok is. */
    static Plek plek(Inventory inv) {
        InventoryHolder h = houder.apply(inv);
        if (h instanceof DoubleChest d) h = d.getLeftSide();
        return h instanceof Container c && c.isPlaced() ? plek(c.getLocation()) : null;
    }

    static Inventory inventory(Plek p) {
        World w = Bukkit.getWorld(p.wereld());
        if (w == null) return null;
        return w.getBlockAt(p.x(), p.y(), p.z()).getState() instanceof Container c ? c.getInventory() : null;
    }

    boolean isOpen(Plek p) { return open.containsKey(p); }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void opent(InventoryOpenEvent e) {
        Plek p = plek(e.getInventory());
        if (p == null || open.containsKey(p)) return;
        plugin.hoppers().schrijf(p);
        Open o = new Open();
        o.laatst = Items.kopie(e.getInventory().getContents());
        open.put(p, o);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void klikt(InventoryClickEvent e) { verandert(e.getView().getTopInventory(), e.getWhoClicked()); }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void sleept(InventoryDragEvent e) { verandert(e.getView().getTopInventory(), e.getWhoClicked()); }

    private void verandert(Inventory inv, HumanEntity wie) {
        Plek p = plek(inv);
        Open o = p == null ? null : open.get(p);
        if (o == null) return;
        verwerk(p, o, inv); // eerst de vorige klik, want dit event komt voor de wijziging
        o.klikker = wie.getName();
        Bukkit.getScheduler().runTask(plugin, () -> { if (open.get(p) == o) verwerk(p, o, inv); });
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void sluit(InventoryCloseEvent e) {
        Plek p = plek(e.getInventory());
        Open o = p == null ? null : open.get(p);
        if (o == null) return;
        verwerk(p, o, e.getInventory());
        if (e.getInventory().getViewers().stream().allMatch(k -> k.equals(e.getPlayer()))) {
            schrijf(p, o);
            open.remove(p);
        }
    }

    private void verwerk(Plek p, Open o, Inventory inv) {
        ItemStack[] nu = Items.kopie(inv.getContents());
        String wie = o.klikker == null ? AUTOMATISCH : o.klikker;
        o.klikker = null;
        if (Arrays.equals(nu, o.laatst)) return;
        if (!wie.equals(o.wie)) schrijf(p, o);
        if (o.wie == null) {
            o.wie = wie;
            o.voor = o.laatst;
        }
        o.tijd = System.currentTimeMillis();
        o.laatst = nu;
    }

    private void schrijf(Plek p, Open o) {
        if (o.wie != null) log(o.tijd, o.wie, p, o.voor, o.laatst);
        o.wie = null;
        o.voor = null;
    }

    void log(long tijd, String wie, Plek p, ItemStack[] voor, ItemStack[] na) {
        if (!Arrays.equals(voor, na)) plugin.db().schrijf(Regel.kist(tijd, wie, p, Items.naarBytes(voor), Items.naarBytes(na)));
    }

    /** Schrijft lopende regels weg, zodat een rollback niets mist. */
    void allesWegschrijven() {
        open.forEach((p, o) -> {
            Inventory inv = inventory(p);
            if (inv != null && inv.getSize() == o.laatst.length) verwerk(p, o, inv);
            schrijf(p, o);
        });
    }
}
