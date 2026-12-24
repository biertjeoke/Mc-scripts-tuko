package nl.mcscripts.terugblik;

import nl.mcscripts.terugblik.Database.Filter;
import nl.mcscripts.terugblik.Database.Plek;
import nl.mcscripts.terugblik.Database.Regel;
import nl.mcscripts.terugblik.Database.Schuld;
import nl.mcscripts.terugblik.Database.Stap;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.util.List;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;

class DatabaseTest {
    @TempDir File map;
    Database db;
    final Plek a = new Plek("world", 1, 64, -5), b = new Plek("world", 500, 64, 0);

    @BeforeEach void open() throws Exception { db = new Database(new File(map, "t.db"), Logger.getAnonymousLogger()); }
    @AfterEach void dicht() { db.sluit(); }

    private static Regel regel(long tijd, int soort, String wie, Plek p, String oud, String nieuw) {
        return new Regel(0, tijd, soort, wie, p, oud, nieuw, null, null, null, null, null, false);
    }
    private static Filter wie(String wie) { return new Filter(0, wie, null, null, null, null, null, false); }

    @Test void zoekenEnOpruimen() throws Exception {
        db.schrijf(regel(100, Database.BLOK, "Steve", a, "minecraft:stone", "minecraft:air"));
        db.schrijf(Regel.kist(200, "Alex", b, new byte[]{1}, new byte[]{2}));
        db.schrijf(regel(300, Database.BLOK, "steve", a, "minecraft:air", "minecraft:dirt"));
        db.schrijf(Regel.kist(210, "#hopper", b, new byte[]{1}, new byte[]{2}));

        assertEquals(List.of(100L, 300L), db.zoek(wie("STEVE"), 10).get().stream().map(Regel::tijd).toList());
        assertEquals(2, db.zoek(Filter.gebied(0, "world", new int[]{0, 0, -10}, new int[]{10, 100, 10}), 10).get().size());
        assertArrayEquals(new byte[]{2}, db.zoek(wie("Alex"), 10).get().getFirst().nieuwData());
        var t = db.overzicht(0).get();
        assertEquals(List.of("Steve", "Alex"), t.stream().map(Database.Telling::wie).toList());
        assertEquals(1, t.getFirst().gebroken());
        assertEquals(1, t.getFirst().geplaatst());

        assertEquals(3, db.ruimOp(205, 250).get());
        assertEquals(1, db.zoek(wie(null), 10).get().size());
    }

    @Test void tekstIsGeenPatroon() throws Exception {
        db.schrijf(regel(1, Database.CHAT, "Steve", a, null, "100% zeker"));
        db.schrijf(regel(2, Database.CHAT, "Steve", a, null, "1000 zeker"));
        assertEquals(1, db.zoek(new Filter(0, null, List.of(Database.CHAT), null, null, null, "0% z", false), 10).get().size());
    }

    @Test void rollbackEnUndo() throws Exception {
        db.schrijf(regel(1, Database.BLOK, "Steve", a, "minecraft:stone", "minecraft:air"));
        long regel = db.zoek(wie("Steve"), 10).get().getFirst().id();
        Stap s = new Stap(Database.BLOK, "Steve", a, "minecraft:air", "minecraft:stone", null, null, new byte[]{7}, new byte[]{8}, null, List.of(regel));
        long id = db.bewaar("Admin", "uitleg", List.of(s)).get();
        assertTrue(db.zoek(wie("Steve"), 10).get().isEmpty());
        assertEquals(id, db.laatste("admin").get().id());
        assertNull(db.laatste("Steve").get());
        var stappen = db.stappen(id).get();
        assertArrayEquals(new byte[]{7}, stappen.getFirst().gepakt());
        assertArrayEquals(new byte[]{8}, stappen.getFirst().grond());
        assertEquals(List.of(regel), stappen.getFirst().regels());
        db.ongedaan(id, stappen).get();
        assertEquals(1, db.zoek(wie("Steve"), 10).get().size());
        assertNull(db.laatste("Admin").get());
    }

    @Test void schuldBlijftBewaard() throws Exception {
        UUID u = UUID.randomUUID();
        Schuld s = db.bewaar(List.of(new Schuld(0, 5, u, "Steve", false, new byte[]{1}, 10, 0, a, 3))).get().getFirst();
        db.werkBij(s.betaal(4));
        Schuld nu = db.schulden(null).get().getFirst();
        assertEquals(6, nu.aantal());
        assertEquals(4, nu.voldaan());
        assertEquals(a, nu.plek());
        db.werkBij(nu.betaal(6));
        assertTrue(db.schulden(null).get().isEmpty());
        assertEquals(10, db.schulden(5L).get().getFirst().voldaan());
    }

    /** De testserver heeft nog een database van versie 0.4. */
    @Test void oudeDatabaseKrijgtDeNieuweKolom() throws Exception {
        db.sluit();
        try (var c = java.sql.DriverManager.getConnection("jdbc:sqlite:" + new File(map, "t.db").getAbsolutePath()); var s = c.createStatement()) { s.execute("ALTER TABLE stap DROP COLUMN grond"); }
        open();
        assertEquals(1, db.bewaar("Admin", "x", List.of(new Stap(Database.BLOK, "Steve", a, "a", "b", null, null, null, new byte[]{8}, null, List.of()))).get());
        assertArrayEquals(new byte[]{8}, db.stappen(1).get().getFirst().grond());
    }

    @Test void naamswijzigingNeemtLogsMee() throws Exception {
        UUID u = UUID.randomUUID();
        db.speler(u, "Griefer");
        db.schrijf(regel(1, Database.BLOK, "Griefer", a, "minecraft:stone", "minecraft:air"));
        db.speler(u, "Onschuldig");
        assertEquals(1, db.zoek(wie("Onschuldig"), 10).get().size());
    }
}
