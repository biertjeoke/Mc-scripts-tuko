package nl.mcscripts.terugblik;

import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import nl.mcscripts.terugblik.Database.Plek;
import nl.mcscripts.terugblik.Database.Regel;
import org.bukkit.Location;
import org.bukkit.entity.EntitySnapshot;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.server.ServerCommandEvent;
import org.bukkit.command.ConsoleCommandSender;
import org.bukkit.inventory.ItemStack;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Gedode mobs, chat en commands. */
final class Overig implements Listener {
    private final Terugblik plugin;
    private final Set<String> geheim = new HashSet<>();
    private final boolean chat, commands, mobs;

    Overig(Terugblik plugin) {
        this.plugin = plugin;
        plugin.getConfig().getStringList("verberg-commands").forEach(s -> geheim.add(s.toLowerCase(Locale.ROOT)));
        chat = plugin.getConfig().getBoolean("log-chat", true);
        commands = plugin.getConfig().getBoolean("log-commands", true);
        mobs = plugin.getConfig().getBoolean("log-mobs", true);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void sterft(EntityDeathEvent e) {
        LivingEntity m = e.getEntity();
        if (!mobs || m instanceof Player) return;
        Player dader = m.getKiller();
        if (dader == null && m.getLastDamageCause() instanceof EntityDamageByEntityEvent d) {
            if (d.getDamager() instanceof Player p) dader = p;
            else if (d.getDamager() instanceof Projectile p && p.getShooter() instanceof Player s) dader = s;
        }
        if (dader == null) return;
        EntitySnapshot s = m.createSnapshot();
        plugin.db().schrijf(Regel.van(Database.MOB, dader.getName(), Kisten.plek(m.getLocation()), s == null ? null : s.getAsString(), m.getType().getKey().getKey())
                .met(null, Items.naarBytes(e.getDrops().toArray(ItemStack[]::new)), null, null));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void praat(AsyncChatEvent e) {
        if (chat) plugin.db().schrijf(Regel.van(Database.CHAT, e.getPlayer().getName(), Kisten.plek(e.getPlayer().getLocation()), null, PlainTextComponentSerializer.plainText().serialize(e.message())));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void typt(PlayerCommandPreprocessEvent e) {
        Player p = e.getPlayer();
        Location l = p.getLocation();
        log(p.getName(), Kisten.plek(l), e.getMessage());
        var dozen = VulCommand.lees(e.getMessage(), l.getX(), l.getY(), l.getZ(), l.getYaw(), l.getPitch());
        String naam = naam(e.getMessage()).replaceFirst("^minecraft:", "");
        if (!dozen.isEmpty() && p.hasPermission("minecraft.command." + naam)) plugin.blokken().command(p.getName(), l.getWorld(), dozen);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void console(ServerCommandEvent e) {
        if (!(e.getSender() instanceof ConsoleCommandSender)) return; // command blocks zouden de log vullen
        Location l = plugin.getServer().getWorlds().getFirst().getSpawnLocation();
        log("#console", new Plek(l.getWorld().getName(), l.getBlockX(), l.getBlockY(), l.getBlockZ()), "/" + e.getCommand());
        var dozen = VulCommand.lees(e.getCommand(), l.getBlockX(), l.getBlockY(), l.getBlockZ(), 0, 0);
        if (!dozen.isEmpty()) plugin.blokken().command("#console", l.getWorld(), dozen);
    }

    private void log(String wie, Plek p, String tekst) {
        if (commands) plugin.db().schrijf(Regel.van(Database.COMMAND, wie, p, null, verberg(tekst, geheim)));
    }

    static String naam(String command) { return command.trim().replaceFirst("^/", "").split("\\s+", 2)[0].toLowerCase(Locale.ROOT); }

    /** Van commands met een wachtwoord of priveberichten wordt alleen de naam bewaard. */
    static String verberg(String command, Set<String> geheim) {
        String naam = naam(command);
        return geheim.contains(naam.substring(naam.indexOf(':') + 1)) && command.trim().contains(" ") ? "/" + naam + " ***" : command;
    }

    static final List<String> SOORTEN = List.of("blok", "kist", "mob", "chat", "command");
}
