package nl.mcscripts.terugblik;

import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.Chest;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.block.BlockDropItemEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.inventory.Inventory;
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
import org.mockbukkit.mockbukkit.world.WorldMock;

import org.opentest4j.TestAbortedException;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.*;

/** Draait de hele plugin op een nagebootste server. */
@ExtendWith(ServerTest.NietOverslaan.class)
class ServerTest {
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
    Terugblik plugin;
    WorldMock wereld;
    PlayerMock steve, alex, admin;
    Block kistBlok;

    @BeforeEach void start() {
        server = MockBukkit.mock();
        Kisten.houder = org.bukkit.inventory.Inventory::getHolder;
        wereld = server.addSimpleWorld("world");
        plugin = MockBukkit.load(Terugblik.class);
        steve = speler("Steve");
        alex = speler("Alex");
        admin = speler("Admin");
        admin.setOp(true);
        kistBlok = wereld.getBlockAt(5, 10, 5);
        kistBlok.setType(Material.CHEST);
    }
    @AfterEach void stop() { MockBukkit.unmock(); }

    private PlayerMock speler(String naam) {
        PlayerMock p = server.addPlayer(naam);
        p.setGameMode(GameMode.SURVIVAL);
        p.teleport(new Location(wereld, 5, 11, 5));
        return p;
    }

    private Inventory kist() { return ((Chest) kistBlok.getState()).getInventory(); }

    private void wachtTot(String wat, BooleanSupplier klaar) {
        for (int i = 0; i < 1000; i++) {
            server.getScheduler().performOneTick();
            if (klaar.getAsBoolean()) return;
            try { Thread.sleep(5); } catch (InterruptedException e) { throw new IllegalStateException(e); }
        }
        fail("Duurde te lang: " + wat);
    }

    private List<String> berichten(PlayerMock p) {
        List<String> uit = new ArrayList<>();
        for (String s; (s = p.nextMessage()) != null; ) uit.add(s);
        return uit;
    }

    private void wachtOp(PlayerMock p, String tekst) {
        List<String> gezien = new ArrayList<>();
        try {
            wachtTot(tekst, () -> { gezien.addAll(berichten(p)); return gezien.stream().anyMatch(s -> s.contains(tekst)); });
        } catch (AssertionError e) {
            fail(e.getMessage() + ", wel gezien: " + gezien);
        }
    }

    private void doe(String command) { admin.performCommand("tb " + command); }

    private void rollback(String opties) {
        doe("rollback tijd:1h straal:50 " + opties);
        wachtOp(admin, "Typ binnen 30 seconden");
        doe("bevestig");
        wachtOp(admin, "aangepast.");
    }

    private void undo() {
        doe("undo");
        wachtOp(admin, "Typ binnen 30 seconden");
        doe("bevestig");
        wachtOp(admin, "aangepast.");
    }

    /** Verplaatst n items uit een slot naar de speler, of met een negatief aantal erin. */
    private void klik(PlayerMock p, int slot, Runnable wijziging) {
        p.openInventory(kist());
        p.simulateInventoryClick(slot);
        wijziging.run();
        server.getScheduler().performOneTick();
        p.closeInventory();
    }

    private void steel(PlayerMock p, int slot) {
        ItemStack i = kist().getItem(slot);
        klik(p, slot, () -> { kist().setItem(slot, null); p.getInventory().addItem(i.clone()); });
    }

    private static int tel(Inventory inv, Material m) {
        int n = 0;
        for (ItemStack i : inv.getContents()) if (i != null && i.getType() == m) n += i.getAmount();
        return n;
    }

    private int grond(Material m) {
        return wereld.getEntitiesByClass(Item.class).stream().filter(Item::isValid).map(Item::getItemStack).filter(i -> i.getType() == m).mapToInt(ItemStack::getAmount).sum();
    }

