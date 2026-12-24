package nl.mcscripts.reizen;

import org.bukkit.Bukkit;
import org.bukkit.HeightMap;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.block.Block;

import java.util.EnumSet;
import java.util.Locale;
import java.util.Set;

/** Controleert of je ergens veilig kunt staan. */
final class Plek {
    private static final Set<Material> GEVAAR = EnumSet.of(Material.LAVA, Material.FIRE, Material.SOUL_FIRE, Material.CACTUS, Material.MAGMA_BLOCK, Material.CAMPFIRE,
            Material.SOUL_CAMPFIRE, Material.SWEET_BERRY_BUSH, Material.WITHER_ROSE, Material.POWDER_SNOW, Material.POINTED_DRIPSTONE);

    private Plek() {}

    private static boolean vrij(Block b) { return !b.getType().isSolid() && !GEVAAR.contains(b.getType()); }

    /** Ruimte voor je lichaam, en iets veiligs om op te staan. In water mag ook. */
    static boolean veilig(Location l) {
        Block voet = l.getBlock(), onder = voet.getRelative(0, -1, 0);
        return vrij(voet) && vrij(voet.getRelative(0, 1, 0)) && !GEVAAR.contains(onder.getType()) && (onder.getType().isSolid() || voet.getType() == Material.WATER || onder.getType() == Material.WATER);
    }

    /** Dezelfde plek, of de grond eronder als je daar zou vallen. Geeft null als het niet veilig is. */
    static Location veiligBij(Location l) {
        Location k = l.clone();
        for (int i = 0; i < 400 && k.getY() > l.getWorld().getMinHeight(); i++, k.subtract(0, 1, 0)) {
            if (veilig(k)) { if (i > 0) k.setY(k.getBlockY()); return k; }
            if (!vrij(k.getBlock())) return null;
        }
        return null;
    }

    /** Boven op het hoogste blok. Geeft null als dat er niet is. */
    static Location top(Location l) {
        int y = l.getWorld().getHighestBlockYAt(l.getBlockX(), l.getBlockZ(), HeightMap.MOTION_BLOCKING);
        Location k = new Location(l.getWorld(), l.getBlockX() + 0.5, y + 1, l.getBlockZ() + 0.5, l.getYaw(), l.getPitch());
        return veilig(k) ? k : null;
    }

    /** Voor /rtp: droog land, niet boven op een boom. */
    static Location land(World w, int x, int z) {
        Location k = top(new Location(w, x, 0, z));
        if (k == null) return null;
        Material onder = k.getBlock().getRelative(0, -1, 0).getType();
        return onder.isSolid() && !Tag.LEAVES.isTagged(onder) && k.getBlock().getType() != Material.WATER && w.getWorldBorder().isInside(k) ? k : null;
    }

    static String tekst(Location l) { return "x " + l.getBlockX() + ", y " + l.getBlockY() + ", z " + l.getBlockZ() + " (" + l.getWorld().getName() + ")"; }

    static String bewaar(Location l) { return String.format(Locale.ROOT, "%s;%.2f;%.2f;%.2f;%.1f;%.1f", l.getWorld().getName(), l.getX(), l.getY(), l.getZ(), l.getYaw(), l.getPitch()); }

    static Location lees(String s) {
        String[] d = s == null ? new String[0] : s.split(";");
        World w = d.length == 6 ? Bukkit.getWorld(d[0]) : null;
        return w == null ? null : new Location(w, Double.parseDouble(d[1]), Double.parseDouble(d[2]), Double.parseDouble(d[3]), Float.parseFloat(d[4]), Float.parseFloat(d[5]));
    }
}
