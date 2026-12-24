package nl.mcscripts.terugblik;

import nl.mcscripts.terugblik.VulCommand.Doos;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class VulCommandTest {
    private static List<Doos> lees(String s) { return VulCommand.lees(s, 10.5, 64, -3.5, 0, 0); }

    @Test void coordinaten() {
        assertEquals(List.of(new Doos(1, 2, 3, 4, 5, 6)), lees("/fill 4 5 6 1 2 3 stone"));
        assertEquals(List.of(new Doos(10, 63, -9, 15, 64, -4)), lees("/minecraft:fill ~ ~-1 ~ ~5 ~ ~-5 air replace"));
        assertEquals(125, lees("/fill 0 0 0 4 4 4 stone").getFirst().aantal());
        assertEquals(List.of(new Doos(10, 64, -4, 10, 64, -4)), lees("setblock ~ ~ ~ stone"));
    }

    @Test void kijkrichting() {
        // Yaw 0 kijkt naar +z, en links is dan +x.
        assertEquals(List.of(new Doos(10, 64, 1, 10, 64, 1)), lees("/setblock ^ ^ ^5 stone"));
        assertEquals(List.of(new Doos(12, 65, -4, 12, 65, -4)), lees("/setblock ^2 ^1 ^ stone"));
    }

    @Test void clone_() {
        assertEquals(List.of(new Doos(10, 10, 10, 12, 12, 12)), lees("/clone 0 0 0 2 2 2 10 10 10"));
        assertEquals(2, lees("/clone 0 0 0 2 2 2 10 10 10 replace move").size());
        assertTrue(lees("/clone from minecraft:the_nether 0 0 0 2 2 2 10 10 10").isEmpty());
    }

    @Test void anderCommandOfFout() {
        for (String s : List.of("/spawn", "/fill", "/fill a b c d e f stone", "/fill 1 2", "/", "/filler 1 2 3 4 5 6 stone")) assertTrue(lees(s).isEmpty(), s);
    }
}