    @Test void gestolenItemsGaanTerugNaarHetzelfdeSlotEnUndoWerkt() {
        kist().setItem(3, new ItemStack(Material.GOLD_INGOT, 5));
        kist().setItem(13, new ItemStack(Material.DIAMOND, 10));
        steel(steve, 13);
        assertEquals(10, tel(steve.getInventory(), Material.DIAMOND));

        rollback("speler:Steve");
        assertEquals(new ItemStack(Material.DIAMOND, 10), kist().getItem(13));
        assertEquals(5, tel(kist(), Material.GOLD_INGOT));
        assertEquals(0, tel(steve.getInventory(), Material.DIAMOND));

        undo();
        assertEquals(0, tel(kist(), Material.DIAMOND));
        assertEquals(10, tel(steve.getInventory(), Material.DIAMOND));

        rollback("speler:Steve");
        assertEquals(new ItemStack(Material.DIAMOND, 10), kist().getItem(13));
        assertEquals(0, tel(steve.getInventory(), Material.DIAMOND));
    }

    @Test void offlineDaderLevertInAlsHijInlogt() {
        kist().setItem(13, new ItemStack(Material.DIAMOND, 10));
        steel(steve, 13);
        steve.disconnect();

        rollback("speler:Steve");
        assertEquals(0, tel(kist(), Material.DIAMOND));
        assertEquals(1, plugin.schulden().alles().size());

        steve.reconnect();
        wachtTot("inleveren", () -> tel(kist(), Material.DIAMOND) == 10);
        assertEquals(new ItemStack(Material.DIAMOND, 10), kist().getItem(13));
        assertEquals(0, tel(steve.getInventory(), Material.DIAMOND));
        assertTrue(plugin.schulden().alles().isEmpty());

        undo();
        assertEquals(0, tel(kist(), Material.DIAMOND));
        assertEquals(10, tel(steve.getInventory(), Material.DIAMOND));
    }

    @Test void forceerVultDeKistMeteenEnWistDeBuitLater() {
        kist().setItem(0, new ItemStack(Material.DIAMOND, 10));
        steel(steve, 0);
        steve.disconnect();
        admin.addAttachment(plugin, "terugblik.forceer", true);
        rollback("speler:Steve forceer");
        assertEquals(10, tel(kist(), Material.DIAMOND));
        steve.reconnect();
        wachtTot("wissen", () -> tel(steve.getInventory(), Material.DIAMOND) == 0);
        assertEquals(10, tel(kist(), Material.DIAMOND));
    }

    @Test void werkVanAnderenInDezelfdeKistBlijftStaan() {
        kist().setItem(0, new ItemStack(Material.DIAMOND, 10));
        steel(steve, 0);
        klik(alex, 1, () -> kist().setItem(1, new ItemStack(Material.EMERALD, 7)));
        rollback("speler:Steve");
        assertEquals(10, tel(kist(), Material.DIAMOND));
        assertEquals(7, tel(kist(), Material.EMERALD));
        assertEquals(0, tel(steve.getInventory(), Material.DIAMOND));
    }

    private void breek(PlayerMock p, Block b, ItemStack... drops) {
        List<Item> l = new ArrayList<>();
        for (ItemStack i : drops) { Item e = wereld.dropItem(b.getLocation(), i); l.add(e); }
        var staat = b.getState();
        assertNotNull(p.simulateBlockBreak(b));
        server.getPluginManager().callEvent(new BlockDropItemEvent(b, staat, p, l));
        for (Item e : l) { p.getInventory().addItem(e.getItemStack()); e.remove(); }
        server.getScheduler().performTicks(2);
    }

    @Test void gewoonBlokKomtTerugEnDeDropWordtIngeleverd() {
        Block b = wereld.getBlockAt(20, 10, 20);
        b.setType(Material.STONE);
        breek(steve, b, new ItemStack(Material.COBBLESTONE));
        assertEquals(Material.AIR, b.getType());
        assertEquals(1, tel(steve.getInventory(), Material.COBBLESTONE));
        rollback("speler:Steve");
        assertEquals(Material.STONE, b.getType());
        assertEquals(0, tel(steve.getInventory(), Material.COBBLESTONE));
        undo();
        assertEquals(Material.AIR, b.getType());
        assertEquals(1, tel(steve.getInventory(), Material.COBBLESTONE));
    }

