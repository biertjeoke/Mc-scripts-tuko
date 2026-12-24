package nl.mcscripts.terugblik;

import nl.mcscripts.terugblik.Database.Plek;
import nl.mcscripts.terugblik.Database.Schuld;
import nl.mcscripts.terugblik.Plan.Stapel;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Items die een speler nog moet inleveren of nog krijgt. Wordt verrekend als hij inlogt
 * of een kist sluit. Zo werkt een rollback ook als de dader offline is.
 */
final class Schulden implements Listener {
    private final Terugblik plugin;
    private final Map<UUID, List<Schuld>> open = new HashMap<>();
    private final Set<UUID> gepland = new HashSet<>();

    Schulden(Terugblik plugin, List<Schuld> bestaand) {
        this.plugin = plugin;
        voegToe(bestaand);
    }

    static UUID uuid(String naam) {
        if (naam == null || naam.startsWith("#")) return null;
        Player p = Bukkit.getPlayerExact(naam);
        if (p != null) return p.getUniqueId();
        OfflinePlayer o = Bukkit.getOfflinePlayerIfCached(naam);
        return o == null ? null : o.getUniqueId();
    }

    /** Geeft null als we de speler niet kennen, zoals bij een creeper. */
    static Schuld maak(String naam, boolean krijgt, ItemStack soort, int aantal, Plek plek, int slot) {
        UUID id = uuid(naam);
        return id == null ? null : new Schuld(0, 0, id, naam, krijgt, Items.naarBytes(new ItemStack[]{soort.asQuantity(1)}), aantal, 0, plek, slot);
    }

    static Schuld bij(Schuld s, long rollback) { return new Schuld(s.id(), rollback, s.speler(), s.naam(), s.krijgt(), s.item(), s.aantal(), s.voldaan(), s.plek(), s.slot()); }

    void voegToe(Collection<Schuld> nieuw) {
        for (Schuld s : nieuw) {
            if (s.aantal() <= 0) continue;
            open.computeIfAbsent(s.speler(), k -> new ArrayList<>()).add(s);
            // Misschien is hij net ingelogd terwijl dit nog werd opgeslagen.
            Player p = Bukkit.getPlayer(s.speler());
            if (p != null) plan(p, 20);
        }
    }

    Map<UUID, List<Schuld>> alles() { return open; }

    /** Scheldt alles kwijt wat een speler nog moet inleveren. */
    int scheldKwijt(String naam) {
        int n = 0;
        for (List<Schuld> l : open.values()) for (Schuld s : List.copyOf(l)) {
            if (s.krijgt() || !s.naam().equalsIgnoreCase(naam)) continue;
            n += s.aantal();
            l.remove(s);
            plugin.db().werkBij(new Schuld(s.id(), s.rollback(), s.speler(), s.naam(), false, s.item(), 0, s.voldaan(), s.plek(), s.slot()));
        }
        open.values().removeIf(List::isEmpty);
        return n;
    }

    /** Haalt openstaande items van een rollback weg, omdat die ongedaan wordt gemaakt. */
    void vergeet(long rollback) {
        for (List<Schuld> l : open.values()) l.removeIf(s -> s.rollback() == rollback);
        open.values().removeIf(List::isEmpty);
    }

    @EventHandler
    public void komt(PlayerJoinEvent e) {
        plugin.db().speler(e.getPlayer().getUniqueId(), e.getPlayer().getName());
        Player p = e.getPlayer();
        Bukkit.getScheduler().runTaskLater(plugin, () -> { if (p.isOnline()) herinner(p); }, 80);
        plan(e.getPlayer(), 20);
    }

    @EventHandler
    public void sluit(InventoryCloseEvent e) { if (e.getPlayer() instanceof Player p) plan(p, 1); }

    /** Vertelt iemand met een volle inventory dat er nog iets klaarligt. */
    void herinner(Player p) {
        int n = open.getOrDefault(p.getUniqueId(), List.of()).stream().filter(Schuld::krijgt).mapToInt(Schuld::aantal).sum();
        if (n > 0) Commando.zeg(p, "Er liggen nog " + n + " items van een rollback voor je klaar. Maak plek in je inventory en sluit hem, dan krijg je ze vanzelf.");
    }

    private void plan(Player p, int ticks) {
        if (!open.containsKey(p.getUniqueId()) || !gepland.add(p.getUniqueId())) return;
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            gepland.remove(p.getUniqueId());
            if (p.isOnline() && !p.isDead()) verreken(p);
        }, ticks);
    }

    void verreken(Player p) {
        List<Schuld> l = open.get(p.getUniqueId());
        if (l == null) return;
        List<Stapel<ItemStack>> weg = new ArrayList<>(), erbij = new ArrayList<>();
        for (int i = 0; i < l.size(); i++) {
            Schuld s = l.get(i);
            ItemStack soort = Items.vanBytes(s.item())[0];
            int n;
            if (s.krijgt()) {
                n = s.aantal() - Zak.geef(p, soort, s.aantal());
                if (n == 0) continue;
                erbij.add(new Stapel<>(soort, n));
            } else {
                if (s.plek() != null && Bukkit.getWorld(s.plek().wereld()) == null) continue; // nergens om het af te leveren
                n = Zak.pakVan(p, soort, s.aantal());
                if (n == 0) continue;
                if (s.plek() != null) lever(s.plek(), s.slot(), soort, n);
                weg.add(new Stapel<>(soort, n));
            }
            l.set(i, s.betaal(n));
            plugin.db().werkBij(l.get(i));
        }
        l.removeIf(s -> s.aantal() <= 0);
        if (l.isEmpty()) open.remove(p.getUniqueId());
        if (!weg.isEmpty()) {
            String t = Items.lijst(Plan.samen(weg, Items::zelfde));
            Commando.zeg(p, "Door een rollback is dit bij je weggehaald: " + t);
            plugin.meld("`" + p.getName() + "` leverde alsnog in: " + t);
        }
        if (!erbij.isEmpty()) Commando.zeg(p, "Door een rollback heb je dit teruggekregen: " + Items.lijst(Plan.samen(erbij, Items::zelfde)));
    }

    /** Legt een item terug in de kist, het liefst in het oude slot. */
    private void lever(Plek p, int slot, ItemStack soort, int n) {
        Location l = new Location(Bukkit.getWorld(p.wereld()), p.x() + 0.5, p.y() + 1, p.z() + 0.5);
        Inventory inv = Kisten.inventory(p);
        if (inv == null) { Items.verdeel(soort, n).forEach(i -> l.getWorld().dropItem(l, i)); return; }
        ItemStack[] voor = Items.kopie(inv.getContents());
        if (slot >= 0 && slot < inv.getSize() && voor[slot] == null) {
            int past = Math.min(n, soort.getMaxStackSize());
            inv.setItem(slot, soort.asQuantity(past));
            n -= past;
        }
        Zak.legIn(inv, l, soort, n);
        if (!plugin.kisten().isOpen(p)) plugin.kisten().log(System.currentTimeMillis(), "#rollback", p, voor, Items.kopie(inv.getContents()));
    }
}
