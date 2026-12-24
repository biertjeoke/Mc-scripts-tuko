package nl.mcscripts.terugblik;

import nl.mcscripts.terugblik.Database.Plek;
import nl.mcscripts.terugblik.Database.Regel;
import nl.mcscripts.terugblik.Database.Schuld;
import nl.mcscripts.terugblik.Database.Stap;
import nl.mcscripts.terugblik.Plan.Stapel;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Enemy;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.logging.Level;

/** Voert een rollback of undo uit in stukjes, zodat de server niet hapert. */
final class Terugdraaien {
    private static final int PER_TICK = 100;

    /**
     * dader: null draait het werk van iedereen terug.
     * eigen: een speler draait zijn eigen werk terug en moet daarom alles inleveren.
     * tot: wat na dit moment gebeurde, blijft staan.
     * forceer: kisten en kostbare blokken komen meteen vol terug, ook als de items nog niet gevonden zijn.
     */
    record Opties(String dader, long tot, boolean eigen, boolean forceer) {}

    static final class Uitslag {
        int blokken, kisten, dieren, anders, claim, gered, kostbaar;
        /** mist: moet nog worden ingeleverd. kwijt: niet gevonden, en er is niemand die het nog moet inleveren. */
        final List<Stapel<ItemStack>> terug = new ArrayList<>(), mist = new ArrayList<>(), kwijt = new ArrayList<>();
        final List<Stap> stappen = new ArrayList<>();
        final List<Schuld> schulden = new ArrayList<>();
    }

    private final Terugblik plugin;
    private final Opties o;
    private final Uitslag u = new Uitslag();
    private final double straal;
    private final Map<String, List<Stapel<ItemStack>>> tegoed = new HashMap<>();
    /** Kisten buiten het gebied waar een dader sindsdien iets in legde, met wat er van hem is. */
    private final Map<String, Map<Plek, List<Stapel<ItemStack>>>> elders = new HashMap<>();

    Terugdraaien(Terugblik plugin, Opties o) {
        this.plugin = plugin;
        this.o = o;
        straal = plugin.getConfig().getDouble("zoek-op-grond", 16);
    }

    // ---- Rollback ----

    /** weggelegd: per dader de kisten waar hij sindsdien iets aan veranderde, overal op de server. */
    void start(List<Regel> alles, Map<String, Map<Plek, List<Regel>>> weggelegd, Consumer<Uitslag> klaar) {
        Map<Plek, List<Regel>> blokken = new LinkedHashMap<>(), kisten = new LinkedHashMap<>();
        Deque<Runnable> werk = new ArrayDeque<>();
        List<Location> gezet = new ArrayList<>();
        for (Regel r : alles) {
            if (r.soort() == Database.BLOK) blokken.computeIfAbsent(r.plek(), k -> new ArrayList<>()).add(r);
            else if (r.soort() == Database.KIST) kisten.computeIfAbsent(r.plek(), k -> new ArrayList<>()).add(r);
        }
        weggelegd.forEach((wie, k) -> k.forEach((p, regels) -> {
            var van = Doden.netto(regels, wie, Long.MAX_VALUE);
            if (!kisten.containsKey(p) && !van.isEmpty()) elders.computeIfAbsent(wie.toLowerCase(Locale.ROOT), x -> new LinkedHashMap<>()).put(p, van);
        }));
        // Eerst kisten die er nu staan, want misschien verdwijnen ze zo. Dan blokken, van onder naar boven zodat deuren steun hebben.
        // Als laatste kisten die pas door de rollback terugkomen.
        Map<Plek, List<Regel>> straks = new LinkedHashMap<>();
        kisten.forEach((p, l) -> { if (Kisten.inventory(p) == null) straks.put(p, l); else werk.add(() -> kist(p, l)); });
        blokken.entrySet().stream().sorted(Comparator.comparingInt(e -> e.getKey().y())).forEach(e -> werk.add(() -> blok(e.getKey(), e.getValue(), gezet)));
        straks.forEach((p, l) -> werk.add(() -> kist(p, l)));
        // Dicht, zodat ook het item aan de cursor weer in de inventory ligt.
        alles.stream().map(Regel::wie).filter(this::isDader).distinct().map(Bukkit::getPlayerExact).filter(Objects::nonNull).forEach(p -> p.closeInventory());
        for (Regel r : alles) if (r.soort() == Database.MOB && isDoel(r) && !o.eigen()) werk.add(() -> dier(r));
        werk.add(() -> bevrijd(gezet));
        volgende(werk, klaar);
    }

