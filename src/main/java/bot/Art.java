package bot;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.font.*;
import java.awt.geom.*;
import java.awt.image.BufferedImage;
import java.awt.image.ConvolveOp;
import java.awt.image.Kernel;
import java.io.*;
import java.text.AttributedString;
import java.util.*;
import java.util.List;

/** All image drawing (plain Java2D). */
final class Art {
    private static final Color GOLD = new Color(255, 207, 92);

    static BufferedImage read(InputStream in) throws IOException {
        try (in) {
            BufferedImage image = ImageIO.read(in);
            if (image == null) throw new IOException("Unsupported image");
            return image;
        }
    }

    private static Graphics2D pen(BufferedImage image) {
        Graphics2D g = image.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        return g;
    }

    private static byte[] png(BufferedImage image) throws IOException {
        var out = new ByteArrayOutputStream();
        ImageIO.write(image, "png", out);
        return out.toByteArray();
    }

    /** Softly blurred, darkened picture filling the canvas. */
    private static void backdrop(Graphics2D g, BufferedImage source, int w, int h) {
        if (source == null) {
            g.setPaint(new GradientPaint(0, 0, new Color(56, 44, 120), w, h, new Color(15, 18, 32)));
            g.fillRect(0, 0, w, h);
            return;
        }
        BufferedImage small = new BufferedImage(64, 64, BufferedImage.TYPE_INT_RGB);
        Graphics2D s = pen(small);
        s.drawImage(source, 0, 0, 64, 64, null);
        s.dispose();
        float[] weights = new float[25];
        Arrays.fill(weights, 1 / 25f);
        var blur = new ConvolveOp(new Kernel(5, 5, weights), ConvolveOp.EDGE_NO_OP, null);
        small = blur.filter(blur.filter(small, null), null);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        int side = Math.max(w, h);
        g.drawImage(small, (w - side) / 2, (h - side) / 2, side, side, null);
        g.setPaint(new GradientPaint(0, 0, new Color(0, 0, 0, 120), w, h, new Color(8, 8, 20, 220)));
        g.fillRect(0, 0, w, h);
    }

    private static void circle(Graphics2D g, BufferedImage image, int x, int y, int size) {
        Shape old = g.getClip();
        var ring = new Ellipse2D.Float(x, y, size, size);
        g.clip(ring);
        g.drawImage(image, x, y, size, size, null);
        g.setClip(old);
        g.setStroke(new BasicStroke(6));
        g.setColor(GOLD);
        g.draw(ring);
    }

    private static List<TextLayout> wrap(Graphics2D g, String text, Font font, float width) {
        List<TextLayout> lines = new ArrayList<>();
        for (String paragraph : text.split("\n")) {
            if (paragraph.isBlank()) continue;
            var styled = new AttributedString(paragraph);
            styled.addAttribute(java.awt.font.TextAttribute.FONT, font);
            var measurer = new LineBreakMeasurer(styled.getIterator(), g.getFontRenderContext());
            while (measurer.getPosition() < paragraph.length()) lines.add(measurer.nextLayout(width));
        }
        return lines;
    }

