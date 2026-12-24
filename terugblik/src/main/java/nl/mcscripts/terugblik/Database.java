package nl.mcscripts.terugblik;

import java.io.File;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;

/** SQLite op een eigen thread. Alles gebeurt op volgorde, nieuwe regels gaan in groepen. */
public final class Database {
    public static final int BLOK = 0, KIST = 1, MOB = 2, CHAT = 3, COMMAND = 4;
    public static final int MAX_REGELS = 250_000;

    public record Plek(String wereld, int x, int y, int z) {
        @Override public String toString() { return "x " + x + ", y " + y + ", z " + z + " (" + wereld + ")"; }
    }

    /**
     * BLOK: oud en nieuw zijn blockdata, oudData is de tile-data, vrij is wat er op de grond viel,
     * gebruikt is het item waarmee het blok is geplaatst en inhoud is wat er in de kapotte kist zat.
     * Bij een explosie is nieuwData gevuld: dan kunnen de drops ook vernietigd zijn.
     * KIST: oudData en nieuwData zijn de slots voor en na.
     * MOB: oud is de mob zelf, nieuw de soort en vrij de drops.
     * CHAT en COMMAND: nieuw is de tekst.
     */
    public record Regel(long id, long tijd, int soort, String wie, Plek plek, String oud, String nieuw,
                        byte[] oudData, byte[] nieuwData, byte[] vrij, byte[] gebruikt, byte[] inhoud, boolean terug) {
        public static Regel van(int soort, String wie, Plek plek, String oud, String nieuw) {
            return new Regel(0, System.currentTimeMillis(), soort, wie, plek, oud, nieuw, null, null, null, null, null, false);
        }
        public static Regel kist(long tijd, String wie, Plek plek, byte[] voor, byte[] na) {
            return new Regel(0, tijd, KIST, wie, plek, null, null, voor, na, null, null, null, false);
        }
        /** Een kistregel die door een rollback komt en niet door de speler zelf. */
        public static Regel kistDoorRollback(String wie, Plek plek, byte[] voor, byte[] na) {
            return new Regel(0, System.currentTimeMillis(), KIST, wie, plek, null, "rollback", voor, na, null, null, null, false);
        }
        public Regel met(byte[] tile, byte[] vrij, byte[] gebruikt, byte[] inhoud) {
            return new Regel(id, tijd, soort, wie, plek, oud, nieuw, tile, nieuwData, vrij, gebruikt, inhoud, terug);
        }
        public Regel doorExplosie() { return new Regel(id, tijd, soort, wie, plek, oud, nieuw, oudData, new byte[]{1}, vrij, gebruikt, inhoud, terug); }
        public boolean isExplosie() { return soort == BLOK && nieuwData != null; }
    }

    /** Alles behalve sinds en tot mag null zijn. */
    public record Filter(long sinds, long tot, String wie, List<Integer> soorten, String wereld, int[] min, int[] max, String tekst, boolean ookTerug) {
        public Filter(long sinds, String wie, List<Integer> soorten, String wereld, int[] min, int[] max, String tekst, boolean ookTerug) {
            this(sinds, Long.MAX_VALUE, wie, soorten, wereld, min, max, tekst, ookTerug);
        }
        public static Filter gebied(long sinds, String wereld, int[] min, int[] max) {
            return new Filter(sinds, null, List.of(BLOK, KIST, MOB), wereld, min, max, null, false);
        }
    }

    /** Een verandering door een rollback, met genoeg om hem ongedaan te maken. gepakt kwam van de speler, grond lag op de grond. */
    public record Stap(int soort, String dader, Plek plek, String oud, String nieuw, byte[] oudData, byte[] nieuwData,
                       byte[] gepakt, byte[] grond, byte[] gegeven, List<Long> regels) {}

    public record Rollback(long id, long tijd, String staff, String uitleg) {}

    /** krijgt=false: de speler moet nog items inleveren. krijgt=true: hij heeft er nog recht op. */
    public record Schuld(long id, long rollback, UUID speler, String naam, boolean krijgt, byte[] item, int aantal, int voldaan, Plek plek, int slot) {
        public Schuld betaal(int n) { return new Schuld(id, rollback, speler, naam, krijgt, item, aantal - n, voldaan + n, plek, slot); }
    }

