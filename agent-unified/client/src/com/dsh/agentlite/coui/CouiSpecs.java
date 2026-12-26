// SPDX-License-Identifier: Apache-2.0

package com.dsh.agentlite.coui;

/**
 * Pure-Java ColorOS 17 (COUI 17) design tokens, curated multi-hue palettes, G2 superellipse
 * math, and press-scale physics ported from JiRan's COUI implementation.
 *
 * <p>Intentionally has zero {@code android.*} imports so desktop JVM unit tests can verify
 * geometry, press-motion curves, and WCAG AA contrast ratios directly without an Android SDK.
 */
public final class CouiSpecs {

    private CouiSpecs() { }

    // ─────────────────────────── G2 Superellipse Weights ───────────────────────────

    /** Standard COUI control corner weight (inputs, tiles, chips, checkboxes). */
    public static final float NORMAL_SQUIRCLE_WEIGHT = 2.5f;
    /** Card / Group container corner weight (24dp cards, CouiPageDefaults.shape). */
    public static final float CARD_SQUIRCLE_WEIGHT = 3.0f;
    /** Dialog / BottomSheet corner weight (36-45dp floating surfaces). */
    public static final float DIALOG_SQUIRCLE_WEIGHT = 3.0f;
    /** Full capsule / circle weight. */
    public static final float CIRCULAR_WEIGHT = 2.0f;

    // ─────────────────────────── Theme Modes ───────────────────────────

    public static final String MODE_LIGHT = "light";
    public static final String MODE_DARK = "dark";
    public static final String MODE_SYSTEM = "system";

    // ─────────────────────────── ColorOS 17 Surface & Text Tokens ───────────────────────────

    // Light mode: crisp cool-gray canvas (#F0F1F2), pure white borderless cards (#FFFFFF)
    public static final int LIGHT_PAGE_BG = 0xFFF0F1F2;
    public static final int LIGHT_CARD_BG = 0xFFFFFFFF;
    public static final int LIGHT_INNER_BG = 0xFFF5F5F5;
    public static final int LIGHT_PANEL_BG = 0xFFFFFFFF;
    public static final int LIGHT_DIVIDER = 0x14000000;
    public static final int LIGHT_HAIRLINE = 0x14000000;
    public static final int LIGHT_BORDER = 0xFF8E939A;
    public static final int LIGHT_TEXT_PRIMARY = 0xFF191919;
    public static final int LIGHT_TEXT_SECONDARY = 0xFF666A70;
    public static final int LIGHT_TEXT_HINT = 0xFF6E7278;
    public static final int LIGHT_CHEVRON = 0x42000000;
    public static final int LIGHT_SECONDARY_BTN = 0xFFEBECEE;
    public static final int LIGHT_SECONDARY_BTN_PRESSED = 0xFFDCDFE4;
    public static final int LIGHT_DIALOG_BTN = 0x14000000;
    public static final int LIGHT_PRESS_MASK = 0x1F000000;
    public static final int LIGHT_LIST_PRESS_MASK = 0x12000000;
    public static final int LIGHT_SWITCH_TRACK_OFF = 0x29000000;
    public static final int LIGHT_SEGMENT_TRACK = 0x0F000000;
    public static final int LIGHT_DISABLED_BG = 0xFFE2E4E8;
    public static final int LIGHT_DISABLED_TEXT = 0xFF5A5E66;
    public static final int LIGHT_SCRIM = 0x4D000000;

    // Dark mode (ColorOS 17 Enhanced Dark): true OLED black (#000000), 10% white cards (#1A1A1A)
    public static final int DARK_PAGE_BG = 0xFF000000;
    public static final int DARK_CARD_BG = 0xFF1A1A1A;
    public static final int DARK_INNER_BG = 0xFF242426;
    public static final int DARK_PANEL_BG = 0xFF1E1E1E;
    public static final int DARK_SURFACE_TOP = 0xFF333333;
    public static final int DARK_DIVIDER = 0x1FFFFFFF;
    public static final int DARK_HAIRLINE = 0x1FFFFFFF;
    public static final int DARK_BORDER = 0x66FFFFFF;
    public static final int DARK_RIM_BORDER = 0x1FFFFFFF;
    public static final int DARK_TEXT_PRIMARY = 0xFFE8E8EC;
    public static final int DARK_TEXT_SECONDARY = 0xFF9A9CA3;
    public static final int DARK_TEXT_HINT = 0xFF7A7D85;
    public static final int DARK_CHEVRON = 0x4DFFFFFF;
    public static final int DARK_SECONDARY_BTN = 0xFF2B2B2E;
    public static final int DARK_SECONDARY_BTN_PRESSED = 0xFF3A3A3F;
    public static final int DARK_DIALOG_BTN = 0x1FFFFFFF;
    public static final int DARK_PRESS_MASK = 0x33FFFFFF;
    public static final int DARK_LIST_PRESS_MASK = 0x1EFFFFFF;
    public static final int DARK_SWITCH_TRACK_OFF = 0x40FFFFFF;
    public static final int DARK_SEGMENT_TRACK = 0x1FFFFFFF;
    public static final int DARK_DISABLED_BG = 0xFF2E2E32;
    public static final int DARK_DISABLED_TEXT = 0xFF8A8E96;
    public static final int DARK_SCRIM = 0x99000000;