    @Test void verstopteDropMoetLaterAlsnogTerug() {
        Block b = wereld.getBlockAt(20, 10, 20);
        b.setType(Material.STONE);
        breek(steve, b, new ItemStack(Material.COBBLESTONE));
        steve.getInventory().clear();
        rollback("speler:Steve");
        assertEquals(Material.STONE, b.getType());
        steve.getInventory().addItem(new ItemStack(Material.COBBLESTONE, 3));
        steve.openInventory(kist());
        steve.closeInventory();
        wachtTot("inleveren", () -> tel(steve.getInventory(), Material.COBBLESTONE) == 2);
        assertTrue(plugin.schulden().alles().isEmpty());
    }

    @Test void kostbaarBlokKomtAlleenTerugMetZijnDrop() {
        Block b = wereld.getBlockAt(20, 10, 20);
        b.setType(Material.DIAMOND_BLOCK);
        breek(steve, b, new ItemStack(Material.DIAMOND_BLOCK));
        ItemStack[] buit = steve.getInventory().getContents().clone();
        steve.getInventory().clear();
        rollback("speler:Steve");
        assertEquals(Material.AIR, b.getType());
        steve.getInventory().setContents(buit);
        rollback("speler:Steve");
        assertEquals(Material.DIAMOND_BLOCK, b.getType());
        assertEquals(0, tel(steve.getInventory(), Material.DIAMOND_BLOCK));
    }

    @Test void eigenRollbackGeeftNietsGratis() {
        Block b = wereld.getBlockAt(20, 10, 20);
        b.setType(Material.OAK_LOG);
        breek(steve, b, new ItemStack(Material.OAK_LOG));
        steve.getInventory().clear();
        steve.addAttachment(plugin, "terugblik.eigen", true);
        steve.performCommand("tb rollback tijd:1h straal:50 speler:Alex");
        wachtOp(steve, "Typ binnen 30 seconden");
        steve.performCommand("tb bevestig");
        wachtOp(steve, "aangepast.");
        assertEquals(Material.AIR, b.getType());
    }

    @Test void fillWordtGelogdEnTeruggedraaid() {
        for (int x = 30; x < 33; x++) wereld.getBlockAt(x, 10, 30).setType(Material.STONE);
        alex.setOp(true);
        wereld.getChunkAt(30 >> 4, 30 >> 4).load();
        wereld.getChunkAt(32 >> 4, 30 >> 4).load();
        server.getPluginManager().callEvent(new PlayerCommandPreprocessEvent(alex, "/fill 30 10 30 32 10 30 gold_block"));
        for (int x = 30; x < 33; x++) wereld.getBlockAt(x, 10, 30).setType(Material.GOLD_BLOCK);
        server.getScheduler().performTicks(2);
        rollback("speler:Alex");
        for (int x = 30; x < 33; x++) assertEquals(Material.STONE, wereld.getBlockAt(x, 10, 30).getType());
        assertEquals(0, tel(alex.getInventory(), Material.GOLD_BLOCK));
    }

    @Test void wachtwoordenStaanNietInDeLog() throws Exception {
        server.getPluginManager().callEvent(new PlayerCommandPreprocessEvent(steve, "/login geheim123"));
        server.getPluginManager().callEvent(new PlayerCommandPreprocessEvent(steve, "/spawn"));
        var l = plugin.zoeker().zoek(Map.of("soort", "command"), true, 10).get();
        assertEquals(List.of("typte: /spawn", "typte: /login ***"), l.stream().map(Zoeker.Treffer::tekst).toList());
        assertThrows(IllegalArgumentException.class, () -> plugin.zoeker().zoek(Map.of("soort", "chat"), false, 10));
    }

