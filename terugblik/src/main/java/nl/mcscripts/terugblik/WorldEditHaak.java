package nl.mcscripts.terugblik;

import com.sk89q.worldedit.EditSession;
import com.sk89q.worldedit.WorldEdit;
import com.sk89q.worldedit.WorldEditException;
import com.sk89q.worldedit.bukkit.BukkitAdapter;
import com.sk89q.worldedit.event.extent.EditSessionEvent;
import com.sk89q.worldedit.extent.AbstractDelegateExtent;
import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldedit.util.eventbus.Subscribe;
import com.sk89q.worldedit.world.block.BlockStateHolder;
import nl.mcscripts.terugblik.Database.Plek;
import nl.mcscripts.terugblik.Database.Regel;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.inventory.Inventory;

/** Logt alles wat spelers met WorldEdit veranderen, ook //undo. Wordt alleen geladen als WorldEdit er is. */
public final class WorldEditHaak {
    private final Terugblik plugin;

    private WorldEditHaak(Terugblik plugin) { this.plugin = plugin; }

    static void aan(Terugblik plugin) { WorldEdit.getInstance().getEventBus().register(new WorldEditHaak(plugin)); }

    @Subscribe
    public void sessie(EditSessionEvent e) {
        if (e.getActor() == null || e.getWorld() == null || e.getStage() != EditSession.Stage.BEFORE_CHANGE) return;
        String wie = e.getActor().getName();
        World w = BukkitAdapter.adapt(e.getWorld());
        e.setExtent(new AbstractDelegateExtent(e.getExtent()) {
            @Override
            public <T extends BlockStateHolder<T>> boolean setBlock(BlockVector3 v, T blok) throws WorldEditException {
                String oud = getBlock(v).getAsString(), nieuw = blok.toImmutableState().getAsString();
                byte[] tile = null, inhoud = null;
                if (!oud.equals(nieuw)) {
                    Block b = w.getBlockAt(v.x(), v.y(), v.z());
                    if (plugin.blokken().heeftTile(b)) {
                        tile = Blokken.tile(b);
                        Inventory inv = Blokken.eigenInventory(b);
                        if (inv != null) inhoud = Items.naarBytes(inv.getContents());
                    }
                }
                boolean gelukt = super.setBlock(v, blok);
                if (gelukt && !oud.equals(nieuw))
                    plugin.db().schrijf(Regel.van(Database.BLOK, wie, new Plek(w.getName(), v.x(), v.y(), v.z()), oud, nieuw).met(tile, null, null, inhoud));
                return gelukt;
            }
        });
    }
}