    private void volgende(Deque<Runnable> werk, Consumer<Uitslag> klaar) {
        for (int i = 0; i < PER_TICK && !werk.isEmpty(); i++) {
            try {
                werk.poll().run();
            } catch (RuntimeException e) {
                u.anders++;
                plugin.getLogger().log(Level.SEVERE, "Een plek kon niet worden teruggedraaid", e);
            }
        }
        if (werk.isEmpty()) klaar.accept(u);
        else Bukkit.getScheduler().runTask(plugin, () -> volgende(werk, klaar));
    }

    private boolean isDader(String wie) { return o.dader() == null || wie.equalsIgnoreCase(o.dader()); }
    private boolean isDoel(Regel r) { return isDader(r.wie()) && r.tijd() <= o.tot(); }

    /** Of er nog staat wat we verwachten. Gras dat teruggroeide of water dat een gat in liep, telt niet als werk van iemand. */
    private static boolean klopt(Block b, Material hoort) {
        Material nu = b.getType();
        return nu == hoort || nu.isAir() && hoort.isAir() || hoort.isAir() && b.isReplaceable() || Tag.DIRT.isTagged(nu) && Tag.DIRT.isTagged(hoort);
    }

    private void blok(Plek p, List<Regel> alles, List<Location> gezet) {
        int i = 0;
        while (i < alles.size() && !isDoel(alles.get(i))) i++;
        List<Regel> l = alles.subList(i, alles.size());
        World w = Bukkit.getWorld(p.wereld());
        if (l.isEmpty() || w == null) return;
        // Werk dat iemand anders er later neerzette, blijft staan.
        if (l.stream().anyMatch(r -> !isDoel(r))) { u.anders++; return; }
        Block b = w.getBlockAt(p.x(), p.y(), p.z());
        Location plek = b.getLocation();
        if (plugin.claims().in(plek)) { u.claim++; return; }
        Regel eerste = l.getFirst();
        BlockData doel = Bukkit.createBlockData(eerste.oud());
        Material hoort = Bukkit.createBlockData(l.getLast().nieuw()).getMaterial(), soort = doel.getMaterial(), nu = b.getType();
        if (!klopt(b, hoort)) { u.anders++; return; }
        boolean explosie = l.stream().anyMatch(Regel::isExplosie);

        // Per speler: wat viel er op de grond, min wat hij zelf gebruikte om te bouwen.
        Map<String, List<Stapel<ItemStack>>> vrij = new LinkedHashMap<>(), gebruikt = new LinkedHashMap<>();
        for (Regel r : l) {
            vrij.computeIfAbsent(r.wie(), k -> new ArrayList<>()).addAll(Items.stapels(Items.vanBytes(r.vrij())));
            gebruikt.computeIfAbsent(r.wie(), k -> new ArrayList<>()).addAll(Items.stapels(Items.vanBytes(r.gebruikt())));
        }
        // De inhoud van een kist wordt apart geteld. Een shulkerbox valt juist met inhoud en al.
        boolean shulker = Tag.SHULKER_BOXES.isTagged(soort);
        List<Stapel<ItemStack>> inhoud = shulker ? List.of() : Items.stapels(Items.vanBytes(eerste.inhoud()));
        record Pak(String wie, Stapel<ItemStack> wat) {}
        List<Pak> pakken = new ArrayList<>(), geven = new ArrayList<>();
        for (String wie : vrij.keySet()) {
            var netto = Items.verschil(vrij.get(wie), gebruikt.get(wie));
            for (var s : Items.verschil(netto, inhoud)) pakken.add(new Pak(wie, s));
            inhoud = Items.verschil(inhoud, netto);
            for (var s : Items.verschil(gebruikt.get(wie), vrij.get(wie))) geven.add(new Pak(wie, s));
        }

        // Kostbare blokken, shulkers en eigen werk komen alleen terug als alles er nog is.
        if (!soort.isAir() && (o.eigen() || shulker || plugin.waardevol().contains(soort))) {
            if (o.eigen() && l.stream().anyMatch(r -> r.vrij() == null && r.gebruikt() == null && !r.oud().equals(r.nieuw()) && !lucht(r.oud()))) { u.anders++; return; }
            if (!o.forceer()) {
                if (pakken.stream().anyMatch(k -> beschikbaar(k.wat().soort(), k.wie(), plek) < k.wat().aantal())) { u.kostbaar++; return; }
            }
        }

        Buit gepakt = new Buit();
        List<Stapel<ItemStack>> gegeven = new ArrayList<>();
        for (Pak k : pakken) {
            int mist = k.wat().aantal() - pak(k.wat(), k.wie(), plek, gepakt);
            if (mist == 0) continue;
            // TNT vernietigt vaak ook de drops. Daar kan niemand iets aan doen, dus die hoeft niemand in te leveren.
            if (explosie) u.kwijt.add(new Stapel<>(k.wat().soort(), mist)); else open(new Stapel<>(k.wat().soort(), mist), k.wie(), null, -1);
        }
        if (o.eigen() || plugin.waardevol().contains(nu)) for (Pak k : geven) geef(k.wat(), k.wie(), plek, gegeven);

        // Een kist die nu weg moet, laat zijn inhoud vallen in plaats van die te verwijderen.
        Inventory weg = Blokken.eigenInventory(b);
        if (weg != null) {
            List.copyOf(weg.getViewers()).forEach(v -> v.closeInventory());
            for (ItemStack s : Items.kopie(weg.getContents())) if (s != null) w.dropItemNaturally(plek, s);
            weg.clear();
        }
        String voor = Blokken.data(b.getBlockData());
        byte[] voorTile = Blokken.tile(b), na = null;
        // Bij water en lava met natuurkunde, zodat de stroom verdwijnt als de bron weg is.
        b.setBlockData(doel, b.isLiquid());
        if (eerste.oudData() != null) Blokken.zetTile(plek, eerste.oudData());
        Inventory inv = Blokken.eigenInventory(b);
        if (inv != null && !shulker) {
            inv.clear();
            if (eerste.inhoud() != null) vul(inv, Items.vanBytes(eerste.inhoud()), eerste.wie(), p, plek, gepakt, gegeven);
        }
        if (inv != null) na = Items.naarBytes(inv.getContents());
        gezet.add(plek);
        u.blokken++;
        stap(new Stap(Database.BLOK, eerste.wie(), p, voor, Blokken.data(doel), voorTile, na, gepakt.speler(), gepakt.grond(), Items.stapelsNaarBytes(gegeven), l.stream().map(Regel::id).toList()));
    }

