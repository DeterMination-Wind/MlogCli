package mlog;

import arc.math.geom.Point2;
import mindustry.content.Blocks;
import mindustry.game.Schematic;
import mindustry.game.Schematic.Stile;
import mindustry.world.Block;
import mindustry.world.blocks.liquid.*;
import mindustry.world.blocks.logic.*;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.geom.Line2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.*;
import java.util.List;

import static mlog.Blueprints.*;

/** Renders a schematic layout into a PNG preview image. */
final class PlanImage {
    private record LegendItem(String label, Color color) {}

    private static final List<LegendItem> LEGEND = List.of(
            new LegendItem("Processor", new Color(0x25, 0x63, 0xEB)),
            new LegendItem("Hyper/World", new Color(0x7C, 0x3A, 0xED)),
            new LegendItem("Memory", new Color(0x0D, 0x94, 0x88)),
            new LegendItem("Message", new Color(0xD9, 0x77, 0x06)),
            new LegendItem("Display", new Color(0x02, 0x84, 0xC7)),
            new LegendItem("Pipe", new Color(0x08, 0x91, 0xB2)),
            new LegendItem("Link", new Color(0xFB, 0xBF, 0x24))
    );

    private PlanImage() {}

    static byte[] render(Schematic sc, Map<?, ?> layout, boolean annotated) throws IOException {
        int w = Math.max(1, sc.width);
        int h = Math.max(1, sc.height);
        int cell = Math.max(20, Math.min(56, 840 / Math.max(w, h)));
        int padLeft = annotated ? 44 : 16;
        int padRight = annotated ? 24 : 16;
        int padTop = annotated ? 46 : 16;
        int padBottom = annotated ? 58 : 16;
        int gridW = w * cell;
        int gridH = h * cell;
        String title = sc.name() + "  (" + w + "x" + h + ", " + sc.tiles.size + " tiles)";

        int minContentW = gridW;
        if (annotated) {
            minContentW = Math.max(minContentW, measureAnnotatedWidth(title));
        }
        int imgW = padLeft + minContentW + padRight;
        int imgH = padTop + gridH + padBottom;

        BufferedImage img = new BufferedImage(imgW, imgH, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);

            // Background
            g.setColor(new Color(0x14, 0x18, 0x20));
            g.fillRect(0, 0, imgW, imgH);

            // Grid area
            g.setColor(new Color(0x1B, 0x21, 0x2C));
            g.fillRect(padLeft, padTop, gridW, gridH);

            // Grid lines
            g.setColor(new Color(0x2A, 0x33, 0x44));
            g.setStroke(new BasicStroke(1f));
            for (int x = 0; x <= w; x++) {
                int px = padLeft + x * cell;
                g.drawLine(px, padTop, px, padTop + gridH);
            }
            for (int y = 0; y <= h; y++) {
                int py = padTop + y * cell;
                g.drawLine(padLeft, py, padLeft + gridW, py);
            }

            // Reserved cells
            for (Object item : list(layout.get("reserved"))) {
                List<Integer> pt = point(item);
                int rx = pt.get(0), ry = pt.get(1);
                if (rx < 0 || ry < 0 || rx >= w || ry >= h) continue;
                int px = padLeft + rx * cell;
                int py = padTop + (h - 1 - ry) * cell;
                g.setColor(new Color(0xD9, 0x48, 0x48, 70));
                g.fillRect(px + 1, py + 1, cell - 2, cell - 2);
                g.setColor(new Color(0xE0, 0x5A, 0x5A, 180));
                g.drawLine(px + 2, py + 2, px + cell - 2, py + cell - 2);
                g.drawLine(px + cell - 2, py + 2, px + 2, py + cell - 2);
            }

            // Virtual pipes
            Stroke dashed = new BasicStroke(1.5f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER,
                    4f, new float[]{4f, 3f}, 0f);
            for (Object item : list(layout.get("virtual"))) {
                Map<?, ?> row = map(item);
                require(row.containsKey("x") && row.containsKey("y"), "Virtual pipe requires x and y: " + item);
                int vx = number(row.get("x")), vy = number(row.get("y"));
                int rot = num(row, "rotation", 0);
                if (vx < 0 || vy < 0 || vx >= w || vy >= h) continue;
                int px = padLeft + vx * cell;
                int py = padTop + (h - 1 - vy) * cell;
                g.setColor(new Color(0x38, 0xBD, 0xF8, 65));
                g.fillRect(px + 2, py + 2, cell - 4, cell - 4);
                g.setStroke(dashed);
                g.setColor(new Color(0x38, 0xBD, 0xF8));
                g.drawRect(px + 2, py + 2, cell - 4, cell - 4);
                g.setStroke(new BasicStroke(1.5f));
                drawArrow(g, px + cell / 2, py + cell / 2, rot, Math.max(4, cell / 4), new Color(0x7D, 0xD3, 0xFC));
                if (flag(row, "inlet")) {
                    g.setColor(new Color(0x00, 0xE5, 0xFF));
                    g.fillOval(px + cell / 2 - 4, py + cell / 2 - 4, 8, 8);
                }
            }

            // Tiles
            Font labelFont = new Font(Font.SANS_SERIF, Font.BOLD, Math.max(9, Math.min(13, cell / 3)));
            g.setFont(labelFont);
            for (Stile t : sc.tiles) {
                int left = t.x + offset(t.block);
                int bottom = t.y + offset(t.block);
                int size = t.block.size;
                int px = padLeft + left * cell;
                int py = padTop + (h - bottom - size) * cell;
                int bw = size * cell;
                int bh = size * cell;

                Color fill = blockColor(t.block);
                g.setColor(fill);
                g.fillRoundRect(px + 2, py + 2, bw - 4, bh - 4, 6, 6);
                g.setColor(fill.brighter());
                g.setStroke(new BasicStroke(1.5f));
                g.drawRoundRect(px + 2, py + 2, bw - 4, bh - 4, 6, 6);

                if (t.block instanceof Conduit || t.block instanceof LiquidBridge) {
                    drawArrow(g, px + bw / 2, py + bh / 2, t.rotation, Math.max(4, cell / 4), Color.WHITE);
                }

                String tag = shortName(t.block);
                FontMetrics fm = g.getFontMetrics();
                int tw = fm.stringWidth(tag);
                if (tw <= bw - 4) {
                    g.setColor(Color.WHITE);
                    g.drawString(tag, px + (bw - tw) / 2, py + (bh + fm.getAscent() - fm.getDescent()) / 2);
                }
            }

            // Explicit inlets
            for (Object item : list(layout.get("inlets"))) {
                List<Integer> pt = point(item);
                int ix = pt.get(0), iy = pt.get(1);
                if (ix < 0 || iy < 0 || ix >= w || iy >= h) continue;
                int cx = padLeft + ix * cell + cell / 2;
                int cy = padTop + (h - 1 - iy) * cell + cell / 2;
                g.setColor(new Color(0x00, 0xE5, 0xFF));
                g.fillOval(cx - 5, cy - 5, 10, 10);
                g.setColor(Color.WHITE);
                g.drawOval(cx - 5, cy - 5, 10, 10);
            }

            // Bridge links & processor links when annotated
            if (annotated) {
                g.setStroke(new BasicStroke(1.8f));
                for (Object item : list(layout.get("virtual"))) {
                    Map<?, ?> row = map(item);
                    if (row.containsKey("to") && row.containsKey("x") && row.containsKey("y")) {
                        int vx = number(row.get("x")), vy = number(row.get("y"));
                        List<Integer> to = point(row.get("to"));
                        double x1 = padLeft + (vx + 0.5) * cell;
                        double y1 = padTop + (h - 1 - vy + 0.5) * cell;
                        double x2 = padLeft + (to.get(0) + 0.5) * cell;
                        double y2 = padTop + (h - 1 - to.get(1) + 0.5) * cell;
                        g.setColor(new Color(0x38, 0xBD, 0xF8, 210));
                        g.draw(new Line2D.Double(x1, y1, x2, y2));
                    }
                }
                for (Stile t : sc.tiles) {
                    if (t.block instanceof LiquidBridge && t.config instanceof Point2 delta) {
                        double x1 = centerX(padLeft, cell, t);
                        double y1 = centerY(padTop, h, cell, t);
                        double x2 = padLeft + (t.x + delta.x + 0.5) * cell;
                        double y2 = padTop + (h - 1 - (t.y + delta.y) + 0.5) * cell;
                        g.setColor(new Color(0x38, 0xBD, 0xF8, 210));
                        g.draw(new Line2D.Double(x1, y1, x2, y2));
                    }
                    if (t.block instanceof LogicBlock) {
                        Blueprints.Config cfg = decode(t.config);
                        double x1 = centerX(padLeft, cell, t);
                        double y1 = centerY(padTop, h, cell, t);
                        for (LogicBlock.LogicLink link : cfg.links()) {
                            int tx = t.x + link.x, ty = t.y + link.y;
                            Stile target = sc.tiles.find(s -> s.x == tx && s.y == ty);
                            double x2 = target != null ? centerX(padLeft, cell, target) : padLeft + (tx + 0.5) * cell;
                            double y2 = target != null ? centerY(padTop, h, cell, target) : padTop + (h - 1 - ty + 0.5) * cell;
                            g.setColor(new Color(0xFB, 0xBF, 0x24, 195));
                            g.draw(new Line2D.Double(x1, y1, x2, y2));
                            g.fillOval((int) Math.round(x2) - 3, (int) Math.round(y2) - 3, 6, 6);
                        }
                    }
                }

                // Axes
                Font axisFont = new Font(Font.MONOSPACED, Font.PLAIN, 11);
                g.setFont(axisFont);
                g.setColor(new Color(0x94, 0xA3, 0xB8));
                FontMetrics afm = g.getFontMetrics();
                int step = w > 24 ? 5 : 1;
                for (int x = 0; x < w; x += step) {
                    String s = String.valueOf(x);
                    int px = padLeft + x * cell + (cell - afm.stringWidth(s)) / 2;
                    g.drawString(s, px, padTop + gridH + 15);
                }
                step = h > 24 ? 5 : 1;
                for (int y = 0; y < h; y += step) {
                    String s = String.valueOf(y);
                    int py = padTop + (h - 1 - y) * cell + (cell + afm.getAscent() - afm.getDescent()) / 2;
                    g.drawString(s, padLeft - afm.stringWidth(s) - 6, py);
                }

                // Header
                g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 14));
                g.setColor(new Color(0xF1, 0xF5, 0xF9));
                g.drawString(title, padLeft, 28);

