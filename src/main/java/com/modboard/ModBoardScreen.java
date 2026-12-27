package com.modboard;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import javax.annotation.Nullable;
import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.client.gui.ConfigurationScreen;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;
import org.lwjgl.glfw.GLFW;

/**
 * Full-screen mod menu: a two/three-column adaptive grid of mod cards with smooth wheel
 * scrolling, search, sorting, mod settings access and a card-scale slider.
 */
public final class ModBoardScreen extends Screen {
    // ---------------------------------------------------------------------
    // Layout constants
    // ---------------------------------------------------------------------
    private static final int MAX_CONTENT_WIDTH = 1260;
    private static final int FOOTER_H = 58;
    private static final int BTN_H = 28;
    private static final int MAX_FOOTER_CONTROL_W = 360; // cap for the two equal footer controls
    private static final int FOOTER_GAP = 12;
    private static final float CARD_GAP = 12f; // physical px between cards
    private static final float CARD_PAD = 13f;
    private static final float CARD_ICON = 56f;
    private static final float CARD_ICON_GAP = 10f;
    private static final float CARD_RADIUS = 9f;
    private static final int LINE = 9; // Minecraft font line height
    private static final int SCROLLBAR_GUTTER = 12;
    private static final float WHEEL_STEP = 82f;
    private static final long TOAST_DURATION_MS = 2600L;
    private static final long DOUBLE_CLICK_MS = 300L;

    // ---------------------------------------------------------------------
    // Model & state
    // ---------------------------------------------------------------------
    private final Screen parent;
    private final List<ModEntry> allMods;
    private final int settingsModCount;
    private final List<ModEntry> filtered = new ArrayList<>();
    private final List<CardLayout> cards = new ArrayList<>();
    private final Map<String, Float> hoverStates = new HashMap<>();

    private String searchQuery = "";
    @Nullable
    private EditBox searchBox;
    private boolean suppressSearchCallback;
    private boolean searchFocused;

    private ModBoardConfig.SortMode sortMode = ModBoardConfig.SortMode.NAME_ASC;
    private float cardScale = 1.0f;

    // Smooth scrolling state (physical pixels of the list viewport).
    private float scrollTarget;
    private float scrollCurrent;
    private float maxScroll;
    private float totalContentHeight;

    // Drag state.
    private boolean sliderDragging;
    private long lastSliderClickMs;
    private boolean scrollbarDragging;
    private float scrollbarGrabOffset;

    // Hover animations.
    private float hSort;
    private float hFolder;
    private float hDone;
    private float hSlider;
    private float hScrollbar;
    private float hSearchClear;
    private float hDetailClose;
    private float hModalClose;
    private float hModalConfig;

    // Frame timing.
    private long lastFrameNanos;

    // Toast message.
    private String toastText = "";
    private int toastColor = UiTheme.INFO;
    private long toastStartMs;

    // Detail modal (shown for mods that have no config screen).
    @Nullable
    private ModEntry detailEntry;
    private final List<DetailLine> detailLines = new ArrayList<>();
    private final List<String> detailTitleLines = new ArrayList<>();
    private String detailMeta = "";
    private float detailContentHeight;
    private float detailScrollTarget;
    private float detailScrollCurrent;
    private float detailMaxScroll;
    private float detailBodyViewH;
    private boolean detailHasConfigBtn;

    // ---------------------------------------------------------------------
    // Geometry (recomputed when the screen is initialized or resized)
    // ---------------------------------------------------------------------
    private boolean compactHeader;
    private int headerH;
    private int contentLeft;
    private int contentRight;
    private int contentWidth;
    private int gridWidth;
    private int gridRight;
    private int titleX;
    private int titleY;
    private int subtitleY;
    private int titleMaxW;
    private int subtitleMaxW;
    private int searchBoxX;
    private int searchBoxY;
    private int searchBoxW;
    private int searchBoxH;
    private int searchClearX;
    private int searchClearY;
    private static final int SEARCH_CLEAR_SIZE = 18;
    private int sortX;
    private int sortY;
    private int sortW;
    private int sortH;
    private int folderX;
    private int folderY;
    private int folderW;
    private int folderH;
    private String folderLabel = "";
    private int sliderX;
    private int sliderY;
    private int sliderW;
    private int sliderH;
    private int doneX;
    private int doneY;
    private int doneW;
    private int doneH;
    private int listTop;
    private int listBottom;
    private int scrollbarHitX;
    private int scrollbarHitRight;
    private int sbTrackX;
    private int sbTrackY;
    private int sbTrackW;
    private int sbTrackH;

    // Modal geometry.
    private int detailPanelX;
    private int detailPanelY;
    private int detailPanelW;
    private int detailPanelH;
    private int detailCloseX;
    private int detailCloseY;
    private static final int DETAIL_CLOSE_SIZE = 20;
    private int detailBodyX;
    private int detailBodyY;
    private int detailBodyW;
    private int detailBodyH;
    private int modalCloseX;
    private int modalCloseY;
    private int modalCloseW;
    private int modalCloseH;
    private int modalConfigX;
    private int modalConfigY;
    private int modalConfigW;
    private int modalConfigH;

    public ModBoardScreen(@Nullable Screen parent) {
        super(Component.translatable("modboard.title"));
        this.parent = parent;
        this.allMods = ModEntry.loadAll();
        this.settingsModCount = (int) allMods.stream().filter(ModEntry::hasConfigScreen).count();
    }

    // =====================================================================
    // Initialization & layout
    // =====================================================================

    @Override
    protected void init() {
        if (!sliderDragging) {
            this.cardScale = (float) ModBoardConfig.getCardScale();
        }
        this.sortMode = ModBoardConfig.getSortMode();
        this.searchFocused = false;
        this.searchBox = createSearchBox();

        recomputeGeometry();
        rebuildLayout(true);
    }

    private EditBox createSearchBox() {
        EditBox box = new EditBox(this.font, 0, 0, 100, 12, Component.translatable("modboard.search.hint"));
        box.setBordered(false);
        box.setMaxLength(64);
        box.setCanLoseFocus(true);
        box.setTextColor(0xFFF1F5F9);
        box.setTextColorUneditable(UiTheme.TEXT_MUTED);
        box.setResponder(this::onSearchChanged);
        suppressSearchCallback = true;
        box.setValue(searchQuery);
        suppressSearchCallback = false;
        box.setFocused(false);
        return box;
    }

    private void onSearchChanged(String value) {
        if (suppressSearchCallback) {
            return;
        }
        if (value.equals(searchQuery)) {
            return;
        }
        searchQuery = value;
        if (detailEntry == null) {
            rebuildLayout(false);
        }
    }

