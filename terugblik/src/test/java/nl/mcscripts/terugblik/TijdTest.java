package nl.mcscripts.terugblik;

import nl.mcscripts.terugblik.Tijd.Venster;
import org.junit.jupiter.api.Test;

import java.time.ZoneId;
import java.time.ZonedDateTime;

import static org.junit.jupiter.api.Assertions.*;

class TijdTest {
    static final ZoneId NL = ZoneId.of("Europe/Amsterdam");
    static final long NU = ms(2026, 12, 24, 5, 30);

    private static long ms(int j, int m, int d, int u, int min) { return ZonedDateTime.of(j, m, d, u, min, 0, 0, NL).toInstant().toEpochMilli(); }
    private static Venster lees(String tijd, String van, String tot) { return Tijd.lees(tijd, van, tot, NU, NL); }

    @Test void duurEnPeriode() {
        assertEquals(new Venster(NU - 7_200_000, Long.MAX_VALUE), lees("2h", null, null));
        assertEquals(new Venster(NU - 13 * 3_600_000L, NU - 12 * 3_600_000L), lees("13h-12h", null, null));
        assertEquals(new Venster(NU - 86_400_000, NU - 3_600_000), lees("1d", null, "1h"));
    }

    @Test void kloktijden() {
        // Het is half zes 's ochtends, dus 17:00 was gisteren.
        assertEquals(new Venster(ms(2026, 12, 23, 17, 0), ms(2026, 12, 23, 17, 20) + 59_999), lees("17:00-17:20", null, null));
        assertEquals(new Venster(ms(2026, 12, 23, 23, 50), ms(2026, 12, 24, 0, 10) + 59_999), lees("23:50-00:10", null, null));
        assertEquals(new Venster(ms(2026, 12, 24, 5, 0), Long.MAX_VALUE), lees("05:00", null, null));
        assertEquals(new Venster(ms(2026, 12, 20, 9, 5), ms(2026, 12, 21, 8, 0) + 59_999), lees(null, "20-12/9:05", "21-12/08:00"));
        assertEquals(ms(2025, 12, 31, 12, 0), lees(null, "31-12/12:00", null).van());
    }

    @Test void onzinWordtGeweigerd() {
        for (String s : new String[]{null, "", "2", "12h-13h", "25:00", "17:20-17:00", "straal", "31-02/12:00"}) assertNull(lees(s, null, null), s);
        assertNull(lees(null, "31-2/12:00", null));
        assertTrue(Tijd.is("17:00-17:20") && Tijd.is("10m") && !Tijd.is("straal:20") && !Tijd.is("tijd:2h") && !Tijd.is("Steve"));
    }
}
