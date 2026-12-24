package nl.mcscripts.kratten;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.ItemStack;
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
import org.opentest4j.TestAbortedException;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.*;

@ExtendWith(KrattenTest.NietOverslaan.class)
class KrattenTest {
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
    Kratten plugin;
    PlayerMock steve;

    @BeforeEach void start() {
        server = MockBukkit.mock();
        server.addSimpleWorld("world");
        plugin = MockBukkit.load(Kratten.class);
        steve = server.addPlayer("Steve");
    }
    @AfterEach void stop() { MockBukkit.unmock(); }

    private int keys(String naam, String krat) { return plugin.opslag().aantal(Kratten.sleutelhouder(naam), krat); }
    private void console(String c) { Bukkit.dispatchCommand(server.getConsoleSender(), c); }
    private int items() { return Arrays.stream(steve.getInventory().getContents()).mapToInt(i -> i == null ? 0 : 1).sum(); }

    @Test void alleKrattenLadenEnKansenKloppen() {
        assertEquals(3, plugin.kratten().size());
        for (Krat k : plugin.kratten().values()) assertEquals(100, k.prijzen().stream().mapToDouble(k::procent).sum(), 0.001);
        Krat stem = plugin.kratten().get("stem");
        assertEquals(stem.prijzen().getFirst(), stem.trek(0));
        assertEquals(stem.prijzen().getLast(), stem.trek(0.9999));
        int[] keer = {0};
        java.util.Random r = new java.util.Random(3);
        for (int i = 0; i < 100_000; i++) if (stem.trek(r.nextDouble()).item().getType() == Material.DIAMOND) keer[0]++;
        assertEquals(6, keer[0] / 1000.0, 0.4);
    }

    @Test void betaaldeVerrassingWordtGeweigerd() throws Exception {
        YamlConfiguration c = new YamlConfiguration();
        c.loadFromString("te-koop: true\nprijzen:\n  - {item: DIAMOND, kans: 1}\n");
        assertThrows(IllegalArgumentException.class, () -> Krat.lees("x", c));
        c.set("kiezen", true);
        assertTrue(Krat.lees("x", c).teKoop());
    }

    @Test void stemmenGeeftKeysEnElkeTiendeEenBonus() {
        for (int i = 0; i < 10; i++) assertTrue(plugin.stem("Steve"));
        assertEquals(10, keys("Steve", "stem"));
        assertEquals(1, keys("Steve", "goud"));
        assertFalse(plugin.stem("Steve; op Steve"));
    }

    @Test void wieNogNooitOnlineWasKrijgtZijnKeysBijInloggen() {
        plugin.stem("Nieuweling");
        console("krat koop Nieuweling stijl 2 tbx-1");
        PlayerMock n = server.addPlayer("Nieuweling");
        assertEquals(1, plugin.opslag().aantal(n.getUniqueId().toString(), "stem"));
        assertEquals(2, plugin.opslag().aantal(n.getUniqueId().toString(), "stijl"));
        assertEquals(0, plugin.opslag().aantal("naam:nieuweling", "stem"));
        console("krat terugbetaald tbx-1");
        assertEquals(0, plugin.opslag().aantal(n.getUniqueId().toString(), "stijl"));
    }

    @Test void elkeBetalingTeltEenKeer() {
        console("krat koop Steve stijl 2 tbx-abc");
        console("krat koop Steve stijl 2 tbx-abc");
        assertEquals(2, keys("Steve", "stijl"));
        console("krat koop Steve goud 1 tbx-def");
        assertEquals(0, keys("Steve", "goud"));
        steve.setOp(true);
        steve.performCommand("krat koop Steve stijl 5 nep");
        assertEquals(2, keys("Steve", "stijl"));
        plugin.opslag().neem(Kratten.sleutelhouder("Steve"), "stijl");
        console("krat terugbetaald tbx-abc");
        console("krat terugbetaald tbx-abc");
        assertEquals(0, keys("Steve", "stijl"));
    }

    @Test void openenKostEenKeyEnGeeftEenPrijs() {
        console("krat geef Steve stem 2");
        Krat k = plugin.kratten().get("stem");
        plugin.menus().draai(steve, k);
        assertEquals(1, keys("Steve", "stem"));
        assertEquals(0, items());
        server.getScheduler().performTicks(400);
        assertEquals(1, items());

        plugin.menus().draai(steve, k);
        steve.closeInventory(); // te vroeg sluiten: toch precies een prijs
        assertEquals(2, items() >= 2 ? 2 : totaalStapels());
        server.getScheduler().performTicks(400);
        assertEquals(0, keys("Steve", "stem"));
        int voor = Arrays.stream(steve.getInventory().getContents()).mapToInt(i -> i == null ? 0 : i.getAmount()).sum();
        plugin.menus().draai(steve, k); // zonder key gebeurt er niets
        server.getScheduler().performTicks(400);
        assertEquals(voor, Arrays.stream(steve.getInventory().getContents()).mapToInt(i -> i == null ? 0 : i.getAmount()).sum());
    }