    // Semantic status tokens (Calibrated ColorOS 17 + WCAG AA)
    public static final int LIGHT_OK_BG = 0xFFE6F7E8;
    public static final int LIGHT_OK_TEXT = 0xFF006E12;
    public static final int LIGHT_OK_DOT = 0xFF00BD13;
    public static final int DARK_OK_BG = 0xFF143019;
    public static final int DARK_OK_TEXT = 0xFF9DF0A6;
    public static final int DARK_OK_DOT = 0xFF24B232;

    public static final int LIGHT_WARN_BG = 0xFFFFF2E5;
    public static final int LIGHT_WARN_BORDER = 0xFFFF7700;
    public static final int LIGHT_WARN_TEXT = 0xFF8C3E00;
    public static final int LIGHT_WARN_DOT = 0xFFFF7700;
    public static final int DARK_WARN_BG = 0xFF382716;
    public static final int DARK_WARN_BORDER = 0xFFF08222;
    public static final int DARK_WARN_TEXT = 0xFFFFD3A8;
    public static final int DARK_WARN_DOT = 0xFFF08222;

    public static final int LIGHT_ERR_BG = 0xFFFDECEB;
    public static final int LIGHT_ERR_TEXT = 0xFFA61F17;
    public static final int LIGHT_DANGER = 0xFFDB382C;
    public static final int LIGHT_DANGER_PRESSED = 0xFFB52A20;
    public static final int DARK_ERR_BG = 0xFF3D1D1B;
    public static final int DARK_ERR_TEXT = 0xFFFFC5C0;
    public static final int DARK_DANGER = 0xFFEB493D;
    public static final int DARK_DANGER_PRESSED = 0xFFC4372D;
    public static final int DARK_DANGER_TEXT = 0xFFFF6C61;

    // ─────────────────────────── Curated ColorOS 17 Multi-Hue Palettes ───────────────────────────

    public static final class PaletteSpec {
        public final String id;
        public final String labelZh;
        public final int lightPrimary;
        public final int lightPrimaryPressed;
        public final int lightPrimarySoft;
        public final int darkPrimary;
        public final int darkPrimaryPressed;
        public final int darkPrimarySoft;
        public final int darkAccentText;
        public final int[] previewDots;

        public PaletteSpec(String id, String labelZh,
                int lightPrimary, int lightPrimaryPressed, int lightPrimarySoft,
                int darkPrimary, int darkPrimaryPressed, int darkPrimarySoft,
                int darkAccentText, int[] previewDots) {
            this.id = id;
            this.labelZh = labelZh;
            this.lightPrimary = lightPrimary;
            this.lightPrimaryPressed = lightPrimaryPressed;
            this.lightPrimarySoft = lightPrimarySoft;
            this.darkPrimary = darkPrimary;
            this.darkPrimaryPressed = darkPrimaryPressed;
            this.darkPrimarySoft = darkPrimarySoft;
            this.darkAccentText = darkAccentText;
            this.previewDots = previewDots;
        }

        public int primary(boolean dark) {
            return dark ? darkPrimary : lightPrimary;
        }

        public int primaryPressed(boolean dark) {
            return dark ? darkPrimaryPressed : lightPrimaryPressed;
        }

        public int primarySoft(boolean dark) {
            return dark ? darkPrimarySoft : lightPrimarySoft;
        }

        public int accentText(boolean dark) {
            return dark ? darkAccentText : lightPrimary;
        }
    }