    private static boolean lucht(String data) { return data.equals("minecraft:air") || data.equals("minecraft:cave_air") || data.equals("minecraft:void_air"); }

    private void kist(Plek p, List<Regel> alles) {
        int i = 0;
        while (i < alles.size() && (alles.get(i).wie().startsWith("#") || !isDoel(alles.get(i)))) i++;
        // Een eerdere rollback of undo telt niet mee. Of de kist nog klopt, controleren we hieronder.
        List<Regel> l = alles.subList(i, alles.size()).stream().filter(r -> !r.wie().equals("#rollback") && !r.wie().equals("#undo")).toList();
        List<Regel> zijn = l.stream().filter(r -> !r.wie().startsWith("#") && isDoel(r)).toList();
        if (zijn.isEmpty()) return;
        Inventory inv = Kisten.inventory(p);
        if (inv == null) { u.anders++; return; }
        Location plek = new Location(Bukkit.getWorld(p.wereld()), p.x() + 0.5, p.y() + 1, p.z() + 0.5);
        if (plugin.claims().in(plek)) { u.claim++; return; }
        List.copyOf(inv.getViewers()).forEach(v -> v.closeInventory());
        ItemStack[] voor = Items.kopie(inv.getContents());
        Buit gepakt = new Buit();
        List<Stapel<ItemStack>> gegeven = new ArrayList<>();

        // Kwam er verder niemand aan de kist, dan kan alles terug naar precies hetzelfde slot.
        boolean precies = zijn.size() == l.size() && zijn.stream().map(r -> r.wie().toLowerCase()).distinct().count() == 1
                && Arrays.equals(voor, Items.vanBytes(l.getLast().nieuwData()));
        for (int k = 1; precies && k < l.size(); k++) precies = Arrays.equals(Items.vanBytes(l.get(k - 1).nieuwData()), Items.vanBytes(l.get(k).oudData()));
        if (precies) {
            vul(inv, Items.vanBytes(l.getFirst().oudData()), l.getFirst().wie(), p, plek, gepakt, gegeven);
        } else {
            // Anders draaien we alleen zijn eigen aandeel terug. Wat hoppers en anderen deden, blijft zo.
            Map<String, List<Regel>> perSpeler = new LinkedHashMap<>();
            for (Regel r : zijn) perSpeler.computeIfAbsent(r.wie(), k -> new ArrayList<>()).add(r);
            perSpeler.forEach((wie, regels) -> {
                List<Stapel<ItemStack>> eruit = new ArrayList<>(), erin = new ArrayList<>();
                for (Regel r : regels) {
                    var a = Items.stapels(Items.vanBytes(r.oudData()));
                    var b = Items.stapels(Items.vanBytes(r.nieuwData()));
                    eruit.addAll(Items.verschil(a, b));
                    erin.addAll(Items.verschil(b, a));
                }
                for (var s : Items.verschil(erin, eruit)) {
                    int n = Zak.pak(inv, s.soort(), s.aantal());
                    if (n > 0) geef(new Stapel<>(s.soort(), n), wie, plek, gegeven);
                }
                for (var s : Items.verschil(eruit, erin)) {
                    int n = pak(s, wie, plek, gepakt);
                    if (n < s.aantal()) open(new Stapel<>(s.soort(), s.aantal() - n), wie, o.forceer() ? null : p, -1);
                    Zak.legIn(inv, plek, s.soort(), o.forceer() ? s.aantal() : n);
                }
            });
        }
        ItemStack[] na = Items.kopie(inv.getContents());
        plugin.kisten().log(System.currentTimeMillis(), "#rollback", p, voor, na);
        u.kisten++;
        stap(new Stap(Database.KIST, zijn.getFirst().wie(), p, null, null, Items.naarBytes(voor), Items.naarBytes(na), gepakt.speler(), gepakt.grond(), Items.stapelsNaarBytes(gegeven), zijn.stream().map(Regel::id).toList()));
    }

