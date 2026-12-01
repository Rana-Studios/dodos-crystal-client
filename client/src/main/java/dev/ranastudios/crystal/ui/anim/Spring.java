package dev.ranastudios.crystal.ui.anim;

/**
 * A damped spring driven by frame time, not ticks. Changing the target mid-flight
 * keeps position and velocity, so an interrupted animation reverses smoothly.
 */
public final class Spring {
    /** Damping 35 at stiffness 300 is just past critical (34.64): no overshoot, ~490 ms to settle. */
    public static final double STIFFNESS = 300.0;
    public static final double DAMPING = 35.0;
    /**
     * The title page push (D-76): one tick slower than the rest, fully at rest in 642 ms instead of 592 (99% there in
     * 440 ms instead of 400). Damping 32 at stiffness 250 is just past critical (31.62): still no overshoot.
     */
    public static final double TITLE_STIFFNESS = 250.0;
    public static final double TITLE_DAMPING = 32.0;

    private static final double MAX_STEP = 1.0 / 480.0;
    /** A frame hitch longer than this is treated as this long, so the spring never jumps. */
    private static final double MAX_DELTA = 0.1;
    private static final double REST_POSITION = 0.001;
    private static final double REST_VELOCITY = 0.01;

    private final double stiffness;
    private final double damping;
    private double position;
    private double velocity;
    private double target;

    public Spring(double value) {
        this(value, STIFFNESS, DAMPING);
    }

    public Spring(double value, double stiffness, double damping) {
        this.stiffness = stiffness;
        this.damping = damping;
        this.position = value;
        this.target = value;
    }

    public void setTarget(double target) {
        this.target = target;
    }

    public double target() {
        return target;
    }

    public double position() {
        return position;
    }

    public boolean moving() {
        return position != target || velocity != 0.0;
    }

    /** Advances by {@code seconds} of real time. */
    public void update(double seconds) {
        double remaining = Math.min(Math.max(seconds, 0.0), MAX_DELTA);
        while (remaining > 0.0 && moving()) {
            double h = Math.min(remaining, MAX_STEP);
            // Semi-implicit Euler: stable for these constants at h <= 1/480 s
            velocity += (-stiffness * (position - target) - damping * velocity) * h;
            position += velocity * h;
            remaining -= h;
            if (Math.abs(position - target) < REST_POSITION && Math.abs(velocity) < REST_VELOCITY) {
                position = target;
                velocity = 0.0;
            }
        }
    }
}