    /** Iemand ging dood met deze inventory. */
    public record Dood(String id, long tijd, UUID speler, String naam, Plek plek, byte[] inventory) {}
    /** Een stapel die daarbij op de grond viel. weg is wat vanzelf verdween, bijvoorbeeld in lava. */
    public record Val(UUID entity, String dood, byte[] item, int aantal, int weg, List<Oppak> opgeraapt) {}
    public record Oppak(String wie, int aantal) {}

    /** Een inventory die met /invclear is geleegd. */
    public record Geleegd(long id, long tijd, UUID speler, String naam, byte[] inventory) {}

    public record Telling(String wie, int gebroken, int geplaatst, int kisten, int mobs) {}

    private final ScheduledExecutorService thread = Executors.newSingleThreadScheduledExecutor(r -> new Thread(r, "Terugblik-db"));
    private final ConcurrentLinkedQueue<Regel> wacht = new ConcurrentLinkedQueue<>();
    private final Connection con;
    private final Logger log;

    public Database(File bestand, Logger log) throws SQLException {
        this.log = log;
        con = DriverManager.getConnection("jdbc:sqlite:" + bestand.getAbsolutePath());
        try (Statement s = con.createStatement()) {
            s.execute("PRAGMA auto_vacuum=INCREMENTAL");
            s.execute("PRAGMA journal_mode=WAL");
            s.execute("PRAGMA synchronous=NORMAL");
            s.execute("CREATE TABLE IF NOT EXISTS log (id INTEGER PRIMARY KEY AUTOINCREMENT, tijd INTEGER, soort INTEGER,"
                    + " wie TEXT COLLATE NOCASE, wereld TEXT, x INTEGER, y INTEGER, z INTEGER, oud TEXT, nieuw TEXT, oud_data BLOB,"
                    + " nieuw_data BLOB, vrij BLOB, gebruikt BLOB, inhoud BLOB, terug INTEGER DEFAULT 0)");
            s.execute("CREATE INDEX IF NOT EXISTS log_plek ON log (wereld, x, z, y)");
            s.execute("CREATE INDEX IF NOT EXISTS log_dader ON log (wie, tijd)");
            s.execute("CREATE INDEX IF NOT EXISTS log_moment ON log (tijd)");
            s.execute("CREATE TABLE IF NOT EXISTS speler (uuid TEXT PRIMARY KEY, naam TEXT COLLATE NOCASE)");
            s.execute("CREATE TABLE IF NOT EXISTS rollback (id INTEGER PRIMARY KEY AUTOINCREMENT, tijd INTEGER, staff TEXT COLLATE NOCASE, uitleg TEXT, ongedaan INTEGER DEFAULT 0)");
            s.execute("CREATE TABLE IF NOT EXISTS stap (id INTEGER PRIMARY KEY AUTOINCREMENT, rollback INTEGER, soort INTEGER, dader TEXT, wereld TEXT, x INTEGER, y INTEGER, z INTEGER,"
                    + " oud TEXT, nieuw TEXT, oud_data BLOB, nieuw_data BLOB, gepakt BLOB, gegeven BLOB, regels TEXT)");
            s.execute("CREATE INDEX IF NOT EXISTS stap_rollback ON stap (rollback)");
            s.execute("CREATE TABLE IF NOT EXISTS schuld (id INTEGER PRIMARY KEY AUTOINCREMENT, rollback INTEGER, tijd INTEGER, speler TEXT, naam TEXT, krijgt INTEGER,"
                    + " item BLOB, aantal INTEGER, voldaan INTEGER, wereld TEXT, x INTEGER, y INTEGER, z INTEGER, slot INTEGER)");
            s.execute("CREATE TABLE IF NOT EXISTS dood (id TEXT PRIMARY KEY, tijd INTEGER, speler TEXT, naam TEXT COLLATE NOCASE, wereld TEXT, x INTEGER, y INTEGER, z INTEGER, inventory BLOB, terug INTEGER DEFAULT 0)");
            s.execute("CREATE TABLE IF NOT EXISTS val (entity TEXT PRIMARY KEY, dood TEXT, item BLOB, aantal INTEGER, weg INTEGER DEFAULT 0)");
            s.execute("CREATE INDEX IF NOT EXISTS val_dood ON val (dood)");
            s.execute("CREATE TABLE IF NOT EXISTS oppak (entity TEXT, wie TEXT, aantal INTEGER)");
            s.execute("CREATE INDEX IF NOT EXISTS oppak_entity ON oppak (entity)");
        }
        if (!heeftKolom("stap", "grond")) doe("ALTER TABLE stap ADD COLUMN grond BLOB"); // van voor versie 0.5
        doe("CREATE TABLE IF NOT EXISTS geleegd (id INTEGER PRIMARY KEY AUTOINCREMENT, tijd INTEGER, speler TEXT, naam TEXT COLLATE NOCASE, staff TEXT, inventory BLOB, terug INTEGER DEFAULT 0)");
        thread.scheduleWithFixedDelay(this::leeg, 1, 1, TimeUnit.SECONDS);
    }