    /**
     * 8 curated ColorOS 17 theme palettes modeled after JiRan's CouiSpecs (`个性化 → 颜色`),
     * each mathematically calibrated to pass WCAG AA (>= 4.5:1) in both Light and OLED Dark modes.
     */
    public static final PaletteSpec[] CURATED_PALETTES = new PaletteSpec[]{
        new PaletteSpec("blue", "主题蓝",
                0xFF0071EB, 0xFF005CC2, 0xFFEBF3FF,
                0xFF0A78EB, 0xFF0662C4, 0xFF142942, 0xFF5C9DFF,
                new int[]{0xFF0080FF, 0xFF29B6F6, 0xFFFF5E57, 0xFFFFB800}),
        new PaletteSpec("trendy", "新潮青",
                0xFF007A70, 0xFF006159, 0xFFE5F7F5,
                0xFF008278, 0xFF006B63, 0xFF10302E, 0xFF4BE6D8,
                new int[]{0xFF00C4B4, 0xFFFF5C8A, 0xFFFF8A3D, 0xFFFFD147}),
        new PaletteSpec("green", "主题绿",
                0xFF007D16, 0xFF006311, 0xFFE5F7E8,
                0xFF0A8220, 0xFF076818, 0xFF13301A, 0xFF52E66E,
                new int[]{0xFF00C424, 0xFF00C896, 0xFFFF7A00, 0xFFFFC400}),
        new PaletteSpec("indigo", "星云靛",
                0xFF4B3EE0, 0xFF3A2EC2, 0xFFEFEDFF,
                0xFF5B4FF0, 0xFF493DD1, 0xFF201C42, 0xFFA69EFF,
                new int[]{0xFF6355FF, 0xFF14B8FF, 0xFFE048F0, 0xFFFF8C5A}),
        new PaletteSpec("purple", "丁香紫",
                0xFF792BD9, 0xFF601FB3, 0xFFF4ECFF,
                0xFF853BE6, 0xFF6D2AC4, 0xFF2A1A40, 0xFFD1A3FF,
                new int[]{0xFF9B4DFF, 0xFFFF5CA8, 0xFF2EB8FF, 0xFFFFC43D}),
        new PaletteSpec("orange", "落日橙",
                0xFFB34C00, 0xFF8F3D00, 0xFFFFF3E8,
                0xFFBD5400, 0xFF994300, 0xFF3B2210, 0xFFFFB266,
                new int[]{0xFFFF7A00, 0xFFFF4D5E, 0xFFFFC815, 0xFF00C2B8}),
        new PaletteSpec("rose", "绯樱粉",
                0xFFC91C5B, 0xFFA31448, 0xFFFFEBF2,
                0xFFD42263, 0xFFB01A50, 0xFF3D1827, 0xFFFF8FB8,
                new int[]{0xFFFF3B7F, 0xFFFF785A, 0xFF9B5CFF, 0xFF20D4A8}),
        new PaletteSpec("coral", "珊瑚红",
                0xFFC92D22, 0xFFA32219, 0xFFFFECEA,
                0xFFD43328, 0xFFB0251C, 0xFF3D1B19, 0xFFFF948C,
                new int[]{0xFFFF5247, 0xFFFF9124, 0xFFFFD036, 0xFF28B4FF}),
    };

    public static PaletteSpec resolvePalette(String id) {
        if (id != null && !id.isEmpty()) {
            for (PaletteSpec p : CURATED_PALETTES) {
                if (p.id.equals(id)) return p;
            }
        }
        return CURATED_PALETTES[0];
    }

    public static String normalizeThemeMode(String mode) {
        if (MODE_DARK.equals(mode)) return MODE_DARK;
        if (MODE_SYSTEM.equals(mode)) return MODE_SYSTEM;
        return MODE_LIGHT;
    }

    // ─────────────────────────── G2 Continuous Superellipse Math ───────────────────────────

    /** Sampled half-corner coordinates along the Lp zero-isoline (max deviation <= 0.05px). */
    public static final class HalfCornerSample {
        public final int segments;
        public final double diagonal;
        public final double[] halfCorner;

        HalfCornerSample(int segments, double diagonal, double[] halfCorner) {
            this.segments = segments;
            this.diagonal = diagonal;
            this.halfCorner = halfCorner;
        }
    }

    public static float clampWeight(float weight) {
        if (Float.isNaN(weight) || Float.isInfinite(weight)) return NORMAL_SQUIRCLE_WEIGHT;
        if (weight < 2.0f) return 2.0f;
        return Math.min(weight, 8.0f);
    }

