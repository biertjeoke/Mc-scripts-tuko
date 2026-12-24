package nl.mcscripts.terugblik;

import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** Items zoeken, pakken en geven. Hier ontstaan nooit nieuwe items: alles wat gepakt is, wordt geteld. */
final class Zak {
    private Zak() {}

    static int tel(Inventory inv, ItemStack soort) {
        int n = 0;
        for (ItemStack i : inv.getContents()) if (i != null && !i.isEmpty() && Items.zelfde(i, soort)) n += i.getAmount();
        return n;
    }

    static int pak(Inventory inv, ItemStack soort, int max) {
        int rest = max;
        for (int i = 0; i < inv.getSize() && rest > 0; i++) {
            ItemStack x = inv.getItem(i);
            if (x == null || x.isEmpty() || !Items.zelfde(x, soort)) continue;
            int weg = Math.min(rest, x.getAmount()), over = x.getAmount() - weg;
            inv.setItem(i, over == 0 ? null : x.asQuantity(over));
            rest -= weg;
        }
        return max - rest;
    }

    static int pakVan(Player p, ItemStack soort, int max) {
        int n = pak(p.getInventory(), soort, max);
        return n + pak(p.getEnderChest(), soort, max - n);
    }

    private static Set<Item> grond(ItemStack soort, Player dader, Location plek, double straal) {
        Set<Item> uit = new LinkedHashSet<>();
        List<Entity> rond = new java.util.ArrayList<>(plek.getWorld().getNearbyEntities(plek, straal, straal, straal));
        if (dader != null) rond.addAll(dader.getWorld().getNearbyEntities(dader.getLocation(), straal, straal, straal));
        for (Entity e : rond) if (e instanceof Item i && i.isValid() && Items.zelfde(i.getItemStack(), soort)) uit.add(i);
        return uit;
    }

    /** Hoeveel er bij de dader, in zijn enderchest en op de grond ligt. dader mag null zijn. */
    static int beschikbaar(ItemStack soort, Player dader, Location plek, double straal) {
        int n = dader == null ? 0 : tel(dader.getInventory(), soort) + tel(dader.getEnderChest(), soort);
        for (Item i : grond(soort, dader, plek, straal)) n += i.getItemStack().getAmount();
        return n;
    }

    static int haal(ItemStack soort, int max, Player dader, Location plek, double straal) {
        int n = haalGrond(soort, max, dader, plek, straal);
        return n + (dader == null ? 0 : pakVan(dader, soort, max - n));
    }

    static int haalGrond(ItemStack soort, int max, Player dader, Location plek, double straal) {
        int rest = max;
        for (Item i : grond(soort, dader, plek, straal)) {
            if (rest == 0) break;
            int weg = Math.min(rest, i.getItemStack().getAmount()), over = i.getItemStack().getAmount() - weg;
            if (over == 0) i.remove(); else i.setItemStack(i.getItemStack().asQuantity(over));
            rest -= weg;
        }
        return max - rest;
    }

    /** Geeft wat past en vertelt hoeveel er niet paste. Er valt niets op de grond, want daar kan een ander het pakken. */
    static int geef(Player p, ItemStack soort, int n) {
        int over = 0;
        for (ItemStack deel : Items.verdeel(soort, n)) for (ItemStack rest : p.getInventory().addItem(deel).values()) over += rest.getAmount();
        return over;
    }

    /** Legt items in een kist. Wat niet past, komt ernaast te liggen. In een oven kiezen we geen slot, dus dan ook. */
    static void legIn(Inventory inv, Location plek, ItemStack soort, int n) {
        boolean kist = switch (inv.getType()) { case CHEST, BARREL, SHULKER_BOX, HOPPER, DROPPER, DISPENSER -> true; default -> false; };
        for (ItemStack deel : Items.verdeel(soort, n)) {
            if (kist) inv.addItem(deel).values().forEach(i -> plek.getWorld().dropItem(plek, i));
            else plek.getWorld().dropItem(plek, deel);
        }
    }
}