    // ---- Logregels ----

    public void schrijf(Regel r) { wacht.add(r); }

    /** Schrijft wachtende regels in een keer weg. Draait alleen op de databasethread. */
    private void leeg() {
        if (wacht.isEmpty()) return;
        try {
            samen(() -> {
                try (PreparedStatement s = con.prepareStatement("INSERT INTO log (tijd,soort,wie,wereld,x,y,z,oud,nieuw,oud_data,nieuw_data,vrij,gebruikt,inhoud) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?)")) {
                    int n = 0;
                    for (Regel r; (r = wacht.poll()) != null; ) {
                        vul(s, r.tijd(), r.soort(), r.wie(), r.plek().wereld(), r.plek().x(), r.plek().y(), r.plek().z(), r.oud(), r.nieuw(),
                                r.oudData(), r.nieuwData(), r.vrij(), r.gebruikt(), r.inhoud());
                        s.addBatch();
                        if (++n % 1000 == 0) s.executeBatch();
                    }
                    s.executeBatch();
                }
                return null;
            });
        } catch (Exception e) {
            log.log(Level.SEVERE, "Logregels konden niet worden opgeslagen", e);
        }
    }

    /** Oudste eerst. Bij meer dan max regels krijg je de nieuwste. */
    public CompletableFuture<List<Regel>> zoek(Filter f, int max) {
        return taak(() -> {
            StringBuilder q = new StringBuilder("SELECT * FROM log WHERE tijd>=? AND tijd<=?");
            List<Object> w = new ArrayList<>(List.of(f.sinds(), f.tot()));
            if (!f.ookTerug()) q.append(" AND terug=0");
            if (f.wie() != null) { q.append(" AND wie=?"); w.add(f.wie()); }
            if (f.soorten() != null) q.append(" AND soort IN (").append(String.join(",", f.soorten().stream().map(String::valueOf).toList())).append(")");
            if (f.wereld() != null) { q.append(" AND wereld=?"); w.add(f.wereld()); }
            if (f.min() != null) {
                q.append(" AND x BETWEEN ? AND ? AND y BETWEEN ? AND ? AND z BETWEEN ? AND ?");
                for (int i = 0; i < 3; i++) { w.add(f.min()[i]); w.add(f.max()[i]); }
            }
            if (f.tekst() != null && !f.tekst().isEmpty()) {
                // De inhoud van kisten staat niet als tekst in de database en wordt later gefilterd.
                q.append(" AND (soort=1 OR nieuw LIKE ? ESCAPE '\\' OR (soort=0 AND oud LIKE ? ESCAPE '\\'))");
                String t = "%" + f.tekst().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
                w.add(t); w.add(t);
            }
            q.append(" ORDER BY id DESC LIMIT ").append(max);
            List<Regel> uit = new ArrayList<>();
            try (PreparedStatement s = con.prepareStatement(q.toString())) {
                vul(s, w.toArray());
                try (ResultSet r = s.executeQuery()) {
                    while (r.next()) uit.add(new Regel(r.getLong("id"), r.getLong("tijd"), r.getInt("soort"), r.getString("wie"), plek(r),
                            r.getString("oud"), r.getString("nieuw"), r.getBytes("oud_data"), r.getBytes("nieuw_data"),
                            r.getBytes("vrij"), r.getBytes("gebruikt"), r.getBytes("inhoud"), r.getInt("terug") == 1));
                }
            }
            return new ArrayList<>(uit.reversed());
        });
    }

