package nl.mcscripts.terugblik;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

/** Herkent claims van Towny en Lands. Zonder hun jar nodig te hebben bij het bouwen. */
final class Claims {
    private interface Controle { boolean geclaimd(Location l) throws ReflectiveOperationException; }

    private final List<Controle> controles = new ArrayList<>();

    Claims(Terugblik plugin) {
        if (!plugin.getConfig().getBoolean("claims-overslaan", true)) return;
        try {
            Plugin towny = aan("Towny"), lands = aan("Lands");
            if (towny != null) {
                Class<?> api = Class.forName("com.palmergames.bukkit.towny.TownyAPI", true, towny.getClass().getClassLoader());
                Object t = api.getMethod("getInstance").invoke(null);
                Method wildernis = api.getMethod("isWilderness", Location.class);
                controles.add(l -> !(boolean) wildernis.invoke(t, l));
            }
            if (lands != null) {
                Class<?> api = Class.forName("me.angeschossen.lands.api.LandsIntegration", true, lands.getClass().getClassLoader());
                Object t = api.getMethod("of", Plugin.class).invoke(null, plugin);
                Method gebied = api.getMethod("getArea", Location.class);
                controles.add(l -> gebied.invoke(t, l) != null);
            }
        } catch (ReflectiveOperationException e) {
            // Liever geen rollbacks dan per ongeluk een claim aanpassen.
            plugin.getLogger().log(java.util.logging.Level.SEVERE, "Claims kunnen niet worden gelezen. Rollbacks slaan daarom alles over. Zet claims-overslaan uit om toch door te gaan.", e);
            controles.add(l -> true);
        }
    }

    private static Plugin aan(String naam) { return Bukkit.getPluginManager().isPluginEnabled(naam) ? Bukkit.getPluginManager().getPlugin(naam) : null; }

    boolean in(Location l) {
        if (controles.isEmpty()) return false;
        l.getChunk(); // Lands kent alleen claims in geladen chunks
        try {
            for (Controle c : controles) if (c.geclaimd(l)) return true;
            return false;
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Claim kon niet worden gelezen", e);
        }
    }
}
