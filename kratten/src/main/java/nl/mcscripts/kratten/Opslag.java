package nl.mcscripts.kratten;

import org.bukkit.inventory.ItemStack;

import java.io.File;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Keys, stemmen, aankopen en de plek van kratten. Keys staan hier en niet in je inventory,
 * dus je kunt ze niet verliezen of kopieren. Alles gebeurt op de hoofdthread, want het zijn kleine opdrachten.
 */
final class Opslag {
    record Blok(String wereld, int x, int y, int z) {}

    /** Een prijs die nog opgehaald moet worden. */
    record Levering(long id, ItemStack item, String bron) {}
    record Regel(long tijd, String naam, String tekst) {}

    private final Connection con;

    Opslag(File bestand) {
        try {
            con = DriverManager.getConnection("jdbc:sqlite:" + bestand.getAbsolutePath());
            try (Statement s = con.createStatement()) {
                s.execute("PRAGMA journal_mode=WAL");
                s.execute("CREATE TABLE IF NOT EXISTS sleutel (speler TEXT, krat TEXT, aantal INTEGER, PRIMARY KEY (speler, krat))");
                s.execute("CREATE TABLE IF NOT EXISTS stemmen (speler TEXT PRIMARY KEY, totaal INTEGER)");
                s.execute("CREATE TABLE IF NOT EXISTS aankoop (transactie TEXT, krat TEXT, speler TEXT, naam TEXT, aantal INTEGER, tijd INTEGER, terug INTEGER DEFAULT 0, PRIMARY KEY (transactie, krat))");
                s.execute("CREATE TABLE IF NOT EXISTS levering (id INTEGER PRIMARY KEY AUTOINCREMENT, speler TEXT, item BLOB, bron TEXT, tijd INTEGER)");
                s.execute("CREATE TABLE IF NOT EXISTS log (id INTEGER PRIMARY KEY AUTOINCREMENT, tijd INTEGER, naam TEXT COLLATE NOCASE, tekst TEXT)");
                s.execute("CREATE INDEX IF NOT EXISTS log_naam ON log (naam, id)");
                s.execute("CREATE TABLE IF NOT EXISTS blok (wereld TEXT, x INTEGER, y INTEGER, z INTEGER, krat TEXT, PRIMARY KEY (wereld, x, y, z))");
            }
        } catch (SQLException e) { throw new IllegalStateException(e); }
    }

    int aantal(String speler, String krat) { return getal("SELECT aantal FROM sleutel WHERE speler=? AND krat=?", speler, krat); }

    void geef(String speler, String krat, int n) {
        doe("INSERT INTO sleutel VALUES (?,?,?) ON CONFLICT(speler,krat) DO UPDATE SET aantal=aantal+excluded.aantal", speler, krat, n);
    }

    /** Haalt een key weg. Geeft false als er geen is. */
    boolean neem(String speler, String krat) { return doe("UPDATE sleutel SET aantal=aantal-1 WHERE speler=? AND krat=? AND aantal>0", speler, krat) == 1; }

    int stem(String speler) {
        doe("INSERT INTO stemmen VALUES (?,1) ON CONFLICT(speler) DO UPDATE SET totaal=totaal+1", speler);
        return stemmen(speler);
    }
    int stemmen(String speler) { return getal("SELECT totaal FROM stemmen WHERE speler=?", speler); }

    /** Iemand die nog nooit online was, staat onder zijn naam. Na het inloggen gaat alles naar zijn uuid. */
    void zetOver(String naam, String uuid) {
        samen(() -> {
            for (var e : sleutels(naam).entrySet()) geef(uuid, e.getKey(), e.getValue());
            doe("DELETE FROM sleutel WHERE speler=?", naam);
            int s = stemmen(naam);
            if (s > 0) doe("INSERT INTO stemmen VALUES (?,?) ON CONFLICT(speler) DO UPDATE SET totaal=totaal+excluded.totaal", uuid, s);
            doe("DELETE FROM stemmen WHERE speler=?", naam);
            doe("UPDATE aankoop SET speler=? WHERE speler=?", uuid, naam);
            return null;
        });
    }

    Map<String, Integer> sleutels(String speler) {
        Map<String, Integer> uit = new HashMap<>();
        lees("SELECT krat, aantal FROM sleutel WHERE speler=? AND aantal>0", r -> uit.put(r.getString(1), r.getInt(2)), speler);
        return uit;
    }

    /** Geeft false als deze betaling al verwerkt is. Dan komt er niets bij. */
    boolean koop(String transactie, String krat, String speler, String naam, int n) {
        return samen(() -> {
            if (doe("INSERT OR IGNORE INTO aankoop (transactie,krat,speler,naam,aantal,tijd) VALUES (?,?,?,?,?,?)", transactie, krat, speler, naam, n, System.currentTimeMillis()) == 0) return false;
            geef(speler, krat, n);
            return true;
        });
    }