    public CompletableFuture<List<Telling>> overzicht(long sinds) {
        return taak(() -> {
            String lucht = "('minecraft:air','minecraft:cave_air','minecraft:void_air')";
            List<Telling> uit = new ArrayList<>();
            try (PreparedStatement s = con.prepareStatement("SELECT wie, SUM(soort=0 AND nieuw IN " + lucht + ") a, SUM(soort=0 AND nieuw NOT IN " + lucht + ") b,"
                    + " SUM(soort=1) c, SUM(soort=2) d FROM log WHERE tijd>=? AND soort<=2 AND wie NOT LIKE '#%' GROUP BY wie ORDER BY a DESC, c DESC LIMIT 25")) {
                vul(s, sinds);
                try (ResultSet r = s.executeQuery()) {
                    while (r.next()) uit.add(new Telling(r.getString("wie"), r.getInt("a"), r.getInt("b"), r.getInt("c"), r.getInt("d")));
                }
            }
            return uit;
        });
    }

    /** Verwijdert oude logs. Hoppers mogen een kortere bewaartijd hebben. */
    public CompletableFuture<Integer> ruimOp(long voor, long voorHoppers) {
        return taak(() -> {
            int n = doe("DELETE FROM log WHERE tijd<?", voor) + doe("DELETE FROM log WHERE wie='#hopper' AND tijd<?", voorHoppers);
            doe("DELETE FROM stap WHERE rollback IN (SELECT id FROM rollback WHERE tijd<?)", voor);
            doe("DELETE FROM rollback WHERE tijd<?", voor);
            doe("DELETE FROM schuld WHERE tijd<?", voor);
            doe("DELETE FROM dood WHERE tijd<?", voor);
            doe("DELETE FROM geleegd WHERE tijd<?", voor);
            doe("DELETE FROM val WHERE dood NOT IN (SELECT id FROM dood)");
            doe("DELETE FROM oppak WHERE entity NOT IN (SELECT entity FROM val)");
            try (Statement s = con.createStatement()) { s.execute("PRAGMA incremental_vacuum"); }
            return n;
        });
    }

    /** Onthoudt de naam bij een speler. Na een naamswijziging gaan zijn oude logs mee. */
    public void speler(UUID id, String naam) {
        taak(() -> samen(() -> {
            String oud = null;
            try (PreparedStatement s = con.prepareStatement("SELECT naam FROM speler WHERE uuid=?")) {
                vul(s, id.toString());
                try (ResultSet r = s.executeQuery()) { if (r.next()) oud = r.getString(1); }
            }
            if (oud != null && !oud.equalsIgnoreCase(naam)) {
                doe("UPDATE log SET wie=? WHERE wie=?", naam, oud);
                doe("UPDATE stap SET dader=? WHERE dader=?", naam, oud);
                doe("UPDATE dood SET naam=? WHERE speler=?", naam, id.toString());
                doe("UPDATE oppak SET wie=? WHERE wie=?", naam, oud);
                doe("UPDATE geleegd SET naam=? WHERE speler=?", naam, id.toString());
            }
            return doe("INSERT INTO speler (uuid,naam) VALUES (?,?) ON CONFLICT(uuid) DO UPDATE SET naam=excluded.naam", id.toString(), naam);
        }));
    }

    // ---- Rollbacks ----

