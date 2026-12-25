// SPDX-License-Identifier: Apache-2.0

package com.dsh.agentlite.coui;

import android.content.Context;
import android.provider.Settings;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.OvershootInterpolator;
import android.view.animation.PathInterpolator;

/**
 * Pure-Android-Framework port of COUI 17 {@code CouiPressMotion}.
 *
 * <p>Computes the press scale target dynamically from each view's area and aspect ratio
 * ({@link CouiSpecs#pressTargetScale}), animates down swiftly and rebounds with ColorOS 17's
 * soft elastic bounce, while honoring system reduced-motion ({@code ANIMATOR_DURATION_SCALE == 0})
 * and never consuming touch events so clicks and TalkBack stay intact.
 */
public final class CouiPressFeedback {

    private static final PathInterpolator PRESS_CURVE = new PathInterpolator(0f, 0f, 0f, 1f);
    private static final OvershootInterpolator RELEASE_CANDY = new OvershootInterpolator(1.35f);
    private static final OvershootInterpolator RELEASE_NORMAL = new OvershootInterpolator(1.75f);

    private CouiPressFeedback() { }

    /** Attaches ColorOS 17 elastic press feedback to a button or tile. */
    public static void attach(View view) {
        attach(view, false, true);
    }

    /** Attaches subtle COUI list-row feedback (gentle scale + mask, no exaggerated shrink). */
    public static void attachListRow(View view) {
        attach(view, true, false);
    }

    public static void attach(View view, final boolean listRow, final boolean haptic) {
        if (view == null) return;
        view.setOnTouchListener((v, e) -> {
            if (!v.isEnabled()) return false;
            float scaleMult = animScale(v.getContext());
            int action = e.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                if (haptic) {
                    v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                }
                if (scaleMult <= 0f) return false;
                float density = v.getResources().getDisplayMetrics().density;
                int w = v.getWidth();
                int h = v.getHeight();
                float target;
                long dur;
                if (listRow) {
                    target = 0.985f;
                    dur = (long) (110L * scaleMult);
                } else {
                    target = CouiSpecs.pressTargetScale(w, h, density);
                    // Keep large elder-friendly full-width hero buttons calm (>= 0.955x)
                    if (w > 220f * density && target < 0.955f) target = 0.955f;
                    dur = (long) ((CouiSpecs.isCandyAspect(w, h) ? 130L : 105L) * scaleMult);
                }
                v.animate().cancel();
                v.animate().scaleX(target).scaleY(target)
                        .setDuration(Math.max(40L, dur))
                        .setInterpolator(PRESS_CURVE)
                        .start();
            } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                if (scaleMult <= 0f) {
                    v.setScaleX(1f);
                    v.setScaleY(1f);
                    return false;
                }
                boolean candy = CouiSpecs.isCandyAspect(v.getWidth(), v.getHeight());
                long dur = (long) ((listRow ? 180L : 250L) * scaleMult);
                v.animate().cancel();
                v.animate().scaleX(1f).scaleY(1f)
                        .setDuration(Math.max(60L, dur))
                        .setInterpolator(listRow ? PRESS_CURVE : (candy ? RELEASE_CANDY : RELEASE_NORMAL))
                        .start();
            }
            return false;
        });
    }

    /** Respects developer / accessibility animation scale (0 = reduced motion). */
    public static float animScale(Context ctx) {
        if (ctx == null) return 1f;
        try {
            float s = Settings.Global.getFloat(ctx.getContentResolver(),
                    Settings.Global.ANIMATOR_DURATION_SCALE, 1f);
            if (s < 0f) return 0f;
            return Math.min(s, 2f);
        } catch (Throwable ignored) {
            return 1f;
        }
    }
}
