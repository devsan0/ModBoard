package com.modboard;

import net.minecraft.client.gui.GuiGraphics;

/**
 * Small immediate-mode drawing toolkit: rounded rectangles, gradients, circles and primitive
 * icons. Everything is drawn with {@link GuiGraphics#fill} so it works at any GUI scale and
 * under an active pose transformation.
 *
 * <p>Rounded rectangles are intentionally drawn with as few {@code fill} calls as possible:
 * only the rounded corners are split into scanlines while the flat middle part is emitted as a
 * single quad (or a single {@code fillGradient} call). On big mod packs this reduces thousands
 * of draw commands per frame down to a couple of hundred.</p>
 */
public final class UiDraw {
    private UiDraw() {}

    // ---------------------------------------------------------------------
    // Colours
    // ---------------------------------------------------------------------

    public static int withAlpha(int color, float alpha) {
        int a = Math.max(0, Math.min(255, Math.round(alpha * 255f)));
        return (a << 24) | (color & 0x00FFFFFF);
    }

    public static int lerpColor(int from, int to, float t) {
        t = Math.max(0f, Math.min(1f, t));
        int a = Math.round(((from >>> 24) & 0xFF) + (((to >>> 24) & 0xFF) - ((from >>> 24) & 0xFF)) * t);
        int r = Math.round(((from >>> 16) & 0xFF) + (((to >>> 16) & 0xFF) - ((from >>> 16) & 0xFF)) * t);
        int g = Math.round(((from >>> 8) & 0xFF) + (((to >>> 8) & 0xFF) - ((from >>> 8) & 0xFF)) * t);
        int b = Math.round((from & 0xFF) + ((to & 0xFF) - (from & 0xFF)) * t);
        return (clamp8(a) << 24) | (clamp8(r) << 16) | (clamp8(g) << 8) | clamp8(b);
    }

    private static int clamp8(int value) {
        return Math.max(0, Math.min(255, value));
    }

    // ---------------------------------------------------------------------
    // Rounded rectangles
    // ---------------------------------------------------------------------

    public static void fillRoundedRect(GuiGraphics g, float x, float y, float w, float h, float radius, int color) {
        fillRoundedGradient(g, x, y, w, h, radius, color, color);
    }

    /**
     * Draws a rounded rectangle with a vertical colour gradient. Only the rows that actually
     * have a rounded corner are drawn individually; the flat middle is one gradient fill.
     */
    public static void fillRoundedGradient(GuiGraphics g, float x, float y, float w, float h, float radius, int topColor, int bottomColor) {
        if (w <= 0f || h <= 0f) {
            return;
        }
        int x0 = Math.round(x);
        int y0 = Math.round(y);
        int width = Math.max(1, Math.round(w));
        int height = Math.max(1, Math.round(h));
        float r = Math.max(0f, Math.min(radius, Math.min(width, height) / 2f));

        // Number of rows at the top (and symmetrically at the bottom) that have a non-zero
        // corner inset after pixel rounding. Everything in between is a plain rectangle.
        int cornerRows = 0;
        while (cornerRows < height / 2 && cornerInset(cornerRows, height, r) != 0) {
            cornerRows++;
        }

        if (topColor == bottomColor) {
            fillRoundedSolid(g, x0, y0, width, height, r, cornerRows, topColor);
            return;
        }

        if (cornerRows == 0) {
            g.fillGradient(x0, y0, x0 + width, y0 + height, topColor, bottomColor);
            return;
        }

        for (int row = 0; row < cornerRows; row++) {
            drawGradientRow(g, x0, y0, width, height, r, row, topColor, bottomColor);
            int bottomRow = height - 1 - row;
            drawGradientRow(g, x0, y0, width, height, r, bottomRow, topColor, bottomColor);
        }

        int midTop = cornerRows;
        int midBottom = height - cornerRows;
        if (midBottom > midTop) {
            int c1 = rowColor(topColor, bottomColor, midTop, height);
            int c2 = rowColor(topColor, bottomColor, midBottom - 1, height);
            if (c1 == c2) {
                g.fill(x0, y0 + midTop, x0 + width, y0 + midBottom, c1);
            } else {
                g.fillGradient(x0, y0 + midTop, x0 + width, y0 + midBottom, c1, c2);
            }
        }
    }

