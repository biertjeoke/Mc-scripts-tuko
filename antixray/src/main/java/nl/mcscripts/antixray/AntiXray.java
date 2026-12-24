package nl.mcscripts.antixray;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import nl.mcscripts.antixray.Bescherming.Stand;
import nl.mcscripts.antixray.Logboek.Ader;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.Comparator;
import java.util.Date;
import java.util.Deque;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

public class AntiXray extends JavaPlugin implements Listener {
    private static final int ONTHOUD = 64;
    private static final long ZELFDE_ADER = 30 * 60_000L;

    /** Wat iemand net groef, om te zien of hij via zijn eigen tunnel bij erts kwam. */
    private static final class Graver {
        long teller, bewaard, laatsteMelding;
        final Deque<Block> tunnel = new ArrayDeque<>();
    }
    private record Vondst(Block plek, String erts, long tijd) {}

    static Path paperBestand = Path.of("config", "paper-world-defaults.yml");

    private final Map<UUID, Graver> gravers = new HashMap<>();
    private final Deque<Vondst> vondsten = new ArrayDeque<>();
    private final Set<Material> erts = EnumSet.noneOf(Material.class);
    private Logboek boek;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        for (String s : getConfig().getStringList("erts")) {
            Material m = Material.matchMaterial(s);
            if (m == null) { getLogger().warning("Onbekend erts: " + s); continue; }
            erts.add(m);
            Material diep = Material.matchMaterial("DEEPSLATE_" + m.name());
            if (diep != null) erts.add(diep);
        }
        boek = new Logboek(new File(getDataFolder(), "antixray.db"));
        boek.ruimOp(System.currentTimeMillis() - getConfig().getLong("bewaar-dagen", 30) * 86_400_000L);
        getServer().getPluginManager().registerEvents(this, this);
        Bukkit.getScheduler().runTaskTimer(this, this::bewaar, 1200, 1200);
        switch (Bescherming.lees(paperBestand)) {
            case AAN -> getLogger().info("De bescherming van Paper staat aan.");
            case UIT -> getLogger().warning("De bescherming van Paper staat uit, dus x-ray werkt nu. Typ /xray bescherming aan en herstart.");
            default -> getLogger().warning("config/paper-world-defaults.yml is niet gevonden. De bescherming werkt alleen op Paper.");
        }
    }

    @Override
    public void onDisable() {
        if (boek == null) return;
        bewaar();
        boek.sluit();
    }

    private void bewaar() {
        gravers.forEach((id, g) -> {
            Player p = Bukkit.getPlayer(id);
            if (p != null) bewaar(p, g);
        });
    }

    private void bewaar(Player p, Graver g) {
        if (g.teller == g.bewaard) return;
        boek.teller(p.getUniqueId().toString(), p.getName(), g.teller);
        g.bewaard = g.teller;
    }

    private Graver graver(Player p) {
        return gravers.computeIfAbsent(p.getUniqueId(), k -> { Graver g = new Graver(); g.teller = g.bewaard = boek.teller(k.toString()); return g; });
    }

    // ---- Kijken wat spelers graven ----

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void plaatst(BlockPlaceEvent e) {
        Block b = e.getBlock();
        if (erts.contains(b.getType())) boek.geplaatst(b.getWorld().getName(), b.getX(), b.getY(), b.getZ());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void graaft(BlockBreakEvent e) {
        Player p = e.getPlayer();
        Block b = e.getBlock();
        if (p.getGameMode() != GameMode.SURVIVAL && p.getGameMode() != GameMode.ADVENTURE) return;
        boolean isErts = erts.contains(b.getType());
        if (!isErts && (!b.getType().isSolid() || b.getY() > 63 && b.getWorld().getEnvironment() == World.Environment.NORMAL)) return;
        if (isErts && boek.wasGeplaatst(b.getWorld().getName(), b.getX(), b.getY(), b.getZ())) return;
        Graver g = graver(p);
        g.teller++;
        if (isErts) vindt(p, g, b);
        g.tunnel.addLast(b);
        if (g.tunnel.size() > ONTHOUD) g.tunnel.removeFirst();
    }

    private static boolean dichtbij(Block a, Block b, int max) {
        return a.getWorld().equals(b.getWorld()) && Math.abs(a.getX() - b.getX()) <= max && Math.abs(a.getY() - b.getY()) <= max && Math.abs(a.getZ() - b.getZ()) <= max;
    }

    private void vindt(Player p, Graver g, Block b) {
        String soort = b.getType().getKey().getKey().replace("deepslate_", "").replace("_ore", "");
        long nu = System.currentTimeMillis();
        while (!vondsten.isEmpty() && vondsten.getFirst().tijd() < nu - ZELFDE_ADER) vondsten.removeFirst();
        boolean bekend = vondsten.stream().anyMatch(v -> v.erts().equals(soort) && dichtbij(v.plek(), b, 5));
        vondsten.addLast(new Vondst(b, soort, nu));
        if (bekend) return; // hoort bij dezelfde ader
        // Erts dat je in een grot ziet, zegt niets. Het gaat om erts waar iemand naartoe groef.
        if (g.tunnel.stream().noneMatch(t -> dichtbij(t, b, 2))) return;
        bewaar(p, g);
        boek.ader(p.getUniqueId().toString(), new Ader(nu, p.getName(), soort, b.getWorld().getName(), b.getX(), b.getY(), b.getZ(), g.teller));

        int nodig = Math.max(2, getConfig().getInt("melding.aders", 6));
        List<Ader> l = boek.aders(p.getName(), nu - getConfig().getLong("melding.uren", 3) * 3_600_000L);
        double per = perAder(l.stream().limit(nodig).toList());
        if (l.size() < nodig || per >= getConfig().getDouble("melding.blokken-per-ader", 60) || nu - g.laatsteMelding < getConfig().getLong("melding.pauze", 10) * 60_000L) return;
        g.laatsteMelding = nu;
        meld(p, nodig, per, soort);
    }

    /** Gemiddeld aantal gegraven blokken tussen twee aders. De lijst begint met de nieuwste. */
    static double perAder(List<Ader> l) { return l.size() < 2 ? Double.POSITIVE_INFINITY : (double) (l.getFirst().teller() - l.getLast().teller()) / (l.size() - 1); }

    private void meld(Player p, int aders, double per, String soort) {
        String t = p.getName() + " vond " + aders + " aders met gemiddeld " + Math.round(per) + " blokken graven per ader, als laatste " + soort + " op x " + p.getLocation().getBlockX() + ", y " + p.getLocation().getBlockY() + ", z " + p.getLocation().getBlockZ()
                + ". Dat is verdacht veel, maar nog geen bewijs.";
        getLogger().warning(t);
        Component bericht = voor().append(Component.text(t + " ", NamedTextColor.YELLOW)).append(Component.text("[Bekijk]", NamedTextColor.AQUA).clickEvent(ClickEvent.runCommand("/xray " + p.getName())));
        for (Player s : Bukkit.getOnlinePlayers()) if (s.hasPermission("antixray.meldingen")) s.sendMessage(bericht);
        String kanaal = getConfig().getString("discord-kanaal", "").strip();
        if (!kanaal.isEmpty() && Bukkit.getPluginManager().isPluginEnabled("DiscordSRV")) Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "discordsrv broadcast #" + kanaal + " " + t.replaceFirst(p.getName(), "`" + p.getName() + "`"));
    }

    @EventHandler
    public void komt(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        if (p.hasPermission("antixray.beheer") && Bescherming.lees(paperBestand) == Stand.UIT)
            Bukkit.getScheduler().runTaskLater(this, () -> zeg(p, "De bescherming tegen x-ray staat uit. Typ /xray bescherming aan en herstart de server."), 60);
    }

    @EventHandler
    public void vertrekt(PlayerQuitEvent e) {
        Graver g = gravers.remove(e.getPlayer().getUniqueId());
        if (g != null) bewaar(e.getPlayer(), g);
    }

    // ---- Command ----

    private Component voor() { return Component.text("[AntiXray] ", NamedTextColor.GOLD); }
    private void zeg(CommandSender s, String t) { s.sendMessage(voor().append(Component.text(t, NamedTextColor.GRAY))); }

    @Override
    public boolean onCommand(CommandSender s, Command c, String label, String[] a) {
        String wat = a.length == 0 ? "help" : a[0].toLowerCase(Locale.ROOT);
        switch (wat) {
            case "help" -> {
                zeg(s, "/xray <speler> - hoeveel erts iemand vond en hoeveel hij daarvoor groef");
                zeg(s, "/xray top - wie de laatste 24 uur het snelst erts vond");
                zeg(s, "/xray bescherming [aan|uit] - verbergt erts voor x-ray");
            }
            case "top" -> top(s);
            case "bescherming" -> bescherming(s, a.length > 1 ? a[1].toLowerCase(Locale.ROOT) : "");
            default -> speler(s, a[0]);
        }
        return true;
    }

    private void bescherming(CommandSender s, String stand) {
        if (stand.isEmpty()) {
            zeg(s, switch (Bescherming.lees(paperBestand)) {
                case AAN -> "De bescherming staat aan. Spelers met x-ray zien geen verborgen erts.";
                case UIT -> "De bescherming staat uit. Typ /xray bescherming aan.";
                default -> "Het bestand van Paper is niet gevonden. Dit werkt alleen op Paper.";
            });
            return;
        }
        if (!s.hasPermission("antixray.beheer")) { zeg(s, "Daar heb je geen permission voor."); return; }
        if (!stand.equals("aan") && !stand.equals("uit")) { zeg(s, "Gebruik: /xray bescherming aan of uit"); return; }
        try {
            Bescherming.schrijf(paperBestand, stand.equals("aan"));
            zeg(s, "De bescherming gaat " + stand + " zodra je de server herstart.");
            getLogger().info(s.getName() + " zette de bescherming " + stand + ".");
        } catch (IOException | IllegalArgumentException e) {
            zeg(s, "Dat lukte niet: " + e.getMessage());
        }
    }

    private void speler(CommandSender s, String naam) {
        bewaar();
        long nu = System.currentTimeMillis();
        List<Ader> week = boek.aders(naam, nu - 7 * 86_400_000L);
        if (week.isEmpty()) { zeg(s, naam + " groef de laatste 7 dagen niet naar erts."); return; }
        List<Ader> kort = week.stream().filter(x -> x.tijd() >= nu - getConfig().getLong("melding.uren", 3) * 3_600_000L).toList();
        zeg(s, week.getFirst().naam() + ", laatste " + getConfig().getLong("melding.uren", 3) + " uur: " + cijfers(kort));
        zeg(s, "Laatste 7 dagen: " + cijfers(week));
        for (Ader x : week.stream().limit(5).toList())
            zeg(s, new SimpleDateFormat("dd-MM HH:mm").format(new Date(x.tijd())) + " " + x.erts() + " op x " + x.x() + ", y " + x.y() + ", z " + x.z() + " (" + x.wereld() + ")");
        zeg(s, "Gewoon graven kost ongeveer 200 tot 400 blokken per ader. Kijk altijd zelf mee voordat je iemand straft.");
    }

    private static String cijfers(List<Ader> l) {
        double per = perAder(l);
        return l.size() + (l.size() == 1 ? " ader" : " aders") + (Double.isInfinite(per) ? "" : ", gemiddeld " + Math.round(per) + " blokken per ader");
    }

    private void top(CommandSender s) {
        bewaar();
        long sinds = System.currentTimeMillis() - 86_400_000L;
        List<List<Ader>> l = boek.gravers(sinds).stream().map(n -> boek.aders(n, sinds)).filter(x -> x.size() >= 3).sorted(Comparator.comparingDouble(AntiXray::perAder)).limit(10).toList();
        if (l.isEmpty()) { zeg(s, "Niemand vond de laatste 24 uur 3 aders of meer."); return; }
        for (List<Ader> x : l) zeg(s, x.getFirst().naam() + ": " + cijfers(x));
    }

    @Override
    public List<String> onTabComplete(CommandSender s, Command c, String label, String[] a) {
        Stream<String> uit = a.length == 1 ? Stream.concat(Stream.of("top", "bescherming", "help"), Bukkit.getOnlinePlayers().stream().map(Player::getName))
                : a.length == 2 && a[0].equalsIgnoreCase("bescherming") ? Stream.of("aan", "uit") : Stream.empty();
        String begin = a[a.length - 1].toLowerCase(Locale.ROOT);
        return uit.filter(x -> x.toLowerCase(Locale.ROOT).startsWith(begin)).toList();
    }
}