    /** Slaat een rollback op en markeert de teruggedraaide regels. Geeft het nummer. */
    public CompletableFuture<Long> bewaar(String staff, String uitleg, List<Stap> stappen) {
        return taak(() -> samen(() -> {
            doe("INSERT INTO rollback (tijd,staff,uitleg) VALUES (?,?,?)", System.currentTimeMillis(), staff, uitleg);
            long id = laatsteId();
            try (PreparedStatement s = con.prepareStatement("INSERT INTO stap (rollback,soort,dader,wereld,x,y,z,oud,nieuw,oud_data,nieuw_data,gepakt,grond,gegeven,regels) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)")) {
                for (Stap t : stappen) {
                    vul(s, id, t.soort(), t.dader(), t.plek().wereld(), t.plek().x(), t.plek().y(), t.plek().z(), t.oud(), t.nieuw(), t.oudData(), t.nieuwData(),
                            t.gepakt(), t.grond(), t.gegeven(), String.join(",", t.regels().stream().map(String::valueOf).toList()));
                    s.addBatch();
                }
                s.executeBatch();
            }
            markeer(stappen, 1);
            return id;
        }));
    }

    public CompletableFuture<Rollback> laatste(String staff) {
        return taak(() -> {
            try (PreparedStatement s = con.prepareStatement("SELECT * FROM rollback WHERE staff=? AND ongedaan=0 ORDER BY id DESC LIMIT 1")) {
                vul(s, staff);
                try (ResultSet r = s.executeQuery()) {
                    return r.next() ? new Rollback(r.getLong("id"), r.getLong("tijd"), r.getString("staff"), r.getString("uitleg")) : null;
                }
            }
        });
    }

    /** Laatste stap eerst. */
    public CompletableFuture<List<Stap>> stappen(long rollback) {
        return taak(() -> {
            List<Stap> uit = new ArrayList<>();
            try (PreparedStatement s = con.prepareStatement("SELECT * FROM stap WHERE rollback=? ORDER BY id DESC")) {
                vul(s, rollback);
                try (ResultSet r = s.executeQuery()) {
                    while (r.next()) {
                        String ids = r.getString("regels");
                        uit.add(new Stap(r.getInt("soort"), r.getString("dader"), plek(r), r.getString("oud"), r.getString("nieuw"), r.getBytes("oud_data"), r.getBytes("nieuw_data"),
                                r.getBytes("gepakt"), r.getBytes("grond"), r.getBytes("gegeven"), ids.isEmpty() ? List.of() : Arrays.stream(ids.split(",")).map(Long::valueOf).toList()));
                    }
                }
            }
            return uit;
        });
    }

    /** Alleen de stappen die echt ongedaan zijn gemaakt, tellen daarna weer mee in een rollback. */
    public CompletableFuture<Void> ongedaan(long rollback, List<Stap> gelukt) {
        return taak(() -> samen(() -> {
            doe("UPDATE rollback SET ongedaan=1 WHERE id=?", rollback);
            markeer(gelukt, 0);
            return null;
        }));
    }

    private void markeer(List<Stap> stappen, int terug) throws SQLException {
        try (PreparedStatement s = con.prepareStatement("UPDATE log SET terug=? WHERE id=?")) {
            for (Stap t : stappen) for (long id : t.regels()) { vul(s, terug, id); s.addBatch(); }
            s.executeBatch();
        }
    }

    // ---- Openstaande items ----

    public CompletableFuture<List<Schuld>> bewaar(List<Schuld> nieuw) {
        return taak(() -> samen(() -> {
            List<Schuld> uit = new ArrayList<>();
            for (Schuld s : nieuw) {
                Plek p = s.plek();
                doe("INSERT INTO schuld (rollback,tijd,speler,naam,krijgt,item,aantal,voldaan,wereld,x,y,z,slot) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?)", s.rollback(), System.currentTimeMillis(),
                        s.speler().toString(), s.naam(), s.krijgt() ? 1 : 0, s.item(), s.aantal(), s.voldaan(), p == null ? null : p.wereld(), p == null ? 0 : p.x(), p == null ? 0 : p.y(), p == null ? 0 : p.z(), s.slot());
                uit.add(new Schuld(laatsteId(), s.rollback(), s.speler(), s.naam(), s.krijgt(), s.item(), s.aantal(), s.voldaan(), p, s.slot()));
            }
            return uit;
        }));
    }

    public void werkBij(Schuld s) { taak(() -> doe("UPDATE schuld SET aantal=?, voldaan=? WHERE id=?", s.aantal(), s.voldaan(), s.id())); }

