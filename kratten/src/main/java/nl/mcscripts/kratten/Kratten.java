package nl.mcscripts.kratten;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.Sound;
import org.bukkit.block.Block;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.ConsoleCommandSender;
import org.bukkit.command.RemoteConsoleCommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Stream;

public class Kratten extends JavaPlugin implements Listener {
    private static final String NAAM = "[.]?[A-Za-z0-9_]{1,16}";

    private final Map<String, Krat> kratten = new LinkedHashMap<>();
    private Opslag opslag;
    private Menus menus;
    private Blokken blokken;
    private Leveringen leveringen;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        opslag = new Opslag(new File(getDataFolder(), "kratten.db"));
        leesKratten();
        menus = new Menus(this);
        blokken = new Blokken(this);
        leveringen = new Leveringen(this);
        for (Listener l : List.of(this, menus, blokken, leveringen)) getServer().getPluginManager().registerEvents(l, this);
        luisterNaarStemmen();
    }

    @Override
    public void onDisable() {
        if (menus != null) menus.allesAfmaken();
        if (opslag != null) opslag.sluit();
    }

    Map<String, Krat> kratten() { return kratten; }
    Opslag opslag() { return opslag; }
    Menus menus() { return menus; }
    Leveringen leveringen() { return leveringen; }
    Component voor() { return Component.text("[Kratten] ", NamedTextColor.GOLD); }
    void zeg(CommandSender s, String t) { s.sendMessage(voor().append(Component.text(t, NamedTextColor.GRAY))); }

    private void leesKratten() {
        kratten.clear();
        ConfigurationSection c = getConfig().getConfigurationSection("kratten");
        if (c != null) for (String id : c.getKeys(false)) {
            try {
                kratten.put(id.toLowerCase(Locale.ROOT), Krat.lees(id.toLowerCase(Locale.ROOT), c.getConfigurationSection(id)));
            } catch (RuntimeException e) {
                getLogger().severe("Krat " + id + " is niet geladen: " + e.getMessage());
            }
        }
        getLogger().info(kratten.size() + " kratten geladen: " + String.join(", ", kratten.keySet()));
    }

    /** Bewaart een regel voor /krat log en stuurt hem naar de console en Discord. staff kiest het Discord-kanaal. */
    void log(String naam, String tekst, boolean staff) {
        opslag.log(naam, tekst);
        String t = naam + " " + tekst;
        getLogger().info(t);
        String kanaal = getConfig().getString(staff ? "discord-kanaal" : "discord-kanaal-spelers", "").strip();
        t = "`" + naam + "` " + tekst.replaceAll("[`@]", "");
        if (!kanaal.isBlank() && Bukkit.getPluginManager().isPluginEnabled("DiscordSRV")) Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "discordsrv broadcast #" + kanaal + " " + t);
    }

    // ---- Spelers ----

    /** De uuid, of de naam van iemand die nog nooit online was. */
    static String sleutelhouder(String naam) {
        Player p = Bukkit.getPlayerExact(naam);
        if (p != null) return p.getUniqueId().toString();
        OfflinePlayer o = Bukkit.getOfflinePlayerIfCached(naam);
        return o != null ? o.getUniqueId().toString() : "naam:" + naam.toLowerCase(Locale.ROOT);
    }

    @EventHandler
    public void komt(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        opslag.zetOver("naam:" + p.getName().toLowerCase(Locale.ROOT), p.getUniqueId().toString());
        Bukkit.getScheduler().runTaskLater(this, () -> { if (p.isOnline()) leveringen.meld(p); }, 70);
        int n = opslag.sleutels(p.getUniqueId().toString()).values().stream().mapToInt(Integer::intValue).sum();
        if (n > 0) Bukkit.getScheduler().runTaskLater(this, () -> { if (p.isOnline()) zeg(p, "Je hebt nog " + n + (n == 1 ? " key" : " keys") + ". Typ /krat om ze te gebruiken."); }, 60);
    }

    private void vertelKey(String naam, Krat k, int n, String waarom) {
        Player p = Bukkit.getPlayerExact(naam);
        if (p == null) return;
        p.sendMessage(voor().append(Component.text(waarom + " Je kreeg " + n + (n == 1 ? " key" : " keys") + " voor de ", NamedTextColor.GRAY)).append(k.titel()).append(Component.text(". Typ /krat", NamedTextColor.GRAY)));
        p.playSound(p.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.8f, 1f);
    }

    // ---- Stemmen ----

    /** NuVotifier stuurt een event bij elke stem. Zo hoeven we zijn jar niet te hebben bij het bouwen. */
    @SuppressWarnings("unchecked")
    private void luisterNaarStemmen() {
        if (!Bukkit.getPluginManager().isPluginEnabled("Votifier")) {
            getLogger().info("Votifier is niet gevonden. Stemmen op een website geeft nog geen keys.");
            return;
        }
        try {
            Class<?> soort = Class.forName("com.vexsoftware.votifier.model.VotifierEvent", true, Bukkit.getPluginManager().getPlugin("Votifier").getClass().getClassLoader());
            Bukkit.getPluginManager().registerEvent((Class<? extends Event>) soort, this, EventPriority.NORMAL, (l, e) -> {
                if (!soort.isInstance(e)) return;
                try {
                    Object stem = soort.getMethod("getVote").invoke(e);
                    String naam = String.valueOf(stem.getClass().getMethod("getUsername").invoke(stem));
                    Bukkit.getScheduler().runTask(this, () -> stem(naam));
                } catch (ReflectiveOperationException x) {
                    getLogger().severe("Een stem kon niet worden gelezen: " + x);
                }
            }, this);
            getLogger().info("Stemmen via Votifier staat aan.");
        } catch (ReflectiveOperationException e) {
            getLogger().severe("Votifier kon niet worden gekoppeld: " + e);
        }
    }

    boolean stem(String naam) {
        // De naam komt van een website, dus eerst controleren.
        if (!naam.matches(NAAM)) { getLogger().warning("Stem met een ongeldige naam genegeerd."); return false; }
        ConfigurationSection c = getConfig().getConfigurationSection("stemmen");
        Krat k = c == null ? null : kratten.get(c.getString("krat", ""));
        if (k == null) { getLogger().severe("De krat bij stemmen.krat bestaat niet."); return false; }
        String wie = sleutelhouder(naam);
        int totaal = opslag.stem(wie), n = Math.max(1, c.getInt("aantal", 1)), elke = c.getInt("bonus-elke", 0);
        opslag.geef(wie, k.id(), n);
        vertelKey(naam, k, n, "Bedankt voor je stem!");
        Krat bonus = kratten.get(c.getString("bonus-krat", ""));
        if (elke > 0 && bonus != null && totaal % elke == 0) {
            opslag.geef(wie, bonus.id(), 1);
            vertelKey(naam, bonus, 1, "Dit was stem " + totaal + "!");
        }
        log(naam, "heeft gestemd (stem " + totaal + ") en kreeg " + n + "x key " + k.naam() + (elke > 0 && bonus != null && totaal % elke == 0 ? " en 1x key " + bonus.naam() : ""), false);
        return true;
    }

    // ---- Commands ----

    @Override
    public boolean onCommand(CommandSender s, Command c, String label, String[] a) {
        switch (c.getName()) {
            case "vote" -> {
                zeg(s, "Stem op de server en krijg een key:");
                for (String l : getConfig().getStringList("stemmen.links")) s.sendMessage(link(l));
                int elke = getConfig().getInt("stemmen.bonus-elke");
                if (s instanceof Player p && elke > 0) zeg(p, "Nog " + (elke - opslag.stemmen(p.getUniqueId().toString()) % elke) + " keer stemmen voor een extra key.");
            }
            case "leveringen" -> { if (s instanceof Player p) leveringen.open(p); }
            case "koop" -> {
                String l = getConfig().getString("winkel", "");
                if (l.isBlank()) zeg(s, "Er is nog geen webshop."); else { zeg(s, "Je krijgt je key vanzelf zodra je betaling binnen is:"); s.sendMessage(link(l)); }
            }
            default -> krat(s, a);
        }
        return true;
    }

    private static Component link(String l) { return Component.text(l, NamedTextColor.AQUA, TextDecoration.UNDERLINED).clickEvent(ClickEvent.openUrl(l)); }

    private void krat(CommandSender s, String[] a) {
        if (a.length == 0) { if (s instanceof Player p) menus.overzicht(p); else zeg(s, "Kratten: " + String.join(", ", kratten.keySet())); return; }
        if (!s.hasPermission("kratten.beheer")) { zeg(s, "Typ /krat om je kratten te zien."); return; }
        boolean console = s instanceof ConsoleCommandSender || s instanceof RemoteConsoleCommandSender;
        switch (a[0].toLowerCase(Locale.ROOT)) {
            case "zet", "weg" -> {
                Block b = s instanceof Player p ? p.getTargetBlockExact(6) : null;
                if (b == null) { zeg(s, "Kijk in het spel naar een blok."); return; }
                String waar = "op x " + b.getX() + ", y " + b.getY() + ", z " + b.getZ() + " (" + b.getWorld().getName() + ")";
                if (a[0].equalsIgnoreCase("weg")) {
                    if (!blokken.haalWeg(b)) { zeg(s, "Dit is geen krat."); return; }
                    log(s.getName(), "haalde een krat weg " + waar, true);
                    zeg(s, "Dit is geen krat meer. Je kunt het blok nu breken.");
                    return;
                }
                Krat k = zoek(s, a, 1);
                if (k != null) { blokken.zet(b, k); log(s.getName(), "zette een " + k.naam() + " neer " + waar, true); zeg(s, "Dit blok is nu een " + k.naam() + "."); }
            }
            case "geef" -> {
                Krat k = zoek(s, a, 2);
                int n = aantal(a, 3);
                if (k == null) return;
                if (n < 1 || !a[1].matches(NAAM)) { zeg(s, "Gebruik: /krat geef <speler> <krat> [aantal]"); return; }
                opslag.geef(sleutelhouder(a[1]), k.id(), n);
                vertelKey(a[1], k, n, "");
                zeg(s, a[1] + " kreeg " + n + " keys voor de " + k.naam() + ".");
                log(s.getName(), "gaf " + n + "x key " + k.naam() + " aan " + a[1], true);
                if (!a[1].equalsIgnoreCase(s.getName())) log(a[1], "kreeg " + n + "x key " + k.naam() + " van " + s.getName(), true);
            }
            case "stem" -> { if (a.length < 2 || !stem(a[1])) zeg(s, "Gebruik: /krat stem <speler>"); else zeg(s, "Stem van " + a[1] + " verwerkt."); }
            case "koop" -> {
                // Alleen de webshop, via de console. Zo kan staff geen nepbetaling maken.
                if (!console) { zeg(s, "Dit command is alleen voor de webshop. Gebruik /krat geef."); return; }
                Krat k = zoek(s, a, 2);
                int n = aantal(a, 3);
                if (k == null) return;
                if (a.length != 5 || n < 1 || !a[1].matches(NAAM)) { zeg(s, "Gebruik: krat koop <speler> <krat> <aantal> <transactie>"); return; }
                if (!k.teKoop()) { log(a[1], "betaalde voor " + k.naam() + ", maar die is niet te koop. Regel dit zelf. Betaling " + a[4], true); return; }
                if (!opslag.koop(a[4], k.id(), sleutelhouder(a[1]), a[1], n)) { zeg(s, "Betaling " + a[4] + " was al verwerkt."); return; }
                vertelKey(a[1], k, n, "Bedankt voor je aankoop!");
                log(a[1], "kocht " + n + "x key " + k.naam() + ", betaling " + a[4], true);
            }
            case "terugbetaald" -> {
                if (!console || a.length != 2) { zeg(s, "Alleen via de console: krat terugbetaald <transactie>"); return; }
                var l = opslag.betaalTerug(a[1]);
                if (l.isEmpty()) zeg(s, "Betaling " + a[1] + " is niet gevonden of al teruggedraaid.");
                for (var t : l) log(t.naam(), "kreeg betaling " + a[1] + " terug. " + t.teruggehaald() + " van de " + t.gekocht() + " keys " + t.krat() + " zijn weggehaald", true);
            }
            case "log" -> {
                var l = opslag.logs(a.length > 1 ? a[1] : null, 15);
                if (l.isEmpty()) zeg(s, "Er is nog niets gelogd.");
                for (var r : l.reversed()) zeg(s, new SimpleDateFormat("dd-MM HH:mm").format(new Date(r.tijd())) + " " + r.naam() + " " + r.tekst());
            }
            case "herlaad" -> { log(s.getName(), "las de config opnieuw", true); reloadConfig(); leesKratten(); zeg(s, kratten.size() + " kratten geladen. Kijk in de console of er fouten zijn."); }
            default -> {
                zeg(s, "/krat zet <krat> en /krat weg - kijk naar een blok");
                zeg(s, "/krat geef <speler> <krat> [aantal]");
                zeg(s, "/krat stem <speler> - doet alsof iemand stemt");
                zeg(s, "/krat log [speler] - wie kreeg welke keys en prijzen");
                zeg(s, "/krat herlaad - leest config.yml opnieuw");
            }
        }
    }

    private Krat zoek(CommandSender s, String[] a, int i) {
        Krat k = a.length > i ? kratten.get(a[i].toLowerCase(Locale.ROOT)) : null;
        if (k == null) zeg(s, "Kies een krat: " + String.join(", ", kratten.keySet()));
        return k;
    }

    private static int aantal(String[] a, int i) {
        if (a.length <= i) return 1;
        try { int n = Integer.parseInt(a[i]); return n <= 1000 ? n : -1; } catch (NumberFormatException e) { return -1; }
    }

    @Override
    public List<String> onTabComplete(CommandSender s, Command c, String label, String[] a) {
        if (!c.getName().equals("krat") || !s.hasPermission("kratten.beheer")) return List.of();
        Stream<String> spelers = Bukkit.getOnlinePlayers().stream().map(Player::getName);
        String een = a[0].toLowerCase(Locale.ROOT);
        Stream<String> uit = a.length == 1 ? Stream.of("zet", "weg", "geef", "stem", "log", "herlaad")
                : a.length == 2 ? switch (een) { case "zet" -> kratten.keySet().stream(); case "geef", "stem", "log" -> spelers; default -> Stream.empty(); }
                : a.length == 3 && een.equals("geef") ? kratten.keySet().stream() : Stream.empty();
        String begin = a[a.length - 1].toLowerCase(Locale.ROOT);
        return uit.filter(x -> x.toLowerCase(Locale.ROOT).startsWith(begin)).toList();
    }
}
