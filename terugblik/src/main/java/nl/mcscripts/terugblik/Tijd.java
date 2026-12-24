package nl.mcscripts.terugblik;

import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Leest een periode, zodat staff een ticket ook uren later kan oplossen zonder dat al het latere werk meegaat.
 * Voorbeelden: 2h, 13h-12h, 17:00-17:20 en van:23-12/17:00 tot:23-12/17:20.
 */
public final class Tijd {
    /** tot is Long.MAX_VALUE als er geen eindtijd is. */
    public record Venster(long van, long tot) {}

    static final String UITLEG = "Geef een tijd op, zoals 10m, 2h of 1d. Of een periode, zoals 13h-12h of 17:00-17:20.";
    private static final String DUUR = "[1-9][0-9]{0,3}[smhd]", KLOK = "[0-2]?[0-9]:[0-5][0-9]", LOS = "(?:" + DUUR + "|" + KLOK + ")";
    private static final Pattern PERIODE = Pattern.compile("(" + LOS + ")(?:-(" + LOS + "))?");
    private static final Pattern MOMENT = Pattern.compile("(?:([0-3]?[0-9])-([01]?[0-9])/)?([0-2]?[0-9]):([0-5][0-9])");

    private Tijd() {}

    /** Of een los woord een tijd of periode is. */
    public static boolean is(String s) { return PERIODE.matcher(s).matches(); }

    /** Geeft null als het niet klopt. tijd, of van en eventueel tot. De rest mag null zijn. */
    public static Venster lees(String tijd, String van, String tot, long nu, ZoneId zone) {
        if (van == null) {
            Matcher m = tijd == null ? null : PERIODE.matcher(tijd);
            if (m == null || !m.matches()) return null;
            van = m.group(1);
            if (m.group(2) != null) tot = m.group(2);
        }
        long a = moment(van, nu, zone), b = tot == null ? Long.MAX_VALUE : moment(tot, nu, zone);
        // 17:20 telt mee tot en met 17:20:59.
        if (tot != null && b >= 0 && tot.contains(":")) b += 59_999;
        return a < 0 || b < 0 || a >= b ? null : new Venster(a, b);
    }

    private static long moment(String s, long nu, ZoneId zone) {
        long duur = Plan.duur(s);
        if (duur > 0) return nu - duur;
        Matcher m = MOMENT.matcher(s);
        if (!m.matches()) return -1;
        try {
            ZonedDateTime n = Instant.ofEpochMilli(nu).atZone(zone);
            LocalTime klok = LocalTime.of(Integer.parseInt(m.group(3)), Integer.parseInt(m.group(4)));
            if (m.group(1) == null) {
                ZonedDateTime t = n.with(klok);
                return (t.isAfter(n) ? t.minusDays(1) : t).toInstant().toEpochMilli();
            }
            ZonedDateTime t = n.withDayOfMonth(1).withMonth(Integer.parseInt(m.group(2))).withDayOfMonth(Integer.parseInt(m.group(1))).with(klok);
            return (t.isAfter(n) ? t.minusYears(1) : t).toInstant().toEpochMilli();
        } catch (java.time.DateTimeException e) {
            return -1;
        }
    }
}