    /** Zet de kist naar doel. Wat nog niet gevonden is, blijft weg uit zijn slot en staat daarna open bij de dader. */
    private void vul(Inventory inv, ItemStack[] doel, String wie, Plek p, Location plek, Buit gepakt, List<Stapel<ItemStack>> gegeven) {
        var nu = Items.stapels(Items.kopie(inv.getContents()));
        var wil = Items.stapels(doel);
        List<Stapel<ItemStack>> mist = new ArrayList<>();
        for (var s : Items.verschil(wil, nu)) {
            int n = pak(s, wie, plek, gepakt);
            if (n < s.aantal()) mist.add(new Stapel<>(s.soort(), s.aantal() - n));
        }
        int[] aantal = Plan.vulling(Items.slots(doel), mist, Items::zelfde);
        for (int i = 0; i < doel.length && i < inv.getSize(); i++) {
            int kort = doel[i] == null ? 0 : doel[i].getAmount() - aantal[i];
            if (kort > 0) open(new Stapel<>(doel[i], kort), wie, o.forceer() ? null : p, i);
            inv.setItem(i, doel[i] == null || !o.forceer() && aantal[i] == 0 ? null : doel[i].asQuantity(o.forceer() ? doel[i].getAmount() : aantal[i]));
        }
        // Wat de dader er zelf in legde, krijgt hij terug.
        for (var s : Items.verschil(nu, wil)) geef(s, wie, plek, gegeven);
    }

    private void dier(Regel r) {
        World w = Bukkit.getWorld(r.plek().wereld());
        if (r.oud() == null || w == null) return;
        Location plek = new Location(w, r.plek().x() + 0.5, r.plek().y(), r.plek().z() + 0.5);
        Entity e = Bukkit.getEntityFactory().createEntitySnapshot(r.oud()).createEntity(w);
        if (e instanceof Enemy) return; // een gedood monster hoeft niet terug
        if (plugin.claims().in(plek)) { u.claim++; return; }
        if (e instanceof LivingEntity m && m.getAttribute(Attribute.MAX_HEALTH) != null) m.setHealth(m.getAttribute(Attribute.MAX_HEALTH).getValue());
        e.setFireTicks(0);
        e.setFallDistance(0);
        if (!e.spawnAt(plek)) { u.anders++; return; }
        Buit gepakt = new Buit();
        for (var s : Items.stapelsVanBytes(r.vrij())) {
            int n = pak(s, r.wie(), plek, gepakt);
            if (n < s.aantal()) open(new Stapel<>(s.soort(), s.aantal() - n), r.wie(), null, -1);
        }
        u.dieren++;
        stap(new Stap(Database.MOB, r.wie(), r.plek(), null, e.getUniqueId().toString(), null, null, gepakt.speler(), gepakt.grond(), null, List.of(r.id())));
    }

