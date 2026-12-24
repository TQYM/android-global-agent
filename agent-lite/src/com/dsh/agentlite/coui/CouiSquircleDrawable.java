// SPDX-License-Identifier: Apache-2.0

package com.dsh.agentlite.coui;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.view.View;
import android.view.ViewOutlineProvider;

/**
 * Pure-Android-Framework Oplus G2 continuous superellipse ({@code CouiShape}) drawable.
 *
 * <p>Renders true Lp-norm smooth corners (cards 24dp/w=3.0, inputs/tiles 16dp/w=2.5,
 * dialogs/sheets 36-45dp/w=3.0, full capsules) plus ColorOS 17 state overlays (press mask,
 * focus ring, disabled tint) with zero Material circular ripple and zero third-party deps.
 */
public final class CouiSquircleDrawable extends Drawable {

    private final float radiusPx;
    private final float cornerWeight;
    private final boolean capsule;
    private final boolean topOnly;

    private int fillColor;
    private int fillGradientEnd;
    private boolean hasGradient;
    private int pressedFillColor;
    private boolean hasPressedFill;
    private int pressMaskColor;
    private int disabledFillColor;
    private boolean hasDisabledFill;

    private int strokeColor;
    private float strokeWidthPx;
    private int focusedStrokeColor;
    private float focusedStrokeWidthPx;
    private int pressedStrokeColor;
    private float pressedStrokeWidthPx;

    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint maskPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path fillPath = new Path();
    private final Path strokePath = new Path();

    private boolean isPressed;
    private boolean isFocused;
    private boolean isEnabled = true;

    private float lastW = -1f;
    private float lastH = -1f;
    private float lastStrokeInset = -1f;

    public CouiSquircleDrawable(float radiusPx, float cornerWeight, boolean capsule, boolean topOnly) {
        this.radiusPx = Math.max(0f, radiusPx);
        this.cornerWeight = CouiSpecs.clampWeight(cornerWeight);
        this.capsule = capsule;
        this.topOnly = topOnly;
        fillPaint.setStyle(Paint.Style.FILL);
        maskPaint.setStyle(Paint.Style.FILL);
        strokePaint.setStyle(Paint.Style.STROKE);
    }

    public static CouiSquircleDrawable card(float radiusPx) {
        return new CouiSquircleDrawable(radiusPx, CouiSpecs.CARD_SQUIRCLE_WEIGHT, false, false);
    }

    public static CouiSquircleDrawable tile(float radiusPx) {
        return new CouiSquircleDrawable(radiusPx, CouiSpecs.NORMAL_SQUIRCLE_WEIGHT, false, false);
    }

    public static CouiSquircleDrawable dialog(float radiusPx) {
        return new CouiSquircleDrawable(radiusPx, CouiSpecs.DIALOG_SQUIRCLE_WEIGHT, false, false);
    }

    public static CouiSquircleDrawable topSheet(float radiusPx) {
        return new CouiSquircleDrawable(radiusPx, CouiSpecs.DIALOG_SQUIRCLE_WEIGHT, false, true);
    }

    public static CouiSquircleDrawable capsule() {
        return new CouiSquircleDrawable(0f, CouiSpecs.CIRCULAR_WEIGHT, true, false);
    }

    public CouiSquircleDrawable fill(int color) {
        this.fillColor = color;
        this.hasGradient = false;
        invalidateSelf();
        return this;
    }

    public CouiSquircleDrawable gradient(int topColor, int bottomColor) {
        this.fillColor = topColor;
        this.fillGradientEnd = bottomColor;
        this.hasGradient = true;
        lastW = -1f;
        invalidateSelf();
        return this;
    }

    public CouiSquircleDrawable pressedFill(int color) {
        this.pressedFillColor = color;
        this.hasPressedFill = true;
        return this;
    }

    public CouiSquircleDrawable pressMask(int maskColor) {
        this.pressMaskColor = maskColor;
        return this;
    }

    public CouiSquircleDrawable disabledFill(int color) {
        this.disabledFillColor = color;
        this.hasDisabledFill = true;
        return this;
    }

    public CouiSquircleDrawable stroke(int color, float widthPx) {
        this.strokeColor = color;
        this.strokeWidthPx = Math.max(0f, widthPx);
        lastStrokeInset = -1f;
        invalidateSelf();
        return this;
    }