    /** Solid rounded rectangle: groups consecutive rows with the same width into one fill. */
    private static void fillRoundedSolid(GuiGraphics g, int x0, int y0, int width, int height,
                                        float r, int cornerRows, int color) {
        if (cornerRows == 0) {
            g.fill(x0, y0, x0 + width, y0 + height, color);
            return;
        }

        // Flat middle.
        int midTop = cornerRows;
        int midBottom = height - cornerRows;
        if (midBottom > midTop) {
            g.fill(x0, y0 + midTop, x0 + width, y0 + midBottom, color);
        }

        // Top corner bands (consecutive rows with the same inset share a single fill).
        int row = 0;
        while (row < cornerRows) {
            int inset = cornerInset(row, height, r);
            int end = row + 1;
            while (end < cornerRows && cornerInset(end, height, r) == inset) {
                end++;
            }
            int right = x0 + width - inset;
            if (right > x0 + inset) {
                g.fill(x0 + inset, y0 + row, right, y0 + end, color);
            }
            row = end;
        }

        // Bottom corner bands.
        row = height - cornerRows;
        while (row < height) {
            int inset = cornerInset(row, height, r);
            int end = row + 1;
            while (end < height && cornerInset(end, height, r) == inset) {
                end++;
            }
            int right = x0 + width - inset;
            if (right > x0 + inset) {
                g.fill(x0 + inset, y0 + row, right, y0 + end, color);
            }
            row = end;
        }
    }

    private static void drawGradientRow(GuiGraphics g, int x0, int y0, int width, int height,
                                        float r, int row, int topColor, int bottomColor) {
        int inset = cornerInset(row, height, r);
        int right = x0 + width - inset;
        if (right <= x0 + inset) {
            return;
        }
        g.fill(x0 + inset, y0 + row, right, y0 + row + 1, rowColor(topColor, bottomColor, row, height));
    }

    private static int rowColor(int topColor, int bottomColor, int row, int height) {
        if (topColor == bottomColor || height <= 1) {
            return topColor;
        }
        float t = row / (float) (height - 1);
        return lerpColor(topColor, bottomColor, t);
    }

    /** Horizontal inset of a rounded corner at {@code row}, in whole pixels. */
    private static int cornerInset(int row, int height, float r) {
        if (r <= 0f) {
            return 0;
        }
        float cy = row + 0.5f;
        float inset;
        if (cy < r) {
            float dy = r - cy;
            inset = r - (float) Math.sqrt(Math.max(0f, r * r - dy * dy));
        } else if (cy > height - r) {
            float dy = cy - (height - r);
            inset = r - (float) Math.sqrt(Math.max(0f, r * r - dy * dy));
        } else {
            return 0;
        }
        return Math.round(inset);
    }

    /**
     * Draws a rounded panel with a border: the outer rounded shape is filled with the border
     * colour and the inner rounded shape with a vertical gradient.
     */
    public static void roundedPanel(GuiGraphics g, float x, float y, float w, float h, float radius,
                                    int borderColor, int fillTop, int fillBottom, float borderThickness) {
        if (w <= 0f || h <= 0f) {
            return;
        }
        float border = Math.max(0f, Math.min(borderThickness, Math.min(w, h) / 2f));
        if (border > 0f) {
            fillRoundedRect(g, x, y, w, h, radius, borderColor);
            fillRoundedGradient(g, x + border, y + border, w - border * 2f, h - border * 2f,
                    Math.max(0f, radius - border), fillTop, fillBottom);
        } else {
            fillRoundedGradient(g, x, y, w, h, radius, fillTop, fillBottom);
        }
    }

    // ---------------------------------------------------------------------
    // Circles and lines
    // ---------------------------------------------------------------------

    public static void fillCircle(GuiGraphics g, float cx, float cy, float radius, int color) {
        if (radius <= 0f) {
            return;
        }
        int minY = (int) Math.floor(cy - radius);
        int maxY = (int) Math.ceil(cy + radius);
        for (int y = minY; y < maxY; y++) {
            float dy = (y + 0.5f) - cy;
            float sq = radius * radius - dy * dy;
            if (sq <= 0f) {
                continue;
            }
            float half = (float) Math.sqrt(sq);
            int left = Math.round(cx - half);
            int right = Math.round(cx + half);
            if (right > left) {
                g.fill(left, y, right, y + 1, color);
            }
        }
    }