    @Test void zoekenOpItemEnAantal() throws Exception {
        kist().setItem(0, new ItemStack(Material.DIAMOND, 10));
        steel(steve, 0);
        assertEquals("haalde eruit: 10x diamond", plugin.zoeker().zoek(Map.of("tekst", "diam", "min", "10"), false, 10).get().getFirst().tekst());
        assertTrue(plugin.zoeker().zoek(Map.of("min", "11"), false, 10).get().isEmpty());
    }

    @Test void teKorteTijdGeeftEenTip() {
        kist().setItem(0, new ItemStack(Material.DIAMOND, 10));
        steel(steve, 0);
        try { Thread.sleep(1200); } catch (InterruptedException e) { throw new IllegalStateException(e); }
        doe("rollback 1s Steve");
        wachtOp(admin, "Probeer tijd:2m.");
        doe("rollback 2m Steve");
        wachtOp(admin, "Typ binnen 30 seconden");
    }

    // ---- Tickets, TNT en buit in kisten ----

    private Block steen() { Block b = wereld.getBlockAt(40, 10, 40); b.setType(Material.STONE); return b; }

    private void bij(Block b, String command) {
        admin.teleport(b.getLocation());
        doe(command);
        wachtOp(admin, "Typ binnen 30 seconden");
        doe("bevestig");
        wachtOp(admin, "aangepast.");
    }

    @Test void buitInEenKistVerderopWordtGevonden() {
        Block b = steen();
        breek(steve, b, new ItemStack(Material.COBBLESTONE));
        legIn(steve, 4, Material.COBBLESTONE, 1);
        bij(b, "rollback 1h Steve straal:3");
        assertEquals(Material.STONE, b.getType());
        assertEquals(0, tel(kist(), Material.COBBLESTONE));
        assertTrue(plugin.schulden().alles().isEmpty());
    }

    @Test void buitInEenKistInHetGebiedTeltOokVoorEenKostbaarBlok() {
        for (boolean offline : new boolean[]{false, true}) {
            Block b = wereld.getBlockAt(offline ? 21 : 20, 10, 20);
            b.setType(Material.DIAMOND_BLOCK);
            breek(steve, b, new ItemStack(Material.DIAMOND_BLOCK));
            legIn(steve, 4, Material.DIAMOND_BLOCK, 1);
            if (offline) steve.disconnect();
            rollback("speler:Steve");
            assertEquals(Material.DIAMOND_BLOCK, b.getType(), "offline=" + offline);
            assertEquals(0, tel(kist(), Material.DIAMOND_BLOCK) + tel(steve.getInventory(), Material.DIAMOND_BLOCK) + grond(Material.DIAMOND_BLOCK));
            assertTrue(plugin.schulden().alles().isEmpty());
        }
    }

    @Test void alleenDeGekozenPeriodeGaatTerug() throws Exception {
        Block oud = steen(), nieuw = wereld.getBlockAt(41, 10, 40);
        nieuw.setType(Material.STONE);
        breek(steve, oud, new ItemStack(Material.COBBLESTONE));
        Thread.sleep(2300);
        breek(steve, nieuw, new ItemStack(Material.COBBLESTONE));
        rollback("1h-1s speler:Steve");
        assertEquals(Material.STONE, oud.getType());
        assertEquals(Material.AIR, nieuw.getType());
        assertEquals(1, tel(steve.getInventory(), Material.COBBLESTONE));
    }