    private void recomputeGeometry() {
        int margin = width >= 1100 ? 36 : width >= 600 ? 24 : 14;
        contentWidth = Math.max(120, Math.min(width - margin * 2, MAX_CONTENT_WIDTH));
        contentLeft = (width - contentWidth) / 2;
        contentRight = contentLeft + contentWidth;
        gridWidth = Math.max(80, contentWidth - SCROLLBAR_GUTTER);
        gridRight = contentLeft + gridWidth;
        scrollbarHitX = gridRight;
        scrollbarHitRight = contentRight;

        compactHeader = contentWidth < 520;
        headerH = compactHeader ? 88 : 62;
        titleX = contentLeft + 12;
        titleY = compactHeader ? 6 : 12;
        subtitleY = compactHeader ? 26 : 35;

        String doneLabel = I18n.get("modboard.done");
        sortW = 94;
        if (compactHeader) {
            // Row 1: title + subtitle on the left, Done on the right.
            // Row 2: full-width search field with the sort button next to it.
            doneW = Math.max(72, font.width(doneLabel) + 28);
            doneH = 28;
            doneX = contentRight - doneW;
            doneY = 6;
            sortH = 28;
            sortX = contentRight - sortW;
            sortY = 46;
            searchBoxX = contentLeft;
            searchBoxY = 46;
            searchBoxW = Math.max(80, contentWidth - sortW - 8);
            searchBoxH = 28;
            titleMaxW = Math.max(40, doneX - 10 - titleX);
            subtitleMaxW = Math.max(40, doneX - 10 - titleX);
        } else {
            // Single row: title on the left, then [search] [sort] [Done] on the right.
            doneW = Math.max(80, font.width(doneLabel) + 32);
            doneH = 28;
            doneX = contentRight - doneW;
            doneY = (headerH - doneH) / 2;
            sortH = 28;
            sortX = doneX - 8 - sortW;
            sortY = (headerH - sortH) / 2;
            int searchW = Mth.clamp(Math.round(contentWidth * 0.30f), 150, 260);
            searchBoxX = sortX - 8 - searchW;
            searchBoxY = (headerH - 28) / 2;
            searchBoxW = searchW;
            searchBoxH = 28;
            titleMaxW = Math.max(40, searchBoxX - 10 - titleX);
            subtitleMaxW = Math.max(40, searchBoxX - 10 - titleX);
        }

        searchClearX = searchBoxX + searchBoxW - 24;
        searchClearY = searchBoxY + 5;

        listTop = headerH + 2;
        listBottom = Math.max(listTop + 12, height - FOOTER_H - 2);
        sbTrackX = gridRight + 4;
        sbTrackY = listTop + 2;
        sbTrackW = 4;
        sbTrackH = Math.max(0, listBottom - listTop - 4);

        // Footer controls: two identical-width controls ([Open mods folder] and the scale
        // slider) placed side by side with a small gap and mirrored around the centre.
        int rowY = height - FOOTER_H + (FOOTER_H - BTN_H) / 2;
        String fullFolder = I18n.get("modboard.open_mods_folder");
        String shortFolder = I18n.get("modboard.open_mods_folder.short");
        String tinyFolder = I18n.get("modboard.open_mods_folder.tiny");

        int equalW = Math.max(72, Math.min(MAX_FOOTER_CONTROL_W, (contentWidth - FOOTER_GAP) / 2));
        int totalW = equalW * 2 + FOOTER_GAP;
        int startX = contentLeft + Math.max(0, (contentWidth - totalW) / 2);
        if (folderButtonWidth(fullFolder, 12) <= equalW) {
            folderLabel = fullFolder;
        } else if (folderButtonWidth(shortFolder, 12) <= equalW) {
            folderLabel = shortFolder;
        } else {
            folderLabel = tinyFolder;
        }

        folderX = startX;
        folderY = rowY;
        folderW = equalW;
        folderH = BTN_H;
        sliderX = startX + equalW + FOOTER_GAP;
        sliderY = rowY;
        sliderW = equalW;
        sliderH = BTN_H;

        positionSearchBox();
    }

    private int folderButtonWidth(String label, int horizontalPadding) {
        return horizontalPadding * 2 + 14 + 6 + font.width(label);
    }

    private void positionSearchBox() {
        if (searchBox == null) {
            return;
        }
        searchBox.setX(searchBoxX + 28);
        searchBox.setY(searchBoxY + (searchBoxH - 8) / 2);
        searchBox.setWidth(Math.max(20, searchBoxW - 28 - 26));
    }

    /**
     * Rebuilds the filtered & sorted card list, its masonry layout and all dependent scroll
     * limits. With {@code preserveScroll} the relative scroll position is kept (used when the
     * window is resized or the card scale changes); otherwise the list scrolls back to the top.
     */
    private void rebuildLayout(boolean preserveScroll) {
        float oldMax = maxScroll;
        float oldTarget = scrollTarget;
        float oldCurrent = scrollCurrent;
        float oldDetailMax = detailMaxScroll;
        float oldDetailTarget = detailScrollTarget;
        float oldDetailCurrent = detailScrollCurrent;

        String query = searchQuery.trim().toLowerCase(Locale.ROOT);
        filtered.clear();
        for (ModEntry mod : allMods) {
            if (mod.matches(query)) {
                filtered.add(mod);
            }
        }
        filtered.sort(ModEntry.comparator(sortMode));

        for (CardLayout layout : cards) {
            hoverStates.put(layout.entry.id(), layout.hover);
        }
        cards.clear();

        float scale = Math.max(0.1f, cardScale);
        float virtualW = Math.max(40f, gridWidth / scale);
        float virtualGap = CARD_GAP / scale;
        int columns = virtualW >= 920f ? 3 : virtualW >= 420f ? 2 : 1;
        float cardW = (virtualW - virtualGap * (columns - 1)) / columns;
        float[] columnHeights = new float[columns];

        for (ModEntry mod : filtered) {
            CardLayout layout = buildCard(mod, cardW);
            int column = 0;
            for (int c = 1; c < columns; c++) {
                if (columnHeights[c] < columnHeights[column] - 0.01f) {
                    column = c;
                }
            }
            layout.vx = column * (cardW + virtualGap);
            layout.vy = columnHeights[column];
            layout.hover = hoverStates.getOrDefault(mod.id(), 0f);
            columnHeights[column] += layout.vh + virtualGap;
            cards.add(layout);
        }

        float tallest = 0f;
        for (float h : columnHeights) {
            tallest = Math.max(tallest, h);
        }
        float totalVirtual = cards.isEmpty() ? 0f : Math.max(0f, tallest - virtualGap);
        totalContentHeight = totalVirtual * scale;
        float viewH = Math.max(0, listBottom - listTop);
        maxScroll = Math.max(0f, totalContentHeight - viewH);

        if (preserveScroll) {
            if (oldMax > 0.5f && maxScroll > 0.5f) {
                float ratio = Mth.clamp(oldTarget / oldMax, 0f, 1f);
                scrollTarget = ratio * maxScroll;
                scrollCurrent = ratio * maxScroll;
            } else {
                scrollTarget = Mth.clamp(oldTarget, 0f, maxScroll);
                scrollCurrent = Mth.clamp(oldCurrent, 0f, maxScroll);
            }
            if (maxScroll <= 0.5f) {
                scrollTarget = 0f;
                scrollCurrent = 0f;
            }
        } else {
            scrollTarget = 0f;
            scrollCurrent = 0f;
        }

        if (detailEntry != null) {
            layoutDetailGeometry();
            rebuildDetailContent();
            if (preserveScroll && oldDetailMax > 0.5f && detailMaxScroll > 0.5f) {
                float ratio = Mth.clamp(oldDetailTarget / oldDetailMax, 0f, 1f);
                detailScrollTarget = ratio * detailMaxScroll;
                detailScrollCurrent = ratio * detailMaxScroll;
            } else if (!preserveScroll) {
                detailScrollTarget = 0f;
                detailScrollCurrent = 0f;
            } else {
                detailScrollTarget = Mth.clamp(oldDetailTarget, 0f, detailMaxScroll);
                detailScrollCurrent = Mth.clamp(oldDetailCurrent, 0f, detailMaxScroll);
            }
        }
    }

    private CardLayout buildCard(ModEntry entry, float cardW) {
        float textX = CARD_PAD + CARD_ICON + CARD_ICON_GAP;
        int textW = Math.max(36, Math.round(cardW - textX - CARD_PAD));

        ModEntry.CardText text = entry.cardText(font, textW);
        List<String> titleLines = text.titleLines();
        List<String> descLines = text.descLines();

        float rightH = titleLines.size() * LINE + 1f + LINE + 3f + descLines.size() * LINE;
        float contentH = Math.max(CARD_ICON, rightH);
        float actionY = CARD_PAD + contentH + 7f;
        float cardH = actionY + 10f + 10f;
        return new CardLayout(entry, cardW, cardH, titleLines, text.meta(), descLines, actionY);
    }

    // =====================================================================
    // Rendering
    // =====================================================================

    @Override
    @SuppressWarnings("deprecation")
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        long now = System.nanoTime();
        float dt = lastFrameNanos == 0L ? 1f / 60f : Math.min(0.05f, (now - lastFrameNanos) / 1_000_000_000f);
        lastFrameNanos = now;

        // Frame-rate independent exponential smoothing of the scroll position.
        scrollCurrent = damp(scrollCurrent, scrollTarget, scrollbarDragging ? 26f : 13f, dt);
        if (Math.abs(scrollTarget - scrollCurrent) < 0.05f) {
            scrollCurrent = scrollTarget;
        }
        detailScrollCurrent = damp(detailScrollCurrent, detailScrollTarget, 15f, dt);
        if (Math.abs(detailScrollTarget - detailScrollCurrent) < 0.05f) {
            detailScrollCurrent = detailScrollTarget;
        }

        ModLogos.beginFrame();
        this.renderBackground(g, mouseX, mouseY, partialTick);

