package nl.mcscripts.terugblik;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import nl.mcscripts.terugblik.Database.Filter;
import nl.mcscripts.terugblik.Database.Plek;
import nl.mcscripts.terugblik.Database.Regel;
import nl.mcscripts.terugblik.Database.Rollback;
import nl.mcscripts.terugblik.Database.Schuld;
import nl.mcscripts.terugblik.Plan.Stapel;
import nl.mcscripts.terugblik.Terugdraaien.Opties;
import nl.mcscripts.terugblik.Terugdraaien.Uitslag;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;
import java.util.stream.Stream;

final class Commando implements TabExecutor, Listener {
    /** Wat er klaarstaat voor /tb bevestig. */
    private record Klaar(Runnable doe, long tot) {}

    private static final Set<String> VLAGGEN = Set.of("gebied", "wereld", "forceer");

    private final Terugblik plugin;
    private final Set<UUID> inspectie = new HashSet<>();
    private final Map<UUID, Klaar> klaar = new HashMap<>();
    private final Map<UUID, Location[]> hoeken = new HashMap<>();
    private boolean bezig;

    Commando(Terugblik plugin) { this.plugin = plugin; }

    static void zeg(CommandSender s, String t) { s.sendMessage(Component.text("[Terugblik] ", NamedTextColor.GOLD).append(Component.text(t, NamedTextColor.GRAY))); }