    public static void strokeCircle(GuiGraphics g, float cx, float cy, float radius, float thickness, int color) {
        if (radius <= 0f || thickness <= 0f) {
            return;
        }
        float inner = Math.max(0f, radius - Math.min(thickness, radius));
        int minY = (int) Math.floor(cy - radius);
        int maxY = (int) Math.ceil(cy + radius);
        for (int y = minY; y < maxY; y++) {
            float dy = (y + 0.5f) - cy;
            float outerSq = radius * radius - dy * dy;
            if (outerSq <= 0f) {
                continue;
            }
            float outer = (float) Math.sqrt(outerSq);
            if (Math.abs(dy) < inner) {
                float innerHalf = (float) Math.sqrt(Math.max(0f, inner * inner - dy * dy));
                int leftOuter = Math.round(cx - outer);
                int leftInner = Math.round(cx - innerHalf);
                if (leftInner > leftOuter) {
                    g.fill(leftOuter, y, leftInner, y + 1, color);
                }
                int rightInner = Math.round(cx + innerHalf);
                int rightOuter = Math.round(cx + outer);
                if (rightOuter > rightInner) {
                    g.fill(rightInner, y, rightOuter, y + 1, color);
                }
            } else {
                int left = Math.round(cx - outer);
                int right = Math.round(cx + outer);
                if (right > left) {
                    g.fill(left, y, right, y + 1, color);
                }
            }
        }
    }

    public static void fillLine(GuiGraphics g, float x1, float y1, float x2, float y2, float thickness, int color) {
        float dx = x2 - x1;
        float dy = y2 - y1;
        int steps = Math.max(1, (int) Math.ceil(Math.max(Math.abs(dx), Math.abs(dy))));
        float half = Math.max(0.5f, thickness / 2f);
        for (int i = 0; i <= steps; i++) {
            float t = i / (float) steps;
            float px = x1 + dx * t;
            float py = y1 + dy * t;
            int x0 = Math.round(px - half);
            int y0 = Math.round(py - half);
            int x3 = Math.round(px + half);
            int y3 = Math.round(py + half);
            if (x3 > x0 && y3 > y0) {
                g.fill(x0, y0, x3, y3, color);
            }
        }
    }

    // ---------------------------------------------------------------------
    // Icons
    // ---------------------------------------------------------------------

    /** Folder icon inside a {@code size x size} box. */
    public static void drawFolderIcon(GuiGraphics g, float x, float y, float size, int color) {
        float tabW = size * 0.46f;
        float tabH = size * 0.26f;
        fillRoundedRect(g, x, y + size * 0.10f, tabW, tabH + 3f, 1.5f, color);
        fillRoundedRect(g, x, y + size * 0.26f, size, size * 0.62f, 2.2f, color);
        // Subtle inner cut-out line to make the folder silhouette more readable.
        int cut = withAlpha(0xFF0B1020, 0.28f);
        g.fill(Math.round(x + 2f), Math.round(y + size * 0.42f), Math.round(x + size - 2f), Math.round(y + size * 0.42f) + 1, cut);
    }

    /** Magnifying glass icon centred around the given point. */
    public static void drawSearchIcon(GuiGraphics g, float cx, float cy, int color) {
        strokeCircle(g, cx, cy, 4.2f, 1.5f, color);
        fillLine(g, cx + 3.0f, cy + 3.0f, cx + 6.4f, cy + 6.4f, 1.6f, color);
    }

    public static void drawCloseIcon(GuiGraphics g, float cx, float cy, float size, float thickness, int color) {
        float half = size / 2f;
        fillLine(g, cx - half, cy - half, cx + half, cy + half, thickness, color);
        fillLine(g, cx + half, cy - half, cx - half, cy + half, thickness, color);
    }

    /** Small ">" chevron inside a {@code w x h} box, e.g. 4x7. */
    public static void drawChevronRight(GuiGraphics g, float x, float y, float w, float h, float thickness, int color) {
        fillLine(g, x, y, x + w, y + h / 2f, thickness, color);
        fillLine(g, x + w, y + h / 2f, x, y + h, thickness, color);
    }

    /** Three descending bars used as a sorting icon. */
    public static void drawSortIcon(GuiGraphics g, float x, float y, int color) {
        fillRoundedRect(g, x, y, 10f, 1.6f, 0.8f, color);
        fillRoundedRect(g, x, y + 3.4f, 7f, 1.6f, 0.8f, color);
        fillRoundedRect(g, x, y + 6.8f, 4f, 1.6f, 0.8f, color);
    }
}
