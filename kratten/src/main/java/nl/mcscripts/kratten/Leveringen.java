package nl.mcscripts.kratten;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import nl.mcscripts.kratten.Opslag.Levering;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.List;

/** Wat niet in je inventory past, wacht hier op je. Er valt dus nooit een prijs op de grond. */
final class Leveringen implements Listener {
    private static final class Scherm implements InventoryHolder {
        Inventory inventory;
        List<Levering> lijst;
        @Override public Inventory getInventory() { return inventory; }
    }

    private static final int PER_SCHERM = 45, ALLES = 49;

    private final Kratten plugin;

    Leveringen(Kratten plugin) { this.plugin = plugin; }

    /** Geeft een item, of zet klaar wat niet past. */
    void geef(Player p, ItemStack item, String bron) {
        int over = p.getInventory().addItem(item.clone()).values().stream().mapToInt(ItemStack::getAmount).sum();
        if (over == 0) return;
        plugin.opslag().zetKlaar(p.getUniqueId().toString(), item.asQuantity(over), bron);
        plugin.log(p.getName(), "levering klaargezet: " + Menus.kort(item.asQuantity(over)) + " uit " + bron + ", want zijn inventory zat vol", false);
        meld(p);
    }

    /** Vertelt hoeveel er klaarstaat. Zegt niets als er niets is. */
    void meld(Player p) {
        int n = plugin.opslag().leveringen(p.getUniqueId().toString()).size();
        if (n == 0) return;
        p.sendMessage(plugin.voor().append(Component.text(n == 1 ? "Er staat 1 levering voor je klaar: " : "Er staan " + n + " leveringen voor je klaar: ", NamedTextColor.GRAY))
                .append(Component.text("/leveringen", NamedTextColor.AQUA).clickEvent(ClickEvent.runCommand("/leveringen"))));
    }

    void open(Player p) {
        Scherm s = new Scherm();
        s.lijst = plugin.opslag().leveringen(p.getUniqueId().toString());
        if (s.lijst.isEmpty()) { plugin.zeg(p, "Er staan geen leveringen voor je klaar."); return; }
        s.inventory = Bukkit.createInventory(s, 54, Component.text("Leveringen (" + s.lijst.size() + ")"));
        for (int i = 0; i < s.lijst.size() && i < PER_SCHERM; i++) {
            ItemStack it = s.lijst.get(i).item().clone();
            ItemMeta m = it.getItemMeta();
            List<Component> lore = m.hasLore() ? new ArrayList<>(m.lore()) : new ArrayList<>();
            lore.add(Menus.tekst("Uit: " + s.lijst.get(i).bron(), NamedTextColor.GRAY));
            lore.add(Menus.tekst("Klik om op te halen", NamedTextColor.GREEN));
            m.lore(lore);
            it.setItemMeta(m);
            s.inventory.setItem(i, it);
        }
        s.inventory.setItem(ALLES, Menus.knop(Material.HOPPER, Menus.tekst("Alles ophalen", NamedTextColor.GREEN), Menus.tekst("Voor zover het in je inventory past", NamedTextColor.GRAY)));
        p.openInventory(s.inventory);
    }

    /** Geeft false als er niets meer bij past. */
    private boolean haalOp(Player p, Levering l) {
        // Eerst uit de opslag, dan pas geven. Dubbel klikken levert dus niets extra op.
        if (!plugin.opslag().neemLevering(l.id())) return true;
        int over = p.getInventory().addItem(l.item().clone()).values().stream().mapToInt(ItemStack::getAmount).sum();
        if (over > 0) plugin.opslag().zetKlaar(p.getUniqueId().toString(), l.item().asQuantity(over), l.bron());
        if (over < l.item().getAmount()) plugin.log(p.getName(), "haalde levering op: " + Menus.kort(l.item().asQuantity(l.item().getAmount() - over)) + " uit " + l.bron(), false);
        return over == 0;
    }

    @EventHandler
    public void sleept(InventoryDragEvent e) { if (e.getInventory().getHolder() instanceof Scherm) e.setCancelled(true); }

    @EventHandler
    public void klikt(InventoryClickEvent e) {
        if (!(e.getInventory().getHolder() instanceof Scherm s) || !(e.getWhoClicked() instanceof Player p)) return;
        e.setCancelled(true);
        int slot = e.getRawSlot();
        List<Levering> wat = slot == ALLES ? s.lijst : slot >= 0 && slot < Math.min(PER_SCHERM, s.lijst.size()) ? List.of(s.lijst.get(slot)) : List.of();
        if (wat.isEmpty()) return;
        boolean paste = true;
        for (Levering l : wat) paste &= haalOp(p, l);
        if (!paste) plugin.zeg(p, "Niet alles past. Maak plek in je inventory en probeer het opnieuw.");
        // Een tick later, want tijdens een klik mag je geen ander menu openen.
        Bukkit.getScheduler().runTask(plugin, () -> { if (plugin.opslag().leveringen(p.getUniqueId().toString()).isEmpty()) p.closeInventory(); else open(p); });
    }
}