    public CouiSquircleDrawable focusedStroke(int color, float widthPx) {
        this.focusedStrokeColor = color;
        this.focusedStrokeWidthPx = Math.max(0f, widthPx);
        return this;
    }

    public CouiSquircleDrawable pressedStroke(int color, float widthPx) {
        this.pressedStrokeColor = color;
        this.pressedStrokeWidthPx = Math.max(0f, widthPx);
        return this;
    }

    @Override
    public boolean isStateful() {
        return hasPressedFill || pressMaskColor != 0 || hasDisabledFill
                || focusedStrokeWidthPx > 0f || pressedStrokeWidthPx > 0f;
    }

    @Override
    protected boolean onStateChange(int[] state) {
        boolean p = false;
        boolean f = false;
        boolean e = false;
        if (state != null) {
            for (int s : state) {
                if (s == android.R.attr.state_pressed) p = true;
                else if (s == android.R.attr.state_focused) f = true;
                else if (s == android.R.attr.state_enabled) e = true;
            }
        }
        if (p != isPressed || f != isFocused || e != isEnabled) {
            isPressed = p;
            isFocused = f;
            isEnabled = e;
            invalidateSelf();
            return true;
        }
        return false;
    }

    @Override
    protected void onBoundsChange(Rect bounds) {
        super.onBoundsChange(bounds);
        lastW = -1f;
        lastH = -1f;
        lastStrokeInset = -1f;
    }

    private float activeStrokeWidth() {
        if (isPressed && pressedStrokeWidthPx > 0f) return pressedStrokeWidthPx;
        if (isFocused && focusedStrokeWidthPx > 0f) return focusedStrokeWidthPx;
        return strokeWidthPx;
    }

    private int activeStrokeColor() {
        if (isPressed && pressedStrokeWidthPx > 0f) return pressedStrokeColor;
        if (isFocused && focusedStrokeWidthPx > 0f) return focusedStrokeColor;
        return strokeColor;
    }

    private void ensurePaths(float w, float h, float inset) {
        if (w == lastW && h == lastH && inset == lastStrokeInset) return;
        lastW = w;
        lastH = h;
        lastStrokeInset = inset;
        buildPath(fillPath, 0f, 0f, w, h, radiusPx, cornerWeight, capsule, topOnly);
        if (inset > 0f && w > inset * 2f && h > inset * 2f) {
            float innerR = capsule ? 0f : Math.max(0f, radiusPx - inset);
            buildPath(strokePath, inset, inset, w - inset, h - inset, innerR, cornerWeight, capsule, topOnly);
        } else {
            strokePath.reset();
        }
    }

    @Override
    public void draw(Canvas canvas) {
        Rect b = getBounds();
        float w = b.width();
        float h = b.height();
        if (w <= 0f || h <= 0f) return;

        float sw = activeStrokeWidth();
        float inset = sw * 0.5f;
        ensurePaths(w, h, inset);

        int save = canvas.save();
        canvas.translate(b.left, b.top);

        if (!isEnabled && hasDisabledFill) {
            fillPaint.setShader(null);
            fillPaint.setColor(disabledFillColor);
            canvas.drawPath(fillPath, fillPaint);
        } else if (isPressed && hasPressedFill) {
            fillPaint.setShader(null);
            fillPaint.setColor(pressedFillColor);
            canvas.drawPath(fillPath, fillPaint);
        } else if (hasGradient) {
            fillPaint.setShader(new LinearGradient(0f, 0f, 0f, h,
                    fillColor, fillGradientEnd, Shader.TileMode.CLAMP));
            canvas.drawPath(fillPath, fillPaint);
        } else if ((fillColor >>> 24) != 0) {
            fillPaint.setShader(null);
            fillPaint.setColor(fillColor);
            canvas.drawPath(fillPath, fillPaint);
        }

        if (isEnabled && isPressed && !hasPressedFill && (pressMaskColor >>> 24) != 0) {
            maskPaint.setColor(pressMaskColor);
            canvas.drawPath(fillPath, maskPaint);
        }

        int sc = activeStrokeColor();
        if (sw > 0f && (sc >>> 24) != 0 && !strokePath.isEmpty()) {
            strokePaint.setColor(sc);
            strokePaint.setStrokeWidth(sw);
            canvas.drawPath(strokePath, strokePaint);
        }

        canvas.restoreToCount(save);
    }

