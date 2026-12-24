package nl.mcscripts.antixray;

import java.io.File;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

/** Hoeveel iemand groef en welke aders hij vond. Kleine opdrachten, dus op de hoofdthread. */
final class Logboek {
    /** teller is hoeveel blokken de speler ooit had gegraven toen hij deze ader vond. */
    record Ader(long tijd, String naam, String erts, String wereld, int x, int y, int z, long teller) {}

    private final Connection con;

    Logboek(File bestand) {
        try {
            con = DriverManager.getConnection("jdbc:sqlite:" + bestand.getAbsolutePath());
            try (Statement s = con.createStatement()) {
                s.execute("PRAGMA journal_mode=WAL");
                s.execute("PRAGMA synchronous=NORMAL");
                s.execute("CREATE TABLE IF NOT EXISTS speler (uuid TEXT PRIMARY KEY, naam TEXT COLLATE NOCASE, teller INTEGER)");
                s.execute("CREATE TABLE IF NOT EXISTS ader (id INTEGER PRIMARY KEY AUTOINCREMENT, uuid TEXT, tijd INTEGER, erts TEXT, wereld TEXT, x INTEGER, y INTEGER, z INTEGER, teller INTEGER)");
                s.execute("CREATE INDEX IF NOT EXISTS ader_speler ON ader (uuid, tijd)");
                s.execute("CREATE TABLE IF NOT EXISTS geplaatst (wereld TEXT, x INTEGER, y INTEGER, z INTEGER, PRIMARY KEY (wereld, x, y, z))");
            }
        } catch (SQLException e) { throw new IllegalStateException(e); }
    }

    long teller(String uuid) {
        long[] uit = {0};
        lees("SELECT teller FROM speler WHERE uuid=?", r -> uit[0] = r.getLong(1), uuid);
        return uit[0];
    }

    void teller(String uuid, String naam, long n) { doe("INSERT INTO speler VALUES (?,?,?) ON CONFLICT(uuid) DO UPDATE SET naam=excluded.naam, teller=excluded.teller", uuid, naam, n); }

    void ader(String uuid, Ader a) { doe("INSERT INTO ader (uuid,tijd,erts,wereld,x,y,z,teller) VALUES (?,?,?,?,?,?,?,?)", uuid, a.tijd(), a.erts(), a.wereld(), a.x(), a.y(), a.z(), a.teller()); }

    /** Nieuwste eerst. */
    List<Ader> aders(String naam, long sinds) {
        List<Ader> uit = new ArrayList<>();
        lees("SELECT ader.*, speler.naam FROM ader JOIN speler ON speler.uuid=ader.uuid WHERE speler.naam=? AND tijd>=? ORDER BY ader.id DESC", r -> uit.add(new Ader(r.getLong("tijd"), r.getString("naam"), r.getString("erts"),
                r.getString("wereld"), r.getInt("x"), r.getInt("y"), r.getInt("z"), r.getLong("teller"))), naam, sinds);
        return uit;
    }

    /** Spelers die in deze tijd minstens een ader vonden. */
    List<String> gravers(long sinds) {
        List<String> uit = new ArrayList<>();
        lees("SELECT DISTINCT speler.naam FROM ader JOIN speler ON speler.uuid=ader.uuid WHERE tijd>=?", r -> uit.add(r.getString(1)), sinds);
        return uit;
    }

    /** Erts dat iemand zelf neerzette, telt niet als vondst. */
    void geplaatst(String wereld, int x, int y, int z) { doe("INSERT OR IGNORE INTO geplaatst VALUES (?,?,?,?)", wereld, x, y, z); }
    boolean wasGeplaatst(String wereld, int x, int y, int z) { return doe("DELETE FROM geplaatst WHERE wereld=? AND x=? AND y=? AND z=?", wereld, x, y, z) > 0; }

    void ruimOp(long voor) { doe("DELETE FROM ader WHERE tijd<?", voor); }
    void sluit() { try { con.close(); } catch (SQLException e) { throw new IllegalStateException(e); } }

    private interface Rij { void doe(ResultSet r) throws SQLException; }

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
}