    @Test void undoLegtTerugWatOpDeGrondLag() {
        Block b = steen();
        breek(steve, b);
        plugin.db().zoek(new Database.Filter(0, "Steve", null, null, null, null, null, false), 1).join();
        // De drop ligt nog op de grond.
        b.setType(Material.STONE);
        List<Item> l = List.of(wereld.dropItem(b.getLocation(), new ItemStack(Material.COBBLESTONE)));
        var staat = b.getState();
        steve.simulateBlockBreak(b);
        server.getPluginManager().callEvent(new BlockDropItemEvent(b, staat, steve, new ArrayList<>(l)));
        server.getScheduler().performTicks(2);
        rollback("speler:Steve");
        assertEquals(0, grond(Material.COBBLESTONE));
        undo();
        assertEquals(1, grond(Material.COBBLESTONE));
        assertEquals(0, tel(steve.getInventory(), Material.COBBLESTONE));
    }

    @Test void tntStaatOpNaamVanWieHemNeerzetteEnGeeftGeenSchuld() {
        Block tnt = wereld.getBlockAt(40, 11, 40), b = steen(), tweede = wereld.getBlockAt(41, 11, 40), c = wereld.getBlockAt(42, 10, 40);
        c.setType(Material.STONE);
        steve.simulateBlockPlace(Material.TNT, tnt.getLocation());
        tnt.setType(Material.TNT);
        tweede.setType(Material.TNT);
        steve.disconnect(); // hij is al weg als het ontploft
        var pm = server.getPluginManager();
        pm.callEvent(new org.bukkit.event.block.TNTPrimeEvent(tnt, org.bukkit.event.block.TNTPrimeEvent.PrimeCause.REDSTONE, null, null));
        ontplof(tnt, List.of(b, tweede));
        ontplof(tweede, List.of(c)); // aangestoken door de eerste
        List<Database.Regel> l = plugin.db().zoek(new Database.Filter(0, "Steve", List.of(Database.BLOK), null, null, null, "stone", false), 10).join();
        assertEquals(2, l.size());
        rollback("speler:Steve");
        assertEquals(Material.STONE, b.getType());
        assertEquals(Material.STONE, c.getType());
        assertTrue(plugin.schulden().alles().isEmpty());
    }

    private void ontplof(Block tnt, List<Block> kapot) {
        var t = new org.mockbukkit.mockbukkit.entity.TNTPrimedMock(server, java.util.UUID.randomUUID()) {};
        t.setLocation(tnt.getLocation().add(0.5, 0, 0.5));
        var pm = server.getPluginManager();
        pm.callEvent(new org.bukkit.event.entity.EntitySpawnEvent(t));
        tnt.setType(Material.AIR);
        pm.callEvent(new org.bukkit.event.entity.EntityExplodeEvent(t, t.getLocation(), new ArrayList<>(kapot), 1f, org.bukkit.ExplosionResult.DESTROY));
        for (Block b : kapot) if (b.getType() == Material.STONE) {
            wereld.dropItem(b.getLocation().add(0.5, 0.5, 0.5), new ItemStack(Material.COBBLESTONE)).remove(); // de drop overleeft het niet
            b.setType(Material.AIR);
        }
        if (kapot.stream().noneMatch(b -> b.getType() == Material.TNT)) server.getScheduler().performTicks(2);
    }

    @Test void invclearEnUndo() {
        steve.getInventory().setItem(3, new ItemStack(Material.DIAMOND, 10));
        steve.getInventory().setItem(39, new ItemStack(Material.IRON_HELMET));
        admin.performCommand("invclear Steve");
        assertTrue(steve.getInventory().isEmpty());
        steve.getInventory().setItem(3, new ItemStack(Material.STICK, 2)); // intussen iets nieuws op die plek
        admin.performCommand("invclearundo Steve");
        wachtOp(admin, "is teruggezet.");
        assertEquals(new ItemStack(Material.STICK, 2), steve.getInventory().getItem(3));
        assertEquals(10, tel(steve.getInventory(), Material.DIAMOND));
        assertEquals(Material.IRON_HELMET, steve.getInventory().getItem(39).getType());
        admin.performCommand("invclearundo Steve");
        wachtOp(admin, "geen geleegde inventory");
        assertEquals(10, tel(steve.getInventory(), Material.DIAMOND));
        steve.performCommand("invclear Admin");
        steve.disconnect();
        admin.performCommand("invclear Steve");
        wachtOp(admin, "is niet online");
    }