    static byte[] quote(BufferedImage avatar, String name, String username, String text) throws IOException {
        var image = new BufferedImage(1200, 630, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = pen(image);
        backdrop(g, avatar, 1200, 630);

        // Sharp profile picture on the left, fading into the background.
        var portrait = new BufferedImage(630, 630, BufferedImage.TYPE_INT_ARGB);
        Graphics2D p = pen(portrait);
        p.drawImage(avatar, 0, 0, 630, 630, null);
        p.setComposite(AlphaComposite.DstIn);
        p.setPaint(new GradientPaint(250, 0, Color.BLACK, 625, 0, new Color(0, 0, 0, 0)));
        p.fillRect(0, 0, 630, 630);
        p.dispose();
        g.drawImage(portrait, 0, 0, null);

        g.setStroke(new BasicStroke(2));
        g.setColor(new Color(255, 207, 92, 150));
        g.drawRoundRect(20, 20, 1160, 590, 30, 30);
        g.setColor(new Color(255, 207, 92, 70));
        g.drawRoundRect(30, 30, 1140, 570, 22, 22);

        g.setFont(new Font("Serif", Font.BOLD, 200));
        g.setColor(new Color(255, 207, 92, 180));
        g.drawString("\u201C", 500, 190);
        g.drawString("\u201D", 1070, 570);

        List<TextLayout> lines;
        int size = 60;
        float height;
        do {
            lines = wrap(g, text, new Font("Serif", Font.ITALIC, size), 560);
            height = 0;
            for (TextLayout line : lines) height += line.getAscent() + line.getDescent() + line.getLeading();
            size -= 2;
        } while (height > 310 && size >= 16);

        float y = 135 + Math.max(0, (310 - height) / 2);
        for (TextLayout line : lines) {
            y += line.getAscent();
            if (y > 460) break;
            float x = 845 - line.getAdvance() / 2;
            g.setColor(new Color(0, 0, 0, 170));
            line.draw(g, x + 3, y + 3);
            g.setColor(Color.WHITE);
            line.draw(g, x, y);
            y += line.getDescent() + line.getLeading();
        }

        g.setPaint(new GradientPaint(725, 0, new Color(255, 207, 92, 0), 845, 0, GOLD, true));
        g.fillRect(725, 490, 240, 3);
        g.setColor(GOLD);
        centred(g, name, new Font("SansSerif", Font.BOLD, 34), 845, 538, 560);
        g.setColor(new Color(200, 200, 215));
        centred(g, "@" + username, new Font("SansSerif", Font.PLAIN, 22), 845, 570, 560);
        g.dispose();
        return png(image);
    }

    /** Draws text centred on cx, shrinking it until it fits the width. */
    private static void centred(Graphics2D g, String text, Font font, int cx, int y, int width) {
        g.setFont(fit(g, text, font, width));
        g.drawString(text, cx - g.getFontMetrics().stringWidth(text) / 2, y);
    }

    private static Font fit(Graphics2D g, String text, Font font, int width) {
        while (font.getSize() > 12 && g.getFontMetrics(font).stringWidth(text) > width) {
            font = font.deriveFont((float) font.getSize() - 2);
        }
        return font;
    }

    private static void card(Graphics2D g, int x, int y, int w, int h) {
        g.setColor(new Color(10, 12, 26, 150));
        g.fillRoundRect(x, y, w, h, 28, 28);
        g.setStroke(new BasicStroke(1.5f));
        g.setColor(new Color(255, 255, 255, 45));
        g.drawRoundRect(x, y, w, h, 28, 28);
    }

    static byte[] stats(BufferedImage icon, String name, String subtitle, Map<String, String> values) throws IOException {
        var image = new BufferedImage(1200, 760, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = pen(image);
        backdrop(g, icon, 1200, 760);
        Color[] accents = {new Color(110, 168, 255), new Color(80, 220, 140), new Color(255, 115, 210), GOLD,
                new Color(180, 140, 255), new Color(90, 220, 230)};

        int textX = 50;
        if (icon != null) {
            circle(g, icon, 50, 40, 170);
            textX = 260;
        }
        g.setColor(Color.WHITE);
        g.setFont(fit(g, name, new Font("SansSerif", Font.BOLD, 56), 1150 - textX));
        g.drawString(name, textX, 125);
        g.setColor(new Color(210, 210, 225));
        g.setFont(fit(g, subtitle, new Font("SansSerif", Font.PLAIN, 24), 1150 - textX));
        g.drawString(subtitle, textX, 170);

        String[] top = {"Members", "Online", "Boosts", "Boost level"};
        for (int i = 0; i < top.length; i++) {
            int x = 50 + i * 280;
            card(g, x, 245, 260, 140);
            g.setColor(accents[i]);
            g.fillRoundRect(x + 24, 263, 48, 6, 6, 6);
            g.setFont(new Font("SansSerif", Font.BOLD, 52));
            g.setColor(Color.WHITE);
            g.drawString(values.getOrDefault(top[i], "0"), x + 24, 332);
            g.setFont(new Font("SansSerif", Font.PLAIN, 21));
            g.setColor(new Color(200, 200, 215));
            g.drawString(top[i], x + 24, 366);
        }

        // Ring showing how much of the server is online.
        card(g, 50, 410, 400, 310);
        int members = Math.max(1, Integer.parseInt(values.getOrDefault("Members", "1")));
        int online = Integer.parseInt(values.getOrDefault("Online", "0"));
        double share = Math.min(1.0, Math.max(0, online / (double) members));
        g.setStroke(new BasicStroke(28, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND));
        g.setColor(new Color(255, 255, 255, 35));
        g.draw(new Arc2D.Double(140, 438, 220, 220, 0, 360, Arc2D.OPEN));
        g.setColor(accents[1]);
        g.draw(new Arc2D.Double(140, 438, 220, 220, 90, -360 * share, Arc2D.OPEN));
        g.setColor(Color.WHITE);
        centred(g, Math.round(share * 100) + "%", new Font("SansSerif", Font.BOLD, 52), 250, 567, 170);
        g.setColor(new Color(200, 200, 215));
        centred(g, "online right now", new Font("SansSerif", Font.PLAIN, 21), 250, 698, 360);

        card(g, 470, 410, 680, 310);
        String[] rows = {"Text channels", "Voice channels", "Categories", "Roles", "Emojis", "Stickers"};
        int max = 1;
        for (String row : rows) max = Math.max(max, Integer.parseInt(values.getOrDefault(row, "0")));
        for (int i = 0; i < rows.length; i++) {
            int y = 437 + i * 46;
            int value = Integer.parseInt(values.getOrDefault(rows[i], "0"));
            g.setFont(new Font("SansSerif", Font.PLAIN, 21));
            g.setColor(new Color(215, 215, 230));
            g.drawString(rows[i], 500, y + 19);
            g.setColor(new Color(255, 255, 255, 28));
            g.fillRoundRect(690, y + 3, 360, 18, 18, 18);
            if (value > 0) {
                g.setColor(accents[i]);
                g.fillRoundRect(690, y + 3, Math.max(18, value * 360 / max), 18, 18, 18);
            }
            g.setFont(new Font("SansSerif", Font.BOLD, 22));
            g.setColor(Color.WHITE);
            g.drawString(String.valueOf(value), 1072, y + 20);
        }
        g.dispose();
        return png(image);
    }

    private static void ring(Graphics2D g, int x, String title, double share, String detail, Color color) {
        card(g, x, 560, 353, 270);
        double value = Math.min(1, Math.max(0, share));
        g.setStroke(new BasicStroke(18, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND));
        g.setColor(new Color(255, 255, 255, 35));
        g.draw(new Arc2D.Double(x + 101, 585, 150, 150, 0, 360, Arc2D.OPEN));
        g.setColor(color);
        g.draw(new Arc2D.Double(x + 101, 585, 150, 150, 90, -360 * value, Arc2D.OPEN));
        g.setColor(Color.WHITE);
        centred(g, Math.round(value * 100) + "%", new Font("SansSerif", Font.BOLD, 36), x + 176, 673, 110);
        centred(g, title, new Font("SansSerif", Font.BOLD, 24), x + 176, 778, 320);
        g.setColor(new Color(200, 200, 215));
        centred(g, detail, new Font("SansSerif", Font.PLAIN, 20), x + 176, 810, 320);
    }

    private static void table(Graphics2D g, int x, int w, String title, Map<String, String> rows) {
        card(g, x, 850, w, 320);
        g.setFont(new Font("SansSerif", Font.BOLD, 28));
        g.setColor(GOLD);
        g.drawString(title, x + 30, 898);
        int y = 946;
        for (var row : rows.entrySet()) {
            g.setFont(new Font("SansSerif", Font.PLAIN, 20));
            g.setColor(new Color(175, 180, 205));
            g.drawString(row.getKey(), x + 30, y);
            g.setColor(Color.WHITE);
            g.setFont(fit(g, row.getValue(), new Font("SansSerif", Font.BOLD, 21), w - 205));
            g.drawString(row.getValue(), x + 180, y);
            y += 42;
        }
    }

    /** shares and details are in the order CPU, memory, disk. */
    static byte[] botStats(BufferedImage avatar, String name, String subtitle, Map<String, String> top,
                           double[] shares, String[] details, Map<String, String> system,
                           Map<String, String> software) throws IOException {
        var image = new BufferedImage(1200, 1200, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = pen(image);
        backdrop(g, avatar, 1200, 1200);
        circle(g, avatar, 450, 35, 300);
        g.setColor(Color.WHITE);
        centred(g, name, new Font("SansSerif", Font.BOLD, 54), 600, 397, 1100);
        g.setColor(new Color(215, 215, 230));
        centred(g, subtitle, new Font("SansSerif", Font.PLAIN, 24), 600, 437, 1100);
        int x = 50;
        for (var entry : top.entrySet()) {
            card(g, x, 460, 260, 82);
            g.setColor(Color.WHITE);
            centred(g, entry.getValue(), new Font("SansSerif", Font.BOLD, 34), x + 130, 502, 230);
            g.setColor(new Color(190, 195, 215));
            centred(g, entry.getKey(), new Font("SansSerif", Font.PLAIN, 18), x + 130, 530, 230);
            x += 280;
        }
        ring(g, 50, "CPU", shares[0], details[0], new Color(110, 168, 255));
        ring(g, 423, "Memory", shares[1], details[1], new Color(80, 220, 140));
        ring(g, 797, "Disk", shares[2], details[2], new Color(255, 115, 210));
        table(g, 50, 650, "System", system);
        table(g, 720, 430, "Software", software);
        g.dispose();
        return png(image);
    }

    static byte[] board(Minesweeper game) throws IOException {
        int cell = 52, pad = 46, n = game.size, side = pad + n * cell + 14;
        var image = new BufferedImage(side, side + 40, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = pen(image);
        g.setColor(new Color(24, 27, 38));
        g.fillRect(0, 0, side, side + 40);
        g.setFont(new Font("SansSerif", Font.BOLD, 20));
        g.setColor(Color.WHITE);
        g.drawString("Flags " + game.flags() + "/" + game.mines + "   Time " + Track.time(game.elapsed()), pad, 28);
        Color[] digits = {Color.CYAN, Color.GREEN, Color.PINK, Color.YELLOW, Color.ORANGE, Color.MAGENTA, Color.WHITE, Color.GRAY};
        for (int i = 0; i < n; i++) {
            g.setColor(GOLD);
            g.drawString(String.valueOf((char) ('A' + i)), pad + i * cell + 19, 62);
            g.drawString(String.valueOf(i + 1), 10, 70 + i * cell + 34);
        }
        for (int i = 0; i < n * n; i++) {
            int x = pad + (i % n) * cell, y = 70 + (i / n) * cell;
            boolean reveal = game.over && game.mine[i];
            g.setColor(game.open[i] ? new Color(48, 53, 70) : new Color(96, 108, 170));
            if (reveal) g.setColor(game.won ? new Color(60, 140, 90) : new Color(170, 60, 70));
            g.fillRoundRect(x + 2, y + 2, cell - 4, cell - 4, 10, 10);
            if (reveal) {
                g.setColor(Color.BLACK);
                g.fillOval(x + 15, y + 15, 22, 22);
            } else if (game.flag[i]) {
                g.setColor(Color.WHITE);
                g.fillRect(x + 18, y + 12, 3, 30);
                g.setColor(new Color(255, 80, 80));
                g.fillPolygon(new int[]{x + 21, x + 39, x + 21}, new int[]{y + 12, y + 20, y + 28}, 3);
            } else if (game.open[i] && game.around(i) > 0) {
                g.setColor(digits[game.around(i) - 1]);
                g.drawString(String.valueOf(game.around(i)), x + 20, y + 34);
            }
        }
        g.dispose();
        return png(image);
    }
}