        // drawManaged() lets Minecraft batch all GUI quads into a single buffer instead of
        // flushing after every fill()/drawString() call. On big mod packs that is the difference
        // between thousands of draw calls per frame and just a handful.
        g.drawManaged(() -> {
            // Translucent full-screen tint over the blurred panorama / world.
            g.fillGradient(0, 0, width, height, 0xB80A0F1C, 0xE6080B15);
            g.fillGradient(0, 0, width, 140, 0x1F38BDF8, 0x0038BDF8);

            drawHeader(g, mouseX, mouseY, dt);
            drawList(g, mouseX, mouseY, dt);
            drawFooter(g, mouseX, mouseY, dt);
            if (detailEntry != null) {
                drawDetailModal(g, mouseX, mouseY, dt);
            }
            drawToast(g);
        });
    }

    // ------------------------------ Header ------------------------------

    private void drawHeader(GuiGraphics g, int mouseX, int mouseY, float dt) {
        boolean interactive = detailEntry == null;
        hSort = damp(hSort, interactive && inRect(mouseX, mouseY, sortX, sortY, sortW, sortH) ? 1f : 0f, 16f, dt);
        hDone = damp(hDone, interactive && inRect(mouseX, mouseY, doneX, doneY, doneW, doneH) ? 1f : 0f, 16f, dt);
        hSearchClear = damp(hSearchClear, interactive && hasSearchText() && inRect(mouseX, mouseY, searchClearX, searchClearY, SEARCH_CLEAR_SIZE, SEARCH_CLEAR_SIZE) ? 1f : 0f, 18f, dt);

        g.fillGradient(0, 0, width, headerH + 16, 0xA6070B14, 0x00070B14);
        g.fill(contentLeft, headerH, contentRight, headerH + 1, 0x1FFFFFFF);

        // Accent bar next to the title.
        int barY = titleY + 1;
        int barH = subtitleY + LINE - 1 - barY;
        UiDraw.fillRoundedGradient(g, contentLeft, barY, 4f, barH, 2f, UiTheme.ACCENT_A, UiTheme.ACCENT_B);

        // Title, drawn at 2x from the scaled pose.
        String title = getTitle().getString();
        String fittedTitle = ModText.ellipsize(font, title, Math.max(20, titleMaxW / 2), true);
        g.pose().pushPose();
        g.pose().translate(titleX, titleY, 0f);
        g.pose().scale(2f, 2f, 1f);
        g.drawString(font, Component.literal(fittedTitle).withStyle(ChatFormatting.BOLD), 0, 0, UiTheme.TEXT_PRIMARY, true);
        g.pose().popPose();

        // Subtitle with counts.
        String subtitle = ModText.ellipsize(font, buildSubtitle(), subtitleMaxW, false);
        g.drawString(font, subtitle, titleX, subtitleY, UiTheme.TEXT_SECONDARY, true);

        drawSearchBox(g, mouseX, mouseY, dt, interactive);
        drawSortButton(g, mouseX, mouseY);

        // Primary "Done" button lives in the header so the footer stays symmetric.
        drawButtonBase(g, doneX, doneY, doneW, doneH, hDone, true, false, 8f);
        String doneLabel = I18n.get("modboard.done");
        g.drawString(font, doneLabel, doneX + (doneW - font.width(doneLabel)) / 2, doneY + (doneH - 8) / 2, 0xFFFFFFFF, true);
    }

    private String buildSubtitle() {
        if (!searchQuery.trim().isEmpty()) {
            return I18n.get("modboard.subtitle.search", filtered.size(), allMods.size());
        }
        return I18n.get("modboard.subtitle.loaded", allMods.size(), settingsModCount);
    }

    private void drawSearchBox(GuiGraphics g, int mouseX, int mouseY, float dt, boolean interactive) {
        // Soft accent glow when focused.
        if (searchFocused) {
            UiDraw.fillRoundedRect(g, searchBoxX - 2f, searchBoxY - 2f, searchBoxW + 4f, searchBoxH + 4f, 10f,
                    UiDraw.withAlpha(UiTheme.ACCENT_A, 0.20f));
        }
        int border = searchFocused ? UiTheme.ACCENT_A : 0x33FFFFFF;
        UiDraw.roundedPanel(g, searchBoxX, searchBoxY, searchBoxW, searchBoxH, 8f, border,
                UiTheme.INPUT_TOP, UiTheme.INPUT_BOTTOM, 1f);

        int iconColor = searchFocused ? UiTheme.ACCENT_A : UiTheme.TEXT_MUTED;
        UiDraw.drawSearchIcon(g, searchBoxX + 14f, searchBoxY + 13.5f, iconColor);

        int textY = searchBoxY + (searchBoxH - 8) / 2;
        boolean hasText = hasSearchText();
        if (searchBox != null) {
            if (searchBox.getValue().isEmpty()) {
                g.drawString(font, I18n.get("modboard.search.hint"), searchBoxX + 28, textY, UiTheme.TEXT_DIM, false);
            }
            searchBox.renderWidget(g, mouseX, mouseY, 0f);
        }

        if (hasText) {
            int clearColor = UiDraw.lerpColor(UiTheme.TEXT_MUTED, UiTheme.TEXT_PRIMARY, hSearchClear);
            if (hSearchClear > 0.01f) {
                UiDraw.fillRoundedRect(g, searchClearX + 1f, searchClearY + 1f, SEARCH_CLEAR_SIZE - 2f, SEARCH_CLEAR_SIZE - 2f, 5f,
                        UiDraw.withAlpha(0xFFFFFFFF, 0.08f * hSearchClear));
            }
            UiDraw.drawCloseIcon(g, searchClearX + SEARCH_CLEAR_SIZE / 2f, searchClearY + SEARCH_CLEAR_SIZE / 2f, 7f, 1.5f, clearColor);
        }
    }

    private void drawSortButton(GuiGraphics g, int mouseX, int mouseY) {
        drawButtonBase(g, sortX, sortY, sortW, sortH, hSort, false, false, 8f);
        String label = I18n.get(sortMode.translationKey());
        int iconW = 10;
        int gap = 5;
        int contentW = iconW + gap + font.width(label);
        int startX = sortX + (sortW - contentW) / 2;
        int centerY = sortY + sortH / 2;
        UiDraw.drawSortIcon(g, startX, centerY - 4f, UiDraw.lerpColor(UiTheme.ACCENT_A, 0xFFFFFFFF, hSort * 0.4f));
        g.drawString(font, label, startX + iconW + gap, sortY + (sortH - 8) / 2, UiTheme.TEXT_PRIMARY, true);
    }

    // ------------------------------ List ------------------------------

    private void drawList(GuiGraphics g, int mouseX, int mouseY, float dt) {
        boolean interactive = detailEntry == null;
        CardLayout hovered = interactive ? cardAt(mouseX, mouseY) : null;
        for (CardLayout layout : cards) {
            float target = layout == hovered ? 1f : 0f;
            layout.hover = damp(layout.hover, target, 16f, dt);
            if (Math.abs(layout.hover - target) < 0.005f) {
                layout.hover = target;
            }
        }

        if (filtered.isEmpty()) {
            drawEmptyState(g);
            return;
        }

        g.enableScissor(contentLeft, listTop, gridRight, listBottom);
        g.pose().pushPose();
        g.pose().translate(contentLeft, listTop - scrollCurrent, 0f);
        g.pose().scale(cardScale, cardScale, 1f);

        for (CardLayout layout : cards) {
            float physicalTop = listTop + layout.vy * cardScale - scrollCurrent;
            float physicalBottom = physicalTop + layout.vh * cardScale;
            if (physicalBottom < listTop - 8f || physicalTop > listBottom + 8f) {
                continue;
            }
            renderCard(g, layout);
        }

        g.pose().popPose();
        g.disableScissor();

        drawScrollbar(g, mouseX, mouseY, dt, interactive);
    }

    private void renderCard(GuiGraphics g, CardLayout layout) {
        ModEntry entry = layout.entry;
        float hover = layout.hover;
        float x = layout.vx;
        float y = layout.vy;
        float w = layout.vw;
        float h = layout.vh;
        int accent = entry.accent();

        g.pose().pushPose();
        g.pose().translate(0f, -1.5f * hover, 0f);

        // Soft layered drop shadow, growing on hover.
        UiDraw.fillRoundedRect(g, x + 1f, y + 3f + hover * 2f, w - 2f, h, CARD_RADIUS,
                UiDraw.withAlpha(0xFF000000, 0.16f + 0.14f * hover));
        UiDraw.fillRoundedRect(g, x + 4f, y + 5f + hover * 2f, w - 8f, h - 1f, CARD_RADIUS - 1f,
                UiDraw.withAlpha(0xFF000000, 0.12f));

        int border = UiDraw.lerpColor(UiTheme.BORDER_SUBTLE, UiDraw.withAlpha(accent, 0.95f), hover);
        int bgTop = UiDraw.lerpColor(UiTheme.CARD_TOP, UiTheme.CARD_TOP_HOVER, hover);
        int bgBottom = UiDraw.lerpColor(UiTheme.CARD_BOTTOM, UiTheme.CARD_BOTTOM_HOVER, hover);
        UiDraw.roundedPanel(g, x, y, w, h, CARD_RADIUS, border, bgTop, bgBottom, 1f);

        // Icon frame with logo or initials placeholder.
        drawIcon(g, entry, x + CARD_PAD, y + CARD_PAD, CARD_ICON, hover);

        // Text block.
        float tx = x + CARD_PAD + CARD_ICON + CARD_ICON_GAP;
        float ty = y + CARD_PAD;
        int titleColor = UiDraw.lerpColor(UiTheme.TEXT_PRIMARY, 0xFFFFFFFF, hover);
        for (String line : layout.titleLines) {
            g.drawString(font, Component.literal(line).withStyle(ChatFormatting.BOLD), Math.round(tx), Math.round(ty), titleColor, true);
            ty += LINE;
        }
        ty += 1f;
        g.drawString(font, layout.meta, Math.round(tx), Math.round(ty), UiTheme.TEXT_MUTED, true);
        ty += LINE + 3f;
        int descColor = UiDraw.lerpColor(UiTheme.TEXT_SECONDARY, 0xFFDCE5F2, hover * 0.8f);
        for (String line : layout.descLines) {
            g.drawString(font, line, Math.round(tx), Math.round(ty), descColor, true);
            ty += LINE;
        }

        // Separator and action row.
        float actionY = y + layout.actionY;
        UiDraw.fillRoundedRect(g, x + CARD_PAD, actionY - 5f, w - CARD_PAD * 2f, 1f, 0.5f, 0x1AFFFFFF);
        int actionColor = UiDraw.lerpColor(accent, 0xFFFFFFFF, hover * 0.65f);
        UiDraw.fillCircle(g, x + CARD_PAD + 2.5f, actionY + 4.5f, 2.2f, accent);
        String action = I18n.get(entry.hasConfigScreen() ? "modboard.card.open_config" : "modboard.card.details");
        g.drawString(font, action, Math.round(x + CARD_PAD + 10f), Math.round(actionY), actionColor, true);
        float chevronX = x + CARD_PAD + 10f + font.width(action) + 4f + hover * 1.5f;
        UiDraw.drawChevronRight(g, chevronX, actionY + 1.5f, 3.5f, 5f, 1.3f, actionColor);

        g.pose().popPose();
    }

    private void drawIcon(GuiGraphics g, ModEntry entry, float x, float y, float size, float hover) {
        int accent = entry.accent();
        float radius = size >= 50f ? 10f : 8f;
        float inset = size >= 50f ? 4f : 3f;

        int iconBorder = UiDraw.lerpColor(UiDraw.withAlpha(accent, 0.50f), UiDraw.withAlpha(accent, 0.95f), hover);
        int iconTop = UiDraw.lerpColor(UiDraw.lerpColor(0xFF172033, accent, 0.16f), UiDraw.lerpColor(0xFF172033, accent, 0.24f), hover);
        int iconBottom = UiDraw.lerpColor(UiDraw.lerpColor(0xFF0E1422, accent, 0.10f), UiDraw.lerpColor(0xFF0E1422, accent, 0.16f), hover);
        UiDraw.roundedPanel(g, x, y, size, size, radius, iconBorder, iconTop, iconBottom, 1f);

        float innerX = x + inset;
        float innerY = y + inset;
        float innerS = size - inset * 2f;
        float innerRadius = Math.max(2f, radius - inset * 0.6f);
        ModLogos.Logo logo = ModLogos.get(entry);
        if (logo != null) {
            UiDraw.fillRoundedRect(g, innerX, innerY, innerS, innerS, innerRadius, 0xFF0B101B);
            // blit() draws immediately instead of using the managed batch, so flush the pending
            // card fills first to keep the logo on top of them.
            g.flush();
            g.blitInscribed(logo.texture(), Math.round(innerX), Math.round(innerY),
                    Math.round(innerS), Math.round(innerS), logo.width(), logo.height(), true, true);
        } else {
            int fallbackTop = UiDraw.lerpColor(accent, 0xFF0B1020, 0.18f);
            int fallbackBottom = UiDraw.lerpColor(accent, 0xFF0B1020, 0.58f);
            UiDraw.fillRoundedGradient(g, innerX, innerY, innerS, innerS, innerRadius, fallbackTop, fallbackBottom);
            String initials = ModText.initials(entry.displayName());
            float textScale = initials.length() <= 1 ? 2.4f : 2f;
            g.pose().pushPose();
            g.pose().translate(innerX + innerS / 2f, innerY + innerS / 2f, 0f);
            g.pose().scale(textScale, textScale, 1f);
            int textW = font.width(initials);
            g.drawString(font, initials, -textW / 2f, -4f, 0xFFFFFFFF, true);
            g.pose().popPose();
        }
    }

    private void drawEmptyState(GuiGraphics g) {
        int cx = contentLeft + gridWidth / 2;
        int base = listTop + Math.max(54, (listBottom - listTop) / 2) - 10;
        boolean noQuery = searchQuery.trim().isEmpty();

        UiDraw.fillCircle(g, cx, base - 30f, 24f, UiDraw.withAlpha(UiTheme.ACCENT_A, 0.12f));
        UiDraw.strokeCircle(g, cx, base - 30f, 24f, 1.4f, UiDraw.withAlpha(UiTheme.ACCENT_A, 0.45f));
        g.pose().pushPose();
        g.pose().translate(cx, base - 30f, 0f);
        g.pose().scale(2.2f, 2.2f, 1f);
        UiDraw.drawSearchIcon(g, -1.5f, -2f, UiTheme.ACCENT_A);
        g.pose().popPose();

        String title = I18n.get(noQuery ? "modboard.empty.title.no_mods" : "modboard.empty.title");
        String hint = I18n.get(noQuery ? "modboard.empty.hint.no_mods" : "modboard.empty.hint");
        int titleW = ModText.measure(font, title, true);
        g.drawString(font, Component.literal(title).withStyle(ChatFormatting.BOLD), cx - titleW / 2, base, UiTheme.TEXT_PRIMARY, true);
        hint = ModText.ellipsize(font, hint, Math.max(60, gridWidth - 24), false);
        g.drawString(font, hint, cx - font.width(hint) / 2, base + 16, UiTheme.TEXT_MUTED, false);
    }

    private void drawScrollbar(GuiGraphics g, int mouseX, int mouseY, float dt, boolean interactive) {
        boolean show = maxScroll > 0.5f;
        boolean over = interactive && show && mouseX >= scrollbarHitX && mouseX <= scrollbarHitRight
                && mouseY >= listTop && mouseY <= listBottom;
        hScrollbar = damp(hScrollbar, (over || scrollbarDragging) && show ? 1f : 0f, 18f, dt);
        if (!show || sbTrackH <= 0) {
            return;
        }
        float width = sbTrackW + 2f * hScrollbar;
        float x = sbTrackX + sbTrackW / 2f - width / 2f;
        UiDraw.fillRoundedRect(g, x, sbTrackY, width, sbTrackH, width / 2f, 0x22FFFFFF);

        float thumbH = currentThumbHeight();
        float t = Mth.clamp(scrollCurrent / maxScroll, 0f, 1f);
        float thumbY = sbTrackY + (sbTrackH - thumbH) * t;
        float active = Math.max(hScrollbar, scrollbarDragging ? 1f : 0f);
        int thumbColor = UiDraw.lerpColor(0x80FFFFFF, 0xCC38BDF8, active);
        UiDraw.fillRoundedRect(g, x, thumbY, width, thumbH, width / 2f, thumbColor);
    }

    // ------------------------------ Footer ------------------------------

    private void drawFooter(GuiGraphics g, int mouseX, int mouseY, float dt) {
        boolean interactive = detailEntry == null;
        hFolder = damp(hFolder, interactive && inRect(mouseX, mouseY, folderX, folderY, folderW, folderH) ? 1f : 0f, 16f, dt);
        hSlider = damp(hSlider, interactive && (sliderDragging || inRect(mouseX, mouseY, sliderX, sliderY, sliderW, sliderH)) ? 1f : 0f, 16f, dt);

        g.fillGradient(0, height - FOOTER_H - 18, width, height, 0x00070B14, 0xE6070B14);
        g.fill(contentLeft, height - FOOTER_H, contentRight, height - FOOTER_H + 1, 0x1FFFFFFF);

        // Open mods folder button.
        drawButtonBase(g, folderX, folderY, folderW, folderH, hFolder, false, false, 8f);
        int iconW = 14;
        int gap = 6;
        int contentW = iconW + gap + font.width(folderLabel);
        int startX = folderX + Math.max(6, (folderW - contentW) / 2);
        UiDraw.drawFolderIcon(g, startX, folderY + (folderH - 14) / 2f, 14f,
                UiDraw.lerpColor(UiTheme.ACCENT_A, 0xFFFFFFFF, hFolder * 0.35f));
        g.drawString(font, folderLabel, startX + iconW + gap, folderY + (folderH - 8) / 2, UiTheme.TEXT_PRIMARY, true);

        // Card scale slider (FOV-like look), identical in size to the folder button.
        drawButtonBase(g, sliderX, sliderY, sliderW, sliderH, hSlider, false, false, 8f);
        float t = Mth.clamp((cardScale - (float) ModBoardConfig.MIN_CARD_SCALE)
                / (float) (ModBoardConfig.MAX_CARD_SCALE - ModBoardConfig.MIN_CARD_SCALE), 0f, 1f);
        float usable = Math.max(1f, sliderW - 12f);
        float thumbCx = sliderX + 6f + t * usable;
        float fillW = Math.max(0f, thumbCx - (sliderX + 2f));
        if (fillW > 0.5f) {
            UiDraw.fillRoundedGradient(g, sliderX + 2f, sliderY + 2f, fillW, sliderH - 4f, 6f,
                    0xFF0EA5E9, 0xFF6366F1);
        }
        // Thumb.
        UiDraw.fillRoundedRect(g, thumbCx - 3.5f, sliderY + 5f, 7f, 20f, 3.5f, 0x40000000);
        UiDraw.fillRoundedRect(g, thumbCx - 3f, sliderY + 4f, 6f, 20f, 3f, 0xFFF8FAFC);

        String percent = ModText.percent(cardScale);
        String label = I18n.get("modboard.slider.scale", percent);
        if (font.width(label) > sliderW - 16) {
            label = I18n.get("modboard.slider.scale.short", percent);
        }
        if (font.width(label) > sliderW - 12) {
            label = ModText.ellipsize(font, label, sliderW - 12, false);
        }
        g.drawString(font, label, sliderX + (sliderW - font.width(label)) / 2, sliderY + (sliderH - 8) / 2, 0xFFFFFFFF, true);
    }

    private void drawButtonBase(GuiGraphics g, int x, int y, int w, int h, float hover, boolean primary, boolean pressed, float radius) {
        int top;
        int bottom;
        int border;
        if (primary) {
            top = UiDraw.lerpColor(UiTheme.PRIMARY_TOP, UiTheme.PRIMARY_TOP_HOVER, hover);
            bottom = UiDraw.lerpColor(UiTheme.PRIMARY_BOTTOM, UiTheme.PRIMARY_BOTTOM_HOVER, hover);
            border = UiDraw.withAlpha(0xFFFFFFFF, 0.25f + 0.25f * hover);
        } else {
            top = UiDraw.lerpColor(UiTheme.BUTTON_TOP, UiTheme.BUTTON_TOP_HOVER, hover);
            bottom = UiDraw.lerpColor(UiTheme.BUTTON_BOTTOM, UiTheme.BUTTON_BOTTOM_HOVER, hover);
            border = UiDraw.lerpColor(0x33FFFFFF, UiDraw.withAlpha(UiTheme.ACCENT_A, 0.95f), hover);
        }
        if (pressed) {
            top = UiDraw.lerpColor(top, 0xFF000000, 0.18f);
            bottom = UiDraw.lerpColor(bottom, 0xFF000000, 0.18f);
        }
        UiDraw.fillRoundedRect(g, x + 1f, y + 2f, w - 2f, h, radius, UiDraw.withAlpha(0xFF000000, 0.18f + 0.10f * hover));
        UiDraw.roundedPanel(g, x, y + (pressed ? 1f : 0f), w, h, radius, border, top, bottom, 1f);
    }

    // ------------------------------ Detail modal ------------------------------

    private void openDetail(ModEntry entry) {
        unfocusSearch();
        detailEntry = entry;
        detailScrollTarget = 0f;
        detailScrollCurrent = 0f;
        detailMaxScroll = 0f;
        layoutDetailGeometry();
        rebuildDetailContent();
    }

    private void closeDetail() {
        detailEntry = null;
        detailLines.clear();
        detailTitleLines.clear();
        detailMeta = "";
        detailContentHeight = 0f;
        detailScrollTarget = 0f;
        detailScrollCurrent = 0f;
        detailMaxScroll = 0f;
        detailBodyViewH = 0f;
        detailHasConfigBtn = false;
    }

    private void layoutDetailGeometry() {
        int availableW = Math.max(200, width - 16);
        int availableH = Math.max(160, height - 16);
        detailPanelW = Math.min(Math.min(contentWidth, 580), availableW);
        detailPanelH = Math.min(Math.min(470, availableH), Math.max(200, height - 32));
        detailPanelX = (width - detailPanelW) / 2;
        detailPanelY = (height - detailPanelH) / 2;

        detailCloseX = detailPanelX + detailPanelW - 30;
        detailCloseY = detailPanelY + 13;

        detailBodyX = detailPanelX + 18;
        detailBodyY = detailPanelY + 68;
        detailBodyW = detailPanelW - 36;
        detailBodyH = Math.max(20, detailPanelY + detailPanelH - 54 - detailBodyY);

        int btnY = detailPanelY + detailPanelH - 38;
        String closeLabel = I18n.get("modboard.detail.close");
        modalCloseW = Math.max(72, font.width(closeLabel) + 28);
        modalCloseH = 28;
        modalCloseX = detailPanelX + detailPanelW - 18 - modalCloseW;
        modalCloseY = btnY;

        detailHasConfigBtn = detailEntry != null && !detailEntry.configFiles().isEmpty();
        if (detailHasConfigBtn) {
            String label = I18n.get("modboard.detail.open_config_folder");
            modalConfigW = 12 + 14 + 6 + font.width(label) + 12;
            modalConfigH = 28;
            modalConfigY = btnY;
            modalConfigX = modalCloseX - 8 - modalConfigW;
        } else {
            modalConfigW = 0;
            modalConfigH = 0;
            modalConfigX = 0;
            modalConfigY = btnY;
        }
    }

    private void rebuildDetailContent() {
        detailLines.clear();
        detailTitleLines.clear();
        detailMeta = "";
        detailContentHeight = 0f;
        detailMaxScroll = 0f;
        if (detailEntry == null) {
            return;
        }
        ModEntry entry = detailEntry;
        int textW = Math.max(60, detailBodyW - 10);

        // Header: name and "version | id".
        int titleW = Math.max(40, detailPanelW - 18 - 60 - 44);
        detailTitleLines.addAll(ModText.wrapLimited(font, entry.displayName(), titleW, 2, true));
        if (detailTitleLines.isEmpty()) {
            detailTitleLines.add(entry.id());
        }
        String ver = entry.version();
        detailMeta = ModText.ellipsize(font, ver.isEmpty() ? entry.id() : "v" + ver + "  |  " + entry.id(), titleW, false);

        // Metadata block.
        addWrappedDetail(I18n.get("modboard.detail.authors", entry.authors()), textW, false, UiTheme.TEXT_SECONDARY, entry.authors().isEmpty());
        addWrappedDetail(I18n.get("modboard.detail.credits", entry.credits()), textW, false, UiTheme.TEXT_SECONDARY, entry.credits().isEmpty());
        addWrappedDetail(I18n.get("modboard.detail.license", entry.license()), textW, false, UiTheme.TEXT_SECONDARY, entry.license().isEmpty());
        addWrappedDetail(I18n.get("modboard.detail.url", entry.url()), textW, false, UiTheme.TEXT_SECONDARY, entry.url().isEmpty());

        addDetailBlank();

        // Status block.
        if (entry.configFiles().isEmpty()) {
            addWrappedDetail(I18n.get("modboard.detail.no_screen"), textW, false, UiTheme.TEXT_SECONDARY, false);
            addWrappedDetail(I18n.get("modboard.detail.no_config_files"), textW, false, UiTheme.TEXT_MUTED, false);
        } else {
            addWrappedDetail(I18n.get("modboard.detail.config_files_found"), textW, false, UiTheme.INFO, false);
            int shown = Math.min(3, entry.configFiles().size());
            for (int i = 0; i < shown; i++) {
                addWrappedDetail("  - " + entry.configFiles().get(i), textW, false, UiTheme.TEXT_MUTED, false);
            }
            if (entry.configFiles().size() > shown) {
                addWrappedDetail("  ...", textW, false, UiTheme.TEXT_MUTED, false);
            }
        }

        addDetailBlank();

        // Description heading and body.
        addWrappedDetail(I18n.get("modboard.detail.description"), textW, true, UiTheme.TEXT_PRIMARY, false);
        addDetailBlank();
        String desc = entry.description().isEmpty() ? I18n.get("modboard.card.no_description") : entry.description();
        for (String paragraph : desc.split("\n", -1)) {
            if (paragraph.isBlank()) {
                addDetailBlank();
                continue;
            }
            for (String line : ModText.wrapAll(font, paragraph, textW, false)) {
                detailLines.add(new DetailLine(line, 0xFFD3DCEB, false));
            }
        }
        while (!detailLines.isEmpty() && detailLines.get(detailLines.size() - 1).text().isEmpty()) {
            detailLines.remove(detailLines.size() - 1);
        }

        float total = 0f;
        for (DetailLine line : detailLines) {
            total += line.height();
        }
        detailContentHeight = total;
        detailBodyViewH = detailBodyH;
        detailMaxScroll = Math.max(0f, detailContentHeight - detailBodyH);
        detailScrollTarget = Mth.clamp(detailScrollTarget, 0f, detailMaxScroll);
        detailScrollCurrent = Mth.clamp(detailScrollCurrent, 0f, detailMaxScroll);
    }

    private void addWrappedDetail(String text, int textW, boolean bold, int color, boolean skip) {
        if (skip || text == null || text.isEmpty()) {
            return;
        }
        for (String line : ModText.wrapAll(font, text, textW, bold)) {
            detailLines.add(new DetailLine(line, color, bold));
        }
    }

    private void addDetailBlank() {
        if (!detailLines.isEmpty() && !detailLines.get(detailLines.size() - 1).text().isEmpty()) {
            detailLines.add(new DetailLine("", UiTheme.TEXT_SECONDARY, false));
        }
    }

    private void drawDetailModal(GuiGraphics g, int mouseX, int mouseY, float dt) {
        if (detailEntry == null) {
            return;
        }
        hDetailClose = damp(hDetailClose, inRect(mouseX, mouseY, detailCloseX, detailCloseY, DETAIL_CLOSE_SIZE, DETAIL_CLOSE_SIZE) ? 1f : 0f, 16f, dt);
        hModalClose = damp(hModalClose, inRect(mouseX, mouseY, modalCloseX, modalCloseY, modalCloseW, modalCloseH) ? 1f : 0f, 16f, dt);
        hModalConfig = damp(hModalConfig, detailHasConfigBtn && inRect(mouseX, mouseY, modalConfigX, modalConfigY, modalConfigW, modalConfigH) ? 1f : 0f, 16f, dt);

        // Dim the screen behind the modal.
        g.fill(0, 0, width, height, 0xBA050912);

        // Panel with a soft shadow.
        UiDraw.fillRoundedRect(g, detailPanelX - 4f, detailPanelY + 6f, detailPanelW + 8f, detailPanelH, 16f, 0x55000000);
        UiDraw.fillRoundedRect(g, detailPanelX + 3f, detailPanelY + 9f, detailPanelW - 6f, detailPanelH, 14f, 0x33000000);
        UiDraw.roundedPanel(g, detailPanelX, detailPanelY, detailPanelW, detailPanelH, 13f,
                UiDraw.withAlpha(UiTheme.ACCENT_A, 0.45f), 0xFF161E31, 0xFF0E1422, 1.2f);

        // Header.
        ModEntry entry = detailEntry;
        drawIcon(g, entry, detailPanelX + 18f, detailPanelY + 12f, 42f, 0.35f);
        float titleY = detailPanelY + 12f;
        for (String line : detailTitleLines) {
            g.drawString(font, Component.literal(line).withStyle(ChatFormatting.BOLD), detailPanelX + 72, Math.round(titleY), UiTheme.TEXT_PRIMARY, true);
            titleY += LINE;
        }
        g.drawString(font, detailMeta, detailPanelX + 72, Math.round(titleY + 2f), UiTheme.TEXT_MUTED, true);

        // Close X in the header.
        if (hDetailClose > 0.01f) {
            UiDraw.fillRoundedRect(g, detailCloseX, detailCloseY, DETAIL_CLOSE_SIZE, DETAIL_CLOSE_SIZE, 6f,
                    UiDraw.withAlpha(0xFFFFFFFF, 0.10f * hDetailClose));
        }
        UiDraw.drawCloseIcon(g, detailCloseX + DETAIL_CLOSE_SIZE / 2f, detailCloseY + DETAIL_CLOSE_SIZE / 2f, 7f, 1.5f,
                UiDraw.lerpColor(UiTheme.TEXT_MUTED, UiTheme.TEXT_PRIMARY, hDetailClose));

        g.fill(detailPanelX + 18, detailPanelY + 62, detailPanelX + detailPanelW - 18, detailPanelY + 63, 0x1FFFFFFF);

        // Scrollable body.
        g.enableScissor(detailBodyX, detailBodyY, detailBodyX + detailBodyW, detailBodyY + detailBodyH);
        g.pose().pushPose();
        g.pose().translate(0f, detailBodyY - detailScrollCurrent, 0f);
        float y = 0f;
        for (DetailLine line : detailLines) {
            if (!line.text().isEmpty()) {
                if (line.bold()) {
                    g.drawString(font, Component.literal(line.text()).withStyle(ChatFormatting.BOLD).getVisualOrderText(),
                            detailBodyX, Math.round(y), line.color(), true);
                } else {
                    g.drawString(font, line.text(), detailBodyX, Math.round(y), line.color(), true);
                }
            }
            y += line.height();
        }
        g.pose().popPose();
        g.disableScissor();

        // Scrollbar of the body (wheel / PageUp / PageDown scroll it).
        if (detailMaxScroll > 0.5f && detailContentHeight > 0f) {
            float trackX = detailPanelX + detailPanelW - 24f;
            float trackY = detailBodyY;
            float trackH = detailBodyH;
            float thumbH = Math.max(22f, trackH * (detailBodyH / Math.max(detailBodyH, detailContentHeight)));
            thumbH = Math.min(thumbH, trackH);
            float thumbY = trackY + (trackH - thumbH) * Mth.clamp(detailScrollCurrent / detailMaxScroll, 0f, 1f);
            UiDraw.fillRoundedRect(g, trackX, trackY, 4f, trackH, 2f, 0x22FFFFFF);
            UiDraw.fillRoundedRect(g, trackX, thumbY, 4f, thumbH, 2f, 0xAA38BDF8);
        }

        // Footer separator and buttons.
        int sepY = detailPanelY + detailPanelH - 48;
        g.fill(detailPanelX + 18, sepY, detailPanelX + detailPanelW - 18, sepY + 1, 0x1FFFFFFF);

        if (detailHasConfigBtn) {
            drawButtonBase(g, modalConfigX, modalConfigY, modalConfigW, modalConfigH, hModalConfig, false, false, 8f);
            String label = I18n.get("modboard.detail.open_config_folder");
            int iconW = 14;
            int gap = 6;
            int contentW = iconW + gap + font.width(label);
            int startX = modalConfigX + Math.max(6, (modalConfigW - contentW) / 2);
            UiDraw.drawFolderIcon(g, startX, modalConfigY + 7f, 14f,
                    UiDraw.lerpColor(UiTheme.ACCENT_A, 0xFFFFFFFF, hModalConfig * 0.35f));
            g.drawString(font, label, startX + iconW + gap, modalConfigY + 10, UiTheme.TEXT_PRIMARY, true);
        }

        drawButtonBase(g, modalCloseX, modalCloseY, modalCloseW, modalCloseH, hModalClose, true, false, 8f);
        String closeLabel = I18n.get("modboard.detail.close");
        g.drawString(font, closeLabel, modalCloseX + (modalCloseW - font.width(closeLabel)) / 2, modalCloseY + 10, 0xFFFFFFFF, true);
    }

    private record DetailLine(String text, int color, boolean bold) {
        float height() {
            return text.isEmpty() ? 5f : LINE;
        }
    }

    // ------------------------------ Toast ------------------------------

    private void showToast(String text, int color) {
        this.toastText = text == null ? "" : text;
        this.toastColor = color;
        this.toastStartMs = Util.getMillis();
    }

    private void drawToast(GuiGraphics g) {
        if (toastText.isEmpty()) {
            return;
        }
        long elapsed = Util.getMillis() - toastStartMs;
        if (elapsed >= TOAST_DURATION_MS || elapsed < 0) {
            toastText = "";
            return;
        }
        float fadeIn = Mth.clamp(elapsed / 140f, 0f, 1f);
        float fadeOut = Mth.clamp((TOAST_DURATION_MS - elapsed) / 380f, 0f, 1f);
        float alpha = Math.min(fadeIn, fadeOut);
        if (alpha <= 0.01f) {
            return;
        }
        int maxW = Math.max(100, width - 32);
        String text = ModText.ellipsize(font, toastText, maxW - 52, false);
        int boxW = font.width(text) + 20 + 14 + 16;
        int boxH = 26;
        int boxX = (width - boxW) / 2;
        int boxY = detailEntry != null ? Math.max(8, detailPanelY - 38) : height - FOOTER_H - 38;

        UiDraw.fillRoundedRect(g, boxX + 1f, boxY + 3f, boxW, boxH, 9f, UiDraw.withAlpha(0xFF000000, 0.28f * alpha));
        UiDraw.roundedPanel(g, boxX, boxY, boxW, boxH, 8f,
                UiDraw.withAlpha(0xFFFFFFFF, 0.20f * alpha),
                UiDraw.withAlpha(0xFF141C2D, alpha), UiDraw.withAlpha(0xFF0E1422, alpha), 1f);
        UiDraw.fillCircle(g, boxX + 16f, boxY + boxH / 2f, 3f, UiDraw.withAlpha(toastColor, alpha));
        g.drawString(font, text, boxX + 26, boxY + (boxH - 8) / 2, UiDraw.withAlpha(0xFFFFFFFF, alpha), true);
    }

    // =====================================================================
    // Input handling
    // =====================================================================

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button != 0) {
            return false;
        }
        if (detailEntry != null) {
            return handleDetailClick(mouseX, mouseY);
        }

        // Search field and its clear button.
        if (hasSearchText() && inRect(mouseX, mouseY, searchClearX, searchClearY, SEARCH_CLEAR_SIZE, SEARCH_CLEAR_SIZE)) {
            focusSearch();
            if (searchBox != null) {
                searchBox.setValue("");
            }
            playClick();
            return true;
        }
        if (inRect(mouseX, mouseY, searchBoxX, searchBoxY, searchBoxW, searchBoxH)) {
            focusSearch();
            if (searchBox != null) {
                searchBox.onClick(mouseX, mouseY);
            }
            return true;
        }
        if (searchFocused) {
            unfocusSearch();
        }

        // Sort button.
        if (inRect(mouseX, mouseY, sortX, sortY, sortW, sortH)) {
            playClick();
            sortMode = sortMode.next();
            ModBoardConfig.setSortMode(sortMode);
            rebuildLayout(false);
            return true;
        }

        // Footer buttons.
        if (inRect(mouseX, mouseY, folderX, folderY, folderW, folderH)) {
            playClick();
            openModsFolder();
            return true;
        }
        if (inRect(mouseX, mouseY, doneX, doneY, doneW, doneH)) {
            playClick();
            onClose();
            return true;
        }

        // Card scale slider: click/drag changes the value, double click resets to 100%.
        if (inRect(mouseX, mouseY, sliderX, sliderY, sliderW, sliderH)) {
            long now = Util.getMillis();
            boolean doubleClick = now - lastSliderClickMs <= DOUBLE_CLICK_MS;
            sliderDragging = true;
            if (doubleClick) {
                lastSliderClickMs = 0L;
                setCardScaleValue(1.0D);
                ModBoardConfig.setCardScale(cardScale);
                showToast(I18n.get("modboard.toast.scale_reset"), UiTheme.INFO);
            } else {
                lastSliderClickMs = now;
                applyScaleFromMouse(mouseX);
            }
            return true;
        }

        // List scrollbar.
        if (maxScroll > 0.5f && mouseX >= scrollbarHitX && mouseX <= scrollbarHitRight
                && mouseY >= listTop && mouseY <= listBottom) {
            beginScrollbarDrag(mouseY);
            return true;
        }

        // Cards.
        CardLayout card = cardAt(mouseX, mouseY);
        if (card != null) {
            playClick();
            if (card.entry.hasConfigScreen()) {
                openConfig(card.entry);
            } else {
                openDetail(card.entry);
            }
            return true;
        }
        return false;
    }

    private boolean handleDetailClick(double mouseX, double mouseY) {
        if (inRect(mouseX, mouseY, detailCloseX, detailCloseY, DETAIL_CLOSE_SIZE, DETAIL_CLOSE_SIZE)) {
            playClick();
            closeDetail();
            return true;
        }
        if (inRect(mouseX, mouseY, modalCloseX, modalCloseY, modalCloseW, modalCloseH)) {
            playClick();
            closeDetail();
            return true;
        }
        if (detailHasConfigBtn && inRect(mouseX, mouseY, modalConfigX, modalConfigY, modalConfigW, modalConfigH)) {
            playClick();
            openConfigFolder();
            return true;
        }
        if (!inRect(mouseX, mouseY, detailPanelX, detailPanelY, detailPanelW, detailPanelH)) {
            closeDetail();
            return true;
        }
        return true;
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (button == 0) {
            boolean handled = false;
            if (sliderDragging) {
                sliderDragging = false;
                ModBoardConfig.setCardScale(cardScale);
                handled = true;
            }
            if (scrollbarDragging) {
                scrollbarDragging = false;
                handled = true;
            }
            if (handled) {
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (button != 0) {
            return false;
        }
        if (sliderDragging) {
            applyScaleFromMouse(mouseX);
            return true;
        }
        if (scrollbarDragging) {
            updateScrollbarDrag(mouseY);
            return true;
        }
        return false;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (scrollY == 0.0D) {
            return false;
        }
        if (detailEntry != null) {
            if (detailMaxScroll <= 0.5f) {
                return false;
            }
            detailScrollTarget = Mth.clamp(detailScrollTarget - (float) scrollY * 46f, 0f, detailMaxScroll);
            return true;
        }
        if (maxScroll <= 0.5f) {
            return false;
        }
        // Accumulate scrolling into a target value; render() eases the current value towards it.
        scrollTarget = Mth.clamp(scrollTarget - (float) scrollY * WHEEL_STEP, 0f, maxScroll);
        return true;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (detailEntry != null) {
            switch (keyCode) {
                case GLFW.GLFW_KEY_ESCAPE -> {
                    closeDetail();
                    return true;
                }
                case GLFW.GLFW_KEY_PAGE_DOWN -> {
                    detailScrollTarget = Mth.clamp(detailScrollTarget + detailBodyH * 0.8f, 0f, detailMaxScroll);
                    return true;
                }
                case GLFW.GLFW_KEY_PAGE_UP -> {
                    detailScrollTarget = Mth.clamp(detailScrollTarget - detailBodyH * 0.8f, 0f, detailMaxScroll);
                    return true;
                }
                case GLFW.GLFW_KEY_DOWN -> {
                    detailScrollTarget = Mth.clamp(detailScrollTarget + 40f, 0f, detailMaxScroll);
                    return true;
                }
                case GLFW.GLFW_KEY_UP -> {
                    detailScrollTarget = Mth.clamp(detailScrollTarget - 40f, 0f, detailMaxScroll);
                    return true;
                }
                case GLFW.GLFW_KEY_HOME -> {
                    detailScrollTarget = 0f;
                    return true;
                }
                case GLFW.GLFW_KEY_END -> {
                    detailScrollTarget = detailMaxScroll;
                    return true;
                }
                default -> {
                    return true; // Swallow remaining keys while the modal is open.
                }
            }
        }

        if (hasControlDown() && keyCode == GLFW.GLFW_KEY_F) {
            focusSearch();
            return true;
        }

        if (searchBox != null && searchBox.isFocused()) {
            if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
                if (!searchBox.getValue().isEmpty()) {
                    searchBox.setValue("");
                } else {
                    unfocusSearch();
                }
                return true;
            }
            if (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) {
                unfocusSearch();
                return true;
            }
            if (searchBox.keyPressed(keyCode, scanCode, modifiers)) {
                return true;
            }
        }

        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            onClose();
            return true;
        }

        // Keyboard scrolling for the card list.
        float page = Math.max(30f, (listBottom - listTop) * 0.82f);
        switch (keyCode) {
            case GLFW.GLFW_KEY_PAGE_DOWN -> scrollTarget = Mth.clamp(scrollTarget + page, 0f, maxScroll);
            case GLFW.GLFW_KEY_PAGE_UP -> scrollTarget = Mth.clamp(scrollTarget - page, 0f, maxScroll);
            case GLFW.GLFW_KEY_DOWN -> scrollTarget = Mth.clamp(scrollTarget + 64f, 0f, maxScroll);
            case GLFW.GLFW_KEY_UP -> scrollTarget = Mth.clamp(scrollTarget - 64f, 0f, maxScroll);
            case GLFW.GLFW_KEY_HOME -> scrollTarget = 0f;
            case GLFW.GLFW_KEY_END -> scrollTarget = maxScroll;
            default -> {
                return false;
            }
        }
        return true;
    }

    @Override
    public boolean charTyped(char codePoint, int modifiers) {
        if (detailEntry != null) {
            return false;
        }
        return searchBox != null && searchBox.isFocused() && searchBox.charTyped(codePoint, modifiers);
    }

    @Override
    public void onClose() {
        if (sliderDragging) {
            sliderDragging = false;
            ModBoardConfig.setCardScale(cardScale);
        }
        if (minecraft != null) {
            minecraft.setScreen(parent);
        }
    }

    // =====================================================================
    // Actions & helpers
    // =====================================================================

    private void openConfig(ModEntry entry) {
        try {
            if (entry.hasCustomConfigScreen()) {
                IConfigScreenFactory factory = entry.container().getCustomExtension(IConfigScreenFactory.class).orElse(null);
                if (factory != null) {
                    Screen screen = factory.createScreen(entry.container(), this);
                    if (screen != null) {
                        minecraft.setScreen(screen);
                        return;
                    }
                }
            }
            if (entry.hasNeoForgeConfigs()) {
                ConfigurationScreen screen = new ConfigurationScreen(entry.container(), this);
                minecraft.setScreen(screen);
                return;
            }
            throw new IllegalStateException("Mod has no registered config screen");
        } catch (Throwable error) {
            // If a custom factory failed but the mod also has regular NeoForge configs, try those.
            if (entry.hasNeoForgeConfigs()) {
                try {
                    minecraft.setScreen(new ConfigurationScreen(entry.container(), this));
                    return;
                } catch (Throwable fallbackError) {
                    error.addSuppressed(fallbackError);
                }
            }
            ModBoardMod.LOGGER.error("Could not open the config screen for mod {}", entry.id(), error);
            showToast(I18n.get("modboard.toast.config_failed", entry.displayName()), UiTheme.ERROR);
        }
    }

    private void openModsFolder() {
        try {
            Path dir = FMLPaths.MODSDIR.get();
            Files.createDirectories(dir);
            Util.getPlatform().openFile(dir.toFile());
        } catch (Exception ex) {
            ModBoardMod.LOGGER.warn("Could not open the mods folder", ex);
            showToast(I18n.get("modboard.toast.folder_failed"), UiTheme.ERROR);
        }
    }

    private void openConfigFolder() {
        try {
            Path dir = FMLPaths.CONFIGDIR.get();
            Files.createDirectories(dir);
            Util.getPlatform().openFile(dir.toFile());
        } catch (Exception ex) {
            ModBoardMod.LOGGER.warn("Could not open the config folder", ex);
            showToast(I18n.get("modboard.toast.config_folder_failed"), UiTheme.ERROR);
        }
    }

    private void focusSearch() {
        if (searchBox != null) {
            searchBox.setFocused(true);
            searchFocused = true;
        }
    }

    private void unfocusSearch() {
        if (searchBox != null) {
            searchBox.setFocused(false);
        }
        searchFocused = false;
    }

    private boolean hasSearchText() {
        return searchBox != null && !searchBox.getValue().isEmpty();
    }

    private void applyScaleFromMouse(double mouseX) {
        float usable = Math.max(1f, sliderW - 12f);
        float t = Mth.clamp(((float) mouseX - (sliderX + 6f)) / usable, 0f, 1f);
        double value = ModBoardConfig.MIN_CARD_SCALE + t * (ModBoardConfig.MAX_CARD_SCALE - ModBoardConfig.MIN_CARD_SCALE);
        setCardScaleValue(value);
    }

    private void setCardScaleValue(double value) {
        double clamped = Mth.clamp(value, ModBoardConfig.MIN_CARD_SCALE, ModBoardConfig.MAX_CARD_SCALE);
        float snapped = (float) (Math.round(clamped * 100.0D) / 100.0D);
        if (Math.abs(snapped - cardScale) < 0.0005f) {
            return;
        }
        cardScale = snapped;
        rebuildLayout(true);
    }

    @Nullable
    private CardLayout cardAt(double mouseX, double mouseY) {
        if (mouseX < contentLeft || mouseX >= gridRight || mouseY < listTop || mouseY >= listBottom) {
            return null;
        }
        for (CardLayout layout : cards) {
            float left = contentLeft + layout.vx * cardScale;
            float top = listTop + layout.vy * cardScale - scrollCurrent;
            float right = left + layout.vw * cardScale;
            float bottom = top + layout.vh * cardScale;
            if (mouseX >= left && mouseX < right && mouseY >= top && mouseY < bottom) {
                return layout;
            }
        }
        return null;
    }

    private float currentThumbHeight() {
        if (sbTrackH <= 0) {
            return 0f;
        }
        float viewH = Math.max(1f, listBottom - listTop);
        float thumbH = Math.max(26f, sbTrackH * (viewH / Math.max(viewH, totalContentHeight)));
        return Math.min(thumbH, sbTrackH);
    }

    private void beginScrollbarDrag(double mouseY) {
        float thumbH = currentThumbHeight();
        float t = maxScroll > 0.5f ? Mth.clamp(scrollCurrent / maxScroll, 0f, 1f) : 0f;
        float thumbY = sbTrackY + (sbTrackH - thumbH) * t;
        if (mouseY >= thumbY && mouseY <= thumbY + thumbH) {
            scrollbarGrabOffset = (float) mouseY - thumbY;
        } else {
            scrollbarGrabOffset = thumbH / 2f;
        }
        scrollbarDragging = true;
        updateScrollbarDrag(mouseY);
    }

    private void updateScrollbarDrag(double mouseY) {
        float thumbH = currentThumbHeight();
        float travel = sbTrackH - thumbH;
        if (travel <= 0.5f || maxScroll <= 0.5f) {
            scrollTarget = 0f;
            return;
        }
        float thumbTop = Mth.clamp((float) mouseY - scrollbarGrabOffset, sbTrackY, sbTrackY + travel);
        float t = (thumbTop - sbTrackY) / travel;
        scrollTarget = Mth.clamp(t * maxScroll, 0f, maxScroll);
    }

    private void playClick() {
        if (minecraft != null) {
            minecraft.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.UI_BUTTON_CLICK, 1.0F));
        }
    }

    private static boolean inRect(double px, double py, int x, int y, int w, int h) {
        return px >= x && px < x + w && py >= y && py < y + h;
    }

    private static float damp(float current, float target, float speed, float dt) {
        if (dt <= 0f) {
            return current;
        }
        return target + (current - target) * (float) Math.exp(-speed * dt);
    }

    private static final class CardLayout {
        final ModEntry entry;
        final float vw;
        final float vh;
        final List<String> titleLines;
        final String meta;
        final List<String> descLines;
        final float actionY;
        float vx;
        float vy;
        float hover;

        CardLayout(ModEntry entry, float vw, float vh, List<String> titleLines, String meta, List<String> descLines, float actionY) {
            this.entry = entry;
            this.vw = vw;
            this.vh = vh;
            this.titleLines = titleLines;
            this.meta = meta;
            this.descLines = descLines;
            this.actionY = actionY;
        }
    }
}
