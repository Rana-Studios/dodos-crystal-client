package dev.ranastudios.crystal.boot;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.jspecify.annotations.Nullable;

import javax.swing.JPanel;
import javax.swing.JWindow;
import javax.swing.SwingUtilities;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.RenderingHints;
import java.lang.management.ManagementFactory;

/**
 * "Setting up Dodo's Crystal Client: Downloading Sodium (1 of 10)" with a progress bar, while the
 * optimization pack downloads on first launch (D-61). It lives in the first process only, which
 * never opens Minecraft's window, and closes before the restart. No window where AWT can't run
 * beside the game (headless, macOS with -XstartOnFirstThread): the download goes on without it.
 */
public final class SetupWindow {
    private static final Logger LOGGER = LogManager.getLogger("Crystal");
    private static final Color BG = new Color(0x141419);
    private static final Color BORDER = new Color(0x2F2F3B);
    private static final Color TRACK = new Color(0x1C1C24);
    private static final Color ACCENT = new Color(0x9B5CFF);
    private static final Color TEXT = Color.WHITE;
    private static final Color DIM = new Color(0xA3A3B5);

    private final @Nullable JWindow window;
    private final Panel panel;

    private SetupWindow(@Nullable JWindow window, Panel panel) {
        this.window = window;
        this.panel = panel;
    }

    public static SetupWindow open() {
        Panel panel = new Panel();
        if (!canShow()) {
            return new SetupWindow(null, panel);
        }
        try {
            JWindow[] w = new JWindow[1];
            SwingUtilities.invokeAndWait(() -> {
                JWindow win = new JWindow();
                win.setContentPane(panel);
                win.pack();
                win.setLocationRelativeTo(null);
                // Windows opens it behind whatever has focus otherwise; it's up for a few seconds only
                win.setAlwaysOnTop(true);
                win.setVisible(true);
                w[0] = win;
            });
            return new SetupWindow(w[0], panel);
        } catch (Exception | LinkageError e) {
            LOGGER.info("Crystal: no setup window ({})", e.toString());
            return new SetupWindow(null, panel);
        }
    }

    private static boolean canShow() {
        if (Boolean.getBoolean("crystal.noSetupWindow") || GraphicsEnvironment.isHeadless()) {
            return false;
        }
        boolean mac = System.getProperty("os.name", "").toLowerCase().contains("mac");
        return !mac && ManagementFactory.getRuntimeMXBean().getInputArguments().stream().noneMatch(a -> a.contains("XstartOnFirstThread"));
    }

    /** {@code mod} null = done. */
    public void show(@Nullable String mod, int index, int count, double progress) {
        panel.line = mod == null ? "Done, starting the game..." : "Downloading " + mod + " (" + index + " of " + count + ")";
        panel.progress = Math.max(0, Math.min(1, progress));
        LOGGER.info("Crystal setup: {}", panel.line);
        if (window != null) {
            SwingUtilities.invokeLater(panel::repaint);
            String shot = System.getProperty("crystal.setupShot");
            if (shot != null && !shotTaken && index >= 2 && mod != null) {
                // Self test: a picture of the window as the player sees it
                shotTaken = true;
                try {
                    Thread.sleep(1000);
                    java.awt.Rectangle r = window.getBounds();
                    javax.imageio.ImageIO.write(new java.awt.Robot().createScreenCapture(r), "png", new java.io.File(shot));
                } catch (Exception e) {
                    LOGGER.info("Crystal: setup window screenshot failed ({})", e.toString());
                }
            }
        }
    }

    private boolean shotTaken;

    public void close() {
        if (window != null) {
            try {
                SwingUtilities.invokeAndWait(window::dispose);
            } catch (Exception e) {
                window.dispose();
            }
        }
    }

    private static final class Panel extends JPanel {
        volatile String line = "Getting ready...";
        volatile double progress;

        Panel() {
            setPreferredSize(new Dimension(400, 108));
            setBackground(BG);
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0;
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int w = getWidth();
            int h = getHeight();
            g.setColor(BG);
            g.fillRect(0, 0, w, h);
            g.setColor(BORDER);
            g.drawRect(0, 0, w - 1, h - 1);
            // A small crystal mark: the accent diamond
            int cx = 32;
            int cy = 38;
            g.setColor(ACCENT);
            g.fillPolygon(new int[] {cx, cx + 9, cx, cx - 9}, new int[] {cy - 12, cy, cy + 12, cy}, 4);
            g.setColor(TEXT);
            g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 15));
            g.drawString("Setting up Dodo's Crystal Client", 54, 34);
            g.setColor(DIM);
            g.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 12));
            g.drawString(line, 54, 53);
            int bx = 24;
            int by = 76;
            int bw = w - 48;
            g.setColor(TRACK);
            g.fillRoundRect(bx, by, bw, 8, 8, 8);
            g.setColor(ACCENT);
            g.fillRoundRect(bx, by, Math.max(8, (int) (bw * progress)), 8, 8, 8);
        }
    }
}