    /** Twee keer dezelfde prijs komt in een stapel terecht. */
    private int totaalStapels() {
        ItemStack i = Arrays.stream(steve.getInventory().getContents()).filter(x -> x != null).findFirst().orElseThrow();
        int per = plugin.kratten().get("stem").prijzen().stream().filter(p -> p.item().isSimilar(i)).findFirst().orElseThrow().item().getAmount();
        return i.getAmount() / per;
    }

    private int leveringen() { return plugin.opslag().leveringen(steve.getUniqueId().toString()).size(); }

    private String berichten() {
        StringBuilder uit = new StringBuilder();
        for (String m; (m = steve.nextMessage()) != null; ) uit.append(m).append('\n');
        return uit.toString();
    }

    @Test void volleInventoryGeeftEenLevering() {
        console("krat koop Steve stijl 2 tbx-1");
        for (int i = 0; i < 41; i++) steve.getInventory().setItem(i, new ItemStack(Material.DIRT, 64));
        for (int slot : new int[]{0, 1}) {
            plugin.menus().inhoud(steve, plugin.kratten().get("stijl"));
            steve.simulateInventoryClick(slot);
            steve.simulateInventoryClick(slot);
            server.getScheduler().performTicks(2);
        }
        assertEquals(2, leveringen());
        assertTrue(server.getWorlds().getFirst().getEntitiesByClass(org.bukkit.entity.Item.class).isEmpty());
        String b = berichten();
        assertTrue(b.contains("Er staat 1 levering voor je klaar: ") && b.contains("Er staan 2 leveringen voor je klaar: "), b);

        // Een vakje vrij: er past er een, de ander blijft staan.
        steve.getInventory().setItem(7, null);
        steve.performCommand("leveringen");
        steve.simulateInventoryClick(49);
        server.getScheduler().performTicks(2);
        assertEquals(1, leveringen());
        assertEquals(Material.MUSIC_DISC_PIGSTEP, steve.getInventory().getItem(7).getType());

        steve.getInventory().setItem(8, null);
        steve.performCommand("leveringen");
        steve.simulateInventoryClick(0);
        server.getScheduler().performTicks(2);
        assertEquals(0, leveringen());
        assertEquals(Material.MUSIC_DISC_OTHERSIDE, steve.getInventory().getItem(8).getType());
    }

    @Test void allesStaatInDeLog() {
        steve.setOp(true);
        steve.performCommand("krat geef Alex goud 2");
        console("krat koop Steve stijl 1 tbx-9");
        plugin.stem("Steve");
        plugin.menus().inhoud(steve, plugin.kratten().get("stijl"));
        steve.simulateInventoryClick(1);
        steve.simulateInventoryClick(1);
        plugin.menus().draai(steve, plugin.kratten().get("stem"));
        steve.closeInventory();
        var steveLog = plugin.opslag().logs("steve", 20).stream().map(Opslag.Regel::tekst).toList();
        assertEquals(5, steveLog.size(), steveLog.toString());
        assertTrue(steveLog.get(0).startsWith("kreeg ") && steveLog.get(0).endsWith("uit Stemkrat"), steveLog.get(0));
        assertEquals("koos 1x music_disc_otherside uit Stijlkrat", steveLog.get(1));
        assertEquals("heeft gestemd (stem 1) en kreeg 1x key Stemkrat", steveLog.get(2));
        assertEquals("kocht 1x key Stijlkrat, betaling tbx-9", steveLog.get(3));
        assertEquals("gaf 2x key Gouden krat aan Alex", steveLog.get(4));
        assertEquals("kreeg 2x key Gouden krat van Steve", plugin.opslag().logs("Alex", 5).getFirst().tekst());
        assertEquals("1x diamond_pickaxe \"Diepgraver\" (efficiency 5, fortune 3, unbreaking 3)",
                Menus.kort(plugin.kratten().get("goud").prijzen().stream().map(Krat.Prijs::item).filter(x -> x.getType() == Material.DIAMOND_PICKAXE).findFirst().orElseThrow()));
    }

    @Test void zelfKiezenKostTweeKlikkenEnEenKey() {
        console("krat koop Steve stijl 1 tbx-1");
        plugin.menus().inhoud(steve, plugin.kratten().get("stijl"));
        steve.simulateInventoryClick(1);
        assertEquals(1, keys("Steve", "stijl"));
        assertTrue(steve.simulateInventoryClick(1).isCancelled());
        assertEquals(0, keys("Steve", "stijl"));
        assertTrue(steve.getInventory().contains(Material.MUSIC_DISC_OTHERSIDE));
        steve.simulateInventoryClick(2);
        steve.simulateInventoryClick(2);
        assertEquals(1, items());
    }

    @Test void spelersKunnenZichzelfGeenKeysGeven() {
        steve.performCommand("krat geef Steve goud 5");
        steve.performCommand("krat stem Steve");
        assertEquals(0, keys("Steve", "goud") + keys("Steve", "stem"));
    }
}
