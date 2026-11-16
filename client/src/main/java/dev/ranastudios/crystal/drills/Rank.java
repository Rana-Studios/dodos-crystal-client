package dev.ranastudios.crystal.drills;

/** Result ranks; each range includes its lower bound (DESIGN §Results). */
public enum Rank {
    BAD(0), OKAY(30), GOOD(50), GREAT(70), INSANE(85), UNREAL(95);

    public final int min;

    Rank(int min) {
        this.min = min;
    }

    public static Rank of(int score) {
        Rank r = BAD;
        for (Rank k : values()) {
            if (score >= k.min) {
                r = k;
            }
        }
        return r;
    }

    public String key() {
        return "crystal.rank." + name().toLowerCase(java.util.Locale.ROOT);
    }
}