    // ---- Doodgaan ----

    private List<Item> gaDood(PlayerMock p) {
        List<Item> uit = new ArrayList<>();
        ItemStack[] had = Items.kopie(p.getInventory().getContents());
        p.setHealth(0); // MockBukkit laat zelf niets vallen
        for (ItemStack i : had) if (i != null) uit.add(wereld.dropItem(p.getLocation(), i));
        server.getScheduler().performTicks(2);
        p.respawn();
        return uit;
    }

    private void rollbackp(String wie) {
        admin.performCommand("rollbackp " + wie + " 10m");
        wachtOp(admin, "Typ binnen 30 seconden");
        doe("bevestig");
        wachtOp(admin, " nu: ");
    }

    @Test void naDoodgaanLiggenDeSpullenNietOokNogOpDeGrond() {
        steve.getInventory().setItem(4, new ItemStack(Material.DIAMOND, 30));
        steve.getInventory().setItem(20, new ItemStack(Material.STICK, 5));
        assertEquals(2, gaDood(steve).size());
        assertEquals(30, grond(Material.DIAMOND));
        rollbackp("Steve");
        assertEquals(new ItemStack(Material.DIAMOND, 30), steve.getInventory().getItem(4));
        assertEquals(5, tel(steve.getInventory(), Material.STICK));
        assertEquals(0, grond(Material.DIAMOND) + grond(Material.STICK));
        admin.performCommand("rollbackp Steve 10m");
        wachtOp(admin, "heeft alles al terug");
    }

    @Test void watEenAnderOpraaptGaatTerugEnWatJeZelfOpraapteTeltNiet() {
        steve.getInventory().setItem(0, new ItemStack(Material.DIAMOND, 10));
        steve.getInventory().setItem(1, new ItemStack(Material.EMERALD, 7));
        for (Item i : gaDood(steve)) {
            PlayerMock wie = i.getItemStack().getType() == Material.DIAMOND ? alex : steve;
            server.getPluginManager().callEvent(new org.bukkit.event.entity.EntityPickupItemEvent(wie, i, 0));
            wie.getInventory().addItem(i.getItemStack());
            i.remove();
        }
        rollbackp("Steve");
        assertEquals(10, tel(steve.getInventory(), Material.DIAMOND));
        assertEquals(0, tel(alex.getInventory(), Material.DIAMOND));
        assertEquals(7, tel(steve.getInventory(), Material.EMERALD));
    }

    private void legIn(PlayerMock p, int slot, Material m, int n) {
        klik(p, slot, () -> { p.getInventory().removeItem(new ItemStack(m, n)); kist().setItem(slot, new ItemStack(m, n)); });
    }

    /** Precies wat er op de testserver misging: doodgaan, zelf oprapen en in een kist leggen. */
    @Test void watNaDoodgaanInEenKistLigtKomtOokTerug() {
        steve.getInventory().setItem(0, new ItemStack(Material.DIAMOND, 10));
        steve.getInventory().setItem(1, new ItemStack(Material.EMERALD, 7));
        for (Item i : gaDood(steve)) if (i.getItemStack().getType() == Material.EMERALD) {
            server.getPluginManager().callEvent(new org.bukkit.event.entity.EntityPickupItemEvent(steve, i, 0));
            steve.getInventory().addItem(i.getItemStack());
            i.remove();
        }
        legIn(steve, 5, Material.EMERALD, 7);
        rollbackp("Steve");
        assertEquals(7, tel(steve.getInventory(), Material.EMERALD));
        assertEquals(10, tel(steve.getInventory(), Material.DIAMOND));
        assertEquals(0, tel(kist(), Material.EMERALD));
        admin.performCommand("rollbackp Steve 10m");
        wachtOp(admin, "verloor in die tijd niets");
    }

