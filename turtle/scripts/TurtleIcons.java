import java.awt.Color;
import java.awt.Font;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.geom.AffineTransform;
import java.awt.geom.Arc2D;
import java.awt.geom.Area;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Rectangle2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import javax.imageio.ImageIO;

/**
 * Draws Turtle's mark, "Seek" (a turtle walking a progress bar), into every icon file the apps ship:
 * Android launcher, themed, notification and alternate icons, the desktop window, tray and installer
 * icons, the iOS icon sets, the in-app logo and the store listing icon (turtle/HOOKS.md #47).
 *
 * Run from the repository root with a JDK 21 or newer, then rebuild:
 *
 *     java turtle/scripts/TurtleIcons.java
 *
 * The mark lives in a 100-unit box, defined once below as path data (for the vector files) and as
 * shapes (for the raster files). Change it here, never in the generated files. The TV banner's
 * wordmark uses Segoe UI Semibold where the machine has it.
 */
public class TurtleIcons {
    // The mark, in a 100-unit box. Its ink spans x 8.5 to 91.5 and y 30 to 70.5.
    static final String DOME = "M16,56a26,26 0 0 1 52,0v1a3,3 0 0 1 -3,3H19a3,3 0 0 1 -3,-3z";
    static final String HEAD = "M70.5,53.5a6.5,6.5 0 1 0 13,0a6.5,6.5 0 1 0 -13,0z";
    static final String TRACK = "M11,65.5H89a2.5,2.5 0 0 1 0,5H11a2.5,2.5 0 0 1 0,-5z";
    static final String PLAYED = "M11,65.5H45a2.5,2.5 0 0 1 0,5H11a2.5,2.5 0 0 1 0,-5z";
    static final double CX = 50, CY = 50.25, INK_WIDTH = 83;
    /** How strongly the part of the bar still to play shows. */
    static final double REST = 0.3;
    static final double TRACK_X = 8.5, TRACK_Y = 65.5, TRACK_W = 83, TRACK_H = 5, PLAYED_W = 39;
    static final int[] RAINBOW = {0xE40303, 0xFF8C00, 0xFFED00, 0x1FA046, 0x2F6BFF, 0x9B30C9};

    /** A colourway: the mark's colour on a ground that runs from [groundA] (top left) to [groundB]. */
    record Look(String id, int mark, int groundA, int groundB, boolean rainbow) {
        boolean flat() {
            return groundA == groundB;
        }
    }

    static final Look ORIGINAL = new Look("original", 0xD4F55A, 0x0B0B0C, 0x0B0B0C, false);
    static final Look ARCTIC_HAZE = new Look("arctic_haze", 0x0F2D44, 0xEAF5FC, 0xB7D6EC, false);
    static final Look LAVENDER_LEAP = new Look("lavender_leap", 0x26124F, 0xDCD0FF, 0xA88AF0, false);
    static final Look METROMALLOW = new Look("metromallow", 0x5E1F37, 0xFFE8EF, 0xF6B2C8, false);
    static final Look PRIDE_SPECIAL = new Look("pride_special", 0xFFFFFF, 0x0B0B0C, 0x0B0B0C, true);
    static final Look STATIC = new Look("static", 0xE4E4E7, 0x3A3A3F, 0x161618, false);
    static final Look ZENITH_BLACK = new Look("zenith_black", 0x000000, 0xFFFFFF, 0xFFFFFF, false);
    static final Look ZENITH_WHITE = new Look("zenith_white", 0xFFFFFF, 0x000000, 0x000000, false);
    static final Look GRADIENT = new Look("gradient", 0x0B0B0C, 0xD4F55A, 0x3FD8A4, false);
    // Upstream added these eight sets on 5 Dec 2026 (its "dark", "light", "spectrum" and "train" icons).
    static final Look AURUM_DARK = new Look("aurum_dark", 0xE9C46A, 0x1A1508, 0x0B0B0C, false);
    static final Look AURUM_LIGHT = new Look("aurum_light", 0x3B2A06, 0xFBEFC8, 0xE6C15E, false);
    static final Look HAZE_DARK = new Look("haze_dark", 0xB7D6EC, 0x143247, 0x0A1A27, false);
    static final Look LEAP_DARK = new Look("leap_dark", 0xDCD0FF, 0x2B1859, 0x150B30, false);
    static final Look PRIDE_SPECTRUM = new Look("pride_spectrum", 0x0B0B0C, 0xFFFFFF, 0xFFFFFF, true);
    static final Look GRADIENT_LIGHT = new Look("gradient_light", 0x0B0B0C, 0xF4FCD6, 0xC8F3E2, false);
    static final Look TRAIN_BLACK = new Look("train_black", 0xD4F55A, 0x000000, 0x000000, false);
    static final Look TRAIN_WHITE = new Look("train_white", 0x4E6B00, 0xFFFFFF, 0xFFFFFF, false);
    static final Look MONOCHROME = new Look("monochrome", 0xFFFFFF, 0, 0, false);
    static final List<Look> ALTERNATES =
        List.of(
            AURUM_DARK, AURUM_LIGHT, HAZE_DARK, ARCTIC_HAZE, LEAP_DARK, LAVENDER_LEAP, METROMALLOW, PRIDE_SPECIAL, PRIDE_SPECTRUM,
            STATIC, ZENITH_WHITE, ZENITH_BLACK, GRADIENT, GRADIENT_LIGHT, TRAIN_BLACK, TRAIN_WHITE);
    /** Alternates Settings previews as one picture (`_full`) instead of a mark over a ground. */
    static final List<Look> WHOLE = List.of(GRADIENT, GRADIENT_LIGHT, TRAIN_BLACK, TRAIN_WHITE);

