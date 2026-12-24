package nl.mcscripts.kratten;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import nl.mcscripts.kratten.Krat.Prijs;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.EnchantmentStorageMeta;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

/** De menu's: overzicht, inhoud van een krat en het draaien. */
final class Menus implements Listener {
    /** Aan de holder herkennen we onze eigen menu's. Een kist met dezelfde titel is dus veilig. */
    static final class Scherm implements InventoryHolder {
        final Krat krat;            // null bij het overzicht
        Inventory inventory;
        List<Krat> kratten;         // bij het overzicht
        Prijs wint;                 // tijdens het draaien
        int gekozen = -1;           // eerste klik bij kiezen
        Scherm(Krat krat) { this.krat = krat; }
        @Override public Inventory getInventory() { return inventory; }
    }

    private static final int MIDDEN = 13, STAPPEN = 28;

    private final Kratten plugin;
    private final Set<Scherm> draaien = new HashSet<>();

    Menus(Kratten plugin) { this.plugin = plugin; }

    static Component tekst(String s, NamedTextColor k) { return Component.text(s, k).decoration(TextDecoration.ITALIC, false); }

    static ItemStack knop(Material m, Component naam, Component... lore) {
        ItemStack i = new ItemStack(m);
        ItemMeta meta = i.getItemMeta();
        meta.displayName(naam);
        meta.lore(List.of(lore));
        i.setItemMeta(meta);
        return i;
    }

    void overzicht(Player p) {
        Scherm s = new Scherm(null);
        s.kratten = List.copyOf(plugin.kratten().values());
        s.inventory = Bukkit.createInventory(s, Math.min(54, (s.kratten.size() + 8) / 9 * 9), Component.text("Kratten"));
        for (int i = 0; i < s.kratten.size() && i < 54; i++) {
            Krat k = s.kratten.get(i);
            int n = plugin.opslag().aantal(p.getUniqueId().toString(), k.id());
            s.inventory.setItem(i, knop(k.icoon(), k.titel(), tekst("Jouw keys: " + n, n > 0 ? NamedTextColor.GREEN : NamedTextColor.GRAY), tekst("Klik om de inhoud te zien", NamedTextColor.GRAY)));
        }
        p.openInventory(s.inventory);
    }

    void inhoud(Player p, Krat k) {
        Scherm s = new Scherm(k);
        int rijen = (k.prijzen().size() + 8) / 9;
        s.inventory = Bukkit.createInventory(s, rijen * 9 + 9, k.titel());
        for (int i = 0; i < k.prijzen().size(); i++) {
            Prijs pr = k.prijzen().get(i);
            ItemStack it = pr.item().clone();
            ItemMeta meta = it.getItemMeta();
            List<Component> lore = meta.hasLore() ? new ArrayList<>(meta.lore()) : new ArrayList<>();
            lore.add(k.kiezen() ? tekst("Klik om te kiezen", NamedTextColor.GRAY) : tekst("Kans: " + String.format(Locale.GERMANY, "%.1f", k.procent(pr)) + "%", NamedTextColor.GRAY));
            meta.lore(lore);
            it.setItemMeta(meta);
            s.inventory.setItem(i, it);
        }
        int n = plugin.opslag().aantal(p.getUniqueId().toString(), k.id());
        Component wat = n == 0 ? tekst("Je hebt geen key voor deze krat", NamedTextColor.RED)
                : k.kiezen() ? tekst("Kies hierboven een item", NamedTextColor.GREEN) : tekst("Klik om te openen", NamedTextColor.GREEN);
        s.inventory.setItem(rijen * 9 + 4, knop(n == 0 ? Material.BARRIER : Material.TRIPWIRE_HOOK, wat, tekst("Jouw keys: " + n, NamedTextColor.GRAY)));
        p.openInventory(s.inventory);
    }

    /** Rechtsklik op een krat in de wereld: meteen openen als dat kan, anders de inhoud laten zien. */
    void gebruik(Player p, Krat k) {
        if (k.kiezen() || plugin.opslag().aantal(p.getUniqueId().toString(), k.id()) == 0) inhoud(p, k); else draai(p, k);
    }

    void draai(Player p, Krat k) {
        if (!plugin.opslag().neem(p.getUniqueId().toString(), k.id())) { plugin.zeg(p, "Je hebt geen key voor de " + k.naam() + "."); return; }
        Scherm s = new Scherm(k);
        s.wint = k.trek(ThreadLocalRandom.current().nextDouble()); // de prijs staat al vast, het draaien is voor de show
        s.inventory = Bukkit.createInventory(s, 27, k.titel());
        for (int i = 0; i < 27; i++) if (i < 9 || i > 17) s.inventory.setItem(i, knop(i % 9 == 4 ? Material.LIME_STAINED_GLASS_PANE : Material.GRAY_STAINED_GLASS_PANE, Component.empty()));
        List<ItemStack> band = new ArrayList<>();
        for (int i = 0; i < STAPPEN + 9; i++) band.add(k.trek(ThreadLocalRandom.current().nextDouble()).item());
        band.set(STAPPEN + 4, s.wint.item());
        draaien.add(s);
        p.openInventory(s.inventory);
        stap(p, s, band, 0);
    }

