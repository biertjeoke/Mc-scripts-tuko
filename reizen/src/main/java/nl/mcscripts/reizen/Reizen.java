package nl.mcscripts.reizen;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.player.PlayerTeleportEvent.TeleportCause;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.BiFunction;
import java.util.function.Supplier;
import java.util.stream.Stream;

public class Reizen extends JavaPlugin implements Listener {
    /** Zonder de server te laten haperen. MockBukkit kan dit niet, dus de tests vervangen het. */
    static BiFunction<Player, Location, CompletableFuture<Boolean>> teleporteer = (p, l) -> p.teleportAsync(l, TeleportCause.PLUGIN);
    static BiFunction<World, int[], CompletableFuture<?>> laadChunk = (w, xz) -> w.getChunkAtAsync(xz[0] >> 4, xz[1] >> 4);

    private static final int POGINGEN = 15;

    private final NamespacedKey terug = new NamespacedKey(this, "terug");
    private final Map<UUID, Object> onderweg = new HashMap<>();
    private final Map<UUID, Long> laatsteRtp = new HashMap<>();
    private final Set<UUID> zoekt = new HashSet<>();
    private Verzoeken verzoeken;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        verzoeken = new Verzoeken(this);
        getServer().getPluginManager().registerEvents(this, this);
    }

    Component voor() { return Component.text("[Reizen] ", NamedTextColor.GOLD); }
    void zeg(CommandSender s, String t) { s.sendMessage(voor().append(Component.text(t, NamedTextColor.GRAY))); }

    void log(String naam, String tekst) {
        getLogger().info(naam + " " + tekst);
        try {
            Files.writeString(getDataFolder().toPath().resolve("reizen.log"), LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")) + " " + naam + " " + tekst + "\n", StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException e) {
            getLogger().warning("reizen.log kon niet worden geschreven: " + e.getMessage());
        }
        String kanaal = getConfig().getString("discord-kanaal", "").strip();
        if (!kanaal.isEmpty() && Bukkit.getPluginManager().isPluginEnabled("DiscordSRV")) Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "discordsrv broadcast #" + kanaal + " `" + naam + "` " + tekst.replaceAll("[`@]", ""));
    }

    // ---- Reizen ----

    /** Wacht tot de speler even stilstaat en teleporteert dan. doel geeft null als het niet meer kan. */
    void reis(Player p, Supplier<Location> doel, String waarheen, String mislukt) {
        int seconden = Math.max(0, getConfig().getInt("stilstaan", 3));
        Object beurt = new Object();
        onderweg.put(p.getUniqueId(), beurt); // een nieuwe reis vervangt de vorige
        Location begin = p.getLocation();
        if (seconden > 0) zeg(p, "Je gaat over " + seconden + " seconden " + waarheen + ". Blijf stilstaan.");
        Bukkit.getScheduler().runTaskLater(this, () -> {
            if (!onderweg.remove(p.getUniqueId(), beurt) || !p.isOnline() || p.isDead()) return;
            if (!p.getWorld().equals(begin.getWorld()) || p.getLocation().distanceSquared(begin) > 1) { zeg(p, "Geannuleerd, je hebt bewogen."); return; }
            Location l = doel.get();
            if (l == null) { zeg(p, mislukt); return; }
            teleporteer.apply(p, l).thenAccept(gelukt -> Bukkit.getScheduler().runTask(this, () -> {
                if (!gelukt) { zeg(p, "Teleporteren is niet gelukt."); return; }
                p.setFallDistance(0);
                zeg(p, "Je bent " + waarheen + " gebracht.");
                log(p.getName(), "ging " + waarheen + ", van " + Plek.tekst(begin) + " naar " + Plek.tekst(l));
            }));
        }, seconden * 20L);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void raakt(EntityDamageEvent e) {
        if (e.getEntity() instanceof Player p && onderweg.remove(p.getUniqueId()) != null) zeg(p, "Geannuleerd, je raakte gewond.");
    }

    // ---- /back ----

    private void onthoud(Player p, Location l) { p.getPersistentDataContainer().set(terug, PersistentDataType.STRING, Plek.bewaar(l)); }

    /** Werkt voor elk command en elke plugin, dus ook voor /home, /spawn en /tp. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void teleporteert(PlayerTeleportEvent e) {
        if (e.getCause() != TeleportCause.COMMAND && e.getCause() != TeleportCause.PLUGIN) return;
        Location van = e.getFrom(), naar = e.getTo();
        if (van.getWorld().equals(naar.getWorld()) && van.distanceSquared(naar) < 25) return; // een klein duwtje telt niet
        onthoud(e.getPlayer(), van);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void sterft(PlayerDeathEvent e) {
        onthoud(e.getEntity(), e.getEntity().getLocation());
        zeg(e.getEntity(), "Typ /back om terug te gaan naar waar je doodging.");
    }

    @EventHandler
    public void vertrekt(PlayerQuitEvent e) {
        onderweg.remove(e.getPlayer().getUniqueId());
        verzoeken.weg(e.getPlayer().getUniqueId());
    }

    private void back(Player p) {
        Location l = Plek.lees(p.getPersistentDataContainer().get(terug, PersistentDataType.STRING));
        if (l == null) { zeg(p, "Er is nog geen plek om naar terug te gaan."); return; }
        reis(p, () -> p.isFlying() ? l : Plek.veiligBij(l), "terug naar je vorige plek", "Je vorige plek is niet veilig, bijvoorbeeld door lava of de void.");
    }

    // ---- /top en /rtp ----

    private void top(Player p) {
        if (p.getWorld().getEnvironment() == World.Environment.NETHER) { zeg(p, "In de Nether kom je zo boven op het dak terecht, dus daar werkt /top niet."); return; }
        Location l = Plek.top(p.getLocation());
        if (l == null) { zeg(p, "Boven je is geen veilige plek."); return; }
        reis(p, () -> Plek.top(l), "naar boven", "Boven je is geen veilige plek meer.");
    }

    private void rtp(Player p) {
        World w = p.getWorld();
        if (!getConfig().getStringList("rtp.werelden").contains(w.getName())) { zeg(p, "In deze wereld werkt /rtp niet."); return; }
        long nog = laatsteRtp.getOrDefault(p.getUniqueId(), 0L) + getConfig().getLong("rtp.wachttijd", 60) * 1000 - System.currentTimeMillis();
        if (nog > 0 && !p.hasPermission("reizen.geen-wachttijd")) { zeg(p, "Je kunt over " + (nog / 1000 + 1) + " seconden weer /rtp doen."); return; }
        if (!zoekt.add(p.getUniqueId())) { zeg(p, "Er wordt al een plek gezocht."); return; }
        zeg(p, "Ik zoek een veilige plek...");
        zoek(p, w, 0);
    }

    private void zoek(Player p, World w, int poging) {
        if (!p.isOnline() || poging == POGINGEN) {
            zoekt.remove(p.getUniqueId());
            if (p.isOnline()) zeg(p, "Geen veilige plek gevonden. Probeer het nog een keer.");
            return;
        }
        int min = getConfig().getInt("rtp.minimaal", 500), max = Math.max(min + 1, getConfig().getInt("rtp.maximaal", 5000));
        int[] xz = kies(ThreadLocalRandom.current().nextDouble(), ThreadLocalRandom.current().nextDouble(), min, max);
        Location midden = w.getSpawnLocation();
        int x = midden.getBlockX() + xz[0], z = midden.getBlockZ() + xz[1];
        laadChunk.apply(w, new int[]{x, z}).whenComplete((c, fout) -> Bukkit.getScheduler().runTask(this, () -> {
            Location l = fout == null ? Plek.land(w, x, z) : null;
            if (l == null) { zoek(p, w, poging + 1); return; }
            zoekt.remove(p.getUniqueId());
            laatsteRtp.put(p.getUniqueId(), System.currentTimeMillis());
            reis(p, () -> Plek.land(w, x, z), "naar een willekeurige plek", "Die plek is niet meer veilig. Probeer het nog een keer.");
        }));
    }

    /** Een punt in een ring, overal even waarschijnlijk. a en b liggen tussen 0 en 1. */
    static int[] kies(double a, double b, int min, int max) {
        double hoek = a * 2 * Math.PI, r = Math.sqrt(b * ((double) max * max - (double) min * min) + (double) min * min);
        return new int[]{(int) Math.round(Math.cos(hoek) * r), (int) Math.round(Math.sin(hoek) * r)};
    }

    // ---- Commands ----

    @Override
    public boolean onCommand(CommandSender s, Command c, String label, String[] a) {
        if (!(s instanceof Player p)) { zeg(s, "Alleen voor spelers."); return true; }
        String wie = a.length > 0 ? a[0] : null, tweede = a.length > 1 ? a[1] : null;
        switch (c.getName()) {
            case "back" -> back(p);
            case "top" -> top(p);
            case "rtp" -> rtp(p);
            case "tpaccept" -> verzoeken.antwoord(p, wie, true);
            case "tpdeny" -> verzoeken.antwoord(p, wie, false);
            case "tpahere" -> { if (wie == null) return false; verzoeken.vraag(p, wie, true); }
            default -> {
                if (wie == null) return false;
                switch (wie.toLowerCase(Locale.ROOT)) {
                    case "accept" -> verzoeken.antwoord(p, tweede, true);
                    case "deny" -> verzoeken.antwoord(p, tweede, false);
                    default -> verzoeken.vraag(p, wie, false);
                }
            }
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender s, Command c, String label, String[] a) {
        if (!(s instanceof Player p)) return List.of();
        Stream<String> spelers = Bukkit.getOnlinePlayers().stream().filter(x -> x != p && p.canSee(x)).map(Player::getName);
        boolean antwoord = a.length == 2 && c.getName().equals("tpa") && (a[0].equalsIgnoreCase("accept") || a[0].equalsIgnoreCase("deny"));
        Stream<String> uit = antwoord ? verzoeken.namen(p).stream() : a.length != 1 ? Stream.empty() : switch (c.getName()) {
            case "tpa" -> Stream.concat(Stream.of("accept", "deny"), spelers);
            case "tpahere" -> spelers;
            case "tpaccept", "tpdeny" -> verzoeken.namen(p).stream();
            default -> Stream.empty();
        };
        String begin = a[a.length - 1].toLowerCase(Locale.ROOT);
        return uit.filter(x -> x.toLowerCase(Locale.ROOT).startsWith(begin)).toList();
    }
}