    /** How far upstream's `app_icon_*_adaptive_foreground.xml` wrapper insets an alternate's mark on each side. */
    static double inset(Look look) {
        if (look == GRADIENT || look == GRADIENT_LIGHT) return 0.12;
        if (look == TRAIN_BLACK || look == TRAIN_WHITE) return 0.14;
        return 0.18;
    }

    /** The mark's box as a share of a tile: the ink is then 60% of the tile's width. */
    static final double ON_TILE = 0.72;
    /** Scale of the mark on Android's 108-unit adaptive canvas: 65% of the 72 units a launcher shows. */
    static final double ADAPTIVE = 0.56;
    /** Scale on a 108-unit canvas that upstream insets by 18% before masking (64% of [x] = ADAPTIVE). */
    static final double PREVIEW = 0.875;

    static final Path ROOT = Path.of("");
    static final Path RES = ROOT.resolve("androidApp/src/main/res");
    static final Path DESKTOP = ROOT.resolve("desktopApp/src/desktopMain/resources");

    public static void main(String[] args) throws IOException {
        if (!Files.exists(ROOT.resolve("turtle/branding.properties"))) {
            throw new IllegalStateException("Run from the repository root.");
        }
        if (args.length == 2 && args[0].equals("--sheet")) {
            png(Path.of(args[1]), sheet());
            return;
        }
        android();
        desktop();
        ios();
        shared();
    }

    // ---- Android ---------------------------------------------------------------------------------

    static void android() throws IOException {
        Path d = RES.resolve("drawable");
        text(d.resolve("ic_launcher_foreground.xml"), vector(108, "The launcher icon's mark.", markXml(ORIGINAL, 108, ADAPTIVE)));
        text(d.resolve("ic_launcher_monochrome.xml"), vector(108, "The themed (single-colour) launcher icon.", markXml(MONOCHROME, 108, ADAPTIVE)));
        text(d.resolve("app_icon_original_background.xml"), vector(108, "The launcher icon's ground: Shell's near-black.", groundXml(ORIGINAL)));
        text(d.resolve("ic_notification.xml"), vector(24, "The status-bar mark.", markXml(MONOCHROME, 24, 0.265)));
        for (Look look : ALTERNATES) {
            String name = "app_icon_" + look.id();
            // Upstream insets every alternate's mark before masking, so the mark is drawn larger to land at ADAPTIVE.
            double inset = inset(look);
            String what = "Alternate icon's mark; upstream insets it by " + Math.round(inset * 100) + "%.";
            text(d.resolve(name + "_foreground.xml"), vector(108, what, markXml(look, 108, ADAPTIVE / (1 - 2 * inset))));
            text(d.resolve(name + "_background.xml"), vector(108, "Alternate icon's ground.", groundXml(look)));
            if (WHOLE.contains(look)) {
                text(d.resolve(name + "_full.xml"), vector(108, "Alternate icon as Settings previews it.", groundXml(look) + markXml(look, 108, PREVIEW)));
            }
        }
        for (String themed : List.of("app_icon_gradient_monochrome.xml", "app_icon_train_monochrome.xml")) {
            text(d.resolve(themed), vector(108, "The themed (single-colour) launcher icon.", markXml(MONOCHROME, 108, ADAPTIVE)));
        }
        // Upstream's own pictures of these icons, which the files above replace under the same resource names.
        try (var old = Files.newDirectoryStream(RES.resolve("drawable-nodpi"), "app_icon_*.webp")) {
            for (Path p : old) Files.delete(p);
        }
        for (Look look : List.of(ZENITH_BLACK, ZENITH_WHITE)) {
            Files.deleteIfExists(d.resolve("app_icon_" + look.id() + "_full.xml"));
        }
        png(RES.resolve("mipmap-xhdpi/tv_banner.png"), tvBanner());
    }