    @Test void watEenAnderUitDieKistPakteGaatTerugEnTeltDaarnaNietNogEens() {
        steve.getInventory().setItem(0, new ItemStack(Material.EMERALD, 7));
        legIn(steve, 5, Material.EMERALD, 7);
        steel(alex, 5);
        rollbackp("Steve");
        assertEquals(7, tel(steve.getInventory(), Material.EMERALD));
        assertEquals(0, tel(alex.getInventory(), Material.EMERALD));
        alex.getInventory().addItem(new ItemStack(Material.EMERALD, 7)); // eerlijk verdiend
        rollback("speler:Alex");
        assertEquals(7, tel(alex.getInventory(), Material.EMERALD));
        assertEquals(0, tel(kist(), Material.EMERALD));
    }

    @Test void verplaatsenTussenKistenGeeftNiets() {
        Block tweede = wereld.getBlockAt(8, 10, 5);
        kist().setItem(0, new ItemStack(Material.DIAMOND, 10));
        steel(steve, 0);
        kistBlok = tweede;
        tweede.setType(Material.CHEST);
        legIn(steve, 0, Material.DIAMOND, 10);
        admin.performCommand("rollbackp Steve 10m");
        wachtOp(admin, "verloor in die tijd niets");
        assertEquals(10, tel(kist(), Material.DIAMOND));
    }

    @Test void volleInventoryLaatNietsOpDeGrondVallen() {
        steve.getInventory().setItem(0, new ItemStack(Material.EMERALD, 7));
        legIn(steve, 5, Material.EMERALD, 7);
        for (int i = 0; i < 41; i++) steve.getInventory().setItem(i, new ItemStack(Material.DIRT, 64));
        rollbackp("Steve");
        assertEquals(0, grond(Material.EMERALD) + tel(steve.getInventory(), Material.EMERALD));
        wachtOp(steve, "Er liggen nog 7 items");
        steve.getInventory().setItem(3, null);
        steve.openInventory(steve.getEnderChest());
        steve.closeInventory();
        wachtTot("krijgen", () -> tel(steve.getInventory(), Material.EMERALD) == 7);
    }

    @Test void watInLavaVielWordtVergoed() {
        steve.getInventory().setItem(0, new ItemStack(Material.DIAMOND, 10));
        for (Item i : gaDood(steve)) {
            server.getPluginManager().callEvent(new org.bukkit.event.entity.EntityRemoveEvent(i, org.bukkit.event.entity.EntityRemoveEvent.Cause.DEATH));
            i.remove();
        }
        rollbackp("Steve");
        assertEquals(10, tel(steve.getInventory(), Material.DIAMOND));
    }

    @Test void offlineSpelerKrijgtSpullenBijInloggen() {
        steve.getInventory().setItem(0, new ItemStack(Material.DIAMOND, 10));
        gaDood(steve);
        steve.disconnect();
        admin.performCommand("rollbackp Steve 10m");
        wachtOp(admin, "Typ binnen 30 seconden");
        doe("bevestig");
        wachtOp(admin, "zodra hij inlogt");
        assertEquals(0, grond(Material.DIAMOND));
        steve.reconnect();
        wachtTot("krijgen", () -> tel(steve.getInventory(), Material.DIAMOND) == 10);
    }