    private void stap(Stap s) { u.stappen.add(s); }

    /** Wat er is teruggehaald, en waar het vandaan kwam. Een undo legt het daar weer terug. */
    private static final class Buit {
        final List<Stapel<ItemStack>> speler = new ArrayList<>(), grond = new ArrayList<>();
        byte[] speler() { return Items.stapelsNaarBytes(speler); }
        byte[] grond() { return Items.stapelsNaarBytes(grond); }
    }

    /** Zoekt op de grond, bij de dader, in wat hij door deze rollback nog krijgt, en in kisten waar hij iets in legde. */
    private int pak(Stapel<ItemStack> s, String wie, Location plek, Buit buit) {
        ItemStack soort = s.soort();
        Player dader = Bukkit.getPlayerExact(wie);
        int grond = Zak.haalGrond(soort, s.aantal(), dader, plek, straal), n = grond;
        if (dader != null) n += Zak.pakVan(dader, soort, s.aantal() - n);
        for (int i = 0; i < u.schulden.size() && n < s.aantal(); i++) {
            Schuld x = u.schulden.get(i);
            if (!isTegoed(x, soort, wie)) continue;
            int deel = Math.min(s.aantal() - n, x.aantal());
            u.schulden.set(i, new Schuld(x.id(), x.rollback(), x.speler(), x.naam(), true, x.item(), x.aantal() - deel, x.voldaan(), x.plek(), x.slot()));
            n += deel;
        }
        u.schulden.removeIf(x -> x.aantal() <= 0);
        for (var e : elders.getOrDefault(wie.toLowerCase(Locale.ROOT), Map.of()).entrySet()) {
            if (n == s.aantal()) break;
            int deel = Math.min(s.aantal() - n, tel(e.getValue(), soort));
            Inventory inv = deel == 0 ? null : Kisten.inventory(e.getKey());
            if (inv == null) continue;
            List.copyOf(inv.getViewers()).forEach(v -> v.closeInventory());
            ItemStack[] voor = Items.kopie(inv.getContents());
            deel = Zak.pak(inv, soort, deel);
            if (deel == 0) continue;
            e.setValue(Items.verschil(e.getValue(), List.of(new Stapel<>(soort, deel))));
            plugin.db().schrijf(Regel.kistDoorRollback(wie, e.getKey(), Items.naarBytes(voor), Items.naarBytes(inv.getContents())));
            n += deel;
        }
        if (grond > 0) buit.grond.add(new Stapel<>(soort, grond));
        if (n > grond) buit.speler.add(new Stapel<>(soort, n - grond));
        if (n > 0) u.terug.add(new Stapel<>(soort, n));
        return n;
    }

    private static boolean isTegoed(Schuld x, ItemStack soort, String wie) { return x.krijgt() && x.naam().equalsIgnoreCase(wie) && Items.zelfde(Items.vanBytes(x.item())[0], soort); }
    private static int tel(List<Stapel<ItemStack>> l, ItemStack soort) { return l.stream().filter(x -> Items.zelfde(x.soort(), soort)).mapToInt(Stapel::aantal).sum(); }

    private int beschikbaar(ItemStack soort, String wie, Location plek) {
        int n = Zak.beschikbaar(soort, Bukkit.getPlayerExact(wie), plek, straal);
        for (Schuld x : u.schulden) if (isTegoed(x, soort, wie)) n += x.aantal();
        for (var e : elders.getOrDefault(wie.toLowerCase(Locale.ROOT), Map.of()).entrySet()) {
            int deel = tel(e.getValue(), soort);
            Inventory inv = deel == 0 ? null : Kisten.inventory(e.getKey());
            if (inv != null) n += Math.min(deel, Zak.tel(inv, soort));
        }
        return n;
    }

