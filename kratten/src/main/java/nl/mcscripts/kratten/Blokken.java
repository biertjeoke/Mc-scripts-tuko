package nl.mcscripts.kratten;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import nl.mcscripts.kratten.Opslag.Blok;
import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.TextDisplay;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;

import java.util.Map;

/** Kratten die in de wereld staan. Ze kunnen niet kapot. */
final class Blokken implements Listener {
    private final Kratten plugin;
    private final Map<Blok, String> blokken;

    Blokken(Kratten plugin) {
        this.plugin = plugin;
        blokken = plugin.opslag().blokken();
    }

    private static Blok blok(Block b) { return new Blok(b.getWorld().getName(), b.getX(), b.getY(), b.getZ()); }

    void zet(Block b, Krat k) {
        haalWeg(b);
        blokken.put(blok(b), k.id());
        plugin.opslag().zet(blok(b), k.id());
        b.getWorld().spawn(b.getLocation().add(0.5, 1.4, 0.5), TextDisplay.class, t -> {
            t.text(k.titel().append(Component.newline()).append(Component.text("Links: inhoud, rechts: openen", NamedTextColor.GRAY)));
            t.setBillboard(Display.Billboard.CENTER);
            t.addScoreboardTag(label(b));
        });
    }

    boolean haalWeg(Block b) {
        if (blokken.remove(blok(b)) == null) return false;
        plugin.opslag().haalWeg(blok(b));
        for (Entity e : b.getWorld().getNearbyEntities(b.getLocation().add(0.5, 1.4, 0.5), 1, 1, 1)) if (e.getScoreboardTags().contains(label(b))) e.remove();
        return true;
    }

    private static String label(Block b) { return "kratten_" + b.getX() + "_" + b.getY() + "_" + b.getZ(); }

    @EventHandler(priority = EventPriority.LOW)
    public void klikt(PlayerInteractEvent e) {
        if (e.getClickedBlock() == null) return;
        String id = blokken.get(blok(e.getClickedBlock()));
        if (id == null) return;
        e.setCancelled(true);
        if (e.getHand() == EquipmentSlot.OFF_HAND) return;
        Krat k = plugin.kratten().get(id);
        if (k == null) { plugin.zeg(e.getPlayer(), "Deze krat bestaat niet meer."); return; }
        if (e.getAction() == Action.RIGHT_CLICK_BLOCK) plugin.menus().gebruik(e.getPlayer(), k); else plugin.menus().inhoud(e.getPlayer(), k);
    }

    @EventHandler(ignoreCancelled = true)
    public void breekt(BlockBreakEvent e) {
        if (!blokken.containsKey(blok(e.getBlock()))) return;
        e.setCancelled(true);
        if (e.getPlayer().hasPermission("kratten.beheer")) plugin.zeg(e.getPlayer(), "Dit is een krat. Kijk ernaar en typ /krat weg.");
    }

    @EventHandler(ignoreCancelled = true)
    public void ontploft(EntityExplodeEvent e) { e.blockList().removeIf(b -> blokken.containsKey(blok(b))); }

    @EventHandler(ignoreCancelled = true)
    public void ontploft(BlockExplodeEvent e) { e.blockList().removeIf(b -> blokken.containsKey(blok(b))); }
}