    /** De belangrijkste belofte: wat spelers ook doen, een rollback of undo maakt of verwijdert nooit items. */
    @Test void aantalItemsBlijftAltijdGelijk() {
        Random r = new Random(7);
        Material[] soorten = {Material.DIAMOND, Material.EMERALD, Material.STICK};
        int gedraaid = 0;
        for (int ronde = 0; ronde < 80; ronde++) {
            for (PlayerMock p : List.of(steve, alex)) { p.getInventory().clear(); p.getEnderChest().clear(); }
            kist().clear();
            for (int i = 0; i < 12; i++) kist().setItem(r.nextInt(27), new ItemStack(soorten[r.nextInt(3)], 1 + r.nextInt(64)));
            for (PlayerMock p : List.of(steve, alex)) p.getInventory().addItem(new ItemStack(Material.STICK, 20), new ItemStack(Material.EMERALD, 9));
            int[] voor = totaal(soorten);
            int stappen = 1 + r.nextInt(8);
            for (int i = 0; i < stappen; i++) {
                PlayerMock p = r.nextInt(3) == 0 ? alex : steve;
                int slot = r.nextInt(27), eigen = r.nextInt(9);
                klik(p, slot, () -> { // wissel een slot van de kist met een van de speler
                    ItemStack a = kist().getItem(slot), b = p.getInventory().getItem(eigen);
                    kist().setItem(slot, b);
                    p.getInventory().setItem(eigen, a);
                });
            }
            if (r.nextBoolean() && steve.getInventory().getItem(0) != null) { // verstoppen in de enderchest
                steve.getEnderChest().addItem(steve.getInventory().getItem(0));
                steve.getInventory().setItem(0, null);
            }
            boolean offline = r.nextInt(3) == 0;
            if (offline) steve.disconnect();
            assertArrayEquals(voor, totaal(soorten), "ronde " + ronde + " voor de rollback");
            doe("rollback tijd:1h straal:50" + (r.nextInt(3) == 0 ? "" : " speler:Steve"));
            List<String> antwoord = new ArrayList<>();
            wachtTot("voorbeeld", () -> { antwoord.addAll(berichten(admin)); return !antwoord.isEmpty(); });
            if (antwoord.getFirst().contains("Niets gevonden")) { if (offline) steve.reconnect(); continue; }
            gedraaid++;
            doe("bevestig");
            wachtOp(admin, "aangepast.");
            assertArrayEquals(voor, totaal(soorten), "ronde " + ronde + " na de rollback, offline=" + offline);
            boolean eerstTerug = r.nextBoolean();
            if (offline && eerstTerug) { steve.reconnect(); server.getScheduler().performTicks(30); }
            assertArrayEquals(voor, totaal(soorten), "ronde " + ronde + " na inloggen");
            if (r.nextInt(3) == 0) {
                admin.performCommand("rollbackp Alex 1h");
                List<String> a = new ArrayList<>();
                wachtTot("rollbackp", () -> { a.addAll(berichten(admin)); return a.stream().anyMatch(x -> x.contains("bevestig") || x.contains("niets")); });
                if (a.stream().anyMatch(x -> x.contains("bevestig"))) { doe("bevestig"); wachtOp(admin, " nu: "); }
                assertArrayEquals(voor, totaal(soorten), "ronde " + ronde + " na rollbackp");
            } else if (r.nextBoolean()) {
                undo();
                assertArrayEquals(voor, totaal(soorten), "ronde " + ronde + " na de undo, offline=" + offline);
            }
            if (offline && !eerstTerug) { steve.reconnect(); server.getScheduler().performTicks(30); }
            assertArrayEquals(voor, totaal(soorten), "ronde " + ronde + " aan het eind");
            // Volgende ronde met een schone lei.
            plugin.schulden().alles().clear();
            wereld.getEntitiesByClass(Item.class).forEach(Item::remove);
            plugin.db().ruimOp(Long.MAX_VALUE, Long.MAX_VALUE).join();
        }
        assertTrue(gedraaid > 50, "te weinig rollbacks getest: " + gedraaid);
    }

    private int[] totaal(Material[] soorten) {
        int[] uit = new int[soorten.length];
        for (int i = 0; i < uit.length; i++) {
            Material m = soorten[i];
            uit[i] = tel(kist(), m) + grond(m);
            for (Player p : List.of(steve, alex)) uit[i] += tel(p.getInventory(), m) + tel(p.getEnderChest(), m);
            for (var l : plugin.schulden().alles().values()) for (var s : l) if (s.krijgt() && Items.vanBytes(s.item())[0].getType() == m) uit[i] += s.aantal();
        }
        return uit;
    }
}
