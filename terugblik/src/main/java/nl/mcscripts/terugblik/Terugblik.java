package nl.mcscripts.terugblik;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.event.Listener;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.sql.SQLException;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;

public class Terugblik extends JavaPlugin {
    private Database db;
    private Kisten kisten;
    private Hoppers hoppers;
    private Blokken blokken;
    private Schulden schulden;
    private Doden doden;
    private Claims claims;
    private Zoeker zoeker;
    private Web web;
    private Set<Material> waardevol;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        try {
            db = new Database(new File(getDataFolder(), "terugblik.db"), getLogger());
        } catch (SQLException e) {
            getLogger().severe("Database openen mislukt: " + e.getMessage());
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        waardevol = materialen("waardevol");
        kisten = new Kisten(this);
        hoppers = new Hoppers(this);
        blokken = new Blokken(this, db.tnt().join());
        schulden = new Schulden(this, db.schulden(null).join());
        doden = new Doden(this, db.gevolgd().join());
        claims = new Claims(this);
        zoeker = new Zoeker(db);
        Commando c = new Commando(this);
        for (Listener l : List.of(kisten, blokken, schulden, doden, new Overig(this), c)) getServer().getPluginManager().registerEvents(l, this);
        if (getConfig().getBoolean("log-hoppers", true)) {
            getServer().getPluginManager().registerEvents(hoppers, this);
            Bukkit.getScheduler().runTaskTimer(this, hoppers::allesWegschrijven, 6000, 6000);
        }
        for (String s : List.of("tb", "rollbackp")) { getCommand(s).setExecutor(c); getCommand(s).setTabCompleter(c); }
        Legen legen = new Legen(this);
        for (String s : List.of("invclear", "invclearundo")) { getCommand(s).setExecutor(legen); getCommand(s).setTabCompleter(legen); }
        if (getServer().getPluginManager().getPlugin("FastAsyncWorldEdit") != null) getLogger().warning("FastAsyncWorldEdit wordt niet ondersteund. Die wijzigingen worden niet gelogd.");
        else if (getServer().getPluginManager().isPluginEnabled("WorldEdit")) WorldEditHaak.aan(this);
        startWeb();
        long dagen = getConfig().getLong("bewaar-dagen", 30), hopperDagen = getConfig().getLong("bewaar-dagen-hoppers", 3);
        if (dagen > 0) Bukkit.getScheduler().runTaskTimer(this, () -> {
            long nu = System.currentTimeMillis();
            db.ruimOp(nu - dagen * 86_400_000L, nu - hopperDagen * 86_400_000L).thenAccept(n -> { if (n > 0) getLogger().info(n + " oude logregels verwijderd."); });
        }, 200, 20L * 3600 * 6);
    }

    private void startWeb() {
        if (!getConfig().getBoolean("web.aan", false)) return;
        String adres = getConfig().getString("web.adres", "127.0.0.1");
        try {
            web = new Web(adres, getConfig().getInt("web.poort", 8765), new Web.Bron() {
                @Override
                public List<Map<String, Object>> zoek(Map<String, String> vraag, boolean chat) throws Exception {
                    vraag.values().removeIf(String::isBlank);
                    return zoeker.zoek(vraag, chat, 200).get(20, TimeUnit.SECONDS).stream().map(t -> {
                        Map<String, Object> m = new HashMap<>(Map.of("tijd", t.tijd(), "wie", t.wie(), "tekst", t.tekst(), "terug", t.terug(), "wereld", t.plek().wereld()));
                        m.put("x", t.plek().x()); m.put("y", t.plek().y()); m.put("z", t.plek().z());
                        return m;
                    }).toList();
                }

                @Override
                public List<Map<String, Object>> spelers(String tijd) throws Exception {
                    return db.overzicht(Zoeker.venster(Map.of("tijd", tijd), null).van()).get(20, TimeUnit.SECONDS).stream()
                            .map(t -> Map.<String, Object>of("wie", t.wie(), "gebroken", t.gebroken(), "geplaatst", t.geplaatst(), "kisten", t.kisten(), "mobs", t.mobs())).toList();
                }
            });
            getLogger().info("Webpagina staat aan op " + adres + ":" + web.poort() + ". Log in met /tb web.");
        } catch (IOException e) {
            getLogger().severe("Webpagina kon niet starten: " + e.getMessage());
        }
    }

    @Override
    public void onDisable() {
        if (web != null) web.sluit();
        if (db == null) return;
        if (kisten != null) allesWegschrijven();
        db.sluit();
    }

    void allesWegschrijven() { kisten.allesWegschrijven(); hoppers.allesWegschrijven(); }

    void opHoofdthread(Runnable r) { if (isEnabled()) Bukkit.getScheduler().runTask(this, r); }

    Database db() { return db; }
    Kisten kisten() { return kisten; }
    Hoppers hoppers() { return hoppers; }
    Blokken blokken() { return blokken; }
    Schulden schulden() { return schulden; }
    Doden doden() { return doden; }
    Claims claims() { return claims; }
    Zoeker zoeker() { return zoeker; }
    Web web() { return web; }
    Set<Material> waardevol() { return waardevol; }

    Set<Material> materialen(String sleutel) {
        Set<Material> uit = EnumSet.noneOf(Material.class);
        for (String s : getConfig().getStringList(sleutel)) {
            Material m = Material.matchMaterial(s);
            if (m == null) getLogger().warning("Onbekend blok in " + sleutel + ": " + s); else uit.add(m);
        }
        return uit;
    }

    /** Naar de console en, als DiscordSRV er is, naar Discord. */
    void meld(String tekst) {
        getLogger().info(tekst);
        String kanaal = getConfig().getString("discord-kanaal", "");
        if (kanaal.isBlank() || !Bukkit.getPluginManager().isPluginEnabled("DiscordSRV")) return;
        for (int i = 0; i < tekst.length(); i += 1800)
            Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "discordsrv broadcast #" + kanaal + " " + tekst.substring(i, Math.min(tekst.length(), i + 1800)));
    }
}
