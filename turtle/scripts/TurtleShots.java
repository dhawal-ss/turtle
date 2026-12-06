import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.geom.AffineTransform;
import java.awt.geom.Arc2D;
import java.awt.geom.Ellipse2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.awt.image.ConvolveOp;
import java.awt.image.Kernel;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import javax.imageio.ImageIO;

/**
 * Puts Turtle's screenshots into the frames the README shows (turtle/docs/images).
 *
 * Take the screenshots from the real app, save them in one folder under the names below, then run
 * from the repository root with a JDK 21 or newer:
 *
 *     java turtle/scripts/TurtleShots.java path/to/screenshots
 *
 *     phone-home.png phone-now.png phone-queue.png phone-explore.png   1080x2340, the phone app
 *     tv-home.png tv-now.png                                           1920x1080, the TV layout
 *     desktop-player.png desktop-queue.png                             the desktop window with a song
 *                                                                      playing: the Infinity Mix panel
 *                                                                      open, then the queue
 *
 * Nothing in a screenshot is redrawn. The one touch-up: TV shots taken on an emulator carry a phone
 * status bar (clock, battery) that a real TV does not show, so that strip is painted over with the
 * colour next to it.
 */
public class TurtleShots {
    static final Path OUT = Path.of("turtle/docs/images");
    static final Color BODY = new Color(0x111113), EDGE = new Color(0x3A3A3E);
    static final Color BLACK = new Color(0x0B0B0C), LIME = new Color(0xD4F55A);

    public static void main(String[] args) throws IOException {
        if (args.length != 1) {
            System.err.println("usage: java turtle/scripts/TurtleShots.java <folder with the screenshots>");
            System.exit(2);
        }
        Path in = Path.of(args[0]);
        Files.createDirectories(OUT);
        for (String name : new String[] {"phone-home", "phone-now", "phone-queue", "phone-explore"}) {
            write(name, phone(read(in, name), 480));
        }
        for (String name : new String[] {"tv-home", "tv-now"}) {
            write(name, screen(noStatusBar(read(in, name)), 880, 8, 14));
        }
        write("desktop-queue", screen(read(in, "desktop-queue"), 1440, 0, 14));
        write("hero", hero(read(in, "desktop-player"), read(in, "phone-home"), read(in, "phone-now")));
    }

    /**
     * The desktop window and two phones pinned at slight angles on flat black, the way the website
     * shows them. Behind them are the two shapes the site uses: the half-dome from the icon and the
     * five steps of the Steer bar, both in the app's lime with a halftone dot.
     */
    static BufferedImage hero(BufferedImage desktop, BufferedImage left, BufferedImage right) {
        int w = 1760, h = 960;
        BufferedImage card = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = pen(card);
        g.setColor(BLACK);
        g.fillRect(0, 0, w, h);

        int r = 540, cx = 1320, base = 600;
        halftone(g, new Arc2D.Float(cx - r, base - r, 2 * r, 2 * r, 0, 180, Arc2D.PIE));
        for (int i = 0; i < 5; i++) {
            Rectangle step = new Rectangle(70 + i * 98, 60, 86, 54);
            if (i < 3) {
                halftone(g, step);
            } else {
                g.setColor(EDGE);
                g.setStroke(new BasicStroke(2.5f));
                g.draw(step);
            }
        }

        place(g, screen(desktop, 1120, 0, 16), 570, 262, -1.6, 16, 0.6f);
        int pw = 290;
        place(g, phone(left, pw), 78, 196, -4, 30, 0.7f);
        place(g, phone(right, pw), 392, 300, 5, 30, 0.7f);
        g.dispose();
        return card;
    }

    /** Draws [img] with its shadow at [x], [y], turned [degrees] around its own centre. */
    static void place(Graphics2D g, BufferedImage img, int x, int y, double degrees, int radius, float shade) {
        AffineTransform before = g.getTransform();
        g.rotate(Math.toRadians(degrees), x + img.getWidth() / 2.0, y + img.getHeight() / 2.0);
        g.drawImage(shadow(img.getWidth(), img.getHeight(), radius, shade), x - 60, y - 30, null);
        g.drawImage(img, x, y, null);
        g.setTransform(before);
    }

    /** Fills [shape] with lime and a grid of small dark dots. */
    static void halftone(Graphics2D g, Shape shape) {
        Shape before = g.getClip();
        g.setColor(LIME);
        g.fill(shape);
        g.clip(shape);
        g.setColor(new Color(11, 11, 12, 105));
        Rectangle box = shape.getBounds();
        for (int y = box.y; y < box.y + box.height; y += 11) {
            for (int x = box.x; x < box.x + box.width; x += 11) g.fill(new Ellipse2D.Float(x + 4, y + 4, 3.2f, 3.2f));
        }
        g.setClip(before);
    }

