package nl.mcscripts.terugblik;

import nl.mcscripts.terugblik.Database.Dood;
import nl.mcscripts.terugblik.Database.Oppak;
import nl.mcscripts.terugblik.Database.Plek;
import nl.mcscripts.terugblik.Database.Regel;
import nl.mcscripts.terugblik.Database.Schuld;
import nl.mcscripts.terugblik.Database.Val;
import nl.mcscripts.terugblik.Plan.Stapel;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.EntityRemoveEvent;
import org.bukkit.event.entity.ItemMergeEvent;
import org.bukkit.event.entity.ItemSpawnEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.InventoryPickupItemEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Volgt elk item dat iemand verliest als hij doodgaat: ligt het er nog, is het weg, of heeft iemand het opgeraapt?
 * Daardoor geeft /rollbackp spullen terug zonder dat ze daarna ook nog op de grond liggen.
 */
final class Doden implements Listener {
    private record Nu(String id, Location plek, List<ItemStack> drops) {}

    private final Terugblik plugin;
    private final Set<UUID> gevolgd = new HashSet<>();
    private final List<Nu> nu = new ArrayList<>();

    Doden(Terugblik plugin, List<UUID> bestaand) {
        this.plugin = plugin;
        gevolgd.addAll(bestaand);
    }

    // ---- Volgen ----

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void sterft(PlayerDeathEvent e) {
        // Andere plugins, zoals een met graven, kunnen de drops hebben weggehaald.
        List<ItemStack> drops = new ArrayList<>(e.getDrops().stream().filter(i -> i != null && !i.isEmpty()).map(ItemStack::clone).toList());
        if (e.getKeepInventory() || drops.isEmpty()) return;
        Player p = e.getEntity();
        String id = UUID.randomUUID().toString();
        plugin.db().dood(new Dood(id, System.currentTimeMillis(), p.getUniqueId(), p.getName(), Kisten.plek(p.getLocation()), Items.naarBytes(Items.kopie(p.getInventory().getContents()))));
        Nu n = new Nu(id, p.getLocation(), drops);
        nu.add(n); // de items verschijnen direct na dit event
        Bukkit.getScheduler().runTask(plugin, () -> nu.remove(n));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void verschijnt(ItemSpawnEvent e) {
        for (Nu n : nu) {
            if (!n.plek().getWorld().equals(e.getLocation().getWorld()) || n.plek().distanceSquared(e.getLocation()) > 9) continue;
            ItemStack s = e.getEntity().getItemStack();
            if (!n.drops().remove(s)) continue;
            gevolgd.add(e.getEntity().getUniqueId());
            plugin.db().val(new Val(e.getEntity().getUniqueId(), n.id(), Items.naarBytes(new ItemStack[]{s.asQuantity(1)}), s.getAmount(), 0, List.of()));
            return;
        }
    }

    /** Samengevoegde stapels zijn niet meer uit elkaar te houden. */
    @EventHandler(ignoreCancelled = true)
    public void voegtSamen(ItemMergeEvent e) {
        if (gevolgd.contains(e.getEntity().getUniqueId()) || gevolgd.contains(e.getTarget().getUniqueId())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void raaptOp(EntityPickupItemEvent e) {
        Item i = e.getItem();
        if (!gevolgd.contains(i.getUniqueId())) return;
        String wie = e.getEntity() instanceof Player p ? p.getName() : "#" + e.getEntityType().getKey().getKey();
        plugin.db().oppak(i.getUniqueId(), wie, i.getItemStack().getAmount() - e.getRemaining());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void hopper(InventoryPickupItemEvent e) {
        if (gevolgd.contains(e.getItem().getUniqueId())) plugin.db().oppak(e.getItem().getUniqueId(), "#hopper", e.getItem().getItemStack().getAmount());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void verdwijnt(EntityRemoveEvent e) {
        if (!(e.getEntity() instanceof Item i) || !gevolgd.contains(i.getUniqueId())) return;
        switch (e.getCause()) {
            case UNLOAD, PLAYER_QUIT -> { }
            case PICKUP, MERGE -> gevolgd.remove(i.getUniqueId());
            default -> {
                gevolgd.remove(i.getUniqueId());
                // Uit een kapotte shulkerbox of bundle valt de inhoud. Die mag je dus niet ook nog terugkrijgen.
                if (!Items.heeftInhoud(i.getItemStack())) plugin.db().verdwenen(i.getUniqueId(), i.getItemStack().getAmount());
            }
        }
    }

    // ---- Teruggeven ----

    static final class Uitslag {
        final List<Stapel<ItemStack>> grond = new ArrayList<>(), weg = new ArrayList<>(), anderen = new ArrayList<>(), zelf = new ArrayList<>(), kist = new ArrayList<>(), kwijt = new ArrayList<>();
        final List<Schuld> schulden = new ArrayList<>();
    }

    /** Wie zijn spullen terugkrijgt. toen is zijn inventory bij de laatste dood, om alles in het oude slot te leggen. */
    private record Ontvanger(String naam, UUID id, ItemStack[] toen) {}

    /**
     * Geeft terug wat een speler verloor door dood te gaan, en wat hij sindsdien in kisten legde.
     * Elk item telt maar een keer.
     */
    Uitslag geefTerug(String naam, UUID id, long tot, List<Dood> doden, List<Val> vallen, Map<Plek, List<Regel>> kisten) {
        Uitslag u = new Uitslag();
        Ontvanger o = new Ontvanger(naam, id, doden.isEmpty() ? new ItemStack[0] : Items.vanBytes(doden.getLast().inventory()));
        for (Dood d : doden) laadRond(d);
        for (Val v : vallen) {
            ItemStack soort = Items.vanBytes(v.item())[0];
            int rest = v.aantal();
            Entity e = Bukkit.getEntity(v.entity());
            gevolgd.remove(v.entity());
            if (e instanceof Item i && i.isValid()) {
                int n = Math.min(rest, i.getItemStack().getAmount());
                i.remove();
                u.grond.add(new Stapel<>(soort, n));
                geef(o, soort, n, u);
                rest -= n;
            }
            for (Oppak op : v.opgeraapt()) {
                int n = Math.min(rest, op.aantal());
                if (n <= 0) continue;
                rest -= n;
                // Wat hij zelf opraapte heeft hij nog, of het ligt in een kist. Dat komt hieronder.
                if (op.wie().equalsIgnoreCase(naam)) { u.zelf.add(new Stapel<>(soort, n)); continue; }
                int terug = haalBij(op.wie(), soort, n, u);
                if (terug > 0) geef(o, soort, terug, u);
                if (terug < n) u.kwijt.add(new Stapel<>(soort, n - terug));
            }
            // Pas na het oprapen, want sommige plugins halen een opgeraapt item daarna zelf weg.
            int weg = Math.min(rest, v.weg());
            if (weg > 0) { u.weg.add(new Stapel<>(soort, weg)); geef(o, soort, weg, u); rest -= weg; }
            if (rest > 0) u.kwijt.add(new Stapel<>(soort, rest));
        }
        uitKisten(o, tot, kisten, u);
        return u;
    }

    private static List<Stapel<ItemStack>> bewogen(List<Regel> regels, String wie, boolean erin, long tot) {
        List<Stapel<ItemStack>> uit = new ArrayList<>();
        for (Regel r : regels) {
            if (!r.wie().equalsIgnoreCase(wie) || r.tijd() > tot) continue;
            var voor = Items.stapels(Items.vanBytes(r.oudData()));
            var na = Items.stapels(Items.vanBytes(r.nieuwData()));
            uit.addAll(erin ? Items.verschil(na, voor) : Items.verschil(voor, na));
        }
        return uit;
    }

    /** Wat iemand tot dat moment in deze kisten legde, min alles wat hij er ooit weer uit haalde. */
    static List<Stapel<ItemStack>> netto(List<Regel> regels, String wie, long tot) {
        return Items.verschil(bewogen(regels, wie, true, tot), bewogen(regels, wie, false, Long.MAX_VALUE));
    }

    /** Wat iemand netto in kisten legde. Iets van de ene kist naar de andere verplaatsen telt niet. */
    static List<Stapel<ItemStack>> weggelegd(Map<Plek, List<Regel>> kisten, String naam, long tot) { return netto(kisten.values().stream().flatMap(List::stream).toList(), naam, tot); }

    private void uitKisten(Ontvanger o, long tot, Map<Plek, List<Regel>> kisten, Uitslag u) {
        List<Stapel<ItemStack>> wil = weggelegd(kisten, o.naam(), tot);
        for (var kist : kisten.entrySet()) {
            Plek p = kist.getKey();
            List<Regel> regels = kist.getValue();
            var hier = netto(regels, o.naam(), tot);
            Inventory inv = Kisten.inventory(p);
            if (inv != null) List.copyOf(inv.getViewers()).forEach(v -> v.closeInventory());
            ItemStack[] voor = inv == null ? null : Items.kopie(inv.getContents());
            for (var s : hier) {
                int n = Math.min(s.aantal(), wil.stream().filter(w -> Items.zelfde(w.soort(), s.soort())).mapToInt(Stapel::aantal).sum());
                if (n == 0) continue;
                wil = Items.verschil(wil, List.of(new Stapel<>(s.soort(), n)));
                int gepakt = inv == null ? 0 : Zak.pak(inv, s.soort(), n);
                if (gepakt > 0) { u.kist.add(new Stapel<>(s.soort(), gepakt)); geef(o, s.soort(), gepakt, u); }
                int mist = n - gepakt;
                // Ligt het er niet meer, dan heeft misschien iemand anders het eruit gehaald.
                for (String wie : regels.stream().map(Regel::wie).filter(w -> !w.startsWith("#") && !w.equalsIgnoreCase(o.naam())).distinct().toList()) {
                    int had = Items.verschil(bewogen(regels, wie, false, Long.MAX_VALUE), bewogen(regels, wie, true, Long.MAX_VALUE)).stream().filter(x -> Items.zelfde(x.soort(), s.soort())).mapToInt(Stapel::aantal).sum();
                    int terug = haalBij(wie, s.soort(), Math.min(mist, had), u);
                    if (terug == 0) continue;
                    geef(o, s.soort(), terug, u);
                    mist -= terug;
                    // Zo weet een volgende rollback dat dit al is rechtgezet.
                    byte[] niets = Items.naarBytes(new ItemStack[0]), dit = Items.stapelsNaarBytes(List.of(new Stapel<>(s.soort(), terug)));
                    plugin.db().schrijf(Regel.kistDoorRollback(wie, p, niets, dit));
                    plugin.db().schrijf(Regel.kistDoorRollback(o.naam(), p, dit, niets));
                }
                if (mist > 0) u.kwijt.add(new Stapel<>(s.soort(), mist));
            }
            ItemStack[] na = inv == null ? null : Items.kopie(inv.getContents());
            if (!Arrays.equals(voor, na)) plugin.db().schrijf(Regel.kistDoorRollback(o.naam(), p, Items.naarBytes(voor), Items.naarBytes(na)));
        }
    }

    /** Haalt iets weg bij een andere speler. Heeft hij het niet bij zich, dan levert hij het later in. Geeft hoeveel er teruggegeven mag worden. */
    private int haalBij(String wie, ItemStack soort, int n, Uitslag u) {
        if (n <= 0) return 0;
        Player ander = Bukkit.getPlayerExact(wie);
        int gepakt = ander == null ? 0 : Zak.pakVan(ander, soort, n);
        if (gepakt > 0) Commando.zeg(ander, "Door een rollback is dit bij je weggehaald: " + gepakt + "x " + Items.naam(soort));
        Schuld s = gepakt == n ? null : Schulden.maak(wie, false, soort, n - gepakt, null, -1);
        if (s != null) { u.schulden.add(s); gepakt = n; }
        if (gepakt > 0) u.anderen.add(new Stapel<>(soort, gepakt));
        return gepakt;
    }

    /** Items kunnen in een chunk liggen die niet geladen is. */
    private static void laadRond(Dood d) {
        World w = Bukkit.getWorld(d.plek().wereld());
        if (w == null) return;
        for (int x = -1; x <= 1; x++) for (int z = -1; z <= 1; z++) w.getChunkAt((d.plek().x() >> 4) + x, (d.plek().z() >> 4) + z).getEntities();
    }

    /** Het liefst in het oude slot, zodat je zwaard en armor weer op hun plek zitten. Wat niet past, blijft klaarliggen. */
    private static void geef(Ontvanger o, ItemStack soort, int n, Uitslag u) {
        Player p = Bukkit.getPlayer(o.id());
        if (p != null) {
            for (int i = 0; i < o.toen().length && i < p.getInventory().getSize() && n > 0; i++) {
                if (o.toen()[i] == null || !Items.zelfde(o.toen()[i], soort)) continue;
                ItemStack nu = p.getInventory().getItem(i);
                if (nu != null && !nu.isEmpty()) continue;
                int past = Math.min(n, o.toen()[i].getAmount());
                p.getInventory().setItem(i, soort.asQuantity(past));
                n -= past;
            }
            if (n > 0) n = Zak.geef(p, soort, n);
        }
        if (n > 0) u.schulden.add(new Schuld(0, 0, o.id(), o.naam(), true, Items.naarBytes(new ItemStack[]{soort.asQuantity(1)}), n, 0, null, -1));
    }

    static String inventaris(Player p) { return Items.lijst(Plan.samen(Items.stapels(Items.kopie(p.getInventory().getContents())), Items::zelfde)); }
    static String inventaris(byte[] b) { return Items.lijst(Plan.samen(Items.stapels(Items.vanBytes(b)), Items::zelfde)); }
}
