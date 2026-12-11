package dev.bags156.edgepanel;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Finds installed apps' icons in a screenshot, on the phone, without any network or library.
 *
 * Each icon is summarized as the average color and the amount of detail in each cell of a 6×6
 * grid (cells the icon doesn't cover are ignored). The screenshot is scanned at a range of icon
 * sizes using summed-area tables, so every candidate square costs the same no matter how big it is.
 * Promising spots are then lined up pixel by pixel, and close, unambiguous matches are kept, one
 * per app and one per spot, in reading order (top to bottom, left to right).
 *
 * Plain Java on ARGB pixel arrays so it can be tested off the phone.
 */
final class IconMatcher {
    static final int GRID = 6;
    /** A finer grid that tells apart icons sharing a background (white circles with different logos). */
    static final int FINE = 16;
    /** Screenshots are scaled to this width first; icons are then roughly 20–80 pixels. */
    static final int WORK_WIDTH = 360;
    private static final int MIN_SIZE = 18, MAX_SIZE = 84;
    private static final double SCALE_STEP = 1.09;
    /** Average color difference (0–255 per channel) on the coarse grid for a spot worth a closer look. */
    static final double ACCEPT = 26;
    /** Average color difference on the fine grid accepted as the same icon. */
    static final double ACCEPT_FINE = 24;
    /** Added distance per unit of brightness fitted: 12% darker adds about 4. */
    private static final double DIM_COST = 32;

    /** An icon's summary: per cell, the average red, green and blue, and how much of the cell the icon covers. */
    static final class Signature {
        final float[] rgb = new float[GRID * GRID * 3];
        final float[] spread = new float[GRID * GRID];
        final float[] weight = new float[GRID * GRID];
        final float[] fine = new float[FINE * FINE * 3];
        final float[] fineWeight = new float[FINE * FINE];
        final float meanR, meanG, meanB;
        /** The cells the icon covers, one bit each, and their average brightness (red + green + blue). */
        final long mask;
        final float light, totalWeight;

        Signature(float[] rgb, float[] spread, float[] weight) {
            System.arraycopy(rgb, 0, this.rgb, 0, rgb.length);
            System.arraycopy(spread, 0, this.spread, 0, spread.length);
            System.arraycopy(weight, 0, this.weight, 0, weight.length);
            double r = 0, g = 0, b = 0, w = 0;
            long cells = 0;
            for (int i = 0; i < weight.length; i++) {
                r += rgb[i * 3] * weight[i]; g += rgb[i * 3 + 1] * weight[i]; b += rgb[i * 3 + 2] * weight[i]; w += weight[i];
                if (weight[i] > 0) cells |= 1L << i;
            }
            meanR = (float) (w == 0 ? 0 : r / w); meanG = (float) (w == 0 ? 0 : g / w); meanB = (float) (w == 0 ? 0 : b / w);
            mask = cells;
            light = (float) light(rgb, 3, cells);
            totalWeight = (float) w;
        }
    }

    /** Average red + green + blue over the cells in the mask, for values stored {@code stride} per cell. */
    static double light(float[] cells, int stride, long mask) {
        double total = 0;
        int count = 0;
        for (int i = 0; i < GRID * GRID; i++) {
            if ((mask & (1L << i)) == 0) continue;
            total += cells[i * stride] + cells[i * stride + 1] + cells[i * stride + 2];
            count++;
        }
        return count == 0 ? 0 : total / count;
    }

    static final class Match {
        final int app, x, y, size;
        final double distance;
        Match(int app, int x, int y, int size, double distance) {
            this.app = app; this.x = x; this.y = y; this.size = size; this.distance = distance;
        }
    }

    /** Summarizes an icon drawn on a transparent square (ARGB, size × size). */
    static Signature sign(int[] argb, int size) {
        float[] rgb = new float[GRID * GRID * 3];
        float[] spread = new float[GRID * GRID];
        float[] weight = new float[GRID * GRID];
        for (int cy = 0; cy < GRID; cy++) {
            for (int cx = 0; cx < GRID; cx++) {
                int x0 = cx * size / GRID, x1 = (cx + 1) * size / GRID, y0 = cy * size / GRID, y1 = (cy + 1) * size / GRID;
                double r = 0, g = 0, b = 0, a = 0, l = 0, l2 = 0;
                for (int y = y0; y < y1; y++) {
                    for (int x = x0; x < x1; x++) {
                        int p = argb[y * size + x];
                        double alpha = (p >>> 24) / 255.0;
                        int pr = (p >> 16) & 0xff, pg = (p >> 8) & 0xff, pb = p & 0xff;
                        double lum = (pr * 3 + pg * 6 + pb) / 10;
                        r += pr * alpha; g += pg * alpha; b += pb * alpha; a += alpha; l += lum * alpha; l2 += lum * lum * alpha;
                    }
                }
                int cell = cy * GRID + cx, area = Math.max(1, (x1 - x0) * (y1 - y0));
                float cover = (float) (a / area);
                // Mostly transparent cells show whatever is behind the icon, so they don't count.
                weight[cell] = cover < 0.85f ? 0 : cover;
                if (a > 0) {
                    rgb[cell * 3] = (float) (r / a); rgb[cell * 3 + 1] = (float) (g / a); rgb[cell * 3 + 2] = (float) (b / a);
                    spread[cell] = (float) Math.sqrt(Math.max(0, l2 / a - (l / a) * (l / a)));
                }
            }
        }
        Signature signature = new Signature(rgb, spread, weight);
        for (int cy = 0; cy < FINE; cy++) {
            for (int cx = 0; cx < FINE; cx++) {
                int x0 = cx * size / FINE, x1 = (cx + 1) * size / FINE, y0 = cy * size / FINE, y1 = (cy + 1) * size / FINE;
                double r = 0, g = 0, b = 0, a = 0;
                for (int y = y0; y < y1; y++) {
                    for (int x = x0; x < x1; x++) {
                        int p = argb[y * size + x];
                        double alpha = (p >>> 24) / 255.0;
                        r += ((p >> 16) & 0xff) * alpha; g += ((p >> 8) & 0xff) * alpha; b += (p & 0xff) * alpha; a += alpha;
                    }
                }
                int cell = cy * FINE + cx;
                float cover = (float) (a / Math.max(1, (x1 - x0) * (y1 - y0)));
                signature.fineWeight[cell] = cover < 0.9f ? 0 : 1;
                if (a > 0) {
                    signature.fine[cell * 3] = (float) (r / a); signature.fine[cell * 3 + 1] = (float) (g / a); signature.fine[cell * 3 + 2] = (float) (b / a);
                }
            }
        }
        return signature;
    }

    /** Summed-area tables of a picture, so any square's average color is four lookups. */
    private static final class Table {
        final int width, height;
        final int[] r, g, b;
        final long[] lum2, lum, color2;
        Table(int[] argb, int width, int height) {
            this.width = width; this.height = height;
            int stride = width + 1;
            r = new int[stride * (height + 1)]; g = new int[r.length]; b = new int[r.length];
            lum = new long[r.length]; lum2 = new long[r.length]; color2 = new long[r.length];
            for (int y = 0; y < height; y++) {
                int rr = 0, gg = 0, bb = 0; long ll = 0, l2 = 0, c2 = 0;
                for (int x = 0; x < width; x++) {
                    int p = argb[y * width + x];
                    int pr = (p >> 16) & 0xff, pg = (p >> 8) & 0xff, pb = p & 0xff;
                    int l = (pr * 3 + pg * 6 + pb) / 10;
                    rr += pr; gg += pg; bb += pb; ll += l; l2 += (long) l * l; c2 += (long) pr * pr + (long) pg * pg + (long) pb * pb;
                    int i = (y + 1) * stride + x + 1, above = y * stride + x + 1;
                    r[i] = r[above] + rr; g[i] = g[above] + gg; b[i] = b[above] + bb; lum[i] = lum[above] + ll; lum2[i] = lum2[above] + l2;
                    color2[i] = color2[above] + c2;
                }
            }
        }
        int sum(int[] t, int x0, int y0, int x1, int y1) {
            int s = width + 1;
            return t[y1 * s + x1] - t[y0 * s + x1] - t[y1 * s + x0] + t[y0 * s + x0];
        }
        long sum(long[] t, int x0, int y0, int x1, int y1) {
            int s = width + 1;
            return t[y1 * s + x1] - t[y0 * s + x1] - t[y1 * s + x0] + t[y0 * s + x0];
        }
    }

    /**
     * Finds the given icons in a screenshot. The screenshot should already be scaled to about
     * {@link #WORK_WIDTH} pixels wide. Returns the matched icon indexes in reading order.
     */
    static List<Match> find(int[] argb, int width, int height, List<Signature> icons) {
        List<Match> coarse = new ArrayList<>();
        if (icons.isEmpty() || width < MIN_SIZE || height < MIN_SIZE) return coarse;
        Table table = new Table(argb, width, height);
        float[] window = new float[GRID * GRID * 4];
        // Icons come in a few shapes (circle, rounded square, full square); each window's brightness
        // is worked out once per shape rather than once per icon.
        List<Long> shapes = new ArrayList<>();
        int[] shapeOf = new int[icons.size()];
        for (int i = 0; i < icons.size(); i++) {
            int at = shapes.indexOf(icons.get(i).mask);
            if (at < 0) { at = shapes.size(); shapes.add(icons.get(i).mask); }
            shapeOf[i] = at;
        }
        double[] shapeLight = new double[shapes.size()];
        for (double scale = MIN_SIZE; scale <= MAX_SIZE && scale <= Math.min(width, height); scale *= SCALE_STEP) {
            int size = (int) Math.round(scale);
            int step = Math.max(1, size / 7);
            for (int y = 0; y + size <= height; y += step) {
                for (int x = 0; x + size <= width; x += step) {
                    // Skip flat areas (backgrounds, blank space): an icon always has some variation in color.
                    double n = (double) size * size;
                    double mr0 = table.sum(table.r, x, y, x + size, y + size) / n, mg0 = table.sum(table.g, x, y, x + size, y + size) / n;
                    double mb0 = table.sum(table.b, x, y, x + size, y + size) / n;
                    double variance = table.sum(table.color2, x, y, x + size, y + size) / n - (mr0 * mr0 + mg0 * mg0 + mb0 * mb0);
                    if (variance < 300) continue;
                    describe(table, x, y, size, window);
                    int best = -1, next = -1, third = -1;
                    double bestDistance = Double.MAX_VALUE, nextDistance = Double.MAX_VALUE, thirdDistance = Double.MAX_VALUE;
                    float mr = 0, mg = 0, mb = 0;
                    for (int i = 0; i < GRID * GRID; i++) { mr += window[i * 4]; mg += window[i * 4 + 1]; mb += window[i * 4 + 2]; }
                    mr /= GRID * GRID; mg /= GRID * GRID; mb /= GRID * GRID;
                    for (int k = 0; k < shapeLight.length; k++) shapeLight[k] = light(window, 4, shapes.get(k));
                    for (int i = 0; i < icons.size(); i++) {
                        Signature icon = icons.get(i);
                        // Cheap first look: the overall color must be close before comparing cell by cell.
                        double g = gain(icon.light, shapeLight[shapeOf[i]]);
                        if (Math.abs(icon.meanR * g - mr) + Math.abs(icon.meanG * g - mg) + Math.abs(icon.meanB * g - mb) > 150) continue;
                        double d = distance(icon, window, thirdDistance, shapeLight[shapeOf[i]]);
                        if (d < bestDistance) {
                            third = next; thirdDistance = nextDistance; next = best; nextDistance = bestDistance; best = i; bestDistance = d;
                        } else if (d < nextDistance) {
                            third = next; thirdDistance = nextDistance; next = i; nextDistance = d;
                        } else if (d < thirdDistance) {
                            third = i; thirdDistance = d;
                        }
                    }
                    // A loose first pass: the scan's spots can sit a few pixels off the real icon, and icons
                    // that share a background look alike here, so the closest three all get a closer look.
                    double loose = ACCEPT * 1.8;
                    if (best >= 0 && bestDistance <= loose) coarse.add(new Match(best, x, y, size, bestDistance));
                    if (next >= 0 && nextDistance <= loose) coarse.add(new Match(next, x, y, size, nextDistance));
                    if (third >= 0 && thirdDistance <= loose) coarse.add(new Match(third, x, y, size, thirdDistance));
                }
            }
        }
        // Line up the most promising spots for each app, then keep only close, unambiguous matches.
        coarse.sort(Comparator.comparingDouble(m -> m.distance));
        List<Match> promising = new ArrayList<>();
        List<Double> bestFit = new ArrayList<>();
        int[] perApp = new int[icons.size()];
        for (Match m : coarse) {
            int same = overlapping(m, promising);
            if (same >= 0) {
                // A plain icon also matches a smaller square inside itself. When the fit is nearly as
                // good as the best one here, the bigger square is the whole icon.
                if (m.size > promising.get(same).size && m.distance <= bestFit.get(same) + 4) promising.set(same, m);
                continue;
            }
            if (perApp[m.app] >= 4 || promising.size() >= 800) continue;
            perApp[m.app]++;
            promising.add(m);
            bestFit.add(m.distance);
        }
        List<Match> refined = new ArrayList<>();
        float[] fine = new float[FINE * FINE * 3];
        for (Match m : promising) {
            Match lined = refine(table, icons.get(m.app), m, window);
            if (lined.distance > ACCEPT) continue;
            // The fine grid decides: this app's icon must fit clearly better than any other close one.
            // Line up on the fine grid too: a pixel or two either way, and a pixel bigger or smaller.
            double own = Double.MAX_VALUE;
            int bx = lined.x, by = lined.y, bs = lined.size;
            for (int size = lined.size - 2; size <= lined.size + 2; size++) {
                for (int dy = -2; dy <= 2; dy++) {
                    for (int dx = -2; dx <= 2; dx++) {
                        int x = lined.x + dx, y = lined.y + dy;
                        if (size < 8 || x < 0 || y < 0 || x + size > width || y + size > height) continue;
                        describeFine(table, x, y, size, fine);
                        double d = fineDistance(icons.get(m.app), fine);
                        if (d < own) { own = d; bx = x; by = y; bs = size; }
                    }
                }
            }
            if (own > ACCEPT_FINE) continue;
            lined = new Match(m.app, bx, by, bs, lined.distance);
            describeFine(table, bx, by, bs, fine);
            describe(table, lined.x, lined.y, lined.size, window);
            double second = Double.MAX_VALUE;
            for (int i = 0; i < icons.size(); i++) {
                if (i == m.app || distance(icons.get(i), window, lined.distance * 3 + 20) == Double.MAX_VALUE) continue;
                second = Math.min(second, fineDistance(icons.get(i), fine));
            }
            if (second == Double.MAX_VALUE || own <= second * 0.8) refined.add(new Match(m.app, lined.x, lined.y, lined.size, own));
        }
        return choose(refined);
    }

    /** For diagnosis: each icon's closest fit anywhere in the picture, with no other checks. */
    static double[] closest(int[] argb, int width, int height, List<Signature> icons) {
        double[] best = new double[icons.size()];
        java.util.Arrays.fill(best, Double.MAX_VALUE);
        Table table = new Table(argb, width, height);
        float[] window = new float[GRID * GRID * 4];
        for (double scale = MIN_SIZE; scale <= MAX_SIZE && scale <= Math.min(width, height); scale *= SCALE_STEP) {
            int size = (int) Math.round(scale), step = Math.max(1, size / 7);
            for (int y = 0; y + size <= height; y += step) {
                for (int x = 0; x + size <= width; x += step) {
                    describe(table, x, y, size, window);
                    for (int i = 0; i < icons.size(); i++) best[i] = Math.min(best[i], distance(icons.get(i), window, best[i]));
                }
            }
        }
        return best;
    }

    /** The index of an earlier spot for the same app that overlaps this one, or -1. */
    private static int overlapping(Match m, List<Match> others) {
        for (int i = 0; i < others.size(); i++) {
            Match o = others.get(i);
            if (o.app != m.app) continue;
            int dx = Math.abs((m.x + m.size / 2) - (o.x + o.size / 2)), dy = Math.abs((m.y + m.size / 2) - (o.y + o.size / 2));
            if (dx < Math.max(m.size, o.size) / 2 && dy < Math.max(m.size, o.size) / 2) return i;
        }
        return -1;
    }

    /** Tries nearby positions and sizes, one pixel at a time, for the closest fit to this app's icon. */
    private static Match refine(Table table, Signature icon, Match start, float[] window) {
        Match best = start;
        int reach = Math.max(2, start.size / 7);
        for (int size = Math.max(MIN_SIZE - 2, (int) (start.size * 0.93)); size <= Math.round(start.size * 1.07); size++) {
            for (int y = Math.max(0, start.y - reach); y <= start.y + reach && y + size <= table.height; y++) {
                for (int x = Math.max(0, start.x - reach); x <= start.x + reach && x + size <= table.width; x++) {
                    describe(table, x, y, size, window);
                    double d = distance(icon, window, best.distance);
                    if (d < best.distance) best = new Match(start.app, x, y, size, d);
                }
            }
        }
        return best;
    }

    private static void describeFine(Table table, int x, int y, int size, float[] out) {
        for (int cy = 0; cy < FINE; cy++) {
            int y0 = y + cy * size / FINE, y1 = Math.max(y0 + 1, y + (cy + 1) * size / FINE);
            for (int cx = 0; cx < FINE; cx++) {
                int x0 = x + cx * size / FINE, x1 = Math.max(x0 + 1, x + (cx + 1) * size / FINE);
                int area = (x1 - x0) * (y1 - y0), cell = (cy * FINE + cx) * 3;
                out[cell] = table.sum(table.r, x0, y0, x1, y1) / (float) area;
                out[cell + 1] = table.sum(table.g, x0, y0, x1, y1) / (float) area;
                out[cell + 2] = table.sum(table.b, x0, y0, x1, y1) / (float) area;
            }
        }
    }

    /** Average color difference per channel over the cells the icon fully covers, on the fine grid. */
    static double fineDistance(Signature icon, float[] fine) {
        double iconLight = 0, windowLight = 0, weights = 0;
        for (int i = 0; i < FINE * FINE; i++) {
            if (icon.fineWeight[i] == 0) continue;
            iconLight += icon.fine[i * 3] + icon.fine[i * 3 + 1] + icon.fine[i * 3 + 2];
            windowLight += fine[i * 3] + fine[i * 3 + 1] + fine[i * 3 + 2];
            weights++;
        }
        if (weights == 0) return Double.MAX_VALUE;
        double g = gain(iconLight / weights, windowLight / weights), total = 0;
        for (int i = 0; i < FINE * FINE; i++) {
            if (icon.fineWeight[i] == 0) continue;
            total += Math.abs(icon.fine[i * 3] * g - fine[i * 3]) + Math.abs(icon.fine[i * 3 + 1] * g - fine[i * 3 + 1])
                    + Math.abs(icon.fine[i * 3 + 2] * g - fine[i * 3 + 2]);
        }
        return total / weights / 3 + DIM_COST * Math.abs(1 - g);
    }

    /** Each cell's average red, green, blue and its detail (spread of brightness), four values per cell. */
    private static void describe(Table table, int x, int y, int size, float[] out) {
        for (int cy = 0; cy < GRID; cy++) {
            int y0 = y + cy * size / GRID, y1 = y + (cy + 1) * size / GRID;
            for (int cx = 0; cx < GRID; cx++) {
                int x0 = x + cx * size / GRID, x1 = x + (cx + 1) * size / GRID;
                int area = Math.max(1, (x1 - x0) * (y1 - y0)), cell = (cy * GRID + cx) * 4;
                out[cell] = table.sum(table.r, x0, y0, x1, y1) / (float) area;
                out[cell + 1] = table.sum(table.g, x0, y0, x1, y1) / (float) area;
                out[cell + 2] = table.sum(table.b, x0, y0, x1, y1) / (float) area;
                double l = table.sum(table.lum, x0, y0, x1, y1) / (double) area, l2 = table.sum(table.lum2, x0, y0, x1, y1) / (double) area;
                out[cell + 3] = (float) Math.sqrt(Math.max(0, l2 - l * l));
            }
        }
    }

    /**
     * How much darker (or brighter) the picture is than the icon, from their average brightness,
     * so a screenshot taken under a dimmed overlay or a lower brightness still matches. Kept to a
     * modest range so a dark icon can't pass for a bright one.
     */
    private static double gain(double icon, double window) {
        if (icon < 8) return 1;
        return Math.max(0.8, Math.min(1.06, window / icon));
    }

    /**
     * Weighted average difference per cell: color (0–255 per channel) plus half the difference in
     * detail, so a smooth icon doesn't match a busy photo of the same average color. Gives up early
     * once it can't beat the limit.
     */
    static double distance(Signature icon, float[] window, double limit) {
        return distance(icon, window, limit, light(window, 4, icon.mask));
    }

    /** As above, with the window's average brightness over the icon's cells already worked out. */
    static double distance(Signature icon, float[] window, double limit, double windowLight) {
        double g = gain(icon.light, windowLight);
        if (icon.totalWeight == 0) return Double.MAX_VALUE;
        // Fitting the brightness costs a little, so a darker look-alike doesn't win over a true match.
        double total = DIM_COST * Math.abs(1 - g) * icon.totalWeight, weights = 0;
        double stopAt = limit == Double.MAX_VALUE ? Double.MAX_VALUE : limit * icon.totalWeight;
        if (total > stopAt) return Double.MAX_VALUE;
        for (int i = 0; i < GRID * GRID; i++) {
            float w = icon.weight[i];
            if (w == 0) continue;
            double color = (Math.abs(icon.rgb[i * 3] * g - window[i * 4]) + Math.abs(icon.rgb[i * 3 + 1] * g - window[i * 4 + 1])
                    + Math.abs(icon.rgb[i * 3 + 2] * g - window[i * 4 + 2])) / 3;
            total += w * (color + 0.5 * Math.abs(icon.spread[i] * g - window[i * 4 + 3]));
            weights += w;
            if (total > stopAt) return Double.MAX_VALUE;
        }
        return total / weights;
    }

    /**
     * From all close matches, keeps the best one per app and per spot, drops ones whose size is far
     * from the others (icons in one screenshot are almost always the same size), and sorts them in
     * reading order.
     */
    static List<Match> choose(List<Match> candidates) {
        candidates.sort(Comparator.comparingDouble(m -> m.distance));
        List<Match> kept = new ArrayList<>();
        boolean[] used = new boolean[candidates.stream().mapToInt(m -> m.app).max().orElse(-1) + 1];
        for (Match m : candidates) {
            if (used[m.app]) continue;
            boolean overlaps = false;
            for (Match k : kept) {
                int dx = Math.abs((m.x + m.size / 2) - (k.x + k.size / 2)), dy = Math.abs((m.y + m.size / 2) - (k.y + k.size / 2));
                if (dx < (m.size + k.size) * 0.4 && dy < (m.size + k.size) * 0.4) { overlaps = true; break; }
            }
            if (overlaps) continue;
            used[m.app] = true;
            kept.add(m);
        }
        if (kept.size() >= 3) {
            List<Integer> sizes = new ArrayList<>();
            for (Match k : kept) sizes.add(k.size);
            sizes.sort(null);
            int median = sizes.get(sizes.size() / 2);
            kept.removeIf(k -> k.size < median * 0.75 || k.size > median * 1.33);
        }
        // Reading order: rows first (icons within half an icon of each other are one row), then left to right.
        kept.sort((a, b) -> {
            int rowGap = Math.abs((a.y + a.size / 2) - (b.y + b.size / 2));
            if (rowGap > Math.min(a.size, b.size) / 2) return Integer.compare(a.y, b.y);
            return Integer.compare(a.x, b.x);
        });
        return kept;
    }

    /**
     * Scales a picture down to the given width by averaging each block of pixels (so thin lines
     * and edges blend in rather than vanishing). Returns the new pixels; the height is scaled to match.
     */
    static int[] shrink(int[] argb, int width, int height, int targetWidth) {
        if (width <= targetWidth) return argb.clone();
        int targetHeight = Math.max(1, Math.round(height * (float) targetWidth / width));
        int[] out = new int[targetWidth * targetHeight];
        for (int ty = 0; ty < targetHeight; ty++) {
            int y0 = ty * height / targetHeight, y1 = Math.max(y0 + 1, (ty + 1) * height / targetHeight);
            for (int tx = 0; tx < targetWidth; tx++) {
                int x0 = tx * width / targetWidth, x1 = Math.max(x0 + 1, (tx + 1) * width / targetWidth);
                long r = 0, g = 0, b = 0;
                int n = 0;
                for (int y = y0; y < y1; y++) {
                    for (int x = x0; x < x1; x++) {
                        int p = argb[y * width + x];
                        r += (p >> 16) & 0xff; g += (p >> 8) & 0xff; b += p & 0xff; n++;
                    }
                }
                out[ty * targetWidth + tx] = 0xff000000 | (int) (r / n) << 16 | (int) (g / n) << 8 | (int) (b / n);
            }
        }
        return out;
    }

    static int shrunkHeight(int width, int height, int targetWidth) {
        return width <= targetWidth ? height : Math.max(1, Math.round(height * (float) targetWidth / width));
    }

    private IconMatcher() {}
}
