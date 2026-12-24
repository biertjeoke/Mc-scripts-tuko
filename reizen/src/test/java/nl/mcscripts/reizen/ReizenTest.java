package nl.mcscripts.reizen;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.event.player.PlayerTeleportEvent.TeleportCause;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.jupiter.api.extension.LifecycleMethodExecutionExceptionHandler;
import org.junit.jupiter.api.extension.TestExecutionExceptionHandler;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import org.mockbukkit.mockbukkit.world.WorldMock;
import org.opentest4j.TestAbortedException;

import java.nio.file.Files;
import java.util.Arrays;
import java.util.Random;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(ReizenTest.NietOverslaan.class)
class ReizenTest {
    /** MockBukkit slaat een test stil over als het iets niet kan nabootsen. Dat willen we zien. */
    static class NietOverslaan implements TestExecutionExceptionHandler, LifecycleMethodExecutionExceptionHandler {
        @Override public void handleTestExecutionException(ExtensionContext c, Throwable t) throws Throwable { gooi(t); }
        @Override public void handleBeforeEachMethodExecutionException(ExtensionContext c, Throwable t) throws Throwable { gooi(t); }
        private static void gooi(Throwable t) throws Throwable {
            for (Throwable x = t; x != null; x = x.getCause()) if (x instanceof TestAbortedException) throw new AssertionError("Kan MockBukkit niet: " + String.join(" < ", Arrays.stream(x.getStackTrace()).limit(6).map(StackTraceElement::toString).toList()));
            throw t;
        }
    }

    ServerMock server;
    Reizen plugin;
    WorldMock wereld;
    PlayerMock steve, alex;

    @BeforeEach void start() {
        Reizen.teleporteer = (p, l) -> CompletableFuture.completedFuture(p.teleport(l, TeleportCause.PLUGIN));
        Reizen.laadChunk = (w, xz) -> CompletableFuture.completedFuture(null);
        server = MockBukkit.mock();
        wereld = server.addSimpleWorld("world"); // gras op y 4
        plugin = MockBukkit.load(Reizen.class);
        steve = speler("Steve", 0);
        alex = speler("Alex", 100);
    }
    @AfterEach void stop() { MockBukkit.unmock(); }

    private PlayerMock speler(String naam, int x) {
        PlayerMock p = server.addPlayer(naam);
        p.teleport(op(x), TeleportCause.UNKNOWN);
        return p;
    }
    private Location op(int x) { return new Location(wereld, x + 0.5, wereld.getHighestBlockYAt(x, 0) + 1, 0.5); }
    private void wacht(int seconden) { server.getScheduler().performTicks(seconden * 20L + 2); }
    private String berichten(PlayerMock p) {
        StringBuilder uit = new StringBuilder();
        for (String m; (m = p.nextMessage()) != null; ) uit.append(m).append('\n');
        return uit.toString();
    }

    @Test void tpaMetAccepteren() {
        steve.performCommand("tpa Alex");
        assertTrue(berichten(alex).contains("Steve wil naar jou toe komen"));
        alex.performCommand("tpa accept");
        assertEquals(0, steve.getLocation().getBlockX());
        wacht(3);
        assertEquals(100, steve.getLocation().getBlockX());
        steve.performCommand("back");
        wacht(3);
        assertEquals(0, steve.getLocation().getBlockX());
        alex.performCommand("tpaccept"); // werkt maar een keer
        assertTrue(berichten(alex).contains("Je hebt geen verzoek"));
    }

    @Test void tpahereEnWeigerenEnVerlopen() {
        steve.performCommand("tpahere Alex");
        alex.performCommand("tpaccept Steve");
        wacht(3);
        assertEquals(0, alex.getLocation().getBlockX());

        steve.performCommand("tpa Alex");
        alex.performCommand("tpa deny Steve");
        wacht(4);
        assertTrue(berichten(steve).contains("heeft je verzoek geweigerd"));

        steve.performCommand("tpa Alex");
        wacht(61);
        assertTrue(berichten(steve).contains("is verlopen"));
        alex.performCommand("tpa accept");
        assertTrue(berichten(alex).contains("Je hebt geen verzoek"));
        steve.performCommand("tpa Steve");
        steve.performCommand("tpa Niemand");
        String b = berichten(steve);
        assertTrue(b.contains("al bij jezelf") && b.contains("Niemand is niet online"), b);
    }

    @Test void bewegenAnnuleert() {
        steve.performCommand("tpa Alex");
        alex.performCommand("tpaccept");
        steve.teleport(op(3), TeleportCause.UNKNOWN);
        wacht(3);
        assertEquals(3, steve.getLocation().getBlockX());
        assertTrue(berichten(steve).contains("je hebt bewogen"));
    }

    @Test void backNaDoodgaanEnNietInLava() {
        steve.teleport(op(50), TeleportCause.UNKNOWN);
        steve.setHealth(0);
        steve.respawn();
        steve.teleport(op(0), TeleportCause.UNKNOWN);
        steve.performCommand("back");
        wacht(3);
        assertEquals(50, steve.getLocation().getBlockX());

        steve.teleport(op(0), TeleportCause.PLUGIN);
        op(50).getBlock().setType(Material.LAVA);
        berichten(steve);
        steve.performCommand("back");
        wacht(3);
        assertEquals(0, steve.getLocation().getBlockX());
        assertTrue(berichten(steve).contains("niet veilig"));
    }

    @Test void topGaatNaarHetHoogsteBlok() {
        wereld.getBlockAt(0, 40, 0).setType(Material.STONE);
        steve.performCommand("top");
        wacht(3);
        assertNotEquals(41, steve.getLocation().getBlockY()); // alleen voor staff
        steve.setOp(true);
        steve.performCommand("top");
        wacht(3);
        assertEquals(41, steve.getLocation().getBlockY());
    }

    @Test void rtpBlijftBinnenDeRingEnHeeftEenWachttijd() {
        steve.performCommand("tpr");
        wacht(4);
        Location l = steve.getLocation(), m = wereld.getSpawnLocation();
        double r = Math.hypot(l.getX() - m.getX(), l.getZ() - m.getZ());
        assertTrue(r > 495 && r < 5005, "afstand " + r);
        berichten(steve);
        steve.performCommand("rtp");
        assertTrue(berichten(steve).contains("seconden weer /rtp"));
        Random g = new Random(5);
        for (int i = 0; i < 2000; i++) {
            int[] xz = Reizen.kies(g.nextDouble(), g.nextDouble(), 500, 5000);
            double d = Math.hypot(xz[0], xz[1]);
            assertTrue(d >= 499 && d <= 5001);
        }
    }

    @Test void allesStaatInDeLog() throws Exception {
        steve.performCommand("tpa Alex");
        alex.performCommand("tpaccept");
        wacht(3);
        String log = Files.readString(plugin.getDataFolder().toPath().resolve("reizen.log"));
        assertTrue(log.contains("Steve vroeg met /tpa naar Alex") && log.contains("Alex accepteerde het verzoek van Steve") && log.contains("Steve ging naar Alex, van x 0, y"), log);
    }
}
