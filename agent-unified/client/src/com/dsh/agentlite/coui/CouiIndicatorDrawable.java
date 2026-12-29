// SPDX-License-Identifier: Apache-2.0

package com.dsh.agentlite.coui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.util.TypedValue;

/**
 * Pure-Android-Canvas port of JiRan's {@code CouiIndicatorIcons.kt}:
 * authentic ColorOS 17 borderless dual-tone translucent jewel indicator icons
 * (layered vivid linear-gradient body + translucent glass secondary layer + crisp white cutout,
 * zero gray container box) plus COUI navigation chevrons and 4-dot palette preview swatches.
 */
public final class CouiIndicatorDrawable extends Drawable {

    public enum Glyph {
        SETTINGS_GEAR,
        HISTORY_CLOCK,
        AUTH_LOCK,
        ECO_SHIELD,
        MEMORY_SPARK,
        ACCOUNT_WALLET,
        KEEPALIVE_SHIELD,
        COLOR_PALETTE,
        ADVANCED_CARDS,
        TOKEN_BARS,
        DISPLAY_SUN,
        SYNC_ORBIT,
        PURCHASE_COINS,
        WARN_BADGE,
        EX_VOLUME,
        EX_BRIGHTNESS,
        EX_WECHAT,
        EX_NOTE,
        CHEVRON_RIGHT,
        CHEVRON_DOWN,
        CHEVRON_UP,
        BACK_ARROW,
        PALETTE_DOTS,
        HALF_MOON,
        NAV_HOME_FILLED,
        NAV_HOME_OUTLINE,
        NAV_MANAGE_FILLED,
        NAV_MANAGE_OUTLINE,
        NAV_SETTINGS_FILLED,
        NAV_SETTINGS_OUTLINE,
        FAB_MIC
    }