    /** A screenshot in a phone body: thin bezel, round corners, clear outside. */
    static BufferedImage phone(BufferedImage shot, int width) {
        int bezel = Math.max(6, width / 48);
        return screen(shot, width, bezel, width / 11);
    }

    /** A screenshot scaled to [width] with a [bezel] around it and round corners. */
    static BufferedImage screen(BufferedImage shot, int width, int bezel, int radius) {
        int sw = width - 2 * bezel, sh = Math.round(sw * shot.getHeight() / (float) shot.getWidth());
        int height = sh + 2 * bezel;
        BufferedImage out = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = pen(out);
        if (bezel > 0) {
            g.setColor(BODY);
            g.fill(new RoundRectangle2D.Float(0, 0, width, height, radius * 2, radius * 2));
        }
        g.drawImage(rounded(scale(shot, sw, sh), Math.max(4, radius - bezel)), bezel, bezel, null);
        g.setColor(EDGE);
        g.setStroke(new BasicStroke(1.5f));
        g.draw(new RoundRectangle2D.Float(0.75f, 0.75f, width - 1.5f, height - 1.5f, radius * 2, radius * 2));
        g.dispose();
        return out;
    }

    /** Paints over the emulator's clock (top left) and status icons (top right) on a 1920x1080 TV shot. */
    static BufferedImage noStatusBar(BufferedImage shot) {
        BufferedImage out = new BufferedImage(shot.getWidth(), shot.getHeight(), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        g.drawImage(shot, 0, 0, null);
        float k = shot.getWidth() / 1920f;
        int top = Math.round(46 * k);
        g.setColor(new Color(shot.getRGB(Math.round(96 * k), top / 2)));
        g.fillRect(0, 0, Math.round(88 * k), top);
        g.setColor(new Color(shot.getRGB(Math.round(1730 * k), top / 2)));
        g.fillRect(Math.round(1750 * k), 0, Math.round(130 * k), top);
        g.dispose();
        return out;
    }

    static BufferedImage rounded(BufferedImage img, int radius) {
        BufferedImage out = new BufferedImage(img.getWidth(), img.getHeight(), BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = pen(out);
        g.setColor(Color.WHITE);
        g.fill(new RoundRectangle2D.Float(0, 0, img.getWidth(), img.getHeight(), radius * 2, radius * 2));
        g.setComposite(AlphaComposite.SrcIn);
        g.drawImage(img, 0, 0, null);
        g.dispose();
        return out;
    }

    /** A soft black shadow for a [w] x [h] shape. Draw it 60 left of and 30 above the shape. */
    static BufferedImage shadow(int w, int h, int radius, float strength) {
        int pad = 60, q = 4;
        BufferedImage small = new BufferedImage((w + 2 * pad) / q, (h + 2 * pad + 40) / q, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = pen(small);
        g.setColor(new Color(0f, 0f, 0f, strength));
        g.fill(new RoundRectangle2D.Float(pad / (float) q, (pad - 30 + 28) / (float) q, w / (float) q, h / (float) q,
            radius * 2f / q, radius * 2f / q));
        g.dispose();
        float[] box = new float[81];
        Arrays.fill(box, 1f / 81);
        ConvolveOp blur = new ConvolveOp(new Kernel(9, 9, box), ConvolveOp.EDGE_ZERO_FILL, null);
        for (int i = 0; i < 3; i++) small = blur.filter(small, null);
        BufferedImage out = new BufferedImage(small.getWidth() * q, small.getHeight() * q, BufferedImage.TYPE_INT_ARGB);
        Graphics2D o = pen(out);
        o.drawImage(small, 0, 0, out.getWidth(), out.getHeight(), null);
        o.dispose();
        return out;
    }

    /** Scales down in halving steps, which keeps small text readable. */
    static BufferedImage scale(BufferedImage img, int w, int h) {
        BufferedImage cur = img;
        while (cur.getWidth() / 2 >= w) cur = draw(cur, cur.getWidth() / 2, cur.getHeight() / 2, false);
        return draw(cur, w, h, true);
    }

    static BufferedImage draw(BufferedImage img, int w, int h, boolean bicubic) {
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
            bicubic ? RenderingHints.VALUE_INTERPOLATION_BICUBIC : RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.drawImage(img, 0, 0, w, h, null);
        g.dispose();
        return out;
    }

    static Graphics2D pen(BufferedImage img) {
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        return g;
    }

    static BufferedImage read(Path dir, String name) throws IOException {
        Path file = dir.resolve(name + ".png");
        if (!Files.isRegularFile(file)) throw new IOException("missing screenshot: " + file);
        return ImageIO.read(file.toFile());
    }

    static void write(String name, BufferedImage img) throws IOException {
        Path file = OUT.resolve(name + ".png");
        ImageIO.write(img, "png", file.toFile());
        System.out.println(file + "  " + img.getWidth() + "x" + img.getHeight() + "  " + Files.size(file) / 1024 + " KB");
    }
}
