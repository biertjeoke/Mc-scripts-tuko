package nl.mcscripts.kratten;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.EnchantmentStorageMeta;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Een krat uit config.yml. */
record Krat(String id, String naam, NamedTextColor kleur, Material icoon, boolean kiezen, boolean teKoop, List<Prijs> prijzen) {
    record Prijs(ItemStack item, double kans, List<String> commandos) {}

    /** Gooit een IllegalArgumentException met uitleg als er iets niet klopt. */
    static Krat lees(String id, ConfigurationSection c) {
        NamedTextColor kleur = NamedTextColor.NAMES.value(c.getString("kleur", "white").toLowerCase(Locale.ROOT));
        if (kleur == null) throw new IllegalArgumentException("onbekende kleur " + c.getString("kleur"));
        boolean kiezen = c.getBoolean("kiezen"), teKoop = c.getBoolean("te-koop");
        // Betalen voor een verrassing is een lootbox. Dat willen we op een server met kinderen niet.
        if (teKoop && !kiezen) throw new IllegalArgumentException("te-koop werkt alleen samen met kiezen: true");
        List<Prijs> prijzen = new ArrayList<>();
        for (Map<?, ?> m : c.getMapList("prijzen")) prijzen.add(prijs(m, kiezen));
        if (prijzen.isEmpty() || prijzen.size() > 45) throw new IllegalArgumentException("een krat heeft 1 tot en met 45 prijzen nodig");
        return new Krat(id, c.getString("naam", id), kleur, materiaal(c.getString("icoon", "CHEST")), kiezen, teKoop, List.copyOf(prijzen));
    }

    private static Material materiaal(String s) {
        Material m = Material.matchMaterial(s);
        if (m == null || !m.isItem() || m.isAir()) throw new IllegalArgumentException("onbekend item " + s);
        return m;
    }

    private static Prijs prijs(Map<?, ?> m, boolean kiezen) {
        ItemStack i = new ItemStack(materiaal(String.valueOf(m.get("item"))));
        int aantal = m.get("aantal") instanceof Number n ? n.intValue() : 1;
        if (aantal < 1 || aantal > i.getMaxStackSize()) throw new IllegalArgumentException("van " + i.getType() + " passen er maximaal " + i.getMaxStackSize() + " in een prijs");
        i.setAmount(aantal);
        ItemMeta meta = i.getItemMeta();
        if (m.get("naam") instanceof String s) meta.displayName(Component.text(s, NamedTextColor.AQUA).decoration(TextDecoration.ITALIC, false));
        if (m.get("enchants") instanceof Map<?, ?> e) for (var x : e.entrySet()) {
            Enchantment soort = Registry.ENCHANTMENT.get(NamespacedKey.minecraft(x.getKey().toString().toLowerCase(Locale.ROOT)));
            if (soort == null) throw new IllegalArgumentException("onbekende enchantment " + x.getKey());
            int level = ((Number) x.getValue()).intValue();
            if (meta instanceof EnchantmentStorageMeta b) b.addStoredEnchant(soort, level, true); else meta.addEnchant(soort, level, true);
        }
        i.setItemMeta(meta);
        double kans = m.get("kans") instanceof Number n ? n.doubleValue() : 1;
        if (!kiezen && !(kans > 0)) throw new IllegalArgumentException("de kans op " + i.getType() + " moet hoger dan 0 zijn");
        Object c = m.get("commando");
        return new Prijs(i, kans, c == null ? List.of() : c instanceof List<?> l ? l.stream().map(String::valueOf).toList() : List.of(c.toString()));
    }

    double procent(Prijs p) { return 100 * p.kans() / prijzen.stream().mapToDouble(Prijs::kans).sum(); }

    /** toeval ligt tussen 0 en 1. */
    Prijs trek(double toeval) {
        double rest = toeval * prijzen.stream().mapToDouble(Prijs::kans).sum();
        for (Prijs p : prijzen) if ((rest -= p.kans()) < 0) return p;
        return prijzen.getLast();
    }

    Component titel() { return Component.text(naam, kleur).decoration(TextDecoration.ITALIC, false); }
}
