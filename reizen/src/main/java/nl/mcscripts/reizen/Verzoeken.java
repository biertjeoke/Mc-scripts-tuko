package nl.mcscripts.reizen;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Sound;
import org.bukkit.entity.Player;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Verzoeken van /tpa en /tpahere. */
final class Verzoeken {
    /** hier: de ander komt naar de vrager toe. */
    private record Verzoek(UUID van, String naam, boolean hier) {}

    private final Reizen plugin;
    /** Per ontvanger, oudste eerst, met de vrager als sleutel. */
    private final Map<UUID, LinkedHashMap<UUID, Verzoek>> open = new HashMap<>();

    Verzoeken(Reizen plugin) { this.plugin = plugin; }

    void vraag(Player van, String naam, boolean hier) {
        Player aan = Bukkit.getPlayerExact(naam);
        if (aan == null || !van.canSee(aan)) { plugin.zeg(van, naam + " is niet online."); return; }
        if (aan == van) { plugin.zeg(van, "Je bent al bij jezelf."); return; }
        long seconden = plugin.getConfig().getLong("verzoek-verloopt", 60);
        Verzoek v = new Verzoek(van.getUniqueId(), van.getName(), hier);
        var lijst = open.computeIfAbsent(aan.getUniqueId(), k -> new LinkedHashMap<>());
        lijst.remove(van.getUniqueId()); // een nieuw verzoek vervangt het oude
        lijst.put(van.getUniqueId(), v);
        plugin.zeg(van, "Verzoek gestuurd naar " + aan.getName() + ". Het vervalt over " + seconden + " seconden.");
        plugin.zeg(aan, van.getName() + (hier ? " vraagt of jij naar hem toe komt." : " wil naar jou toe komen."));
        aan.sendMessage(plugin.voor().append(knop("[Accepteren]", NamedTextColor.GREEN, "/tpaccept " + van.getName())).append(Component.space()).append(knop("[Weigeren]", NamedTextColor.RED, "/tpdeny " + van.getName())));
        aan.playSound(aan.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 0.7f, 1.4f);
        plugin.log(van.getName(), (hier ? "vroeg met /tpahere of " + aan.getName() + " komt" : "vroeg met /tpa naar " + aan.getName()));
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            var l = open.get(aan.getUniqueId());
            if (l != null && l.remove(van.getUniqueId(), v) && van.isOnline()) plugin.zeg(van, "Je verzoek aan " + aan.getName() + " is verlopen.");
        }, seconden * 20);
    }

    private static Component knop(String t, NamedTextColor k, String command) { return Component.text(t, k).clickEvent(ClickEvent.runCommand(command)); }

    /** naam mag null zijn. Dan gaat het om het nieuwste verzoek. */
    void antwoord(Player aan, String naam, boolean ja) {
        var lijst = open.getOrDefault(aan.getUniqueId(), new LinkedHashMap<>());
        Verzoek v = null;
        for (Verzoek x : lijst.values()) if (naam == null || x.naam().equalsIgnoreCase(naam)) v = x;
        if (v == null) { plugin.zeg(aan, naam == null ? "Je hebt geen verzoek." : "Je hebt geen verzoek van " + naam + "."); return; }
        lijst.remove(v.van());
        Player van = Bukkit.getPlayer(v.van());
        plugin.log(aan.getName(), (ja ? "accepteerde" : "weigerde") + " het verzoek van " + v.naam());
        if (van == null) { plugin.zeg(aan, v.naam() + " is niet meer online."); return; }
        plugin.zeg(van, aan.getName() + (ja ? " heeft je verzoek geaccepteerd." : " heeft je verzoek geweigerd."));
        if (!ja) { plugin.zeg(aan, "Verzoek van " + van.getName() + " geweigerd."); return; }
        Player reiziger = v.hier() ? aan : van, doel = v.hier() ? van : aan;
        if (reiziger != aan) plugin.zeg(aan, van.getName() + " komt eraan.");
        // De plek wordt pas op het laatste moment bepaald, want de ander kan nog lopen.
        plugin.reis(reiziger, () -> doel.isOnline() ? doel.getLocation() : null, "naar " + doel.getName(), doel.getName() + " is niet meer online.");
    }

    List<String> namen(Player aan) { return open.getOrDefault(aan.getUniqueId(), new LinkedHashMap<>()).values().stream().map(Verzoek::naam).toList(); }

    void weg(UUID wie) {
        open.remove(wie);
        open.values().forEach(l -> l.remove(wie));
    }
}