    @Override
    public void setAlpha(int alpha) {
        fillPaint.setAlpha(alpha);
        strokePaint.setAlpha(alpha);
        invalidateSelf();
    }

    @Override
    public void setColorFilter(ColorFilter colorFilter) {
        fillPaint.setColorFilter(colorFilter);
        strokePaint.setColorFilter(colorFilter);
        invalidateSelf();
    }

    @Override
    public int getOpacity() {
        return PixelFormat.TRANSLUCENT;
    }

    /**
     * Clips a {@link View} cleanly to an Oplus G2 superellipse outline (hardware convex path on API 30+,
     * rounded rect fallback if an OEM compositor rejects generic paths).
     */
    public static void applyOutline(View view, final float radiusPx, final float weight,
            final boolean capsule, final boolean topOnly) {
        if (view == null) return;
        view.setOutlineProvider(new ViewOutlineProvider() {
            private final Path p = new Path();
            @Override
            public void getOutline(View v, Outline outline) {
                int w = v.getWidth();
                int h = v.getHeight();
                if (w <= 0 || h <= 0) return;
                float r = capsule ? Math.min(w, h) * 0.5f : CouiSpecs.effectiveRadius(radiusPx, w, h);
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && !capsule) {
                    try {
                        buildPath(p, 0f, 0f, w, h, r, weight, false, topOnly);
                        outline.setPath(p);
                        return;
                    } catch (Throwable ignored) {
                        // Fall back to standard rounded rect if a vendor ROM rejects convex Path
                    }
                }
                if (topOnly) {
                    outline.setRoundRect(0, 0, w, h + (int) Math.ceil(r), r);
                } else {
                    outline.setRoundRect(0, 0, w, h, r);
                }
            }
        });
        view.setClipToOutline(true);
    }

    /** Constructs the exact Lp-norm G2 continuous superellipse path matching {@code CouiShape.kt}. */
    public static void buildPath(Path out, float left, float top, float right, float bottom,
            float radiusPx, float weight, boolean capsule, boolean topOnly) {
        out.reset();
        float w = right - left;
        float h = bottom - top;
        if (w <= 0f || h <= 0f) return;

        float r = capsule ? Math.min(w, h) * 0.5f : CouiSpecs.effectiveRadius(radiusPx, w, h);
        if (r <= 0.5f) {
            out.addRect(left, top, right, bottom, Path.Direction.CW);
            return;
        }
        if (capsule) {
            out.addRoundRect(left, top, right, bottom, r, r, Path.Direction.CW);
            return;
        }

        CouiSpecs.HalfCornerSample sample = CouiSpecs.sampleHalfCorner(r, weight);
        out.moveTo(left + r, top);
        appendCorner(out, left, top, w, h, r, 0, sample);
        if (topOnly) {
            out.lineTo(right, bottom);
            out.lineTo(left, bottom);
            out.lineTo(left, top + r);
            appendCorner(out, left, top, w, h, r, 3, sample);
        } else {
            appendCorner(out, left, top, w, h, r, 1, sample);
            appendCorner(out, left, top, w, h, r, 2, sample);
            appendCorner(out, left, top, w, h, r, 3, sample);
        }
        out.close();
    }

    private static void appendCorner(Path path, float ox, float oy, float w, float h, float r,
            int corner, CouiSpecs.HalfCornerSample sample) {
        int segs = sample.segments;
        double diag = sample.diagonal;
        double[] hc = sample.halfCorner;
        for (int idx = 0; idx <= segs * 2; idx++) {
            boolean firstHalf = idx <= segs;
            int hi = firstHalf ? idx : segs * 2 - idx;
            double a = diag * hi / segs;
            double b = hc[hi];
            float x = (float) (r * (firstHalf ? a : b));
            float y = (float) (r * (firstHalf ? b : a));
            switch (corner) {
                case 0:
                    path.lineTo(ox + w - r + x, oy + r - y);
                    break;
                case 1:
                    path.lineTo(ox + w - r + y, oy + h - r + x);
                    break;
                case 2:
                    path.lineTo(ox + r - x, oy + h - r + y);
                    break;
                default:
                    path.lineTo(ox + r - y, oy + r - x);
                    break;
            }
        }
    }
}