    /** Alle openstaande items, of alles van een rollback als die is opgegeven. */
    public CompletableFuture<List<Schuld>> schulden(Long rollback) {
        return taak(() -> {
            List<Schuld> uit = new ArrayList<>();
            try (PreparedStatement s = con.prepareStatement("SELECT * FROM schuld WHERE " + (rollback == null ? "aantal>0" : "rollback=" + rollback) + " ORDER BY id");
                 ResultSet r = s.executeQuery()) {
                while (r.next()) uit.add(new Schuld(r.getLong("id"), r.getLong("rollback"), UUID.fromString(r.getString("speler")), r.getString("naam"), r.getInt("krijgt") == 1, r.getBytes("item"),
                        r.getInt("aantal"), r.getInt("voldaan"), r.getString("wereld") == null ? null : plek(r), r.getInt("slot")));
            }
            return uit;
        });
    }

    // ---- Doodgaan ----

    public void dood(Dood d) {
        taak(() -> doe("INSERT INTO dood (id,tijd,speler,naam,wereld,x,y,z,inventory) VALUES (?,?,?,?,?,?,?,?,?)", d.id(), d.tijd(), d.speler().toString(), d.naam(),
                d.plek().wereld(), d.plek().x(), d.plek().y(), d.plek().z(), d.inventory()));
    }

    public void val(Val v) { taak(() -> doe("INSERT INTO val (entity,dood,item,aantal) VALUES (?,?,?,?)", v.entity().toString(), v.dood(), v.item(), v.aantal())); }
    public void oppak(UUID entity, String wie, int aantal) { taak(() -> doe("INSERT INTO oppak (entity,wie,aantal) VALUES (?,?,?)", entity.toString(), wie, aantal)); }
    public void verdwenen(UUID entity, int aantal) { taak(() -> doe("UPDATE val SET weg=weg+? WHERE entity=?", aantal, entity.toString())); }

    /** Oudste eerst, zonder doden die al zijn teruggegeven. */
    public CompletableFuture<List<Dood>> doden(String naam, long sinds) {
        return taak(() -> {
            List<Dood> uit = new ArrayList<>();
            try (PreparedStatement s = con.prepareStatement("SELECT * FROM dood WHERE naam=? AND tijd>=? AND terug=0 ORDER BY tijd")) {
                vul(s, naam, sinds);
                try (ResultSet r = s.executeQuery()) {
                    while (r.next()) uit.add(new Dood(r.getString("id"), r.getLong("tijd"), UUID.fromString(r.getString("speler")), r.getString("naam"), plek(r), r.getBytes("inventory")));
                }
            }
            return uit;
        });
    }

    /** Markeert deze doden als teruggegeven en geeft wat er toen viel. Een tweede keer krijg je dus niets. */
    public CompletableFuture<List<Val>> neem(List<Dood> doden) {
        return taak(() -> samen(() -> {
            List<Val> uit = new ArrayList<>();
            for (Dood d : doden) {
                if (doe("UPDATE dood SET terug=1 WHERE id=? AND terug=0", d.id()) == 0) continue;
                try (PreparedStatement s = con.prepareStatement("SELECT * FROM val WHERE dood=?")) {
                    vul(s, d.id());
                    try (ResultSet r = s.executeQuery()) {
                        while (r.next()) uit.add(new Val(UUID.fromString(r.getString("entity")), d.id(), r.getBytes("item"), r.getInt("aantal"), r.getInt("weg"), opgeraapt(r.getString("entity"))));
                    }
                }
            }
            return uit;
        }));
    }

    private List<Oppak> opgeraapt(String entity) throws SQLException {
        List<Oppak> uit = new ArrayList<>();
        try (PreparedStatement s = con.prepareStatement("SELECT wie, aantal FROM oppak WHERE entity=?")) {
            vul(s, entity);
            try (ResultSet r = s.executeQuery()) { while (r.next()) uit.add(new Oppak(r.getString(1), r.getInt(2))); }
        }
        return uit;
    }

    public CompletableFuture<List<UUID>> gevolgd() {
        return taak(() -> {
            List<UUID> uit = new ArrayList<>();
            try (Statement s = con.createStatement(); ResultSet r = s.executeQuery("SELECT entity FROM val JOIN dood ON dood.id=val.dood WHERE dood.terug=0 AND val.weg=0")) {
                while (r.next()) uit.add(UUID.fromString(r.getString(1)));
            }
            return uit;
        });
    }

