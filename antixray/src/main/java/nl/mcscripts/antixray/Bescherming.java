package nl.mcscripts.antixray;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;

/**
 * Zet de ingebouwde anti-xray van Paper aan of uit. Paper stuurt erts dan pas naar een speler als het zichtbaar is.
 * Alleen de regels die nodig zijn veranderen, zodat de rest van het bestand precies zo blijft.
 */
final class Bescherming {
    enum Stand { AAN, UIT, ONBEKEND }

    /** Dit staat niet in de standaardlijst van Paper. */
    private static final List<String> EXTRA = List.of("ancient_debris", "nether_gold_ore");

    private Bescherming() {}

    static Stand stand(List<String> regels) {
        int i = regel(regels, "enabled:");
        return i < 0 ? Stand.ONBEKEND : regels.get(i).strip().equals("enabled: true") ? Stand.AAN : Stand.UIT;
    }

    static List<String> zet(List<String> regels, boolean aan) {
        int i = regel(regels, "enabled:");
        if (i < 0) throw new IllegalArgumentException("Het stuk over anti-xray is niet gevonden.");
        List<String> uit = new ArrayList<>(regels);
        uit.set(i, " ".repeat(inspringing(regels.get(i))) + "enabled: " + aan);
        int lijst = regel(uit, "hidden-blocks:");
        if (!aan || lijst < 0 || lijst + 1 >= uit.size() || !uit.get(lijst + 1).strip().startsWith("- ")) return uit;
        String streepje = " ".repeat(inspringing(uit.get(lijst + 1))) + "- ";
        int eind = lijst + 1;
        while (eind < uit.size() && uit.get(eind).startsWith(streepje)) eind++;
        List<String> er = uit.subList(lijst + 1, eind).stream().map(String::strip).toList();
        for (String x : EXTRA) if (!er.contains("- " + x)) uit.add(eind++, streepje + x);
        return uit;
    }

    /** De regel met deze sleutel direct onder anti-xray, of -1. */
    private static int regel(List<String> regels, String sleutel) {
        int kop = -1;
        for (int i = 0; i < regels.size(); i++) {
            String r = regels.get(i);
            if (kop < 0) { if (r.strip().equals("anti-xray:")) kop = i; continue; }
            if (r.isBlank() || r.strip().startsWith("#")) continue;
            if (inspringing(r) <= inspringing(regels.get(kop))) return -1;
            if (r.strip().startsWith(sleutel)) return i;
        }
        return -1;
    }

    private static int inspringing(String r) { return r.length() - r.stripLeading().length(); }

    static Stand lees(Path bestand) {
        try { return Files.exists(bestand) ? stand(Files.readAllLines(bestand)) : Stand.ONBEKEND; } catch (IOException e) { return Stand.ONBEKEND; }
    }

    /** Bewaart eerst een kopie naast het bestand. */
    static void schrijf(Path bestand, boolean aan) throws IOException {
        List<String> nieuw = zet(Files.readAllLines(bestand), aan);
        Files.copy(bestand, bestand.resolveSibling(bestand.getFileName() + ".backup"), StandardCopyOption.REPLACE_EXISTING);
        Files.write(bestand, nieuw);
    }
}
