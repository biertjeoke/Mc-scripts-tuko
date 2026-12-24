package nl.mcscripts.terugblik;

import nl.mcscripts.terugblik.Database.Plek;
import nl.mcscripts.terugblik.Database.Regel;
import nl.mcscripts.terugblik.VulCommand.Doos;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.BlockState;
import org.bukkit.block.Chest;
import org.bukkit.block.Container;
import org.bukkit.block.TileState;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.structure.Mirror;
import org.bukkit.block.structure.StructureRotation;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.entity.TNTPrimed;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockBurnEvent;
import org.bukkit.event.block.BlockDropItemEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockIgniteEvent;
import org.bukkit.event.block.BlockMultiPlaceEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.block.TNTPrimeEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.EntitySpawnEvent;
import org.bukkit.event.entity.ItemSpawnEvent;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.player.PlayerBucketFillEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.structure.Structure;
import org.bukkit.util.BlockVector;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/** Logt wijzigingen aan blokken. Borden, banners, kistinhoud en wat er op de grond viel gaan mee. */
final class Blokken implements Listener {
    private static final BlockFace[] ROND = {BlockFace.SELF, BlockFace.UP, BlockFace.DOWN, BlockFace.NORTH, BlockFace.EAST, BlockFace.SOUTH, BlockFace.WEST};

    private record Oud(Block blok, BlockData data, byte[] tile, byte[] inhoud) {}

    private final Terugblik plugin;
    private final Set<Material> negeer = EnumSet.noneOf(Material.class);
    private final Map<Material, Boolean> heeftTile = new EnumMap<>(Material.class);
    /** Per gebroken blok wat er deze tick uit viel. Een lege lijst betekent: er viel niets uit. */
    private final Map<Block, List<ItemStack>> drops = new HashMap<>(), explosies = new HashMap<>();

    /** Van wie TNT is: het blok, het blok dat nu ontsteekt, en de TNT die op scherp staat. */
    private final Map<Plek, String> tntBlok;
    private final Map<Block, String> ontstoken = new HashMap<>();
    private final Map<UUID, String> tntNaam = new HashMap<>();
    /** Wie een vuur aanstak, ook als het zich verspreidt. */
    private final Map<Block, String> vuur = new LinkedHashMap<>() {
        @Override protected boolean removeEldestEntry(Map.Entry<Block, String> e) { return size() > 20_000; }
    };

    Blokken(Terugblik plugin, Map<Plek, String> tnt) {
        this.plugin = plugin;
        tntBlok = tnt;
        negeer.addAll(plugin.materialen("negeer-blokken"));
    }

    static String data(BlockData d) { return d.getAsString().replace("[]", ""); }

    // ---- Extra data van een blok ----

