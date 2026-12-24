package nl.mcscripts.terugblik;

import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import nl.mcscripts.terugblik.Plan.Stapel;
import org.bukkit.block.Container;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.BlockStateMeta;
import org.bukkit.inventory.meta.BundleMeta;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

/** Items opslaan en vergelijken met al hun data: naam, bannerpatroon, inhoud, enzovoort. */
final class Items {
    private Items() {}

    static ItemStack[] kopie(ItemStack[] in) {
        ItemStack[] uit = new ItemStack[in.length];
        for (int i = 0; i < in.length; i++) uit[i] = in[i] == null || in[i].isEmpty() ? null : in[i].clone();
        return uit;
    }

    static byte[] naarBytes(ItemStack[] in) {
        ItemStack[] vol = new ItemStack[in.length];
        for (int i = 0; i < in.length; i++) vol[i] = in[i] == null ? ItemStack.empty() : in[i];
        return ItemStack.serializeItemsAsBytes(vol);
    }

    static ItemStack[] vanBytes(byte[] b) { return b == null ? new ItemStack[0] : kopie(ItemStack.deserializeItemsFromBytes(b)); }

    /** Stapels mogen groter zijn dan normaal, dus het aantal wordt verdeeld. */
    static byte[] stapelsNaarBytes(List<Stapel<ItemStack>> l) {
        List<ItemStack> uit = new ArrayList<>();
        for (Stapel<ItemStack> s : l) uit.addAll(verdeel(s.soort(), s.aantal()));
        return naarBytes(uit.toArray(ItemStack[]::new));
    }

    static List<Stapel<ItemStack>> stapelsVanBytes(byte[] b) { return Plan.samen(stapels(vanBytes(b)), Items::zelfde); }

    static List<ItemStack> verdeel(ItemStack soort, int aantal) {
        List<ItemStack> uit = new ArrayList<>();
        for (int rest = aantal; rest > 0; ) {
            int n = Math.min(rest, Math.max(1, soort.getMaxStackSize()));
            uit.add(soort.asQuantity(n));
            rest -= n;
        }
        return uit;
    }

    static boolean zelfde(ItemStack a, ItemStack b) { return a.isSimilar(b); }

    static boolean heeftInhoud(ItemStack i) {
        ItemMeta m = i.getItemMeta();
        if (m instanceof BundleMeta b) return b.hasItems();
        return m instanceof BlockStateMeta b && b.hasBlockState() && b.getBlockState() instanceof Container c && !c.getInventory().isEmpty();
    }

    static List<Stapel<ItemStack>> stapels(ItemStack[] in) {
        List<Stapel<ItemStack>> uit = new ArrayList<>();
        for (ItemStack i : in) if (i != null && !i.isEmpty()) uit.add(new Stapel<>(i, i.getAmount()));
        return uit;
    }

    /** Net zo lang als de kist, met null voor lege slots. */
    static List<Stapel<ItemStack>> slots(ItemStack[] in) {
        return Arrays.stream(in).map(i -> i == null ? null : new Stapel<>(i, i.getAmount())).collect(Collectors.toCollection(ArrayList::new));
    }

    static List<Stapel<ItemStack>> verschil(List<Stapel<ItemStack>> a, List<Stapel<ItemStack>> b) { return Plan.verschil(a, b, Items::zelfde); }

    static String naam(ItemStack i) {
        String s = i.getType().getKey().getKey();
        ItemMeta m = i.getItemMeta();
        if (m != null && m.hasDisplayName()) s += " \"" + schoon(PlainTextComponentSerializer.plainText().serialize(m.displayName())) + "\"";
        return s;
    }

    /** Haalt tekens weg waarmee een speler iemand op Discord kan taggen of de console kan verstoren. */
    static String schoon(String s) { return s.replaceAll("[`@\\p{Cntrl}]", ""); }

    static String lijst(List<Stapel<ItemStack>> l) {
        if (l.isEmpty()) return "niets";
        String s = l.stream().limit(15).map(x -> x.aantal() + "x " + naam(x.soort())).collect(Collectors.joining(", "));
        return l.size() > 15 ? s + " en nog " + (l.size() - 15) + " soorten" : s;
    }

    /** Zoekt ook in shulkerboxen en bundles. */
    static boolean bevat(ItemStack i, String tekst, int diepte) {
        if (i == null || i.isEmpty() || diepte > 4) return false;
        if (naam(i).toLowerCase(Locale.ROOT).contains(tekst)) return true;
        ItemMeta m = i.getItemMeta();
        if (m instanceof BundleMeta b) return b.getItems().stream().anyMatch(x -> bevat(x, tekst, diepte + 1));
        if (m instanceof BlockStateMeta b && b.hasBlockState() && b.getBlockState() instanceof Container c)
            return Arrays.stream(c.getInventory().getContents()).anyMatch(x -> bevat(x, tekst, diepte + 1));
        return false;
    }
}