    public static float effectiveRadius(float radiusPx, float widthPx, float heightPx) {
        if (Float.isNaN(radiusPx) || radiusPx <= 0f || widthPx <= 0f || heightPx <= 0f) return 0f;
        float halfMin = Math.min(widthPx, heightPx) * 0.5f;
        return Math.min(radiusPx, halfMin);
    }

    /**
     * Port of {@code com.itos.coui.shape.sampleHalfCorner}: samples half of an equal-radius
     * Oplus G2 Lp superellipse corner where slope <= 1, keeping chord error <= 0.05px.
     */
    public static HalfCornerSample sampleHalfCorner(float radiusPx, float weight) {
        double w = clampWeight(weight);
        double r = Math.max(0.0, radiusPx);
        double diagonal = Math.pow(0.5, 1.0 / w);
        int segments = (int) Math.ceil(Math.sqrt(r * (w - 1.0) * diagonal / (4.0 * 0.05)));
        if (segments < 1) segments = 1;
        double[] halfCorner = new double[segments + 1];
        for (int i = 0; i <= segments; i++) {
            double a = diagonal * i / segments;
            double rest = Math.max(0.0, 1.0 - Math.pow(a, w));
            halfCorner[i] = Math.pow(rest, 1.0 / w);
        }
        return new HalfCornerSample(segments, diagonal, halfCorner);
    }

    // ─────────────────────────── COUI 17 Motion & Physics Curves ───────────────────────────

    /**
     * Exact COUI 17 {@code COUISwitch} thumb stretch curve: peaks at 1.30x at 34.73% of travel.
     */
    public static float switchThumbStretch(float fraction) {
        final float peak = 0.34725848f;
        final float amount = 0.30f;
        float c = Math.max(0f, Math.min(1f, fraction));
        if (c < peak) {
            return 1f + (c / peak) * amount;
        }
        return 1f + amount - ((c - peak) / (1f - peak)) * amount;
    }

    /**
     * Whether a control's aspect ratio qualifies as a COUI "candy" wide capsule (aspect > 2.0).
     */
    public static boolean isCandyAspect(float widthPx, float heightPx) {
        if (widthPx <= 0f || heightPx <= 0f) return false;
        return Math.max(widthPx, heightPx) / Math.min(widthPx, heightPx) > 2f;
    }

    /**
     * Exact area- and aspect-ratio-adaptive press scale from {@code CouiPressMotion.kt}:
     * small controls compress toward 0.85x, large controls settle around 0.97x.
     */
    public static float pressTargetScale(float widthPx, float heightPx, float density) {
        if (widthPx <= 0f || heightPx <= 0f || density <= 0f) return 0.97f;
        float minArea = 20f * density * 20f * density;
        float maxArea = 150f * density * 150f * density;
        float areaProgress = clamp01((widthPx * heightPx - minArea) / (maxArea - minArea));
        float areaScale = 0.85f + 0.12f * easeOutSharp(areaProgress);
        float aspect = Math.max(widthPx, heightPx) / Math.min(widthPx, heightPx);
        boolean candy = aspect > 2f;
        float aspectProgress = clamp01((aspect - 2f) / 13f);
        float aspectScale = 0.85f + 0.15f * easeOutSharp(aspectProgress);
        float target = candy ? (areaScale + aspectScale) * 0.5f : areaScale;
        return Math.max(0.4f, Math.min(1f, target));
    }

    /** Approximates {@code PathInterpolator(0f, 0f, 0f, 1f)} = 1 - (1 - t)^3 for pure-JVM parity. */
    private static float easeOutSharp(float t) {
        float inv = 1f - clamp01(t);
        return 1f - inv * inv * inv;
    }

    private static float clamp01(float v) {
        if (Float.isNaN(v) || v <= 0f) return 0f;
        return Math.min(1f, v);
    }

    // ─────────────────────────── WCAG 2.1 Contrast Utilities ───────────────────────────

    public static double relativeLuminance(int rgb) {
        double r = linearize(((rgb >> 16) & 0xFF) / 255.0);
        double g = linearize(((rgb >> 8) & 0xFF) / 255.0);
        double b = linearize((rgb & 0xFF) / 255.0);
        return 0.2126 * r + 0.7152 * g + 0.0722 * b;
    }

    private static double linearize(double c) {
        return c <= 0.03928 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4);
    }

    public static double contrastRatio(int fg, int bg) {
        double l1 = relativeLuminance(fg);
        double l2 = relativeLuminance(bg);
        double hi = Math.max(l1, l2);
        double lo = Math.min(l1, l2);
        return (hi + 0.05) / (lo + 0.05);
    }
}