    @Override
    public boolean onCommand(CommandSender s, Command c, String label, String[] a) {
        if (!(s instanceof Player p)) { zeg(s, "Alleen voor spelers."); return true; }
        if (c.getName().equals("rollbackp")) { // /rollbackp <speler> <tijd> is een korte vorm van /tb speler
            String[] b = new String[a.length + 1];
            System.arraycopy(a, 0, b, 1, a.length);
            b[0] = "speler";
            a = b;
        }
        boolean staff = p.hasPermission("terugblik.rollback"), kijk = p.hasPermission("terugblik.bekijk"), eigen = p.hasPermission("terugblik.eigen");
        Map<String, String> o = new HashMap<>();
        for (int i = 1; i < a.length; i++) {
            int k = a[i].indexOf(':');
            String los = a[i].toLowerCase(Locale.ROOT);
            if (Tijd.is(los)) o.put("tijd", los); // "2h" of "17:00-17:20" mag ook zonder "tijd:"
            else if (k > 0) o.put(a[i].substring(0, k).toLowerCase(Locale.ROOT), a[i].substring(k + 1));
            else if (VLAGGEN.contains(los)) o.put(los, "");
            else o.put(a[0].equalsIgnoreCase("zoek") ? "tekst" : "speler", a[i]);
        }
        String wat = a.length == 0 ? "help" : a[0].toLowerCase(Locale.ROOT);
        boolean mag = switch (wat) {
            case "i", "zoek", "web" -> kijk;
            case "pos1", "pos2", "open", "kwijt", "speler" -> staff;
            case "rollback", "undo", "bevestig" -> staff || eigen;
            default -> true;
        };
        if (!mag) { zeg(p, "Daar heb je geen permission voor."); return true; }
        switch (wat) {
            case "i" -> {
                if (inspectie.remove(p.getUniqueId())) zeg(p, "Inspectie uit.");
                else { inspectie.add(p.getUniqueId()); zeg(p, "Inspectie aan. Klik op een blok of kist."); }
            }
            case "pos1", "pos2" -> {
                int n = wat.equals("pos1") ? 0 : 1;
                hoeken.computeIfAbsent(p.getUniqueId(), k -> new Location[2])[n] = p.getLocation();
                zeg(p, "Hoek " + (n + 1) + ": " + Kisten.plek(p.getLocation()));
            }
            case "zoek" -> zoek(p, o);
            case "rollback" -> voorbeeld(p, o, staff);
            case "speler" -> speler(p, o);
            case "undo" -> undo(p);
            case "bevestig" -> bevestig(p);
            case "open" -> open(p);
            case "kwijt" -> {
                if (a.length < 2) { zeg(p, "Gebruik: /tb kwijt <speler>"); break; }
                int n = plugin.schulden().scheldKwijt(a[1]);
                zeg(p, n == 0 ? a[1] + " hoeft niets meer in te leveren." : n + " openstaande items van " + a[1] + " kwijtgescholden.");
                if (n > 0) plugin.meld("`" + p.getName() + "` schold " + n + " items kwijt van `" + Items.schoon(a[1]) + "`");
            }
            case "web" -> web(p);
            default -> {
                zeg(p, "/tb i - klik op een blok om de geschiedenis te zien");
                zeg(p, "/tb zoek [tijd:1d] [speler:naam] [soort:" + String.join("|", Overig.SOORTEN) + "] [tekst:diamond] [min:10]");
                zeg(p, "/tb rollback 2h [speler] [straal:20 | gebied | wereld] [forceer]");
                zeg(p, "/tb rollback 17:00-17:20 Steve - alleen die periode, handig bij een ticket. Of van:23-12/17:00 tot:23-12/17:20");
                zeg(p, "/rollbackp <speler> <tijd> - geeft terug wat iemand verloor door dood te gaan of in kisten legde");
                zeg(p, "/tb pos1 en /tb pos2 - hoeken voor 'gebied'");
                zeg(p, "/tb undo - maakt je laatste rollback ongedaan");
                zeg(p, "/tb bevestig - voert een rollback of undo uit");
                zeg(p, "/tb open en /tb kwijt <speler> - items die nog ingeleverd moeten worden");
                zeg(p, "/tb web - link naar de webpagina");
            }
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender s, Command c, String label, String[] a) {
        if (c.getName().equals("rollbackp")) return (a.length == 1 ? spelers("") : a.length == 2 ? Stream.of("10m", "1h", "1d") : Stream.<String>empty()).filter(x -> x.toLowerCase(Locale.ROOT).startsWith(a[a.length - 1].toLowerCase(Locale.ROOT))).toList();
        Stream<String> opties = a.length == 1 ? Stream.of("i", "zoek", "rollback", "speler", "undo", "bevestig", "pos1", "pos2", "open", "kwijt", "web", "help") : switch (a[0].toLowerCase(Locale.ROOT)) {
            case "zoek" -> Stream.concat(Stream.of("tijd:1d", "tekst:", "min:"), Stream.concat(Overig.SOORTEN.stream().map(x -> "soort:" + x), spelers("speler:")));
            case "rollback" -> Stream.concat(Stream.of("tijd:2h", "straal:20", "gebied", "wereld", "forceer"), spelers("speler:"));
            case "kwijt" -> spelers("");
            case "speler" -> Stream.concat(spelers(""), Stream.of("10m", "1h", "1d"));
            default -> Stream.empty();
        };
        String begin = a[a.length - 1].toLowerCase(Locale.ROOT);
        return opties.filter(x -> x.toLowerCase(Locale.ROOT).startsWith(begin)).toList();
    }

    private static Stream<String> spelers(String voor) { return Bukkit.getOnlinePlayers().stream().map(p -> voor + p.getName()); }

    // ---- Rollback ----

    private void voorbeeld(Player p, Map<String, String> o, boolean staff) {
        Tijd.Venster v = venster(p, o);
        if (v == null) return;
        String dader = staff ? o.get("speler") : p.getName(); // zonder staff alleen je eigen wijzigingen
        boolean forceer = o.containsKey("forceer");
        if (forceer && !p.hasPermission("terugblik.forceer")) { zeg(p, "Voor forceer heb je de permission terugblik.forceer nodig."); return; }
        int maxStraal = plugin.getConfig().getInt("max-straal", 100);
        int[] min = null, max = null;
        String wereld = p.getWorld().getName(), waar;
        if (o.containsKey("wereld")) {
            if (!p.hasPermission("terugblik.globaal")) { zeg(p, "Voor een hele wereld heb je de permission terugblik.globaal nodig."); return; }
            waar = "de hele wereld " + wereld;
        } else if (o.containsKey("gebied")) {
            Location[] h = hoeken.get(p.getUniqueId());
            if (h == null || h[0] == null || h[1] == null || h[0].getWorld() != h[1].getWorld()) { zeg(p, "Kies eerst twee hoeken in dezelfde wereld met /tb pos1 en /tb pos2."); return; }
            wereld = h[0].getWorld().getName();
            min = new int[]{Math.min(h[0].getBlockX(), h[1].getBlockX()), Math.min(h[0].getBlockY(), h[1].getBlockY()), Math.min(h[0].getBlockZ(), h[1].getBlockZ())};
            max = new int[]{Math.max(h[0].getBlockX(), h[1].getBlockX()), Math.max(h[0].getBlockY(), h[1].getBlockY()), Math.max(h[0].getBlockZ(), h[1].getBlockZ())};
            int grens = maxStraal * 2 + 1;
            if ((max[0] - min[0] >= grens || max[2] - min[2] >= grens) && !p.hasPermission("terugblik.globaal")) { zeg(p, "Dat gebied is te groot. Het mag " + grens + " bij " + grens + " blokken zijn."); return; }
            waar = "van " + new Plek(wereld, min[0], min[1], min[2]) + " tot " + new Plek(wereld, max[0], max[1], max[2]);
        } else {
            int r;
            try { r = Integer.parseInt(o.getOrDefault("straal", "20")); } catch (NumberFormatException e) { r = 0; }
            if (r < 1 || r > maxStraal) { zeg(p, "Kies een straal van 1 tot en met " + maxStraal + "."); return; }
            Location l = p.getLocation();
            min = new int[]{l.getBlockX() - r, l.getBlockY() - r, l.getBlockZ() - r};
            max = new int[]{l.getBlockX() + r, l.getBlockY() + r, l.getBlockZ() + r};
            waar = "straal " + r + " rond " + Kisten.plek(l);
        }
        // Zonder filter op speler en eindtijd, want we moeten weten of er daarna nog iets gebeurde.
        Filter f = Filter.gebied(v.van(), wereld, min, max);
        String uitleg = (dader == null ? "iedereen" : Items.schoon(dader)) + ", " + periode(v) + ", " + waar + (forceer ? ", geforceerd" : "");
        plugin.allesWegschrijven();
        plugin.db().zoek(f, Database.MAX_REGELS).thenAccept(l -> main(() -> {
            if (l.size() >= Database.MAX_REGELS) { zeg(p, "Te veel wijzigingen. Kies een kleiner gebied of een kortere tijd."); return; }
            List<Regel> zijn = l.stream().filter(r -> r.tijd() <= v.tot() && (dader == null || r.wie().equalsIgnoreCase(dader))).toList();
            if (zijn.isEmpty()) { nietsGevonden(p, new Filter(0, dader, f.soorten(), f.wereld(), f.min(), f.max(), null, false)); return; }
            long b = zijn.stream().filter(r -> r.soort() == Database.BLOK).map(Regel::plek).distinct().count();
            long k = zijn.stream().filter(r -> r.soort() == Database.KIST && !r.wie().startsWith("#")).map(Regel::plek).distinct().count();
            long m = zijn.stream().filter(r -> r.soort() == Database.MOB).count();
            zeg(p, "Voorbeeld: " + uitleg);
            zeg(p, "Maximaal " + b + " blokken, " + k + " kisten en " + m + " mobs. Typ binnen 30 seconden /tb bevestig.");
            klaar(p, () -> voerRollbackUit(p, f, new Opties(dader, v.tot(), !staff, forceer), uitleg));
        }));
    }

    private void undo(Player p) {
        plugin.db().laatste(p.getName()).thenAccept(r -> main(() -> {
            if (r == null) { zeg(p, "Je hebt geen rollback om ongedaan te maken."); return; }
            zeg(p, "Undo van je rollback van " + datum(r.tijd()) + ": " + r.uitleg());
            zeg(p, "Typ binnen 30 seconden /tb bevestig.");
            klaar(p, () -> voerUndoUit(p, r));
        }));
    }

    private void bevestig(Player p) {
        Klaar k = klaar.remove(p.getUniqueId());
        if (k == null || k.tot() < System.currentTimeMillis()) { zeg(p, "Er staat niets klaar. Begin met /tb rollback of /tb undo."); return; }
        if (bezig) { zeg(p, "Er is al een rollback bezig."); return; }
        bezig = true;
        plugin.allesWegschrijven();
        k.doe().run();
    }

    private void klaar(Player p, Runnable doe) { klaar.put(p.getUniqueId(), new Klaar(doe, System.currentTimeMillis() + 30_000)); }

    /** Vertelt wat er mis is en geeft null als de tijd niet klopt. */
    private static Tijd.Venster venster(Player p, Map<String, String> o) {
        try { return Zoeker.venster(o, null); } catch (IllegalArgumentException e) { zeg(p, e.getMessage()); return null; }
    }

    private static String periode(Tijd.Venster v) { return "van " + datum(v.van()) + " tot " + (v.tot() == Long.MAX_VALUE ? "nu" : datum(v.tot())); }

    /** Vertelt wanneer er wel iets gebeurde, want meestal is alleen de tijd te kort. */
    private void nietsGevonden(Player p, Filter ooit) {
        plugin.db().zoek(ooit, 1).thenAccept(l -> main(() -> {
            if (l.isEmpty()) { zeg(p, "Niets gevonden. Hier heeft " + (ooit.wie() == null ? "niemand" : ooit.wie()) + " niets veranderd dat je kunt terugdraaien."); return; }
            long geleden = System.currentTimeMillis() - l.getFirst().tijd();
            zeg(p, "Niets gevonden in die tijd. De laatste wijziging was " + leesbaar(geleden) + " geleden. Probeer tijd:" + ruim(geleden) + ".");
        }));
    }

    private static String leesbaar(long ms) { return ms < 60_000 ? ms / 1000 + " seconden" : ms < 7_200_000 ? ms / 60_000 + " minuten" : ms < 172_800_000 ? ms / 3_600_000 + " uur" : ms / 86_400_000 + " dagen"; }

    /** De kortste ronde tijd die er zeker overheen gaat, met een minuut om het command te typen. */
    static String ruim(long ms) { return ms < 7_200_000 ? ms / 60_000 + 2 + "m" : ms < 172_800_000 ? ms / 3_600_000 + 1 + "h" : ms / 86_400_000 + 1 + "d"; }

    private void voerRollbackUit(Player p, Filter filter, Opties opties, String uitleg) {
        plugin.meld("`" + p.getName() + "` start een rollback: " + uitleg);
        plugin.db().zoek(filter, Database.MAX_REGELS).whenComplete((l, fout) -> main(() -> {
            if (fout != null || l.size() >= Database.MAX_REGELS) { bezig = false; zeg(p, "Rollback gestopt, er is niets veranderd."); return; }
            // Waar de daders sindsdien iets in kisten legden, want daar kan de buit liggen.
            List<String> daders = l.stream().filter(r -> r.tijd() <= opties.tot() && !r.wie().startsWith("#") && (opties.dader() == null || r.wie().equalsIgnoreCase(opties.dader()))).map(Regel::wie).distinct().limit(25).toList();
            Map<String, Map<Plek, List<Regel>>> weggelegd = new ConcurrentHashMap<>();
            CompletableFuture.allOf(daders.stream().map(d -> kisten(d, filter.sinds()).thenAccept(k -> weggelegd.put(d, k))).toArray(CompletableFuture[]::new)).whenComplete((x, f2) -> main(() ->
            new Terugdraaien(plugin, opties).start(l, weggelegd, u -> plugin.db().bewaar(p.getName(), uitleg, u.stappen)
                    .thenCompose(id -> plugin.db().bewaar(u.schulden.stream().map(s -> Schulden.bij(s, id)).toList()))
                    .whenComplete((s, f) -> main(() -> {
                        bezig = false;
                        if (f == null) plugin.schulden().voegToe(s); else zeg(p, "Let op: deze rollback kon niet worden opgeslagen, dus undo werkt er niet voor.");
                        vertel(p, u);
                    })))));
        }));
    }

    private void voerUndoUit(Player p, Rollback r) {
        long id = r.id();
        plugin.meld("`" + p.getName() + "` start een undo van: " + r.uitleg());
        plugin.db().stappen(id).thenCombine(plugin.db().schulden(id), (stappen, schulden) -> {
            main(() -> {
                plugin.schulden().vergeet(id);
                new Terugdraaien(plugin, new Opties(null, Long.MAX_VALUE, false, false)).undo(stappen, schulden, u -> {
                    for (Schuld s : schulden) plugin.db().werkBij(new Schuld(s.id(), id, s.speler(), s.naam(), s.krijgt(), s.item(), 0, 0, s.plek(), s.slot()));
                    plugin.db().ongedaan(id, u.stappen).thenCompose(x -> plugin.db().bewaar(u.schulden)).whenComplete((s, f) -> main(() -> {
                        bezig = false;
                        if (f == null) plugin.schulden().voegToe(s);
                        vertel(p, u);
                    }));
                });
            });
            return null;
        }).exceptionally(f -> { main(() -> { bezig = false; zeg(p, "Undo gestopt, er is niets veranderd."); }); return null; });
    }

    // ---- Spullen terug na doodgaan ----

    private void speler(Player p, Map<String, String> o) {
        String wie = o.get("speler");
        if (wie == null) { zeg(p, "Gebruik: /rollbackp <speler> <tijd>, bijvoorbeeld /rollbackp Steve 10m of /rollbackp Steve 17:00-17:20"); return; }
        Tijd.Venster v = venster(p, o);
        if (v == null) return;
        long sinds = v.van();
        plugin.allesWegschrijven();
        plugin.db().doden(wie, sinds).thenCombine(kisten(wie, sinds), (alle, k) -> {
            List<Database.Dood> l = alle.stream().filter(d -> d.tijd() <= v.tot()).toList();
            main(() -> {
                var weggelegd = Doden.weggelegd(k, wie, v.tot());
                UUID id = l.isEmpty() ? Schulden.uuid(wie) : l.getLast().speler();
                if (l.isEmpty() && weggelegd.isEmpty() || id == null) { nietsVan(p, wie); return; }
                for (var d : l) zeg(p, datum(d.tijd()) + " ging " + d.naam() + " dood op " + d.plek() + " met: " + Doden.inventaris(d.inventory()));
                if (!weggelegd.isEmpty()) zeg(p, "In kisten gelegd, " + periode(v) + ": " + Items.lijst(weggelegd));
                zeg(p, "Typ binnen 30 seconden /tb bevestig om alles terug te geven aan " + wie + ".");
                klaar(p, () -> plugin.db().neem(l).thenCombine(kisten(wie, sinds), (vallen, nu) -> {
                    main(() -> { bezig = false; geefTerug(p, wie, id, v, l, vallen, nu); });
                    return null;
                }).exceptionally(f -> { main(() -> { bezig = false; zeg(p, "Gestopt. Kijk in de console."); }); return null; }));
            });
            return null;
        });
    }

    /** Alle kisten waar deze speler sinds dat moment iets aan veranderde, met ook wat anderen er deden. */
    private CompletableFuture<Map<Plek, List<Regel>>> kisten(String wie, long sinds) {
        return plugin.db().zoek(new Filter(sinds, wie, List.of(Database.KIST), null, null, null, null, false), 5000).thenCompose(l -> {
            Map<Plek, List<Regel>> uit = new LinkedHashMap<>();
            CompletableFuture<?>[] werk = l.stream().map(Regel::plek).distinct().map(k -> {
                int[] xyz = {k.x(), k.y(), k.z()};
                return plugin.db().zoek(new Filter(sinds, null, List.of(Database.KIST), k.wereld(), xyz, xyz, null, false), 5000).thenAccept(r -> uit.put(k, r));
            }).toArray(CompletableFuture[]::new);
            return CompletableFuture.allOf(werk).thenApply(x -> uit);
        });
    }

    private void nietsVan(Player p, String wie) {
        plugin.db().doden(wie, 0).thenCombine(plugin.db().zoek(new Filter(0, wie, List.of(Database.KIST), null, null, null, null, false), 1), (doden, kist) -> {
            long laatst = Math.max(doden.isEmpty() ? 0 : doden.getLast().tijd(), kist.isEmpty() ? 0 : kist.getFirst().tijd());
            main(() -> {
                if (laatst == 0) { zeg(p, wie + " is niets kwijt, of heeft alles al terug."); return; }
                long geleden = System.currentTimeMillis() - laatst;
                zeg(p, wie + " verloor in die tijd niets. De laatste keer dat hij doodging of een kist gebruikte was " + leesbaar(geleden) + " geleden. Probeer " + ruim(geleden) + ".");
            });
            return null;
        });
    }

    private void geefTerug(Player p, String naam, UUID id, Tijd.Venster v, List<Database.Dood> doden, List<Database.Val> vallen, Map<Plek, List<Regel>> kisten) {
        Player speler = Bukkit.getPlayer(id);
        plugin.meld("`" + p.getName() + "` geeft `" + Items.schoon(naam) + "` alles terug van " + doden.size() + " keer doodgaan en uit kisten, " + periode(v) + (doden.isEmpty() ? "" : ". Laatste plek: " + doden.getLast().plek()));
        if (speler != null) plugin.meld("`" + speler.getName() + "` had: " + Doden.inventaris(speler));
        Doden.Uitslag u = plugin.doden().geefTerug(naam, id, v.tot(), doden, vallen, kisten);
        plugin.db().bewaar(u.schulden).thenAccept(s -> main(() -> { plugin.schulden().voegToe(s); if (speler != null) plugin.schulden().herinner(speler); }));
        List<String> uit = new ArrayList<>();
        BiConsumer<String, List<Stapel<ItemStack>>> regel = (t, l) -> { if (!l.isEmpty()) uit.add(t + Items.lijst(Plan.samen(l, Items::zelfde))); };
        regel.accept("Van de grond gehaald: ", u.grond);
        regel.accept("Uit kisten gehaald: ", u.kist);
        regel.accept("Was verdwenen, is vergoed: ", u.weg);
        regel.accept("Teruggehaald bij anderen: ", u.anderen);
        regel.accept("Had " + naam + " zelf al opgeraapt: ", u.zelf);
        regel.accept("Niet teruggevonden: ", u.kwijt);
        uit.add(speler != null ? speler.getName() + " heeft nu: " + Doden.inventaris(speler) : naam + " is offline en krijgt zijn spullen zodra hij inlogt.");
        for (String s : uit) { zeg(p, s); plugin.meld("`" + p.getName() + "` " + s); }
        if (speler != null && speler != p) zeg(speler, "Je hebt spullen teruggekregen die je kwijt was.");
    }

    private void vertel(Player p, Uitslag u) {
        List<String> uit = new ArrayList<>();
        uit.add(u.blokken + " blokken, " + u.kisten + " kisten en " + u.dieren + " mobs aangepast."
                + (u.gered > 0 ? " " + u.gered + " mobs of spelers uit een blok gehaald." : "")
                + (u.claim > 0 ? " " + u.claim + " plekken in een claim overgeslagen." : "")
                + (u.kostbaar > 0 ? " " + u.kostbaar + " blokken niet teruggezet, want de drops zijn niet gevonden." : "")
                + (u.anders > 0 ? " " + u.anders + " plekken overgeslagen, want daar is daarna iets anders veranderd." : ""));
        if (!u.terug.isEmpty()) uit.add("Teruggehaald: " + Items.lijst(Plan.samen(u.terug, Items::zelfde)));
        if (!u.mist.isEmpty()) uit.add("Moet nog worden ingeleverd: " + Items.lijst(Plan.samen(u.mist, Items::zelfde)));
        if (!u.kwijt.isEmpty()) uit.add("Niet teruggevonden: " + Items.lijst(Plan.samen(u.kwijt, Items::zelfde)));
        for (String s : uit) { zeg(p, s); plugin.meld("`" + p.getName() + "` " + s); }
    }

    private void open(Player p) {
        Map<UUID, List<Schuld>> alles = plugin.schulden().alles();
        if (alles.isEmpty()) { zeg(p, "Niemand hoeft nog iets in te leveren."); return; }
        alles.values().stream().limit(10).forEach(l -> {
            for (boolean krijgt : new boolean[]{false, true}) {
                List<Stapel<ItemStack>> s = l.stream().filter(x -> x.krijgt() == krijgt).map(x -> new Stapel<>(Items.vanBytes(x.item())[0], x.aantal())).toList();
                if (!s.isEmpty()) zeg(p, l.getFirst().naam() + (krijgt ? " krijgt nog: " : " moet nog inleveren: ") + Items.lijst(Plan.samen(s, Items::zelfde)));
            }
        });
    }

    // ---- Kijken ----

    private void zoek(Player p, Map<String, String> o) {
        plugin.allesWegschrijven();
        try {
            plugin.zoeker().zoek(o, p.hasPermission("terugblik.chat"), 10).thenAccept(l -> main(() -> {
                for (var t : l) zeg(p, datum(t.tijd()) + " " + t.wie() + " " + t.tekst() + " - " + t.plek() + (t.terug() ? " (teruggedraaid)" : ""));
                zeg(p, l.isEmpty() ? "Niets gevonden." : l.size() == 10 ? "Dit zijn de nieuwste 10." : l.size() + " gevonden.");
            }));
        } catch (IllegalArgumentException e) {
            zeg(p, e.getMessage());
        }
    }

    private void web(Player p) {
        if (plugin.web() == null) { zeg(p, "De webpagina staat uit. Zet web.aan op true in config.yml en herstart de server."); return; }
        String link = plugin.getConfig().getString("web.link", "http://localhost:8765").replaceFirst("/+$", "") + plugin.web().maakLink(p.getName(), p.hasPermission("terugblik.chat"));
        p.sendMessage(Component.text("[Terugblik] ", NamedTextColor.GOLD).append(Component.text("Open de webpagina", NamedTextColor.AQUA, TextDecoration.UNDERLINED).clickEvent(ClickEvent.openUrl(link))));
        zeg(p, "De link werkt een keer en verloopt na 2 minuten. Deel hem niet.");
    }

    @EventHandler(priority = EventPriority.LOW)
    public void klikt(PlayerInteractEvent e) {
        Player p = e.getPlayer();
        if (e.getClickedBlock() == null || !inspectie.contains(p.getUniqueId())) return;
        if (e.getAction() != Action.LEFT_CLICK_BLOCK && e.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        e.setCancelled(true);
        if (e.getAction() == Action.RIGHT_CLICK_BLOCK && e.getHand() != EquipmentSlot.HAND) return;
        Plek plek = Kisten.plek(e.getClickedBlock().getLocation());
        if (e.getClickedBlock().getState() instanceof InventoryHolder h) {
            Plek k = Kisten.plek(h.getInventory());
            if (k != null) plek = k;
        }
        int[] xyz = {plek.x(), plek.y(), plek.z()};
        String waar = plek.toString();
        plugin.allesWegschrijven();
        plugin.db().zoek(new Filter(0, null, List.of(Database.BLOK, Database.KIST), plek.wereld(), xyz, xyz, null, true), 8).thenAccept(l -> main(() -> {
            zeg(p, l.isEmpty() ? "Geen geschiedenis op " + waar : "Geschiedenis van " + waar);
            for (Regel r : l.reversed()) {
                String s = Zoeker.beschrijf(r, "", 1);
                if (s != null) zeg(p, datum(r.tijd()) + " " + r.wie() + " " + s + (r.terug() ? " (teruggedraaid)" : ""));
            }
        }));
    }

    private static String datum(long t) { return new SimpleDateFormat("dd-MM HH:mm").format(new Date(t)); }
    private void main(Runnable r) { if (plugin.isEnabled()) Bukkit.getScheduler().runTask(plugin, r); }
}