    private void open(Stapel<ItemStack> s, String wie, Plek lever, int slot) {
        Schuld x = o.eigen() ? null : Schulden.maak(wie, false, s.soort(), s.aantal(), lever, slot);
        if (x == null) { u.kwijt.add(s); return; }
        u.mist.add(s);
        u.schulden.add(x);
    }

    /** Geeft iets aan een speler. Is hij offline of zit zijn inventory vol, dan blijft het voor hem klaarliggen. */
    private void geef(Stapel<ItemStack> s, String wie, Location plek, List<Stapel<ItemStack>> gegeven) {
        gegeven.add(s);
        Player p = Bukkit.getPlayerExact(wie);
        int rest = p == null ? s.aantal() : Zak.geef(p, s.soort(), s.aantal());
        if (rest == 0) return;
        Schuld x = Schulden.maak(wie, true, s.soort(), rest, null, -1);
        if (x != null) u.schulden.add(x);
        else Items.verdeel(s.soort(), rest).forEach(i -> plek.getWorld().dropItemNaturally(plek, i));
    }

    // ---- Undo ----

    /**
     * Maakt een rollback ongedaan, laatste stap eerst. Items gaan terug naar wie ze voor de rollback had.
     * In de uitslag staan bij stappen alleen de plekken die gelukt zijn.
     */
    void undo(List<Stap> stappen, List<Schuld> schulden, Consumer<Uitslag> klaar) {
        Deque<Runnable> werk = new ArrayDeque<>();
        // Eerst wat later nog is ingeleverd, want daarna klopt de inhoud van de kisten weer.
        for (Schuld s : schulden) {
            if (!s.krijgt() && s.voldaan() > 0) werk.add(() -> undoSchuld(s));
            // Wat iemand nog zou krijgen, hoeft hij ook niet terug te geven.
            if (s.krijgt() && s.aantal() > 0) tegoed.computeIfAbsent(s.naam(), k -> new ArrayList<>()).add(new Stapel<>(Items.vanBytes(s.item())[0], s.aantal()));
        }
        for (Stap s : stappen) werk.add(() -> {
            boolean gelukt = switch (s.soort()) { case Database.BLOK -> undoBlok(s); case Database.KIST -> undoKist(s); default -> undoDier(s); };
            if (gelukt) stap(s); else u.anders++;
        });
        volgende(werk, klaar);
    }

    private Location plek(Plek p) { return new Location(Bukkit.getWorld(p.wereld()), p.x() + 0.5, p.y() + 1, p.z() + 0.5); }

    private void undoSchuld(Schuld s) {
        ItemStack soort = Items.vanBytes(s.item())[0];
        int n = s.voldaan();
        if (s.plek() != null) {
            Inventory inv = Kisten.inventory(s.plek());
            n = inv == null ? 0 : Zak.pak(inv, soort, n);
        }
        if (n > 0) geef(new Stapel<>(soort, n), s.naam(), plek(s.plek() != null ? s.plek() : Kisten.plek(Bukkit.getWorlds().getFirst().getSpawnLocation())), new ArrayList<>());
    }

    /** Wat bij de speler vandaan kwam gaat naar hem, en wat op de grond lag komt daar weer te liggen. */
    private void geefTerug(Stap s) {
        for (var x : Items.stapelsVanBytes(s.gepakt())) geef(x, s.dader(), plek(s.plek()), new ArrayList<>());
        for (var x : Items.stapelsVanBytes(s.grond())) laatVallen(x, s.plek());
    }

    private void laatVallen(Stapel<ItemStack> x, Plek p) { for (ItemStack i : Items.verdeel(x.soort(), x.aantal())) plek(p).getWorld().dropItem(plek(p).subtract(0, 0.5, 0), i); }

    /** Haalt terug wat de speler door de rollback kreeg. Geeft wat er niet meer is. */
    private List<Stapel<ItemStack>> neemTerug(Stap s) {
        List<Stapel<ItemStack>> mist = new ArrayList<>(), klaar = tegoed.getOrDefault(s.dader(), new ArrayList<>()), nodig = Items.stapelsVanBytes(s.gegeven());
        List<Stapel<ItemStack>> rest = Items.verschil(nodig, klaar);
        tegoed.put(s.dader(), Items.verschil(klaar, nodig));
        for (var x : rest) {
            int n = Zak.haal(x.soort(), x.aantal(), Bukkit.getPlayerExact(s.dader()), plek(s.plek()), straal);
            if (n < x.aantal()) mist.add(new Stapel<>(x.soort(), x.aantal() - n));
        }
        return mist;
    }