    static String vector(int viewport, String what, String body) {
        boolean gradient = body.contains("aapt:attr");
        return "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n"
            + "<!-- Turtle's mark, Seek. " + what + " Generated by turtle/scripts/TurtleIcons.java (turtle/HOOKS.md #47). -->\n"
            + "<vector xmlns:android=\"http://schemas.android.com/apk/res/android\"\n"
            + (gradient ? "    xmlns:aapt=\"http://schemas.android.com/aapt\"\n" : "")
            + "    android:width=\"" + viewport + "dp\"\n"
            + "    android:height=\"" + viewport + "dp\"\n"
            + "    android:viewportWidth=\"" + viewport + "\"\n"
            + "    android:viewportHeight=\"" + viewport + "\">\n"
            + body
            + "</vector>\n";
    }

    static String groundXml(Look look) {
        String square = "M0,0h108v108h-108z";
        if (look.flat()) {
            return "    <path android:fillColor=\"" + argb(look.groundA()) + "\" android:pathData=\"" + square + "\" />\n";
        }
        return "    <path android:pathData=\"" + square + "\">\n"
            + "        <aapt:attr name=\"android:fillColor\">\n"
            + "            <gradient android:type=\"linear\" android:startX=\"0\" android:startY=\"0\" android:endX=\"108\" android:endY=\"108\"\n"
            + "                android:startColor=\"" + argb(look.groundA()) + "\" android:endColor=\"" + argb(look.groundB()) + "\" />\n"
            + "        </aapt:attr>\n"
            + "    </path>\n";
    }

    /** The mark centred on a square [viewport], its 100-unit box scaled by [scale]. */
    static String markXml(Look look, int viewport, double scale) {
        String c = argb(look.mark());
        StringBuilder s = new StringBuilder();
        s.append("    <group android:scaleX=\"").append(n(scale)).append("\" android:scaleY=\"").append(n(scale))
            .append("\" android:translateX=\"").append(n(viewport / 2.0 - CX * scale))
            .append("\" android:translateY=\"").append(n(viewport / 2.0 - CY * scale)).append("\">\n");
        s.append("        <path android:fillColor=\"").append(c).append("\" android:pathData=\"").append(DOME).append("\" />\n");
        s.append("        <path android:fillColor=\"").append(c).append("\" android:pathData=\"").append(HEAD).append("\" />\n");
        if (look.rainbow()) {
            for (int i = 0; i < RAINBOW.length; i++) {
                s.append("        <path android:fillColor=\"").append(argb(RAINBOW[i])).append("\" android:pathData=\"").append(rainbowPath(i)).append("\" />\n");
            }
        } else {
            s.append("        <path android:fillColor=\"").append(c).append("\" android:fillAlpha=\"").append(n(REST)).append("\" android:pathData=\"").append(TRACK).append("\" />\n");
            s.append("        <path android:fillColor=\"").append(c).append("\" android:pathData=\"").append(PLAYED).append("\" />\n");
        }
        s.append("    </group>\n");
        return s.toString();
    }

    /** One of the bar's six equal stripes; the first and last keep the bar's round ends. */
    static String rainbowPath(int i) {
        double w = TRACK_W / RAINBOW.length;
        String x0 = n(TRACK_X + i * w), x1 = n(TRACK_X + (i + 1) * w);
        if (i == 0) return "M11,65.5H" + x1 + "v5H11a2.5,2.5 0 0 1 0,-5z";
        if (i == RAINBOW.length - 1) return "M" + x0 + ",65.5H89a2.5,2.5 0 0 1 0,5H" + x0 + "z";
        return "M" + x0 + ",65.5H" + x1 + "v5H" + x0 + "z";
    }

