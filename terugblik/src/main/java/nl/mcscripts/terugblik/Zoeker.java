package nl.mcscripts.terugblik;

import nl.mcscripts.terugblik.Database.Filter;
import nl.mcscripts.terugblik.Database.Plek;
import nl.mcscripts.terugblik.Database.Regel;

import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/** Zoekt in de logs, voor zowel /tb zoek als de webpagina. */
final class Zoeker {
    private static final int BEKIJK = 5000;

    record Treffer(long tijd, String wie, String tekst, Plek plek, boolean terug) {}

    private final Database db;

    Zoeker(Database db) { this.db = db; }

    /** Gooit een IllegalArgumentException met uitleg als het filter niet klopt. */
    CompletableFuture<List<Treffer>> zoek(Map<String, String> vraag, boolean chat, int max) {
        Tijd.Venster v = venster(vraag, "1d");
        int min;
        try { min = Integer.parseInt(vraag.getOrDefault("min", "1")); } catch (NumberFormatException e) { min = 0; }
        if (min < 1) throw new IllegalArgumentException("min moet een getal vanaf 1 zijn.");
        List<Integer> soorten = chat ? List.of(0, 1, 2, 3, 4) : List.of(0, 1, 2);
        String soort = vraag.getOrDefault("soort", "").toLowerCase(Locale.ROOT);
        if (!soort.isEmpty()) {
            int n = Overig.SOORTEN.indexOf(soort);
            if (n < 0) throw new IllegalArgumentException("Kies als soort: " + String.join(", ", Overig.SOORTEN) + ".");
            if (!soorten.contains(n)) throw new IllegalArgumentException("Voor chat en commands heb je de permission terugblik.chat nodig.");
            soorten = List.of(n);
        }
        String tekst = vraag.getOrDefault("tekst", vraag.getOrDefault("item", "")).toLowerCase(Locale.ROOT), speler = vraag.get("speler");
        if (min > 1) soorten = List.of(Database.KIST); // aantallen bestaan alleen bij items
        int vanaf = min;
        return db.zoek(new Filter(v.van(), v.tot(), speler, soorten, null, null, null, tekst, true), BEKIJK).thenApply(l -> {
            List<Treffer> uit = new ArrayList<>();
            for (Regel r : l.reversed()) {
                String t = beschrijf(r, tekst, vanaf);
                if (t != null) uit.add(new Treffer(r.tijd(), r.wie(), t, r.plek(), r.terug()));
                if (uit.size() == max) break;
            }
            return uit;
        });
    }

    /** standaard mag null zijn als een tijd verplicht is. */
    static Tijd.Venster venster(Map<String, String> vraag, String standaard) {
        Tijd.Venster v = Tijd.lees(vraag.getOrDefault("tijd", standaard), vraag.get("van"), vraag.get("tot"), System.currentTimeMillis(), ZoneId.systemDefault());
        if (v == null) throw new IllegalArgumentException(Tijd.UITLEG);
        return v;
    }

    /** Geeft null als er in een kist niets zit dat bij het filter past. */
    static String beschrijf(Regel r, String tekst, int min) {
        switch (r.soort()) {
            case Database.CHAT: return "zei: " + r.nieuw();
            case Database.COMMAND: return "typte: " + r.nieuw();
            case Database.MOB: return "doodde " + r.nieuw();
            case Database.BLOK: {
                boolean weg = r.nieuw().endsWith("air"), nieuw = r.oud().endsWith("air");
                return weg ? "brak " + kort(r.oud()) : nieuw ? "plaatste " + kort(r.nieuw()) : "veranderde " + kort(r.oud()) + " in " + kort(r.nieuw());
            }
            default:
        }
        var voor = Items.stapels(Items.vanBytes(r.oudData()));
        var na = Items.stapels(Items.vanBytes(r.nieuwData()));
        var eruit = Items.verschil(voor, na);
        var erin = Items.verschil(na, voor);
        for (var l : List.of(eruit, erin)) l.removeIf(s -> s.aantal() < min || !tekst.isEmpty() && !Items.bevat(s.soort(), tekst, 0));
        if (eruit.isEmpty() && erin.isEmpty()) return null;
        return (eruit.isEmpty() ? "" : "haalde eruit: " + Items.lijst(eruit)) + (eruit.isEmpty() || erin.isEmpty() ? "" : "; ") + (erin.isEmpty() ? "" : "legde erin: " + Items.lijst(erin)) + (r.nieuw() == null ? "" : " (door een rollback)");
    }

    static String kort(String data) { return data.replaceFirst("\\[.*", "").replace("minecraft:", ""); }
}