    private void stap(Player p, Scherm s, List<ItemStack> band, int nr) {
        if (!draaien.contains(s)) return; // gesloten, dus al gegeven
        for (int i = 0; i < 9; i++) s.inventory.setItem(9 + i, band.get(nr + i));
        if (nr == STAPPEN) {
            Bukkit.getScheduler().runTaskLater(plugin, () -> { if (draaien.contains(s)) { klaar(p, s); p.closeInventory(); } }, 30);
            return;
        }
        p.playSound(p.getLocation(), Sound.UI_BUTTON_CLICK, 0.4f, 1.4f);
        // Steeds langzamer.
        Bukkit.getScheduler().runTaskLater(plugin, () -> stap(p, s, band, nr + 1), nr < 14 ? 2 : nr < 22 ? 4 : 8);
    }

    /** Geeft de prijs, precies een keer. Ook als iemand het menu sluit of de server verlaat. */
    private void klaar(Player p, Scherm s) {
        if (!draaien.remove(s)) return;
        geef(p, s.krat, s.wint);
        p.playSound(p.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.7f, 1.2f);
        double kans = s.krat.procent(s.wint);
        if (kans < plugin.getConfig().getDouble("omroep-onder", 3))
            Bukkit.broadcast(Component.text(p.getName() + " won ", NamedTextColor.GRAY).append(naam(s.wint)).append(Component.text(" uit de ", NamedTextColor.GRAY)).append(s.krat.titel()).append(Component.text("!", NamedTextColor.GRAY)));
    }

    private static Component naam(Prijs p) { return Component.text(p.item().getAmount() + "x ", NamedTextColor.WHITE).append(itemNaam(p.item())); }

    /** Voor in de log: aantal, soort, eigen naam en enchantments. */
    static String kort(ItemStack i) {
        ItemMeta m = i.getItemMeta();
        String s = i.getAmount() + "x " + i.getType().getKey().getKey();
        if (m == null) return s;
        if (m.hasDisplayName()) s += " \"" + PlainTextComponentSerializer.plainText().serialize(m.displayName()) + "\"";
        var e = m instanceof EnchantmentStorageMeta b ? b.getStoredEnchants() : m.getEnchants();
        return e.isEmpty() ? s : s + " (" + String.join(", ", e.entrySet().stream().map(x -> x.getKey().getKey().getKey() + " " + x.getValue()).sorted().toList()) + ")";
    }

    /** Een eigen naam, of anders de naam in de taal van de speler. */
    private static Component itemNaam(ItemStack i) {
        ItemMeta m = i.getItemMeta();
        if (m != null && m.hasDisplayName()) return m.displayName();
        return Component.translatable((i.getType().isBlock() ? "block" : "item") + ".minecraft." + i.getType().getKey().getKey());
    }

    private void geef(Player p, Krat k, Prijs pr) {
        if (!pr.commandos().isEmpty()) for (String c : pr.commandos()) Bukkit.dispatchCommand(Bukkit.getConsoleSender(), c.replace("{speler}", p.getName()));
        p.sendMessage(plugin.voor().append(Component.text("Je kreeg ", NamedTextColor.GRAY)).append(naam(pr)).append(Component.text(" uit de ", NamedTextColor.GRAY)).append(k.titel()));
        plugin.log(p.getName(), (k.kiezen() ? "koos " : "kreeg ") + kort(pr.item()) + " uit " + k.naam() + (pr.commandos().isEmpty() ? "" : " (via een command)"), false);
        if (pr.commandos().isEmpty()) plugin.leveringen().geef(p, pr.item(), k.naam());
    }

    void allesAfmaken() {
        for (Scherm s : List.copyOf(draaien)) for (var v : List.copyOf(s.inventory.getViewers())) if (v instanceof Player p) klaar(p, s);
    }

    @EventHandler
    public void sleept(InventoryDragEvent e) { if (e.getInventory().getHolder() instanceof Scherm) e.setCancelled(true); }

    @EventHandler
    public void sluit(InventoryCloseEvent e) { if (e.getInventory().getHolder() instanceof Scherm s && e.getPlayer() instanceof Player p) klaar(p, s); }

    @EventHandler
    public void klikt(InventoryClickEvent e) {
        if (!(e.getInventory().getHolder() instanceof Scherm s) || !(e.getWhoClicked() instanceof Player p)) return;
        e.setCancelled(true);
        int slot = e.getRawSlot();
        if (slot < 0 || slot >= s.inventory.getSize() || s.wint != null) return;
        // Een tick later, want tijdens een klik mag je geen ander menu openen.
        if (s.krat == null) { if (slot < s.kratten.size()) Bukkit.getScheduler().runTask(plugin, () -> inhoud(p, s.kratten.get(slot))); return; }
        if (!s.krat.kiezen()) {
            if (slot == s.inventory.getSize() - 5) Bukkit.getScheduler().runTask(plugin, () -> draai(p, s.krat));
            return;
        }
        if (slot >= s.krat.prijzen().size()) return;
        Prijs pr = s.krat.prijzen().get(slot);
        if (s.gekozen != slot) {
            s.gekozen = slot;
            plugin.zeg(p, "Klik nog een keer op hetzelfde item om het te kiezen.");
            return;
        }
        s.gekozen = -1;
        if (!plugin.opslag().neem(p.getUniqueId().toString(), s.krat.id())) { plugin.zeg(p, "Je hebt geen key voor de " + s.krat.naam() + "."); return; }
        geef(p, s.krat, pr);
        Bukkit.getScheduler().runTask(plugin, () -> p.closeInventory());
    }
}