    /** Android TV's launcher banner: the mark and the name on Shell's near-black. */
    static BufferedImage tvBanner() {
        int w = 320, h = 180;
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = graphics(img);
        g.setColor(new Color(ORIGINAL.groundA()));
        g.fillRect(0, 0, w, h);
        Font font = new Font("Segoe UI Semibold", Font.PLAIN, 50);
        Rectangle2D word = font.createGlyphVector(g.getFontRenderContext(), "Turtle").getVisualBounds();
        double k = 1.05, gap = 20, markW = INK_WIDTH * k;
        double left = (w - (markW + gap + word.getWidth())) / 2;
        AffineTransform old = g.getTransform();
        g.translate(left - TRACK_X * k, h / 2.0 - CY * k);
        g.scale(k, k);
        paintMark(g, ORIGINAL);
        g.setTransform(old);
        g.setColor(new Color(0xF4F4F2));
        g.setFont(font);
        g.drawString("Turtle", (float) (left + markW + gap - word.getX()), (float) (h / 2.0 - word.getCenterY()));
        g.dispose();
        return img;
    }

    // ---- Desktop ---------------------------------------------------------------------------------

    static void desktop() throws IOException {
        double tile = 100 / 108.0;
        String g = "translate(" + n(54 - CX * ON_TILE) + " " + n(54 - CY * ON_TILE) + ") scale(" + n(ON_TILE) + ")";
        text(DESKTOP.resolve("logo.svg"),
            "<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 108 108\" width=\"1000\" height=\"1000\">\n"
                + "  <!-- Turtle's mark, Seek: a turtle walking a progress bar. Generated by turtle/scripts/TurtleIcons.java (turtle/HOOKS.md #47). -->\n"
                + "  <rect x=\"4\" y=\"4\" width=\"100\" height=\"100\" rx=\"24\" fill=\"" + rgb(ORIGINAL.groundA()) + "\"/>\n"
                + "  <g transform=\"" + g + "\" fill=\"" + rgb(ORIGINAL.mark()) + "\">\n"
                + "    <path d=\"" + DOME + "\"/>\n"
                + "    <path d=\"" + HEAD + "\"/>\n"
                + "    <path fill-opacity=\"" + n(REST) + "\" d=\"" + TRACK + "\"/>\n"
                + "    <path d=\"" + PLAYED + "\"/>\n"
                + "  </g>\n"
                + "</svg>\n");
        BufferedImage logo = tile(512, ORIGINAL, tile, 0.24, ON_TILE);
        png(DESKTOP.resolve("logo.png"), logo);
        png(DESKTOP.resolve("logo_dark.png"), logo);
        // The store listing and the README show the same tile.
        png(ROOT.resolve("fastlane/metadata/android/en-US/images/icon.png"), logo);
        png(ROOT.resolve("assets/ic_launcher-playstore.png"), logo);

        // Windows draws these at their own size, so the small ones carry a larger mark.
        List<BufferedImage> ico = new ArrayList<>();
        for (int size : new int[] {16, 20, 24, 32, 40, 48, 64, 128, 256}) {
            ico.add(tile(size, ORIGINAL, 1, 0.22, size <= 32 ? 0.9 : size <= 48 ? 0.8 : ON_TILE));
        }
        bytes(DESKTOP.resolve("logo.ico"), ico(ico));

        // macOS: the tile sits inside the canvas, as the system's own icons do.
        String[] types = {"ic11", "ic12", "ic07", "ic13", "ic08", "ic14", "ic09", "ic10"};
        int[] sizes = {32, 64, 128, 256, 256, 512, 512, 1024};
        List<byte[]> chunks = new ArrayList<>();
        for (int size : sizes) chunks.add(pngBytes(tile(size, ORIGINAL, 824 / 1024.0, 0.225, ON_TILE)));
        bytes(DESKTOP.resolve("logo.icns"), icns(types, chunks));
    }

    /** An .ico file: 32-bit bitmaps below 256 px (every reader takes them), PNG at 256. */
    static byte[] ico(List<BufferedImage> images) throws IOException {
        List<byte[]> data = new ArrayList<>();
        for (BufferedImage img : images) data.add(img.getWidth() >= 256 ? pngBytes(img) : dib(img));
        int offset = 6 + 16 * images.size(), total = offset;
        for (byte[] d : data) total += d.length;
        ByteBuffer b = ByteBuffer.allocate(total).order(ByteOrder.LITTLE_ENDIAN);
        b.putShort((short) 0).putShort((short) 1).putShort((short) images.size());
        for (int i = 0; i < images.size(); i++) {
            int size = images.get(i).getWidth();
            b.put((byte) (size >= 256 ? 0 : size)).put((byte) (size >= 256 ? 0 : size)).put((byte) 0).put((byte) 0);
            b.putShort((short) 1).putShort((short) 32).putInt(data.get(i).length).putInt(offset);
            offset += data.get(i).length;
        }
        for (byte[] d : data) b.put(d);
        return b.array();
    }