    // ---- /invclear ----

    public void leeg(Geleegd g, String staff) { taak(() -> doe("INSERT INTO geleegd (tijd,speler,naam,staff,inventory) VALUES (?,?,?,?,?)", g.tijd(), g.speler().toString(), g.naam(), staff, g.inventory())); }

    /** De laatst geleegde inventory van deze speler, of null. Elke inventory komt maar een keer terug. */
    public CompletableFuture<Geleegd> neemGeleegd(String naam) {
        return taak(() -> samen(() -> {
            Geleegd g = null;
            try (PreparedStatement s = con.prepareStatement("SELECT * FROM geleegd WHERE naam=? AND terug=0 ORDER BY id DESC LIMIT 1")) {
                vul(s, naam);
                try (ResultSet r = s.executeQuery()) { if (r.next()) g = new Geleegd(r.getLong("id"), r.getLong("tijd"), UUID.fromString(r.getString("speler")), r.getString("naam"), r.getBytes("inventory")); }
            }
            if (g != null) doe("UPDATE geleegd SET terug=1 WHERE id=?", g.id());
            return g;
        }));
    }

    /** Wie welk TNT-blok neerzette, voor TNT die later afgaat. */
    public CompletableFuture<Map<Plek, String>> tnt() {
        return taak(() -> {
            Map<Plek, String> uit = new HashMap<>();
            try (Statement s = con.createStatement(); ResultSet r = s.executeQuery("SELECT * FROM log WHERE soort=0 AND nieuw LIKE 'minecraft:tnt%' ORDER BY id")) {
                while (r.next()) uit.put(plek(r), r.getString("wie"));
            }
            return uit;
        });
    }

    // ---- Hulp ----

    private boolean heeftKolom(String tabel, String kolom) throws SQLException {
        try (Statement s = con.createStatement(); ResultSet r = s.executeQuery("PRAGMA table_info(" + tabel + ")")) {
            while (r.next()) if (r.getString("name").equals(kolom)) return true;
            return false;
        }
    }

    public void sluit() {
        taak(() -> null); // schrijft eerst weg wat nog wacht
        thread.shutdown();
        try {
            if (!thread.awaitTermination(30, TimeUnit.SECONDS)) log.severe("Niet alle logs zijn opgeslagen.");
            con.close();
        } catch (Exception e) {
            log.log(Level.SEVERE, "Database sluiten mislukt", e);
        }
    }

    private interface Werk<T> { T doe() throws Exception; }

    private <T> CompletableFuture<T> taak(Werk<T> w) {
        return CompletableFuture.supplyAsync(() -> {
            leeg();
            try {
                return w.doe();
            } catch (Exception e) {
                log.log(Level.SEVERE, "Databasefout", e);
                throw new IllegalStateException(e);
            }
        }, thread);
    }

    /** Alles lukt, of er verandert niets. */
    private <T> T samen(Werk<T> w) throws Exception {
        con.setAutoCommit(false);
        try {
            T t = w.doe();
            con.commit();
            return t;
        } catch (Exception e) {
            con.rollback();
            throw e;
        } finally {
            con.setAutoCommit(true);
        }
    }

    private int doe(String sql, Object... w) throws SQLException {
        try (PreparedStatement s = con.prepareStatement(sql)) {
            vul(s, w);
            return s.executeUpdate();
        }
    }

    private long laatsteId() throws SQLException {
        try (Statement s = con.createStatement(); ResultSet r = s.executeQuery("SELECT last_insert_rowid()")) { r.next(); return r.getLong(1); }
    }

    private static void vul(PreparedStatement s, Object... w) throws SQLException {
        for (int i = 0; i < w.length; i++) {
            if (w[i] instanceof byte[] b) s.setBytes(i + 1, b); else s.setObject(i + 1, w[i]);
        }
    }

    private static Plek plek(ResultSet r) throws SQLException { return new Plek(r.getString("wereld"), r.getInt("x"), r.getInt("y"), r.getInt("z")); }
}
