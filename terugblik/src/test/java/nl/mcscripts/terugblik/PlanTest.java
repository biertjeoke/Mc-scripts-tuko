package nl.mcscripts.terugblik;

import nl.mcscripts.terugblik.Plan.Stapel;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class PlanTest {
    private static Stapel<String> s(String naam, int n) { return new Stapel<>(naam, n); }
    private static int tel(List<Stapel<String>> l, String n) { return l.stream().filter(x -> x != null && x.soort().equals(n)).mapToInt(Stapel::aantal).sum(); }

    @Test void verschilTeltOverStapelsHeen() {
        assertEquals(List.of(s("diamant", 30)), Plan.verschil(List.of(s("diamant", 64), s("diamant", 6)), List.of(s("diamant", 40)), String::equals));
    }

    @Test void legeSlotsBlijvenLeeg() {
        List<Stapel<String>> slots = new ArrayList<>();
        slots.add(s("a", 5)); slots.add(null); slots.add(s("a", 7));
        assertArrayEquals(new int[]{4, 0, 0}, Plan.vulling(slots, List.of(s("a", 8)), String::equals));
    }

    @Test void erOntstaanNooitExtraItems() {
        Random r = new Random(1);
        String[] soorten = {"a", "b", "c"};
        for (int ronde = 0; ronde < 5000; ronde++) {
            List<Stapel<String>> nu = kist(r, soorten), doel = kist(r, soorten), dader = kist(r, soorten);
            List<Stapel<String>> mist = new ArrayList<>(), terug = new ArrayList<>();
            for (Stapel<String> x : Plan.verschil(doel, nu, String::equals)) {
                int n = Math.min(x.aantal(), tel(dader, x.soort()));
                terug.add(s(x.soort(), n));
                mist.add(s(x.soort(), x.aantal() - n));
            }
            List<Stapel<String>> over = Plan.verschil(nu, doel, String::equals);
            int[] vol = Plan.vulling(doel, mist, String::equals);
            for (String soort : soorten) {
                int inKist = 0;
                for (int i = 0; i < vol.length; i++) if (doel.get(i).soort().equals(soort)) inKist += vol[i];
                assertEquals(tel(nu, soort) + tel(terug, soort), inKist + tel(over, soort));
            }
        }
    }

    private static List<Stapel<String>> kist(Random r, String[] soorten) {
        List<Stapel<String>> l = new ArrayList<>();
        for (int i = 0; i < 9; i++) l.add(s(soorten[r.nextInt(3)], r.nextInt(65)));
        return l;
    }

    @Test void duur() {
        assertEquals(7_200_000, Plan.duur("2h"));
        assertEquals(30_000, Plan.duur("30s"));
        assertEquals("4m", Commando.ruim(125_000));
        for (String fout : new String[]{null, "", "0h", "2", "h", "2h30m", "-1d"}) assertEquals(-1, Plan.duur(fout));
    }
}