    private final Glyph glyph;
    private final boolean dark;
    private final int sizePx;
    private final int widthPx;
    private final int tintOverride;
    private final int[] paletteDots;

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);

    private CouiIndicatorDrawable(Glyph glyph, boolean dark, int widthPx, int heightPx,
            int tintOverride, int[] paletteDots) {
        this.glyph = glyph;
        this.dark = dark;
        this.widthPx = widthPx;
        this.sizePx = heightPx;
        this.tintOverride = tintOverride;
        this.paletteDots = paletteDots;
        fill.setStyle(Paint.Style.FILL);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeCap(Paint.Cap.ROUND);
        stroke.setStrokeJoin(Paint.Join.ROUND);
        setBounds(0, 0, widthPx, heightPx);
    }

    public static CouiIndicatorDrawable icon(Context ctx, Glyph glyph, boolean dark, int sizeDp) {
        int px = dp(ctx, sizeDp);
        return new CouiIndicatorDrawable(glyph, dark, px, px, 0, null);
    }

    public static CouiIndicatorDrawable tinted(Context ctx, Glyph glyph, boolean dark,
            int sizeDp, int tintColor) {
        int px = dp(ctx, sizeDp);
        return new CouiIndicatorDrawable(glyph, dark, px, px, tintColor, null);
    }

    /** ColorOS 17 `个性化 → 颜色` 4 overlapping multi-hue preview swatch dots. */
    public static CouiIndicatorDrawable paletteDots(Context ctx, int[] dots, int widthDp, int heightDp) {
        return new CouiIndicatorDrawable(Glyph.PALETTE_DOTS, false,
                dp(ctx, widthDp), dp(ctx, heightDp), 0, dots);
    }

    private static int dp(Context ctx, int v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                ctx.getResources().getDisplayMetrics()));
    }

    @Override
    public int getIntrinsicWidth() {
        return widthPx;
    }

    @Override
    public int getIntrinsicHeight() {
        return sizePx;
    }

    // ─────────────────────────── ColorOS 17 Dual-Tone Jewel Hues ───────────────────────────

    private static final class DualHue {
        final int start, end, soft;
        DualHue(int s, int e, int soft) { this.start = s; this.end = e; this.soft = soft; }
    }

    private DualHue blue() {
        return dark ? new DualHue(0xFF2692FF, 0xFF54BAFF, 0xFF7CC8FF)
                : new DualHue(0xFF0076FF, 0xFF2EA5FF, 0xFF69BCFF);
    }

    private DualHue emerald() {
        return dark ? new DualHue(0xFF22CF46, 0xFF54EA74, 0xFF7AF094)
                : new DualHue(0xFF08BA2C, 0xFF34DB58, 0xFF6EE688);
    }

    private DualHue orange() {
        return dark ? new DualHue(0xFFFF7F2A, 0xFFFFA657, 0xFFFFBC82)
                : new DualHue(0xFFFF660F, 0xFFFF9136, 0xFFFFAE6B);
    }

    private DualHue gold() {
        return dark ? new DualHue(0xFFFFB520, 0xFFFFD84D, 0xFFFFE480)
                : new DualHue(0xFFFFA400, 0xFFFFCC24, 0xFFFFDC66);
    }

    private DualHue cyan() {
        return dark ? new DualHue(0xFF24B2FF, 0xFF5CD4FF, 0xFF8CE0FF)
                : new DualHue(0xFF009EFF, 0xFF32C5FF, 0xFF7CD9FF);
    }

    private DualHue violet() {
        return dark ? new DualHue(0xFF866BFF, 0xFFB29BFF, 0xFFCCBCFF)
                : new DualHue(0xFF6C4DFF, 0xFF9A7DFF, 0xFFBDA8FF);
    }

    private static int withAlpha(int rgb, float a) {
        int ai = Math.max(0, Math.min(255, Math.round(a * 255f)));
        return (rgb & 0x00FFFFFF) | (ai << 24);
    }

    private void setGrad(DualHue hue, float w, float h) {
        fill.setShader(new LinearGradient(0f, 0f, w, h, hue.start, hue.end, Shader.TileMode.CLAMP));
    }

    private void setSolid(int color) {
        fill.setShader(null);
        fill.setColor(color);
    }

    @Override
    public void draw(Canvas c) {
        Rect b = getBounds();
        float w = b.width();
        float h = b.height();
        if (w <= 0f || h <= 0f) return;

        int save = c.save();
        c.translate(b.left, b.top);
        float u = Math.min(w, h) / 24f;

        switch (glyph) {
            case SETTINGS_GEAR: drawSettingsGear(c, u, w, h, violet()); break;
            case HISTORY_CLOCK: drawHistoryClock(c, u, w, h, emerald()); break;
            case AUTH_LOCK: drawSecurityLock(c, u, w, h, blue()); break;
            case ECO_SHIELD: drawAboutShield(c, u, w, h, cyan()); break;
            case MEMORY_SPARK: drawMotionSpark(c, u, w, h, violet()); break;
            case ACCOUNT_WALLET: drawWalletCard(c, u, w, h, blue()); break;
            case KEEPALIVE_SHIELD: drawKeepAlive(c, u, w, h, emerald()); break;
            case COLOR_PALETTE: drawColorPalette(c, u); break;
            case ADVANCED_CARDS: drawPersonalizeCards(c, u, w, h, orange()); break;
            case TOKEN_BARS: drawTrendBars(c, u, w, h, emerald()); break;
            case DISPLAY_SUN: drawDisplaySun(c, u, w, h, gold()); break;
            case SYNC_ORBIT: drawHubInterconnect(c, u, w, h, blue()); break;
            case PURCHASE_COINS: drawPricingCoins(c, u, w, h, gold()); break;
            case WARN_BADGE: drawWarnBadge(c, u, w, h, orange()); break;
            case EX_VOLUME: drawHapticsWave(c, u, w, h, emerald()); break;
            case EX_BRIGHTNESS: drawDisplaySun(c, u, w, h, gold()); break;
            case EX_WECHAT: drawChatBubble(c, u, w, h, emerald()); break;
            case EX_NOTE: drawMotionSpark(c, u, w, h, violet()); break;
            case CHEVRON_RIGHT: drawChevron(c, u, 0); break;
            case CHEVRON_DOWN: drawChevron(c, u, 1); break;
            case CHEVRON_UP: drawChevron(c, u, 2); break;
            case BACK_ARROW: drawBackArrow(c, u); break;
            case PALETTE_DOTS: drawPaletteDots(c, w, h); break;
            case HALF_MOON: drawHalfMoon(c, u); break;
            case NAV_HOME_FILLED: drawNavGrid(c, u, true); break;
            case NAV_HOME_OUTLINE: drawNavGrid(c, u, false); break;
            case NAV_MANAGE_FILLED: drawNavStar(c, u, true); break;
            case NAV_MANAGE_OUTLINE: drawNavStar(c, u, false); break;
            case NAV_SETTINGS_FILLED: drawNavGear(c, u, true); break;
            case NAV_SETTINGS_OUTLINE: drawNavGear(c, u, false); break;
            case FAB_MIC: drawFabMic(c, u); break;
        }
        c.restoreToCount(save);
    }

    private void drawSettingsGear(Canvas c, float u, float w, float h, DualHue hue) {
        float cx = 12f * u, cy = 12f * u;
        setSolid(withAlpha(hue.soft, 0.58f));
        RectF petal = new RectF(cx - 2.6f * u, 1.8f * u, cx + 2.6f * u, 8.0f * u);
        for (int i = 0; i < 6; i++) {
            c.save();
            c.rotate(i * 60f, cx, cy);
            c.drawRoundRect(petal, 2.4f * u, 2.4f * u, fill);
            c.restore();
        }
        setGrad(hue, w, h);
        c.drawCircle(cx, cy, 7.6f * u, fill);
        setSolid(withAlpha(0xFFFFFFFF, 0.94f));
        c.drawCircle(cx, cy, 3.1f * u, fill);
        setSolid(withAlpha(hue.start, 0.35f));
        c.drawCircle(cx, cy, 1.2f * u, fill);
    }

    private void drawHistoryClock(Canvas c, float u, float w, float h, DualHue hue) {
        // Translucent outer halo + vivid emerald clock face + crisp white hands
        setSolid(withAlpha(hue.soft, 0.45f));
        c.drawCircle(12f * u, 12f * u, 9.8f * u, fill);
        setGrad(hue, w, h);
        c.drawCircle(12f * u, 12f * u, 7.6f * u, fill);
        stroke.setShader(null);
        stroke.setColor(0xF5FFFFFF);
        stroke.setStrokeWidth(2.1f * u);
        Path hands = new Path();
        hands.moveTo(12f * u, 7.8f * u);
        hands.lineTo(12f * u, 12.2f * u);
        hands.lineTo(15.4f * u, 14.0f * u);
        c.drawPath(hands, stroke);
    }

    private void drawSecurityLock(Canvas c, float u, float w, float h, DualHue hue) {
        stroke.setShader(null);
        stroke.setColor(withAlpha(hue.soft, 0.65f));
        stroke.setStrokeWidth(2.6f * u);
        RectF arc = new RectF(7.2f * u, 2.8f * u, 16.8f * u, 12.8f * u);
        c.drawArc(arc, 180f, 180f, false, stroke);
        c.drawLine(7.2f * u, 7.8f * u, 7.2f * u, 10.6f * u, stroke);
        c.drawLine(16.8f * u, 7.8f * u, 16.8f * u, 10.6f * u, stroke);

        setGrad(hue, w, h);
        c.drawRoundRect(new RectF(3.8f * u, 9.6f * u, 20.2f * u, 21.4f * u), 3.6f * u, 3.6f * u, fill);

        setSolid(0xF0FFFFFF);
        c.drawCircle(12f * u, 14.8f * u, 1.6f * u, fill);
        stroke.setColor(0xF0FFFFFF);
        stroke.setStrokeWidth(1.7f * u);
        c.drawLine(12f * u, 15.6f * u, 12f * u, 18.0f * u, stroke);
    }

    private void drawAboutShield(Canvas c, float u, float w, float h, DualHue hue) {
        Path outer = new Path();
        outer.moveTo(12f * u, 2.0f * u);
        outer.lineTo(20.6f * u, 5.4f * u);
        outer.lineTo(20.6f * u, 12.2f * u);
        outer.quadTo(20.6f * u, 18.8f * u, 12f * u, 22.0f * u);
        outer.quadTo(3.4f * u, 18.8f * u, 3.4f * u, 12.2f * u);
        outer.lineTo(3.4f * u, 5.4f * u);
        outer.close();
        setSolid(withAlpha(hue.soft, 0.45f));
        c.drawPath(outer, fill);

        Path inner = new Path();
        inner.moveTo(12f * u, 3.8f * u);
        inner.lineTo(19.0f * u, 6.6f * u);
        inner.lineTo(19.0f * u, 12.2f * u);
        inner.quadTo(19.0f * u, 17.5f * u, 12f * u, 20.2f * u);
        inner.quadTo(5.0f * u, 17.5f * u, 5.0f * u, 12.2f * u);
        inner.lineTo(5.0f * u, 6.6f * u);
        inner.close();
        setGrad(hue, w, h);
        c.drawPath(inner, fill);

        setSolid(0xF5FFFFFF);
        c.drawCircle(12f * u, 8.6f * u, 1.3f * u, fill);
        stroke.setShader(null);
        stroke.setColor(0xF5FFFFFF);
        stroke.setStrokeWidth(2.2f * u);
        c.drawLine(12f * u, 11.4f * u, 12f * u, 16.2f * u, stroke);
    }

    private void drawMotionSpark(Canvas c, float u, float w, float h, DualHue hue) {
        setSolid(withAlpha(hue.soft, 0.34f));
        c.drawCircle(6.2f * u, 15.8f * u, 4.2f * u, fill);
        setSolid(withAlpha(hue.soft, 0.56f));
        c.drawCircle(9.8f * u, 13.2f * u, 5.4f * u, fill);

        float cx = 14.4f * u, cy = 9.6f * u, rOut = 7.4f * u, rIn = 2.6f * u;
        Path star = new Path();
        star.moveTo(cx, cy - rOut);
        star.quadTo(cx + rIn * 0.4f, cy - rIn * 0.4f, cx + rOut, cy);
        star.quadTo(cx + rIn * 0.4f, cy + rIn * 0.4f, cx, cy + rOut);
        star.quadTo(cx - rIn * 0.4f, cy + rIn * 0.4f, cx - rOut, cy);
        star.quadTo(cx - rIn * 0.4f, cy - rIn * 0.4f, cx, cy - rOut);
        star.close();
        setGrad(hue, w, h);
        c.drawPath(star, fill);
        setSolid(0xE6FFFFFF);
        c.drawCircle(cx, cy, 1.5f * u, fill);
    }

    private void drawWalletCard(Canvas c, float u, float w, float h, DualHue hue) {
        setSolid(withAlpha(hue.soft, 0.56f));
        c.drawRoundRect(new RectF(4.5f * u, 3.2f * u, 21.0f * u, 14.4f * u), 3.2f * u, 3.2f * u, fill);
        setGrad(hue, w, h);
        c.drawRoundRect(new RectF(2.2f * u, 6.4f * u, 21.8f * u, 20.6f * u), 3.8f * u, 3.8f * u, fill);
        setSolid(0x47FFFFFF);
        c.drawRoundRect(new RectF(14.0f * u, 11.2f * u, 21.8f * u, 16.0f * u), 2.4f * u, 2.4f * u, fill);
        setSolid(0xF2FFFFFF);
        c.drawCircle(16.6f * u, 13.6f * u, 1.45f * u, fill);
    }

    private void drawKeepAlive(Canvas c, float u, float w, float h, DualHue hue) {
        setSolid(withAlpha(hue.soft, 0.48f));
        c.drawCircle(12f * u, 12f * u, 9.6f * u, fill);
        setGrad(hue, w, h);
        c.drawCircle(12f * u, 12f * u, 7.0f * u, fill);
        stroke.setShader(null);
        stroke.setColor(0xF5FFFFFF);
        stroke.setStrokeWidth(2.2f * u);
        Path check = new Path();
        check.moveTo(8.5f * u, 12.3f * u);
        check.lineTo(11.0f * u, 14.8f * u);
        check.lineTo(15.8f * u, 9.6f * u);
        c.drawPath(check, stroke);
    }

    private void drawColorPalette(Canvas c, float u) {
        int bCol = dark ? 0xFF339BFF : 0xFF0080FF;
        int rCol = dark ? 0xFFFF6698 : 0xFFFF427A;
        int gCol = dark ? 0xFFFFC933 : 0xFFFFB400;
        float r = 6.2f * u;
        setSolid(withAlpha(gCol, 0.82f));
        c.drawCircle(15.2f * u, 14.8f * u, r, fill);
        setSolid(withAlpha(rCol, 0.84f));
        c.drawCircle(8.8f * u, 14.8f * u, r, fill);
        setSolid(withAlpha(bCol, 0.88f));
        c.drawCircle(12.0f * u, 8.6f * u, r, fill);
        setSolid(0xB8FFFFFF);
        c.drawCircle(12.0f * u, 12.6f * u, 2.0f * u, fill);
    }

    private void drawPersonalizeCards(Canvas c, float u, float w, float h, DualHue hue) {
        setSolid(withAlpha(hue.soft, 0.58f));
        c.drawRoundRect(new RectF(1.8f * u, 5.2f * u, 7.4f * u, 18.8f * u), 2.0f * u, 2.0f * u, fill);
        c.drawRoundRect(new RectF(16.6f * u, 5.2f * u, 22.2f * u, 18.8f * u), 2.0f * u, 2.0f * u, fill);
        setGrad(hue, w, h);
        c.drawRoundRect(new RectF(6.2f * u, 2.5f * u, 17.8f * u, 21.5f * u), 2.9f * u, 2.9f * u, fill);
    }

    private void drawTrendBars(Canvas c, float u, float w, float h, DualHue hue) {
        float barW = 4.6f * u;
        float r = 2.3f * u;
        setSolid(withAlpha(hue.soft, 0.50f));
        c.drawRoundRect(new RectF(3.0f * u, 12.6f * u, 3.0f * u + barW, 21.2f * u), r, r, fill);
        setSolid(withAlpha(hue.soft, 0.74f));
        c.drawRoundRect(new RectF(9.7f * u, 8.2f * u, 9.7f * u + barW, 21.2f * u), r, r, fill);
        setGrad(hue, w, h);
        c.drawRoundRect(new RectF(16.4f * u, 3.6f * u, 16.4f * u + barW, 21.2f * u), r, r, fill);
    }

    private void drawDisplaySun(Canvas c, float u, float w, float h, DualHue hue) {
        float cx = 12f * u, cy = 12f * u;
        setSolid(withAlpha(hue.soft, 0.72f));
        RectF ray = new RectF(cx - 1.15f * u, 1.6f * u, cx + 1.15f * u, 5.2f * u);
        for (int i = 0; i < 8; i++) {
            c.save();
            c.rotate(i * 45f, cx, cy);
            c.drawRoundRect(ray, 1.15f * u, 1.15f * u, fill);
            c.restore();
        }
        setGrad(hue, w, h);
        c.drawCircle(cx, cy, 5.4f * u, fill);
    }

    private void drawHubInterconnect(Canvas c, float u, float w, float h, DualHue hue) {
        float cx = 12f * u, cy = 12f * u;
        stroke.setShader(null);
        stroke.setColor(withAlpha(hue.soft, 0.48f));
        stroke.setStrokeWidth(1.7f * u);
        c.drawCircle(cx, cy, 9.2f * u, stroke);
        stroke.setColor(withAlpha(hue.soft, 0.68f));
        stroke.setStrokeWidth(1.5f * u);
        c.drawCircle(cx, cy, 5.5f * u, stroke);
        setGrad(hue, w, h);
        c.drawCircle(cx, cy, 2.8f * u, fill);
        double[] degs = {-42.0, 95.0, 212.0};
        setSolid(hue.start);
        for (double deg : degs) {
            double rad = Math.toRadians(deg);
            float radR = (deg == 95.0) ? 5.5f * u : 9.2f * u;
            c.drawCircle(cx + (float) (radR * Math.cos(rad)),
                    cy + (float) (radR * Math.sin(rad)), 1.8f * u, fill);
        }
    }

    private void drawPricingCoins(Canvas c, float u, float w, float h, DualHue hue) {
        setSolid(withAlpha(hue.soft, 0.58f));
        c.drawCircle(14.8f * u, 9.4f * u, 7.2f * u, fill);
        setGrad(hue, w, h);
        c.drawCircle(9.8f * u, 13.8f * u, 7.6f * u, fill);
        Path diamond = new Path();
        diamond.moveTo(9.8f * u, 9.8f * u);
        diamond.lineTo(13.2f * u, 13.8f * u);
        diamond.lineTo(9.8f * u, 17.8f * u);
        diamond.lineTo(6.4f * u, 13.8f * u);
        diamond.close();
        setSolid(0xEBFFFFFF);
        c.drawPath(diamond, fill);
    }

    private void drawWarnBadge(Canvas c, float u, float w, float h, DualHue hue) {
        setSolid(withAlpha(hue.soft, 0.46f));
        c.drawCircle(12f * u, 12f * u, 9.8f * u, fill);
        setGrad(hue, w, h);
        c.drawCircle(12f * u, 12f * u, 7.4f * u, fill);
        stroke.setShader(null);
        stroke.setColor(0xF5FFFFFF);
        stroke.setStrokeWidth(2.2f * u);
        c.drawLine(12f * u, 7.8f * u, 12f * u, 12.6f * u, stroke);
        setSolid(0xF5FFFFFF);
        c.drawCircle(12f * u, 16.0f * u, 1.35f * u, fill);
    }

    private void drawHapticsWave(Canvas c, float u, float w, float h, DualHue hue) {
        Path speaker = new Path();
        speaker.moveTo(3.2f * u, 9.4f * u);
        speaker.lineTo(7.4f * u, 9.4f * u);
        speaker.lineTo(12.2f * u, 5.0f * u);
        speaker.quadTo(13.5f * u, 3.9f * u, 13.5f * u, 5.6f * u);
        speaker.lineTo(13.5f * u, 18.4f * u);
        speaker.quadTo(13.5f * u, 20.1f * u, 12.2f * u, 19.0f * u);
        speaker.lineTo(7.4f * u, 14.6f * u);
        speaker.lineTo(3.2f * u, 14.6f * u);
        speaker.quadTo(2.0f * u, 14.6f * u, 2.0f * u, 13.3f * u);
        speaker.lineTo(2.0f * u, 10.7f * u);
        speaker.quadTo(2.0f * u, 9.4f * u, 3.2f * u, 9.4f * u);
        speaker.close();
        setGrad(hue, w, h);
        c.drawPath(speaker, fill);
        stroke.setShader(null);
        stroke.setStrokeWidth(2.1f * u);
        stroke.setColor(withAlpha(hue.soft, 0.72f));
        c.drawArc(new RectF(11.0f * u, 7.6f * u, 17.6f * u, 16.4f * u), -48f, 96f, false, stroke);
        stroke.setColor(withAlpha(hue.soft, 0.46f));
        c.drawArc(new RectF(12.2f * u, 4.8f * u, 22.0f * u, 19.2f * u), -52f, 104f, false, stroke);
    }

    private void drawChatBubble(Canvas c, float u, float w, float h, DualHue hue) {
        setSolid(withAlpha(hue.soft, 0.56f));
        c.drawRoundRect(new RectF(7.2f * u, 3.4f * u, 21.4f * u, 14.6f * u), 5.4f * u, 5.4f * u, fill);
        setGrad(hue, w, h);
        c.drawRoundRect(new RectF(2.6f * u, 7.4f * u, 18.6f * u, 19.4f * u), 5.6f * u, 5.6f * u, fill);
        setSolid(0xF0FFFFFF);
        c.drawCircle(7.8f * u, 13.4f * u, 1.3f * u, fill);
        c.drawCircle(11.6f * u, 13.4f * u, 1.3f * u, fill);
        c.drawCircle(15.4f * u, 13.4f * u, 1.3f * u, fill);
    }

    private void drawChevron(Canvas c, float u, int dir) {
        int col = tintOverride != 0 ? tintOverride
                : (dark ? CouiSpecs.DARK_CHEVRON : CouiSpecs.LIGHT_CHEVRON);
        stroke.setShader(null);
        stroke.setColor(col);
        stroke.setStrokeWidth(1.75f * u);
        Path p = new Path();
        if (dir == 0) { // Right >
            p.moveTo(9.4f * u, 6.2f * u);
            p.lineTo(15.2f * u, 12.0f * u);
            p.lineTo(9.4f * u, 17.8f * u);
        } else if (dir == 1) { // Down v
            p.moveTo(6.2f * u, 9.4f * u);
            p.lineTo(12.0f * u, 15.2f * u);
            p.lineTo(17.8f * u, 9.4f * u);
        } else { // Up ^
            p.moveTo(6.2f * u, 14.6f * u);
            p.lineTo(12.0f * u, 8.8f * u);
            p.lineTo(17.8f * u, 14.6f * u);
        }
        c.drawPath(p, stroke);
    }

    /** Exact COUI-Demo TopAppBar horizontal-shaft back arrow (←), thin 1.9dp stroke. */
    private void drawBackArrow(Canvas c, float u) {
        int col = tintOverride != 0 ? tintOverride
                : (dark ? CouiSpecs.DARK_TEXT_PRIMARY : CouiSpecs.LIGHT_TEXT_PRIMARY);
        stroke.setShader(null);
        stroke.setColor(col);
        stroke.setStrokeWidth(1.9f * u);
        c.drawLine(5.8f * u, 12.0f * u, 18.8f * u, 12.0f * u, stroke);
        Path head = new Path();
        head.moveTo(11.6f * u, 6.2f * u);
        head.lineTo(5.6f * u, 12.0f * u);
        head.lineTo(11.6f * u, 17.8f * u);
        c.drawPath(head, stroke);
    }

    /** COUI-Demo bottom-left theme switcher half-filled contrast circle. */
    private void drawHalfMoon(Canvas c, float u) {
        int col = tintOverride != 0 ? tintOverride : (dark ? 0xFFFFFFFF : 0xFF191919);
        stroke.setShader(null);
        stroke.setColor(col);
        stroke.setStrokeWidth(1.8f * u);
        RectF oval = new RectF(4.2f * u, 4.2f * u, 19.8f * u, 19.8f * u);
        setSolid(col);
        c.drawArc(oval, 90f, 180f, true, fill);
        c.drawCircle(12f * u, 12f * u, 7.8f * u, stroke);
    }

    /** COUI-Demo NavigationBar 4-tile grid icon (filled when selected, outline when unselected). */
    private void drawNavGrid(Canvas c, float u, boolean filled) {
        int col = tintOverride != 0 ? tintOverride
                : (dark ? (filled ? 0xFFFFFFFF : 0xB3FFFFFF) : (filled ? 0xFF141414 : 0x99000000));
        float r = 2.1f * u;
        RectF[] cells = new RectF[]{
            new RectF(4.0f * u, 4.0f * u, 10.6f * u, 10.6f * u),
            new RectF(13.4f * u, 4.0f * u, 20.0f * u, 10.6f * u),
            new RectF(4.0f * u, 13.4f * u, 10.6f * u, 20.0f * u),
            new RectF(13.4f * u, 13.4f * u, 20.0f * u, 20.0f * u),
        };
        if (filled) {
            setSolid(col);
            for (RectF f : cells) c.drawRoundRect(f, r, r, fill);
        } else {
            stroke.setShader(null);
            stroke.setColor(col);
            stroke.setStrokeWidth(1.65f * u);
            for (RectF f : cells) c.drawRoundRect(f, r, r, stroke);
        }
    }

    /** COUI-Demo NavigationBar star icon for Functions tab. */
    private void drawNavStar(Canvas c, float u, boolean filled) {
        int col = tintOverride != 0 ? tintOverride
                : (dark ? (filled ? 0xFFFFFFFF : 0xB3FFFFFF) : (filled ? 0xFF141414 : 0x99000000));
        Path star = new Path();
        double cx = 12.0 * u, cy = 12.2 * u, ro = 8.4 * u, ri = 3.9 * u;
        for (int i = 0; i < 10; i++) {
            double ang = Math.toRadians(-90 + i * 36);
            double rad = (i % 2 == 0) ? ro : ri;
            float x = (float) (cx + Math.cos(ang) * rad);
            float y = (float) (cy + Math.sin(ang) * rad);
            if (i == 0) star.moveTo(x, y); else star.lineTo(x, y);
        }
        star.close();
        if (filled) {
            setSolid(col);
            c.drawPath(star, fill);
        } else {
            stroke.setShader(null);
            stroke.setColor(col);
            stroke.setStrokeWidth(1.65f * u);
            c.drawPath(star, stroke);
        }
    }

    /** COUI-Demo NavigationBar clean gear outline/filled icon for Settings tab. */
    private void drawNavGear(Canvas c, float u, boolean filled) {
        int col = tintOverride != 0 ? tintOverride
                : (dark ? (filled ? 0xFFFFFFFF : 0xB3FFFFFF) : (filled ? 0xFF141414 : 0x99000000));
        float cx = 12f * u, cy = 12f * u;
        stroke.setShader(null);
        stroke.setColor(col);
        stroke.setStrokeWidth(1.7f * u);
        if (filled) {
            setSolid(col);
            for (int i = 0; i < 8; i++) {
                c.save();
                c.rotate(i * 45f, cx, cy);
                c.drawRoundRect(new RectF(cx - 1.5f * u, 3.0f * u, cx + 1.5f * u, 6.2f * u), 1.1f * u, 1.1f * u, fill);
                c.restore();
            }
            c.drawCircle(cx, cy, 6.2f * u, fill);
            setSolid(dark ? 0xFF1E1E20 : 0xFFFFFFFF);
            c.drawCircle(cx, cy, 2.7f * u, fill);
        } else {
            for (int i = 0; i < 8; i++) {
                c.save();
                c.rotate(i * 45f, cx, cy);
                c.drawLine(cx, 3.6f * u, cx, 5.4f * u, stroke);
                c.restore();
            }
            c.drawCircle(cx, cy, 5.8f * u, stroke);
            c.drawCircle(cx, cy, 2.4f * u, stroke);
        }
    }

    /** Clean white microphone glyph for the COUI bottom-right floating voice FAB. */
    private void drawFabMic(Canvas c, float u) {
        int col = tintOverride != 0 ? tintOverride : 0xFFFFFFFF;
        stroke.setShader(null);
        stroke.setColor(col);
        stroke.setStrokeWidth(1.9f * u);
        c.drawRoundRect(new RectF(8.6f * u, 3.6f * u, 15.4f * u, 13.8f * u), 3.4f * u, 3.4f * u, stroke);
        c.drawArc(new RectF(5.8f * u, 8.2f * u, 18.2f * u, 16.8f * u), 0f, 180f, false, stroke);
        c.drawLine(12f * u, 16.8f * u, 12f * u, 20.4f * u, stroke);
        c.drawLine(8.8f * u, 20.4f * u, 15.2f * u, 20.4f * u, stroke);
    }

    /** ColorOS 17 `个性化 → 颜色` 4 overlapping circular dots with subtle white ring separators. */
    private void drawPaletteDots(Canvas c, float w, float h) {
        if (paletteDots == null || paletteDots.length == 0) return;
        float r = Math.min(h * 0.42f, w / (paletteDots.length * 1.45f));
        float step = r * 1.32f;
        float totalW = (paletteDots.length - 1) * step + 2f * r;
        float startX = (w - totalW) * 0.5f + r;
        float cy = h * 0.5f;
        for (int i = paletteDots.length - 1; i >= 0; i--) {
            float cx = startX + i * step;
            setSolid(paletteDots[i]);
            c.drawCircle(cx, cy, r, fill);
        }
    }

    @Override
    public void setAlpha(int alpha) {
        fill.setAlpha(alpha);
        stroke.setAlpha(alpha);
        invalidateSelf();
    }

    @Override
    public void setColorFilter(ColorFilter colorFilter) {
        fill.setColorFilter(colorFilter);
        stroke.setColorFilter(colorFilter);
        invalidateSelf();
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }
}