    record Terug(String naam, String krat, int gekocht, int teruggehaald) {}

    /** Haalt keys van een teruggedraaide betaling weg, voor zover ze nog niet gebruikt zijn. */
    List<Terug> betaalTerug(String transactie) {
        return samen(() -> {
            List<Terug> uit = new ArrayList<>();
            List<String[]> rijen = new ArrayList<>();
            lees("SELECT speler, krat, naam, aantal FROM aankoop WHERE transactie=? AND terug=0", r -> rijen.add(new String[]{r.getString(1), r.getString(2), r.getString(3), r.getString(4)}), transactie);
            for (String[] r : rijen) {
                int n = Integer.parseInt(r[3]), weg = Math.min(n, aantal(r[0], r[1]));
                doe("UPDATE sleutel SET aantal=aantal-? WHERE speler=? AND krat=?", weg, r[0], r[1]);
                uit.add(new Terug(r[2], r[1], n, weg));
            }
            doe("UPDATE aankoop SET terug=1 WHERE transactie=?", transactie);
            return uit;
        });
    }

    void zetKlaar(String speler, ItemStack item, String bron) { doe("INSERT INTO levering (speler,item,bron,tijd) VALUES (?,?,?,?)", speler, item.serializeAsBytes(), bron, System.currentTimeMillis()); }

    List<Levering> leveringen(String speler) {
        List<Levering> uit = new ArrayList<>();
        lees("SELECT id, item, bron FROM levering WHERE speler=? ORDER BY id", r -> uit.add(new Levering(r.getLong(1), ItemStack.deserializeBytes(r.getBytes(2)), r.getString(3))), speler);
        return uit;
    }

    /** Geeft false als deze levering al is opgehaald. */
    boolean neemLevering(long id) { return doe("DELETE FROM levering WHERE id=?", id) == 1; }

    void log(String naam, String tekst) { doe("INSERT INTO log (tijd,naam,tekst) VALUES (?,?,?)", System.currentTimeMillis(), naam, tekst); }

    /** Nieuwste eerst. naam mag null zijn voor iedereen. */
    List<Regel> logs(String naam, int max) {
        List<Regel> uit = new ArrayList<>();
        Rij rij = r -> uit.add(new Regel(r.getLong(1), r.getString(2), r.getString(3)));
        if (naam == null) lees("SELECT tijd, naam, tekst FROM log ORDER BY id DESC LIMIT " + max, rij);
        else lees("SELECT tijd, naam, tekst FROM log WHERE naam=? ORDER BY id DESC LIMIT " + max, rij, naam);
        return uit;
    }

    Map<Blok, String> blokken() {
        Map<Blok, String> uit = new HashMap<>();
        lees("SELECT * FROM blok", r -> uit.put(new Blok(r.getString(1), r.getInt(2), r.getInt(3), r.getInt(4)), r.getString(5)));
        return uit;
    }
    void zet(Blok b, String krat) { doe("INSERT OR REPLACE INTO blok VALUES (?,?,?,?,?)", b.wereld(), b.x(), b.y(), b.z(), krat); }
    void haalWeg(Blok b) { doe("DELETE FROM blok WHERE wereld=? AND x=? AND y=? AND z=?", b.wereld(), b.x(), b.y(), b.z()); }

    void sluit() { try { con.close(); } catch (SQLException e) { throw new IllegalStateException(e); } }

    // ---- Hulp ----

    private interface Rij { void doe(ResultSet r) throws SQLException; }
    private interface Werk<T> { T doe() throws SQLException; }

    private int doe(String sql, Object... w) {
        try (PreparedStatement s = con.prepareStatement(sql)) {
            for (int i = 0; i < w.length; i++) s.setObject(i + 1, w[i]);
            return s.executeUpdate();
        } catch (SQLException e) { throw new IllegalStateException(e); }
    }

    private void lees(String sql, Rij rij, Object... w) {
        try (PreparedStatement s = con.prepareStatement(sql)) {
            for (int i = 0; i < w.length; i++) s.setObject(i + 1, w[i]);
            try (ResultSet r = s.executeQuery()) { while (r.next()) rij.doe(r); }
        } catch (SQLException e) { throw new IllegalStateException(e); }
    }

    private int getal(String sql, Object... w) {
        int[] uit = {0};
        lees(sql, r -> uit[0] = r.getInt(1), w);
        return uit[0];
    }

    /** Alles lukt, of er verandert niets. */
    private <T> T samen(Werk<T> w) {
        try {
            con.setAutoCommit(false);
            try {
                T t = w.doe();
                con.commit();
                return t;
            } catch (SQLException | RuntimeException e) {
                con.rollback();
                throw e;
            } finally {
                con.setAutoCommit(true);
            }
        } catch (SQLException e) { throw new IllegalStateException(e); }
    }
}
