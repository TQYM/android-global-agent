// SPDX-License-Identifier: Apache-2.0

package com.dsh.agentlite.coui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.StateListDrawable;
import android.util.TypedValue;
import android.widget.Switch;

/**
 * Styles native {@link android.widget.Switch} controls to match ColorOS 17 {@code COUISwitch}:
 * capsule pill track (scaled proportionally for elder-friendly touch targets), crisp pure-white
 * circular thumb with soft shadow, active COUI accent checked color, and zero Material ripple.
 *
 * <p>Keeps the standard {@code <Switch>} XML tag intact so {@code SettingsActivity},
 * {@code PurchaseActivity}, {@code ui_widget_guard.py}, and {@code elder_ui_guard.py} remain
 * 100% compatible.
 */
public final class CouiSwitchStyler {

    private CouiSwitchStyler() { }

    public static void apply(Switch sw, Context ctx, boolean dark, CouiSpecs.PaletteSpec palette) {
        if (sw == null || ctx == null) return;
        // Exact CouiSwitchDefaults dimensions: 44x24dp track, 18dp circular thumb, 3dp padding
        int trackW = dp(ctx, 44);
        int trackH = dp(ctx, 24);
        int thumbD = dp(ctx, 18);
        int thumbPad = dp(ctx, 3);

        int onTrack = palette.primary(dark);
        int offTrack = dark ? CouiSpecs.DARK_SWITCH_TRACK_OFF : CouiSpecs.LIGHT_SWITCH_TRACK_OFF;
        int disOnTrack = (onTrack & 0x00FFFFFF) | 0x4D000000;
        int disOffTrack = dark ? 0x26FFFFFF : 0x14000000;

        StateListDrawable track = new StateListDrawable();
        track.addState(new int[]{-android.R.attr.state_enabled, android.R.attr.state_checked},
                new TrackDrawable(trackW, trackH, disOnTrack));
        track.addState(new int[]{-android.R.attr.state_enabled},
                new TrackDrawable(trackW, trackH, disOffTrack));
        track.addState(new int[]{android.R.attr.state_checked},
                new TrackDrawable(trackW, trackH, onTrack));
        track.addState(new int[]{},
                new TrackDrawable(trackW, trackH, offTrack));

        StateListDrawable thumb = new StateListDrawable();
        thumb.addState(new int[]{-android.R.attr.state_enabled},
                new ThumbDrawable(thumbD, thumbPad, dark ? 0x4DFFFFFF : 0xB8FFFFFF, false));
        thumb.addState(new int[]{},
                new ThumbDrawable(thumbD, thumbPad, 0xFFFFFFFF, true));

        sw.setTrackDrawable(track);
        sw.setThumbDrawable(thumb);
        sw.setTrackTintList(null);
        sw.setThumbTintList(null);
        sw.setSwitchMinWidth(trackW);
        sw.setShowText(false);
        sw.setTextColor(dark ? CouiSpecs.DARK_TEXT_PRIMARY : CouiSpecs.LIGHT_TEXT_PRIMARY);
    }

    private static final class TrackDrawable extends Drawable {
        private final int w, h;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF rf = new RectF();

        TrackDrawable(int w, int h, int color) {
            this.w = w;
            this.h = h;
            paint.setColor(color);
            paint.setStyle(Paint.Style.FILL);
        }

        @Override public int getIntrinsicWidth() { return w; }
        @Override public int getIntrinsicHeight() { return h; }

        @Override
        public void draw(Canvas canvas) {
            Rect b = getBounds();
            float cy = b.exactCenterY();
            float top = cy - h * 0.5f;
            rf.set(b.left, top, b.right, top + h);
            float r = h * 0.5f;
            canvas.drawRoundRect(rf, r, r, paint);
        }

        @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); }
        @Override public void setColorFilter(ColorFilter cf) { paint.setColorFilter(cf); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    private static final class ThumbDrawable extends Drawable {
        private final int diameter;
        private final int pad;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint shadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final boolean shadow;

        ThumbDrawable(int diameter, int pad, int color, boolean shadow) {
            this.diameter = diameter;
            this.pad = pad;
            this.shadow = shadow;
            paint.setColor(color);
            paint.setStyle(Paint.Style.FILL);
            shadowPaint.setColor(0x1C000000);
            shadowPaint.setStyle(Paint.Style.FILL);
        }

        @Override public int getIntrinsicWidth() { return diameter + pad * 2; }
        @Override public int getIntrinsicHeight() { return diameter + pad * 2; }

        @Override
        public void draw(Canvas canvas) {
            Rect b = getBounds();
            float cx = b.exactCenterX();
            float cy = b.exactCenterY();
            float r = diameter * 0.5f;
            if (shadow) {
                canvas.drawCircle(cx, cy + pad * 0.35f, r, shadowPaint);
            }
            canvas.drawCircle(cx, cy, r, paint);
        }

        @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); }
        @Override public void setColorFilter(ColorFilter cf) { paint.setColorFilter(cf); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }

    private static int dp(Context ctx, int v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                ctx.getResources().getDisplayMetrics()));
    }
}
