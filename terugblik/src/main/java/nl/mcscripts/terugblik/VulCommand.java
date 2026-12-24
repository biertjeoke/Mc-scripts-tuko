package nl.mcscripts.terugblik;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Leest welk gebied /fill, /setblock en /clone gaan veranderen. Staat los van Minecraft, zodat het te testen is. */
public final class VulCommand {
    public record Doos(int x1, int y1, int z1, int x2, int y2, int z2) {
        static Doos van(int[] a, int[] b) {
            return new Doos(Math.min(a[0], b[0]), Math.min(a[1], b[1]), Math.min(a[2], b[2]), Math.max(a[0], b[0]), Math.max(a[1], b[1]), Math.max(a[2], b[2]));
        }
        public long aantal() { return (long) (x2 - x1 + 1) * (y2 - y1 + 1) * (z2 - z1 + 1); }
    }

    private VulCommand() {}

    /** Geeft een lege lijst als het geen blokcommand is of als het niet te lezen is. */
    public static List<Doos> lees(String regel, double x, double y, double z, float yaw, float pitch) {
        String[] t = regel.trim().replaceFirst("^/", "").split("\\s+");
        String naam = t[0].toLowerCase(Locale.ROOT).replaceFirst("^minecraft:", "");
        double[] hier = {x, y, z};
        try {
            switch (naam) {
                case "setblock" -> { int[] a = plek(t, 1, hier, yaw, pitch); return List.of(Doos.van(a, a)); }
                case "fill" -> { return List.of(Doos.van(plek(t, 1, hier, yaw, pitch), plek(t, 4, hier, yaw, pitch))); }
                case "clone" -> {
                    // Met "from" of "to" gaat het om een andere wereld.
                    if (t[1].equals("from") || t[7].equals("to")) return List.of();
                    Doos bron = Doos.van(plek(t, 1, hier, yaw, pitch), plek(t, 4, hier, yaw, pitch));
                    int[] d = plek(t, 7, hier, yaw, pitch);
                    List<Doos> uit = new ArrayList<>();
                    uit.add(new Doos(d[0], d[1], d[2], d[0] + bron.x2() - bron.x1(), d[1] + bron.y2() - bron.y1(), d[2] + bron.z2() - bron.z1()));
                    if (t[t.length - 1].equals("move")) uit.add(bron);
                    return uit;
                }
                default -> { return List.of(); }
            }
        } catch (IllegalArgumentException | ArrayIndexOutOfBoundsException e) {
            return List.of();
        }
    }

    private static int[] plek(String[] t, int i, double[] hier, float yaw, float pitch) {
        double[] uit = new double[3];
        if (t[i].startsWith("^")) {
            double[] d = new double[3]; // links, omhoog, vooruit
            for (int k = 0; k < 3; k++) {
                if (!t[i + k].startsWith("^")) throw new IllegalArgumentException();
                d[k] = getal(t[i + k].substring(1));
            }
            double a = Math.toRadians(yaw + 90), b = Math.toRadians(-pitch), c = Math.toRadians(-pitch + 90);
            double[] voor = {Math.cos(a) * Math.cos(b), Math.sin(b), Math.sin(a) * Math.cos(b)};
            double[] op = {Math.cos(a) * Math.cos(c), Math.sin(c), Math.sin(a) * Math.cos(c)};
            double[] links = {-(voor[1] * op[2] - voor[2] * op[1]), -(voor[2] * op[0] - voor[0] * op[2]), -(voor[0] * op[1] - voor[1] * op[0])};
            for (int k = 0; k < 3; k++) uit[k] = hier[k] + links[k] * d[0] + op[k] * d[1] + voor[k] * d[2];
        } else {
            for (int k = 0; k < 3; k++) {
                String s = t[i + k];
                uit[k] = s.startsWith("~") ? hier[k] + getal(s.substring(1)) : Integer.parseInt(s);
            }
        }
        return new int[]{(int) Math.floor(uit[0]), (int) Math.floor(uit[1]), (int) Math.floor(uit[2])};
    }

    private static double getal(String s) { return s.isEmpty() ? 0 : Double.parseDouble(s); }
}