    /** A bottom-up 32-bit bitmap with an empty AND mask, as .ico stores it. */
    static byte[] dib(BufferedImage img) {
        int size = img.getWidth(), maskRow = ((size + 31) / 32) * 4;
        int pixels = size * size * 4, mask = maskRow * size;
        ByteBuffer b = ByteBuffer.allocate(40 + pixels + mask).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(40).putInt(size).putInt(size * 2).putShort((short) 1).putShort((short) 32);
        b.putInt(0).putInt(pixels + mask).putInt(0).putInt(0).putInt(0).putInt(0);
        for (int y = size - 1; y >= 0; y--) {
            for (int x = 0; x < size; x++) b.putInt(img.getRGB(x, y));
        }
        return b.array();
    }

    /** An .icns file of PNG entries. */
    static byte[] icns(String[] types, List<byte[]> chunks) {
        int total = 8;
        for (byte[] c : chunks) total += 8 + c.length;
        ByteBuffer b = ByteBuffer.allocate(total).order(ByteOrder.BIG_ENDIAN);
        b.put("icns".getBytes(StandardCharsets.US_ASCII)).putInt(total);
        for (int i = 0; i < types.length; i++) {
            b.put(types[i].getBytes(StandardCharsets.US_ASCII)).putInt(8 + chunks.get(i).length).put(chunks.get(i));
        }
        return b.array();
    }

    // ---- iOS and the in-app logo -----------------------------------------------------------------

    static void ios() throws IOException {
        Path sets = ROOT.resolve("iosApp/Assets.xcassets");
        png(sets.resolve("AppIcon.appiconset/AppIcon.png"), opaque(tile(1024, ORIGINAL, 1, 0, ON_TILE)));
        for (Look look : ALTERNATES) {
            String set = look.id().toUpperCase(Locale.ROOT) + ".appiconset";
            png(sets.resolve(set + "/AppIcon.png"), opaque(tile(1024, look, 1, 0, ON_TILE)));
        }
    }

