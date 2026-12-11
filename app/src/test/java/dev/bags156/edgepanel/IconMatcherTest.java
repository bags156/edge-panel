package dev.bags156.edgepanel;

import org.junit.Test;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import static org.junit.Assert.*;

public class IconMatcherTest {
    private static final int ICON = 96;

    /** A made-up app icon: a colored disc with a few shapes on it, transparent outside the disc. */
    private static int[] icon(Random random) {
        int[] pixels = new int[ICON * ICON];
        int base = 0xff000000 | random.nextInt(0xffffff);
        int[][] shapes = new int[3][5];
        for (int[] s : shapes) {
            s[0] = random.nextInt(ICON); s[1] = random.nextInt(ICON); s[2] = 12 + random.nextInt(30); s[3] = 12 + random.nextInt(30);
            s[4] = 0xff000000 | random.nextInt(0xffffff);
        }
        for (int y = 0; y < ICON; y++) {
            for (int x = 0; x < ICON; x++) {
                double dx = x + 0.5 - ICON / 2.0, dy = y + 0.5 - ICON / 2.0;
                if (Math.hypot(dx, dy) > ICON / 2.0 - 1) continue;
                int color = base;
                for (int[] s : shapes) if (x >= s[0] - s[2] / 2 && x < s[0] + s[2] / 2 && y >= s[1] - s[3] / 2 && y < s[1] + s[3] / 2) color = s[4];
                pixels[y * ICON + x] = color;
            }
        }
        return pixels;
    }

