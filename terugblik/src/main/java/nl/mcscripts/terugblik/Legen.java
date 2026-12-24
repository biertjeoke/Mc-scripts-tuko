package nl.mcscripts.terugblik;

import nl.mcscripts.terugblik.Database.Geleegd;
import nl.mcscripts.terugblik.Database.Schuld;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/** /invclear leegt een inventory en bewaart hem. /invclearundo zet hem terug. */
final class Legen implements TabExecutor {
    private final Terugblik plugin;

    Legen(Terugblik plugin) { this.plugin = plugin; }

    @Override
    public boolean onCommand(CommandSender s, Command c, String label, String[] a) {
        String wie = a.length > 0 ? a[0] : s instanceof Player p ? p.getName() : null;
        if (wie == null) { Commando.zeg(s, "Gebruik: /" + label + " <speler>"); return true; }
        if (c.getName().equals("invclear")) leeg(s, wie); else zetTerug(s, wie);
        return true;
    }

    private void leeg(CommandSender s, String wie) {
        Player p = Bukkit.getPlayerExact(wie);
        if (p == null) { Commando.zeg(s, wie + " is niet online."); return; }
        p.closeInventory(); // ook het item aan de cursor telt mee
        ItemStack[] had = Items.kopie(p.getInventory().getContents());
        if (Arrays.stream(had).allMatch(Objects::isNull)) { Commando.zeg(s, "De inventory van " + p.getName() + " is al leeg."); return; }
        plugin.db().leeg(new Geleegd(0, System.currentTimeMillis(), p.getUniqueId(), p.getName(), Items.naarBytes(had)), s.getName());
        p.getInventory().clear();
        plugin.meld("`" + s.getName() + "` leegde de inventory van `" + p.getName() + "`: " + Items.lijst(Plan.samen(Items.stapels(had), Items::zelfde)));
        Commando.zeg(s, "De inventory van " + p.getName() + " is leeg. Terugzetten kan met /invclearundo " + p.getName() + ".");
        if (s != p) Commando.zeg(p, "Je inventory is geleegd door staff.");
    }

    private void zetTerug(CommandSender s, String wie) {
        // De database geeft elke geleegde inventory maar een keer terug, dus twee keer typen levert niets dubbels op.
        plugin.db().neemGeleegd(wie).thenAccept(g -> plugin.opHoofdthread(() -> {
            if (g == null) { Commando.zeg(s, "Er is geen geleegde inventory van " + wie + " om terug te zetten."); return; }
            Player p = Bukkit.getPlayer(g.speler());
            ItemStack[] had = Items.vanBytes(g.inventory());
            List<Schuld> rest = new ArrayList<>();
            for (int i = 0; i < had.length; i++) {
                if (had[i] == null) continue;
                int over = had[i].getAmount();
                if (p != null) {
                    ItemStack nu = p.getInventory().getItem(i);
                    if (nu == null || nu.isEmpty()) { p.getInventory().setItem(i, had[i]); continue; }
                    over = Zak.geef(p, had[i], over);
                }
                if (over > 0) rest.add(new Schuld(0, 0, g.speler(), g.naam(), true, Items.naarBytes(new ItemStack[]{had[i].asQuantity(1)}), over, 0, null, -1));
            }
            plugin.db().bewaar(rest).thenAccept(l -> plugin.opHoofdthread(() -> { plugin.schulden().voegToe(l); if (p != null) plugin.schulden().herinner(p); }));
            plugin.meld("`" + s.getName() + "` zette de geleegde inventory van `" + g.naam() + "` terug: " + Doden.inventaris(g.inventory()));
            Commando.zeg(s, "De inventory van " + g.naam() + " is teruggezet" + (p == null ? " zodra hij inlogt." : "."));
            if (p != null && s != p) Commando.zeg(p, "Je hebt je inventory teruggekregen.");
        }));
    }

    @Override
    public List<String> onTabComplete(CommandSender s, Command c, String label, String[] a) {
        return a.length != 1 ? List.of() : Bukkit.getOnlinePlayers().stream().map(Player::getName).filter(n -> n.toLowerCase(Locale.ROOT).startsWith(a[0].toLowerCase(Locale.ROOT))).toList();
    }
}
