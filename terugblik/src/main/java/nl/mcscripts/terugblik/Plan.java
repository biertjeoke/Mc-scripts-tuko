package nl.mcscripts.terugblik;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiPredicate;

/**
 * Rekent met stapels items, los van Minecraft, zodat het te testen is.
 * Regel: er komt nooit meer in de kist dan er al lag plus wat is teruggehaald.
 */
public final class Plan {
    public record Stapel<T>(T soort, int aantal) {}

    private Plan() {}

    /** Wat wel in a zit, maar niet in b. */
    public static <T> List<Stapel<T>> verschil(List<Stapel<T>> a, List<Stapel<T>> b, BiPredicate<T, T> zelfde) {
        List<Stapel<T>> rest = samen(a, zelfde);
        for (Stapel<T> s : b) {
            int over = s.aantal();
            for (int i = 0; i < rest.size() && over > 0; i++) {
                Stapel<T> r = rest.get(i);
                if (!zelfde.test(r.soort(), s.soort())) continue;
                int weg = Math.min(over, r.aantal());
                rest.set(i, new Stapel<>(r.soort(), r.aantal() - weg));
                over -= weg;
            }
        }
        rest.removeIf(s -> s.aantal() <= 0);
        return rest;
    }

    /** Voegt gelijke soorten samen. */
    public static <T> List<Stapel<T>> samen(List<Stapel<T>> in, BiPredicate<T, T> zelfde) {
        List<Stapel<T>> uit = new ArrayList<>();
        buiten:
        for (Stapel<T> s : in) {
            if (s.aantal() <= 0) continue;
            for (int i = 0; i < uit.size(); i++) {
                if (zelfde.test(uit.get(i).soort(), s.soort())) {
                    uit.set(i, new Stapel<>(uit.get(i).soort(), uit.get(i).aantal() + s.aantal()));
                    continue buiten;
                }
            }
            uit.add(s);
        }
        return uit;
    }

    /** Aantal per slot, nadat ontbrekende items van achter naar voren zijn weggehaald. */
    public static <T> int[] vulling(List<Stapel<T>> slots, List<Stapel<T>> mist, BiPredicate<T, T> zelfde) {
        int[] aantal = slots.stream().mapToInt(s -> s == null ? 0 : s.aantal()).toArray();
        for (Stapel<T> m : mist) {
            int over = m.aantal();
            for (int i = aantal.length - 1; i >= 0 && over > 0; i--) {
                if (aantal[i] == 0 || !zelfde.test(slots.get(i).soort(), m.soort())) continue;
                int weg = Math.min(over, aantal[i]);
                aantal[i] -= weg;
                over -= weg;
            }
        }
        return aantal;
    }

    /** Zet "30s", "30m", "2h" of "1d" om naar milliseconden. Geeft -1 bij een fout. */
    public static long duur(String s) {
        if (s == null || !s.matches("[1-9][0-9]{0,3}[smhd]")) return -1;
        long n = Long.parseLong(s.substring(0, s.length() - 1));
        return switch (s.charAt(s.length() - 1)) {
            case 's' -> n * 1000L;
            case 'm' -> n * 60_000L;
            case 'h' -> n * 3_600_000L;
            default -> n * 86_400_000L;
        };
    }
}