                // Legend
                drawLegend(g, padLeft, imgH - 18);
            }
        } finally {
            g.dispose();
        }

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        if (!ImageIO.write(img, "png", out)) {
            throw new IOException("No PNG ImageIO writer available");
        }
        return out.toByteArray();
    }

    private static int measureAnnotatedWidth(String title) {
        BufferedImage probe = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = probe.createGraphics();
        try {
            g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 14));
            int titleW = g.getFontMetrics().stringWidth(title);
            g.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 11));
            FontMetrics fm = g.getFontMetrics();
            int legendW = 0;
            for (LegendItem item : LEGEND) {
                legendW += 14 + fm.stringWidth(item.label) + 12;
            }
            return Math.max(titleW, legendW);
        } finally {
            g.dispose();
        }
    }

    private static double centerX(int padLeft, int cell, Stile t) {
        return padLeft + (t.x + offset(t.block) + t.block.size / 2.0) * cell;
    }

    private static double centerY(int padTop, int h, int cell, Stile t) {
        return padTop + (h - (t.y + offset(t.block) + t.block.size / 2.0)) * cell;
    }

    private static void drawArrow(Graphics2D g, int cx, int cy, int rot, int len, Color color) {
        int[] dx = {1, 0, -1, 0}, dy = {0, -1, 0, 1};
        int r = Math.floorMod(rot, 4);
        int tx = cx + dx[r] * len;
        int ty = cy + dy[r] * len;
        g.setColor(color);
        g.drawLine(cx - dx[r] * len / 2, cy - dy[r] * len / 2, tx, ty);
        g.fillOval(tx - 2, ty - 2, 4, 4);
    }

    private static Color blockColor(Block b) {
        if (b == Blocks.hyperProcessor) return new Color(0x7C, 0x3A, 0xED);
        if (b instanceof LogicBlock lb) return lb.privileged ? new Color(0x93, 0x33, 0xEA) : new Color(0x25, 0x63, 0xEB);
        if (b instanceof MemoryBlock) return new Color(0x0D, 0x94, 0x88);
        if (b instanceof MessageBlock) return new Color(0xD9, 0x77, 0x06);
        if (b instanceof LogicDisplay) return new Color(0x02, 0x84, 0xC7);
        if (b instanceof LiquidBridge || b instanceof Conduit || b instanceof LiquidRouter) return new Color(0x08, 0x91, 0xB2);
        return new Color(0x47, 0x55, 0x69);
    }

    private static String shortName(Block b) {
        if (b == Blocks.microProcessor) return "uP";
        if (b == Blocks.logicProcessor) return "LP";
        if (b == Blocks.hyperProcessor) return "HP";
        if (b == Blocks.worldProcessor) return "WP";
        if (b == Blocks.memoryCell) return "MC";
        if (b == Blocks.memoryBank) return "MB";
        if (b == Blocks.message) return "MSG";
        if (b == Blocks.logicDisplay) return "DSP";
        if (b == Blocks.largeLogicDisplay) return "LDS";
        if (b == Blocks.switchBlock) return "SW";
        String name = b.name;
        return name.length() <= 4 ? name.toUpperCase(Locale.ROOT) : name.substring(0, 3).toUpperCase(Locale.ROOT);
    }

    private static void drawLegend(Graphics2D g, int x, int y) {
        g.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 11));
        FontMetrics fm = g.getFontMetrics();
        int cur = x;
        for (LegendItem item : LEGEND) {
            g.setColor(item.color);
            g.fillRect(cur, y - 9, 10, 10);
            cur += 14;
            g.setColor(new Color(0xCB, 0xD5, 0xE1));
            g.drawString(item.label, cur, y);
            cur += fm.stringWidth(item.label) + 12;
        }
    }
}
