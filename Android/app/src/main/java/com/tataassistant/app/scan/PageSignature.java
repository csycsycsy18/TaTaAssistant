package com.tataassistant.app.scan;

final class PageSignature {
    interface Pixels { int at(int x, int y); }
    private final boolean[] title;
    private final boolean[][] stats;

    private PageSignature(boolean[] title, boolean[][] stats) {
        this.title = title;
        this.stats = stats;
    }

    static PageSignature read(int width, int height, Pixels pixels) {
        return new PageSignature(
            mask(width, height, pixels, .12, .70, .073, .108),
            new boolean[][] {
                mask(width, height, pixels, .268, .397, .578, .600), // damage
                mask(width, height, pixels, .555, .692, .578, .600), // health
                mask(width, height, pixels, .851, .977, .578, .600)  // defense
            });
    }

    private static boolean[] mask(int w, int h, Pixels pixels, double left, double right,
                                  double top, double bottom) {
        boolean[] mask = new boolean[192 * 24];
        for (int row = 0; row < 24; row++) {
            for (int col = 0; col < 192; col++) {
                int rgb = pixels.at((int)(w * (left + (right-left)*col/192)),
                                    (int)(h * (top + (bottom-top)*row/24)));
                mask[row*192+col] = ((rgb >> 16) & 255) > 195 &&
                        ((rgb >> 8) & 255) > 195 && (rgb & 255) > 195;
            }
        }
        return mask;
    }

    private static double overlap(boolean[] a, boolean[] b, int startColumn, int endColumn) {
        int shared = 0, total = 0, leftInk = 0, rightInk = 0;
        for (int row = 0; row < 24; row++) {
            for (int col = startColumn; col < endColumn; col++) {
                int i = row*192+col;
                if (a[i]) leftInk++;
                if (b[i]) rightInk++;
                if (a[i] || b[i]) total++;
                if (a[i] && b[i]) shared++;
            }
        }
        return Math.min(leftInk, rightInk) < 12 ? Double.NaN : (double)shared / total;
    }

    boolean sameName(PageSignature other) {
        return overlap(title, other.title, 0, 192) >= .94 &&
               overlap(title, other.title, 0, 42) >= .90;
    }

    enum Match { DIFFERENT, UNCERTAIN, SAME }

    Match compare(PageSignature other) {
        if (!sameName(other)) return Match.DIFFERENT;
        boolean uncertain = false;
        for (int i = 0; i < stats.length; i++) {
            double score = overlap(stats[i], other.stats[i], 0, 192);
            if (score < .80) return Match.DIFFERENT;
            if (Double.isNaN(score) || score < .93) uncertain = true;
        }
        return uncertain ? Match.UNCERTAIN : Match.SAME;
    }
}
