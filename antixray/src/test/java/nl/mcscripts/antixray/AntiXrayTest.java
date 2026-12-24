package nl.mcscripts.antixray;

import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.jupiter.api.extension.LifecycleMethodExecutionExceptionHandler;
import org.junit.jupiter.api.extension.TestExecutionExceptionHandler;
import org.junit.jupiter.api.io.TempDir;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import org.mockbukkit.mockbukkit.world.WorldMock;
import org.opentest4j.TestAbortedException;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(AntiXrayTest.NietOverslaan.class)
class AntiXrayTest {
    /** MockBukkit slaat een test stil over als het iets niet kan nabootsen. Dat willen we zien. */
    static class NietOverslaan implements TestExecutionExceptionHandler, LifecycleMethodExecutionExceptionHandler {
        @Override public void handleTestExecutionException(ExtensionContext c, Throwable t) throws Throwable { gooi(t); }
        @Override public void handleBeforeEachMethodExecutionException(ExtensionContext c, Throwable t) throws Throwable { gooi(t); }
        private static void gooi(Throwable t) throws Throwable {
            for (Throwable x = t; x != null; x = x.getCause()) if (x instanceof TestAbortedException) throw new AssertionError("Kan MockBukkit niet: " + String.join(" < ", Arrays.stream(x.getStackTrace()).limit(6).map(StackTraceElement::toString).toList()));
            throw t;
        }
    }

    /** Een stuk uit het echte bestand van Paper 1.21.11. */
    static final String PAPER = """
            # Docs: https://docs.papermc.io/

            _version: 31
            anticheat:
              anti-xray:
                enabled: false
                engine-mode: 1
                hidden-blocks:
                - copper_ore
                - diamond_ore
                - ender_chest
                lava-obscures: false
                max-block-height: 64
                replacement-blocks:
                - stone
                use-permission: false
            chunks:
              auto-save-interval: default
            spawner:
              enabled: false
            """;

    @TempDir Path map;
    ServerMock server;
    AntiXray plugin;
    WorldMock wereld;
    PlayerMock steve, admin;
    int x;

    @BeforeEach void start() throws Exception {
        AntiXray.paperBestand = map.resolve("paper-world-defaults.yml");
        Files.writeString(AntiXray.paperBestand, PAPER);
        server = MockBukkit.mock();
        wereld = server.addSimpleWorld("world");
        plugin = MockBukkit.load(AntiXray.class);
        admin = server.addPlayer("Admin");
        admin.setOp(true);
        steve = server.addPlayer("Steve");
        steve.setGameMode(GameMode.SURVIVAL);
        x = 0;
    }
    @AfterEach void stop() { MockBukkit.unmock(); }

    private String berichten(PlayerMock p) {
        StringBuilder uit = new StringBuilder();
        for (String m; (m = p.nextMessage()) != null; ) uit.append(m).append('\n');
        return uit.toString();
    }

    private void breek(int x, int y, int z, Material m) {
        Block b = wereld.getBlockAt(x, y, z);
        b.setType(m);
        assertNotNull(steve.simulateBlockBreak(b));
    }
    private void tunnel(int n) { for (int i = 0; i < n; i++) breek(x++, 2, 0, Material.STONE); }
    private void ader() { for (int z = 0; z < 4; z++) breek(x, 2, z, Material.DEEPSLATE_DIAMOND_ORE); x++; }

    @Test void beschermingGaatAanEnUitZonderDeRestTeVeranderen() throws Exception {
        assertEquals(Bescherming.Stand.UIT, Bescherming.lees(AntiXray.paperBestand));
        admin.performCommand("xray bescherming aan");
        String nu = Files.readString(AntiXray.paperBestand);
        assertEquals(PAPER.replaceFirst("enabled: false", "enabled: true").replace("    - ender_chest\n", "    - ender_chest\n    - ancient_debris\n    - nether_gold_ore\n"), nu);
        assertEquals(PAPER, Files.readString(map.resolve("paper-world-defaults.yml.backup")));
        admin.performCommand("xray bescherming aan"); // nog een keer verandert niets
        assertEquals(nu, Files.readString(AntiXray.paperBestand));
        admin.performCommand("xray bescherming uit");
        assertEquals(nu.replaceFirst("enabled: true", "enabled: false"), Files.readString(AntiXray.paperBestand));
        assertThrows(IllegalArgumentException.class, () -> Bescherming.zet(List.of("chunks:", "  enabled: false"), true));
        steve.performCommand("xray bescherming aan");
        assertEquals(Bescherming.Stand.UIT, Bescherming.lees(AntiXray.paperBestand));
    }

    @Test void rechtOpErtsAfGravenGeeftEenMelding() {
        berichten(admin);
        for (int i = 0; i < 6; i++) { tunnel(20); ader(); }
        String b = berichten(admin);
        assertTrue(b.contains("Steve vond 6 aders met gemiddeld 24 blokken"), b);
        assertFalse(berichten(steve).contains("verdacht"));
        tunnel(20); ader();
        assertFalse(berichten(admin).contains("verdacht"), "niet meteen nog een melding");
        admin.performCommand("xray Steve");
        assertTrue(berichten(admin).contains("7 aders, gemiddeld 24 blokken per ader"));
        admin.performCommand("xray top");
        assertTrue(berichten(admin).contains("Steve: 7 aders"));
    }

    @Test void gewoonGravenGeeftGeenMelding() {
        berichten(admin);
        for (int i = 0; i < 8; i++) { tunnel(150); ader(); }
        assertFalse(berichten(admin).contains("verdacht"));
    }

    @Test void ertsInEenGrotOfZelfNeergezetTeltNiet() {
        berichten(admin);
        for (int i = 0; i < 10; i++) { x += 20; ader(); } // telkens los erts, zonder tunnel
        steve.teleport(new Location(wereld, 0, 5, 0));
        for (int i = 0; i < 10; i++) {
            tunnel(10);
            steve.simulateBlockPlace(Material.DIAMOND_ORE, new Location(wereld, x, 2, 0));
            breek(x++, 2, 0, Material.DIAMOND_ORE);
        }
        assertFalse(berichten(admin).contains("verdacht"));
        admin.performCommand("xray Steve");
        assertTrue(berichten(admin).contains("groef de laatste 7 dagen niet naar erts"));
    }

    @Test void cijfersBlijvenBewaardNaOpnieuwInloggen() {
        for (int i = 0; i < 3; i++) { tunnel(20); ader(); }
        steve.disconnect();
        steve.reconnect();
        steve.setGameMode(GameMode.SURVIVAL);
        berichten(admin);
        for (int i = 0; i < 3; i++) { tunnel(20); ader(); }
        assertTrue(berichten(admin).contains("Steve vond 6 aders met gemiddeld 24 blokken"));
    }
}