    /** Draws an icon scaled to size × size at (left, top), blending its edges over what's there. */
    private static void draw(int[] screen, int width, int[] icon, int left, int top, int size) {
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                int sx0 = x * ICON / size, sx1 = Math.max(sx0 + 1, (x + 1) * ICON / size);
                int sy0 = y * ICON / size, sy1 = Math.max(sy0 + 1, (y + 1) * ICON / size);
                double r = 0, g = 0, b = 0, a = 0; int n = 0;
                for (int sy = sy0; sy < sy1; sy++) for (int sx = sx0; sx < sx1; sx++) {
                    int p = icon[sy * ICON + sx]; double alpha = (p >>> 24) / 255.0;
                    r += ((p >> 16) & 0xff) * alpha; g += ((p >> 8) & 0xff) * alpha; b += (p & 0xff) * alpha; a += alpha; n++;
                }
                a /= n;
                int i = (top + y) * width + left + x, under = screen[i];
                int or = (int) Math.round(r / n + ((under >> 16) & 0xff) * (1 - a));
                int og = (int) Math.round(g / n + ((under >> 8) & 0xff) * (1 - a));
                int ob = (int) Math.round(b / n + (under & 0xff) * (1 - a));
                screen[i] = 0xff000000 | (Math.min(255, or) << 16) | (Math.min(255, og) << 8) | Math.min(255, ob);
            }
        }
    }

    private static List<IconMatcher.Signature> signatures(List<int[]> icons) {
        List<IconMatcher.Signature> result = new ArrayList<>();
        for (int[] icon : icons) result.add(IconMatcher.sign(icon, ICON));
        return result;
    }

    private static int[] background(int width, int height, Random random) {
        int[] screen = new int[width * height];
        for (int i = 0; i < screen.length; i++) {
            int noise = random.nextInt(5);
            screen[i] = 0xff000000 | ((24 + noise) << 16) | ((26 + noise) << 8) | (30 + noise);
        }
        return screen;
    }

    @Test public void findsAGridOfIconsInReadingOrder() {
        Random random = new Random(7);
        List<int[]> installed = new ArrayList<>();
        for (int i = 0; i < 60; i++) installed.add(icon(random));
        int width = 360, height = 780;
        int[] screen = background(width, height, random);
        List<Integer> placed = Arrays.asList(41, 3, 17, 25, 8, 30, 1, 12, 59, 22, 47, 5);
        int size = 44;
        for (int i = 0; i < placed.size(); i++) {
            int left = 200 + (i % 3) * 52, top = 180 + (i / 3) * 78;
            draw(screen, width, installed.get(placed.get(i)), left, top, size);
            // A light label under each icon, like the app's name.
            for (int y = top + size + 8; y < top + size + 14; y++) for (int x = left + 4; x < left + size - 4; x++) screen[y * width + x] = 0xffd2d2d7;
        }
        List<IconMatcher.Match> found = IconMatcher.find(screen, width, height, signatures(installed));
        List<Integer> apps = new ArrayList<>();
        for (IconMatcher.Match m : found) apps.add(m.app);
        assertEquals(placed, apps);
    }

    @Test public void findsIconsAtOtherSizes() {
        Random random = new Random(11);
        List<int[]> installed = new ArrayList<>();
        for (int i = 0; i < 40; i++) installed.add(icon(random));
        for (int size : new int[] {26, 36, 58, 72}) {
            int width = 360, height = 640;
            int[] screen = background(width, height, random);
            List<Integer> placed = Arrays.asList(9, 33, 2, 18);
            for (int i = 0; i < placed.size(); i++) draw(screen, width, installed.get(placed.get(i)), 20 + i * (size + 20), 300, size);
            List<Integer> apps = new ArrayList<>();
            for (IconMatcher.Match m : IconMatcher.find(screen, width, height, signatures(installed))) apps.add(m.app);
            assertEquals("icons " + size + " px", placed, apps);
        }
    }

    @Test public void findsNothingOnAPlainScreen() {
        Random random = new Random(3);
        List<int[]> installed = new ArrayList<>();
        for (int i = 0; i < 40; i++) installed.add(icon(random));
        int[] screen = background(360, 780, random);
        assertTrue(IconMatcher.find(screen, 360, 780, signatures(installed)).isEmpty());
    }

    @Test public void onlyTheIconsThatAreThere() {
        Random random = new Random(5);
        List<int[]> installed = new ArrayList<>();
        for (int i = 0; i < 80; i++) installed.add(icon(random));
        int width = 360, height = 780;
        int[] screen = background(width, height, random);
        // Some text-like stripes and a photo-like noisy block that aren't icons.
        for (int y = 40; y < 60; y++) for (int x = 20; x < 300; x++) if ((x / 3) % 2 == 0) screen[y * width + x] = 0xffeeeeee;
        for (int y = 600; y < 700; y++) for (int x = 40; x < 320; x++) screen[y * width + x] = 0xff000000 | random.nextInt(0xffffff);
        draw(screen, width, installed.get(70), 150, 300, 48);
        draw(screen, width, installed.get(4), 150, 380, 48);
        List<Integer> apps = new ArrayList<>();
        for (IconMatcher.Match m : IconMatcher.find(screen, width, height, signatures(installed))) apps.add(m.app);
        assertEquals(Arrays.asList(70, 4), apps);
    }

    @Test public void findsIconsInAFullSizeScreenshotAfterShrinking() {
        Random random = new Random(21);
        List<int[]> installed = new ArrayList<>();
        for (int i = 0; i < 50; i++) installed.add(icon(random));
        int width = 1080, height = 2400;
        int[] screen = background(width, height, random);
        List<Integer> placed = Arrays.asList(7, 44, 19, 2, 31, 12);
        for (int i = 0; i < placed.size(); i++) draw(screen, width, installed.get(placed.get(i)), 620 + (i % 3) * 140, 800 + (i / 3) * 210, 132);
        int[] small = IconMatcher.shrink(screen, width, height, IconMatcher.WORK_WIDTH);
        int smallHeight = IconMatcher.shrunkHeight(width, height, IconMatcher.WORK_WIDTH);
        assertEquals(800, smallHeight);
        assertEquals(IconMatcher.WORK_WIDTH * smallHeight, small.length);
        List<Integer> apps = new ArrayList<>();
        for (IconMatcher.Match m : IconMatcher.find(small, IconMatcher.WORK_WIDTH, smallHeight, signatures(installed))) apps.add(m.app);
        assertEquals(placed, apps);
    }

    /** Many real icons are a white circle with a small logo in the middle; only the logo tells them apart. */
    private static int[] whiteIcon(Random random) {
        int[] pixels = new int[ICON * ICON];
        int color = 0xff000000 | random.nextInt(0xffffff);
        int w = 14 + random.nextInt(22), h = 14 + random.nextInt(22), cx = 34 + random.nextInt(28), cy = 34 + random.nextInt(28);
        for (int y = 0; y < ICON; y++) {
            for (int x = 0; x < ICON; x++) {
                if (Math.hypot(x + 0.5 - ICON / 2.0, y + 0.5 - ICON / 2.0) > ICON / 2.0 - 1) continue;
                boolean logo = Math.abs(x - cx) < w / 2 && Math.abs(y - cy) < h / 2;
                pixels[y * ICON + x] = logo ? color : 0xfff8f9fa;
            }
        }
        return pixels;
    }

    @Test public void tellsApartWhiteIconsByTheirLogos() {
        Random random = new Random(13);
        List<int[]> installed = new ArrayList<>();
        for (int i = 0; i < 40; i++) installed.add(whiteIcon(random));
        int width = 360, height = 780;
        int[] screen = new int[width * height];
        java.util.Arrays.fill(screen, 0xff000000);
        List<Integer> placed = Arrays.asList(5, 22, 13, 37, 0, 29, 8, 16, 33);
        for (int i = 0; i < placed.size(); i++) draw(screen, width, installed.get(placed.get(i)), 140 + (i % 3) * 70, 190 + (i / 3) * 78, 45);
        List<Integer> apps = new ArrayList<>();
        for (IconMatcher.Match m : IconMatcher.find(screen, width, height, signatures(installed))) apps.add(m.app);
        assertEquals(placed, apps);
    }

    @Test public void matchesAScreenshotTakenUnderADimmedOverlay() {
        Random random = new Random(17);
        List<int[]> installed = new ArrayList<>();
        for (int i = 0; i < 30; i++) installed.add(i % 2 == 0 ? whiteIcon(random) : icon(random));
        int width = 360, height = 780;
        int[] screen = new int[width * height];
        java.util.Arrays.fill(screen, 0xff000000);
        List<Integer> placed = Arrays.asList(4, 11, 26, 7, 18, 1);
        for (int i = 0; i < placed.size(); i++) draw(screen, width, installed.get(placed.get(i)), 140 + (i % 3) * 70, 190 + (i / 3) * 78, 45);
        // 13% darker, as under a light black overlay.
        for (int i = 0; i < screen.length; i++) {
            int p = screen[i];
            screen[i] = 0xff000000 | (((p >> 16) & 0xff) * 87 / 100) << 16 | (((p >> 8) & 0xff) * 87 / 100) << 8 | (p & 0xff) * 87 / 100;
        }
        List<Integer> apps = new ArrayList<>();
        for (IconMatcher.Match m : IconMatcher.find(screen, width, height, signatures(installed))) apps.add(m.app);
        assertEquals(placed, apps);
    }
}