    static byte[] tile(Block b) {
        if (!(b.getState() instanceof TileState)) return null;
        Structure s = Bukkit.getStructureManager().createStructure();
        s.fill(b.getLocation(), new BlockVector(1, 1, 1), false);
        ByteArrayOutputStream uit = new ByteArrayOutputStream();
        try {
            Bukkit.getStructureManager().saveStructure(uit, s);
            return uit.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    static void zetTile(Location l, byte[] tile) {
        try {
            Bukkit.getStructureManager().loadStructure(new ByteArrayInputStream(tile))
                    .place(l, false, StructureRotation.NONE, Mirror.NONE, 0, 1f, new Random(0));
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    /** De slots van dit ene blok, dus bij een dubbele kist maar een helft. */
    static Inventory eigenInventory(Block b) {
        if (!(b.getState() instanceof Container c)) return null;
        return c instanceof Chest k ? k.getBlockInventory() : c.getInventory();
    }

    /** Onthoudt per soort blok of er extra data bij hoort, want dat steeds opvragen is traag. */
    boolean heeftTile(Block b) { return heeftTile.computeIfAbsent(b.getType(), m -> b.getState() instanceof TileState); }

    private Oud lees(Block b) {
        BlockData d = b.getBlockData();
        if (!heeftTile(b)) return new Oud(b, d, null, null);
        Inventory inv = eigenInventory(b);
        return new Oud(b, d, tile(b), inv == null ? null : Items.naarBytes(inv.getContents()));
    }

    // ---- Spelers ----

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void breekt(BlockBreakEvent e) {
        // Buren ook, want een deur, bed of fakkel kan mee verdwijnen.
        List<Oud> l = new ArrayList<>();
        for (BlockFace f : ROND) {
            Block b = e.getBlock().getRelative(f);
            if (!b.getType().isAir()) l.add(lees(b));
        }
        drops.put(e.getBlock(), new ArrayList<>());
        straks(e.getPlayer().getName(), l, null);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void valt(BlockDropItemEvent e) {
        List<ItemStack> l = drops.computeIfAbsent(e.getBlock(), k -> new ArrayList<>());
        for (Item i : e.getItems()) l.add(i.getItemStack().clone());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void plaatst(BlockPlaceEvent e) {
        boolean gratis = e.getPlayer().getGameMode() == GameMode.CREATIVE;
        byte[] gebruikt = Items.naarBytes(gratis ? new ItemStack[0] : new ItemStack[]{e.getItemInHand().asQuantity(1)});
        List<BlockState> oud = e instanceof BlockMultiPlaceEvent m ? m.getReplacedBlockStates() : List.of(e.getBlockReplacedState());
        List<Oud> l = oud.stream().map(s -> new Oud(s.getBlock(), s.getBlockData(), null, null)).toList();
        String wie = e.getPlayer().getName();
        if (e.getBlock().getType() == Material.TNT) tntBlok.put(Kisten.plek(e.getBlock().getLocation()), wie);
        Bukkit.getScheduler().runTask(plugin, () -> {
            byte[] kosten = gebruikt; // een deur is twee blokken, maar kost een item
            for (Oud o : l) { schrijf(wie, o, null, kosten, false, false); kosten = null; }
        });
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void leegt(PlayerBucketEmptyEvent e) { straks(e.getPlayer().getName(), List.of(lees(e.getBlock())), null); }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void vult(PlayerBucketFillEvent e) { straks(e.getPlayer().getName(), List.of(lees(e.getBlock())), null); }

    // ---- Vuur en explosies ----

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void brandt(BlockBurnEvent e) {
        String wie = e.getIgnitingBlock() == null ? null : vuur.get(e.getIgnitingBlock());
        if (wie != null) vuur.put(e.getBlock(), wie); // het blok wordt zelf vuur
        straks(wie == null ? "#vuur" : wie, List.of(lees(e.getBlock())), null);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void gaatBranden(BlockIgniteEvent e) {
        String wie = e.getPlayer() != null ? e.getPlayer().getName() : e.getIgnitingBlock() != null ? vuur.get(e.getIgnitingBlock()) : null;
        if (wie != null) vuur.put(e.getBlock(), wie); else vuur.remove(e.getBlock());
    }

    /** TNT onthoudt zelf niet van wie hij is als die speler intussen doodgaat of uitlogt. Daarom doen wij dat. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void ontsteekt(TNTPrimeEvent e) {
        String wie = e.getPrimingEntity() instanceof Player p ? p.getName()
                : e.getPrimingEntity() instanceof TNTPrimed t ? vanWie(t)
                : e.getPrimingBlock() != null && vuur.containsKey(e.getPrimingBlock()) ? vuur.get(e.getPrimingBlock())
                : tntBlok.get(Kisten.plek(e.getBlock().getLocation()));
        ontsteek(e.getBlock(), wie);
    }

    private void ontsteek(Block b, String wie) {
        if (wie == null || wie.startsWith("#") || ontstoken.putIfAbsent(b, wie) != null) return;
        Bukkit.getScheduler().runTask(plugin, () -> ontstoken.remove(b));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void opScherp(EntitySpawnEvent e) {
        if (!(e.getEntity() instanceof TNTPrimed t)) return;
        String wie = ontstoken.get(e.getLocation().getBlock());
        if (wie == null && t.getSource() instanceof Player p) wie = p.getName();
        if (wie != null) tntNaam.put(t.getUniqueId(), wie);
    }

    private String vanWie(TNTPrimed t) {
        String wie = tntNaam.get(t.getUniqueId());
        return wie != null ? wie : t.getSource() instanceof Player p ? p.getName() : "#tnt";
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void ontploft(BlockExplodeEvent e) { explosie("#explosie", e.blockList()); }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void ontploft(EntityExplodeEvent e) {
        String wie = e.getEntity() instanceof TNTPrimed t ? vanWie(t) : "#" + e.getEntityType().getKey().getKey();
        // TNT die hierdoor afgaat, hoort bij dezelfde speler.
        for (Block b : e.blockList()) if (b.getType() == Material.TNT) ontsteek(b, wie);
        tntNaam.remove(e.getEntity().getUniqueId());
        explosie(wie, e.blockList());
    }

    private void explosie(String wie, List<Block> blokken) {
        List<Oud> l = new ArrayList<>();
        for (Block b : blokken) if (!b.getType().isAir()) { l.add(lees(b)); explosies.put(b, new ArrayList<>()); }
        straks(wie, l, null);
    }

    /** Vangt de drops van een explosie. Die liggen op de plek van een van de kapotte blokken. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void verschijnt(ItemSpawnEvent e) {
        if (explosies.isEmpty()) return;
        List<ItemStack> l = explosies.get(e.getLocation().getBlock());
        if (l != null) l.add(e.getEntity().getItemStack().clone());
    }

    // ---- /fill, /setblock en /clone ----

    void command(String wie, World w, List<Doos> dozen) {
        long max = plugin.getConfig().getLong("max-fill", 100_000), totaal = dozen.stream().mapToLong(Doos::aantal).sum();
        if (totaal > max) { plugin.getLogger().warning(wie + " verandert " + totaal + " blokken met een command. Dat is te veel om te loggen."); return; }
        List<Oud> l = new ArrayList<>();
        for (Doos d : dozen) {
            // In een chunk die niet geladen is, weigert Minecraft het command.
            for (int cx = d.x1() >> 4; cx <= d.x2() >> 4; cx++) for (int cz = d.z1() >> 4; cz <= d.z2() >> 4; cz++) if (!w.isChunkLoaded(cx, cz)) return;
            for (int y = Math.max(d.y1(), w.getMinHeight()); y <= Math.min(d.y2(), w.getMaxHeight() - 1); y++)
                for (int x = d.x1(); x <= d.x2(); x++) for (int z = d.z1(); z <= d.z2(); z++) l.add(lees(w.getBlockAt(x, y, z)));
        }
        Bukkit.getScheduler().runTask(plugin, () -> l.forEach(o -> schrijf(wie, o, null, null, true, false)));
    }

    // ---- Wegschrijven ----

    /** Onthoudt de blokken nu en logt een tick later wat er echt is veranderd. */
    private void straks(String wie, Collection<Oud> oud, byte[] gebruikt) {
        Bukkit.getScheduler().runTask(plugin, () -> {
            for (Oud o : oud) {
                List<ItemStack> d = drops.remove(o.blok()), x = explosies.remove(o.blok());
                if (d == null) d = x;
                schrijf(wie, o, d == null ? null : Items.naarBytes(d.toArray(ItemStack[]::new)), gebruikt, false, x != null);
            }
        });
    }

    private void schrijf(String wie, Oud o, byte[] vrij, byte[] gebruikt, boolean ookVorm, boolean explosie) {
        BlockData nu = o.blok().getBlockData();
        Material was = o.data().getMaterial();
        // Alleen een andere vorm, zoals een hek dat verbindt, is geen wijziging.
        if (ookVorm ? nu.equals(o.data()) : was == nu.getMaterial()) return;
        if (negeer.contains(was) || negeer.contains(nu.getMaterial())) return;
        Regel r = Regel.van(Database.BLOK, wie, Kisten.plek(o.blok().getLocation()), data(o.data()), data(nu)).met(o.tile(), vrij, gebruikt, o.inhoud());
        plugin.db().schrijf(explosie ? r.doorExplosie() : r);
    }
}