    private boolean undoBlok(Stap s) {
        World w = Bukkit.getWorld(s.plek().wereld());
        if (w == null) return false;
        Block b = w.getBlockAt(s.plek().x(), s.plek().y(), s.plek().z());
        BlockData toen = Bukkit.createBlockData(s.nieuw());
        if (b.getType() != toen.getMaterial() && !(b.getType().isAir() && toen.getMaterial().isAir())) return false;
        Inventory inv = Blokken.eigenInventory(b);
        // Heeft iemand de herstelde kist al gebruikt, dan blijft hij staan.
        if (inv != null && s.nieuwData() != null && !Arrays.equals(Items.kopie(inv.getContents()), Items.vanBytes(s.nieuwData()))) return false;
        if (inv != null) { List.copyOf(inv.getViewers()).forEach(v -> v.closeInventory()); inv.clear(); }
        u.kwijt.addAll(neemTerug(s));
        b.setBlockData(Bukkit.createBlockData(s.oud()), false);
        if (s.oudData() != null) Blokken.zetTile(b.getLocation(), s.oudData());
        geefTerug(s);
        u.blokken++;
        return true;
    }

    private boolean undoKist(Stap s) {
        Inventory inv = Kisten.inventory(s.plek());
        if (inv == null) return false;
        List.copyOf(inv.getViewers()).forEach(v -> v.closeInventory());
        ItemStack[] voor = Items.kopie(inv.getContents());
        List<Stapel<ItemStack>> mist = neemTerug(s);
        u.kwijt.addAll(mist);
        if (Arrays.equals(voor, Items.vanBytes(s.nieuwData()))) {
            ItemStack[] doel = Items.vanBytes(s.oudData());
            int[] aantal = Plan.vulling(Items.slots(doel), mist, Items::zelfde);
            for (int i = 0; i < doel.length; i++) inv.setItem(i, aantal[i] == 0 ? null : doel[i].asQuantity(aantal[i]));
            geefTerug(s);
        } else {
            // De kist is intussen gebruikt, dus alleen de items van de rollback gaan heen en weer.
            for (var x : Items.stapelsVanBytes(s.gepakt())) {
                int n = Zak.pak(inv, x.soort(), x.aantal());
                if (n > 0) geef(new Stapel<>(x.soort(), n), s.dader(), plek(s.plek()), new ArrayList<>());
            }
            for (var x : Items.stapelsVanBytes(s.grond())) {
                int n = Zak.pak(inv, x.soort(), x.aantal());
                if (n > 0) laatVallen(new Stapel<>(x.soort(), n), s.plek());
            }
            for (var x : Items.verschil(Items.stapelsVanBytes(s.gegeven()), mist)) Zak.legIn(inv, plek(s.plek()), x.soort(), x.aantal());
        }
        plugin.kisten().log(System.currentTimeMillis(), "#undo", s.plek(), voor, Items.kopie(inv.getContents()));
        u.kisten++;
        return true;
    }

    private boolean undoDier(Stap s) {
        plek(s.plek()).getChunk();
        Entity e = Bukkit.getEntity(UUID.fromString(s.nieuw()));
        if (e == null) return false;
        e.remove();
        geefTerug(s);
        u.dieren++;
        return true;
    }

    /** Mobs en spelers die in een hersteld blok staan, gaan naar de eerste vrije plek erboven. */
    private void bevrijd(List<Location> gezet) {
        for (Location l : gezet) {
            if (!l.getBlock().getType().isOccluding()) continue;
            for (Entity e : l.getWorld().getNearbyEntities(l.toCenterLocation(), 0.5, 1, 0.5)) {
                if (!(e instanceof LivingEntity m) || !(m.getEyeLocation().getBlock().getType().isOccluding() || m.getLocation().getBlock().getType().isOccluding())) continue;
                Location naar = m.getLocation();
                while (naar.getY() < l.getWorld().getMaxHeight() && !(naar.getBlock().isPassable() && naar.clone().add(0, 1, 0).getBlock().isPassable())) naar.add(0, 1, 0);
                naar.setY(Math.floor(naar.getY()));
                if (m.teleport(naar)) u.gered++;
            }
        }
    }
}