    /** The logo upstream's screens draw (About, onboarding, playlist placeholders): the bare mark in white. */
    static void shared() throws IOException {
        BufferedImage img = new BufferedImage(512, 512, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = graphics(img);
        placeMark(g, 512, 0.86, MONOCHROME);
        g.dispose();
        png(ROOT.resolve("turtle/branding/drawable/logo.png"), img);
    }

    // ---- Drawing ---------------------------------------------------------------------------------

    /**
     * A square icon of [size] px: a tile [tileShare] of the canvas wide with corners [radiusShare] of
     * the tile, and the mark's box [markShare] of the tile.
     */
    static BufferedImage tile(int size, Look look, double tileShare, double radiusShare, double markShare) {
        BufferedImage img = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = graphics(img);
        double t = size * tileShare, o = (size - t) / 2, r = t * radiusShare * 2;
        g.setPaint(new GradientPaint((float) o, (float) o, new Color(look.groundA()), (float) (o + t), (float) (o + t), new Color(look.groundB())));
        g.fill(new RoundRectangle2D.Double(o, o, t, t, r, r));
        placeMark(g, size, tileShare * markShare, look);
        g.dispose();
        return img;
    }

    /** Draws the mark centred on a square canvas, its 100-unit box [share] of the canvas wide. */
    static void placeMark(Graphics2D g, double canvas, double share, Look look) {
        AffineTransform old = g.getTransform();
        double k = canvas * share / 100;
        g.translate(canvas / 2 - CX * k, canvas / 2 - CY * k);
        g.scale(k, k);
        paintMark(g, look);
        g.setTransform(old);
    }

    /** The mark in its own 100-unit coordinates: the same shapes as the path data above. */
    static void paintMark(Graphics2D g, Look look) {
        Color c = new Color(look.mark());
        Area dome = new Area(new Arc2D.Double(16, 30, 52, 52, 0, 180, Arc2D.CHORD));
        dome.add(new Area(new RoundRectangle2D.Double(16, 52, 52, 8, 6, 6)));
        g.setColor(c);
        g.fill(dome);
        g.fill(new Ellipse2D.Double(70.5, 47, 13, 13));
        Shape track = new RoundRectangle2D.Double(TRACK_X, TRACK_Y, TRACK_W, TRACK_H, TRACK_H, TRACK_H);
        if (look.rainbow()) {
            Shape clip = g.getClip();
            g.clip(track);
            double w = TRACK_W / RAINBOW.length;
            for (int i = 0; i < RAINBOW.length; i++) {
                g.setColor(new Color(RAINBOW[i]));
                g.fill(new Rectangle2D.Double(TRACK_X + i * w, TRACK_Y, w + 0.05, TRACK_H));
            }
            g.setClip(clip);
        } else {
            g.setColor(new Color(c.getRed(), c.getGreen(), c.getBlue(), (int) Math.round(255 * REST)));
            g.fill(track);
            g.setColor(c);
            g.fill(new RoundRectangle2D.Double(TRACK_X, TRACK_Y, PLAYED_W, TRACK_H, TRACK_H, TRACK_H));
        }
    }

    static Graphics2D graphics(BufferedImage img) {
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
        return g;
    }

    /** Without an alpha channel, as iOS wants its icons. */
    static BufferedImage opaque(BufferedImage img) {
        BufferedImage out = new BufferedImage(img.getWidth(), img.getHeight(), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        g.drawImage(img, 0, 0, null);
        g.dispose();
        return out;
    }

    /** Every colourway, and the small sizes enlarged, on one sheet: `--sheet <file>` writes it for a check by eye. */
    static BufferedImage sheet() {
        List<Look> looks = new ArrayList<>(List.of(ORIGINAL));
        looks.addAll(ALTERNATES);
        int cell = 200, pad = 16;
        BufferedImage img = new BufferedImage(pad + looks.size() * (cell + pad), 2 * (cell + pad) + pad, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setColor(new Color(0x808080));
        g.fillRect(0, 0, img.getWidth(), img.getHeight());
        for (int i = 0; i < looks.size(); i++) {
            g.drawImage(tile(cell, looks.get(i), 1, 0.24, ON_TILE), pad + i * (cell + pad), pad, null);
        }
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
        int x = pad;
        for (int size : new int[] {16, 24, 32, 48}) {
            int shown = size * (size <= 24 ? 8 : 4);
            g.drawImage(tile(size, ORIGINAL, 1, 0.22, size <= 32 ? 0.9 : 0.8), x, cell + 2 * pad, shown, shown, null);
            x += shown + pad;
            g.drawImage(tile(size, ORIGINAL, 1, 0.22, size <= 32 ? 0.9 : 0.8), x, cell + 2 * pad, null);
            x += size + pad;
        }
        BufferedImage bare = new BufferedImage(24, 24, BufferedImage.TYPE_INT_ARGB);
        Graphics2D b = graphics(bare);
        placeMark(b, 24, 0.265 * 100 / 24, MONOCHROME);
        b.dispose();
        g.setColor(new Color(0x202020));
        g.fillRect(x, cell + 2 * pad, 192, 192);
        g.drawImage(bare, x, cell + 2 * pad, 192, 192, null);
        g.dispose();
        return img;
    }

    // ---- Files -----------------------------------------------------------------------------------

    static byte[] pngBytes(BufferedImage img) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(img, "png", out);
        return out.toByteArray();
    }

    static void png(Path path, BufferedImage img) throws IOException {
        bytes(path, pngBytes(img));
    }

    static void text(Path path, String content) throws IOException {
        bytes(path, content.getBytes(StandardCharsets.UTF_8));
    }

    static void bytes(Path path, byte[] content) throws IOException {
        Files.createDirectories(path.toAbsolutePath().getParent());
        Files.write(path, content);
        System.out.println(path.toString().replace('\\', '/') + "  " + content.length + " bytes");
    }

    static String argb(int rgb) {
        return String.format(Locale.ROOT, "#FF%06X", rgb);
    }

    static String rgb(int rgb) {
        return String.format(Locale.ROOT, "#%06X", rgb);
    }

    /** A number as the vector files write it: up to three decimals, no trailing zeros. */
    static String n(double v) {
        String s = String.format(Locale.ROOT, "%.3f", v);
        s = s.contains(".") ? s.replaceAll("0+$", "").replaceAll("\\.$", "") : s;
        return s.equals("-0") ? "0" : s;
    }
}
