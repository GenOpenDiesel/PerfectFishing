package pl.bfscode.perfectfishing.lite;

import java.util.concurrent.ThreadLocalRandom;

/** Zakres "a-b" albo pojedyncza liczba, jak w configach LiteFish. */
public final class Range {

    public final double min;
    public final double max;

    private Range(double min, double max) {
        this.min = Math.min(min, max);
        this.max = Math.max(min, max);
    }

    public static Range parse(String text, double def) {
        if (text == null || text.isBlank()) {
            return new Range(def, def);
        }
        String t = text.trim();
        int dash = t.indexOf('-', 1);
        try {
            if (dash > 0) {
                return new Range(Double.parseDouble(t.substring(0, dash).trim()), Double.parseDouble(t.substring(dash + 1).trim()));
            }
            double v = Double.parseDouble(t);
            return new Range(v, v);
        } catch (NumberFormatException e) {
            return new Range(def, def);
        }
    }

    public int randomInt() {
        int a = (int) Math.round(min);
        int b = (int) Math.round(max);
        return b <= a ? a : ThreadLocalRandom.current().nextInt(a, b + 1);
    }

    public double random() {
        return max <= min ? min : ThreadLocalRandom.current().nextDouble(min, max);
    }
}
