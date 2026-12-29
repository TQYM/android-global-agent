// SPDX-License-Identifier: Apache-2.0

package com.dsh.agentlite.coui;

import android.app.Activity;
import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.util.TypedValue;
import android.view.View;
import android.view.Window;
import android.view.WindowInsetsController;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.Switch;
import android.widget.TextView;

import com.dsh.agentlite.Prefs;

/**
 * Centralized ColorOS 17 (COUI 17) runtime theme & component styling engine for {@code agent-lite}.
 *
 * <p>Resolves Light / Enhanced OLED Dark / Follow-System mode plus any of the 8 curated ColorOS 17
 * palettes from {@link Prefs}, and applies authentic COUI 17 G2 superellipse cards, capsule
 * buttons, soft-filled inputs, semantic status pills, dual-tone icons, and elastic press motion
 * across all phone screens without breaking watch mode or zero-dependency compilation.
 */
public final class CouiThemeEngine {

    private CouiThemeEngine() { }

    public static String themeMode(Context ctx) {
        return CouiSpecs.normalizeThemeMode(new Prefs(ctx).couiThemeMode());
    }

    public static boolean isDark(Context ctx) {
        String mode = themeMode(ctx);
        if (CouiSpecs.MODE_DARK.equals(mode)) return true;
        if (CouiSpecs.MODE_SYSTEM.equals(mode)) {
            int uiMode = ctx.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
            return uiMode == Configuration.UI_MODE_NIGHT_YES;
        }
        return false;
    }

    public static CouiSpecs.PaletteSpec palette(Context ctx) {
        return CouiSpecs.resolvePalette(new Prefs(ctx).couiPaletteId());
    }

    // ─────────────────────────── Core Color Getters ───────────────────────────

    public static int pageBg(boolean dark) {
        return dark ? CouiSpecs.DARK_PAGE_BG : CouiSpecs.LIGHT_PAGE_BG;
    }

    public static int cardBg(boolean dark) {
        return dark ? CouiSpecs.DARK_CARD_BG : CouiSpecs.LIGHT_CARD_BG;
    }

    public static int innerBg(boolean dark) {
        return dark ? CouiSpecs.DARK_INNER_BG : CouiSpecs.LIGHT_INNER_BG;
    }

    public static int panelBg(boolean dark) {
        return dark ? CouiSpecs.DARK_PANEL_BG : CouiSpecs.LIGHT_PANEL_BG;
    }

    public static int textPrimary(boolean dark) {
        return dark ? CouiSpecs.DARK_TEXT_PRIMARY : CouiSpecs.LIGHT_TEXT_PRIMARY;
    }

    public static int textSecondary(boolean dark) {
        return dark ? CouiSpecs.DARK_TEXT_SECONDARY : CouiSpecs.LIGHT_TEXT_SECONDARY;
    }

    public static int textHint(boolean dark) {
        return dark ? CouiSpecs.DARK_TEXT_HINT : CouiSpecs.LIGHT_TEXT_HINT;
    }

    public static int dividerColor(boolean dark) {
        return dark ? CouiSpecs.DARK_HAIRLINE : CouiSpecs.LIGHT_HAIRLINE;
    }

    public static int okBg(boolean dark) {
        return dark ? CouiSpecs.DARK_OK_BG : CouiSpecs.LIGHT_OK_BG;
    }

    public static int okText(boolean dark) {
        return dark ? CouiSpecs.DARK_OK_TEXT : CouiSpecs.LIGHT_OK_TEXT;
    }

    public static int warnBg(boolean dark) {
        return dark ? CouiSpecs.DARK_WARN_BG : CouiSpecs.LIGHT_WARN_BG;
    }

    public static int warnText(boolean dark) {
        return dark ? CouiSpecs.DARK_WARN_TEXT : CouiSpecs.LIGHT_WARN_TEXT;
    }

    public static int errBg(boolean dark) {
        return dark ? CouiSpecs.DARK_ERR_BG : CouiSpecs.LIGHT_ERR_BG;
    }

    public static int errText(boolean dark) {
        return dark ? CouiSpecs.DARK_ERR_TEXT : CouiSpecs.LIGHT_ERR_TEXT;
    }

    public static int dangerFill(boolean dark) {
        return dark ? CouiSpecs.DARK_DANGER : CouiSpecs.LIGHT_DANGER;
    }

    public static int dangerPressed(boolean dark) {
        return dark ? CouiSpecs.DARK_DANGER_PRESSED : CouiSpecs.LIGHT_DANGER_PRESSED;
    }

    public static int dangerText(boolean dark) {
        return dark ? CouiSpecs.DARK_DANGER_TEXT : CouiSpecs.LIGHT_DANGER;
    }

    // ─────────────────────────── System Bars & Window ───────────────────────────

    public static void applySystemBars(Activity a, boolean dark) {
        if (a == null) return;
        Window w = a.getWindow();
        if (w == null) return;
        w.setStatusBarColor(Color.TRANSPARENT);
        w.setNavigationBarColor(Color.TRANSPARENT);
        View dec = w.peekDecorView();
        if (dec == null) {
            // Before setContentView(), PhoneWindow.mDecor is null; calling w.getInsetsController()
            // throws NullPointerException on Android 17 (API 37). applyTree() re-invokes this
            // once the layout is attached.
            return;
        }
        applySystemBarAppearance(w, dec, dark);
    }

    private static void applySystemBarAppearance(Window w, View dec, boolean dark) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            final int mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                    | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
            final int appearance = dark ? 0 : mask;
            WindowInsetsController ctrl = dec.getWindowInsetsController();
            if (ctrl == null) {
                try {
                    ctrl = w.getInsetsController();
                } catch (Throwable ignored) {
                    ctrl = null;
                }
            }
            if (ctrl != null) {
                ctrl.setSystemBarsAppearance(appearance, mask);
            } else {
                dec.post(() -> {
                    WindowInsetsController delayed = dec.getWindowInsetsController();
                    if (delayed != null) {
                        delayed.setSystemBarsAppearance(appearance, mask);
                    }
                });
            }
        } else {
            int flags = dec.getSystemUiVisibility();
            int lightFlags = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
            dec.setSystemUiVisibility(dark ? (flags & ~lightFlags) : (flags | lightFlags));
        }
    }

    // ─────────────────────────── Surface & Control Stylers ───────────────────────────

    /** Borderless ColorOS 17 24dp G2 superellipse group card (pure borderless in both Light & OLED Dark). */
    public static void styleCard(View card, Context ctx, boolean dark) {
        if (card == null) return;
        float r = dp(ctx, 24);
        CouiSquircleDrawable bg = CouiSquircleDrawable.card(r).fill(cardBg(dark));
        card.setBackground(bg);
        CouiSquircleDrawable.applyOutline(card, r, CouiSpecs.CARD_SQUIRCLE_WEIGHT, false, false);
    }

    /** Inner sub-tile inside a COUI card (16dp G2 superellipse, soft neutral tint). */
    public static void styleInnerTile(View v, Context ctx, boolean dark) {
        if (v == null) return;
        float r = dp(ctx, 16);
        CouiSquircleDrawable bg = CouiSquircleDrawable.tile(r).fill(innerBg(dark));
        v.setBackground(bg);
    }

    /** ColorOS 17 primary capsule button: pure flat luminous accent fill (CouiButtonDefaults). */
    public static void stylePrimaryButton(Button btn, Context ctx, boolean dark,
            CouiSpecs.PaletteSpec palette) {
        if (btn == null) return;
        int fill = palette.primary(dark);
        CouiSquircleDrawable bg = CouiSquircleDrawable.capsule()
                .fill(fill)
                .pressedFill(palette.primaryPressed(dark))
                .disabledFill(dark ? CouiSpecs.DARK_DISABLED_BG : CouiSpecs.LIGHT_DISABLED_BG);
        btn.setBackground(bg);
        btn.setTextColor(Color.WHITE);
        btn.setCompoundDrawableTintList(ColorStateList.valueOf(Color.WHITE));
        CouiPressFeedback.attach(btn);
    }

    /** ColorOS 17 danger capsule button (Stop / Recording / Logout). */
    public static void styleDangerButton(Button btn, Context ctx, boolean dark) {
        if (btn == null) return;
        int fill = dangerFill(dark);
        CouiSquircleDrawable bg = CouiSquircleDrawable.capsule()
                .fill(fill)
                .pressedFill(dangerPressed(dark))
                .disabledFill(dark ? CouiSpecs.DARK_DISABLED_BG : CouiSpecs.LIGHT_DISABLED_BG);
        btn.setBackground(bg);
        btn.setTextColor(Color.WHITE);
        btn.setCompoundDrawableTintList(ColorStateList.valueOf(Color.WHITE));
        CouiPressFeedback.attach(btn);
    }

    /**
     * ColorOS 17 secondary capsule button (CouiButtonDefaults.secondaryColors):
     * soft tinted pill (no harsh outline box), crisp onSurface text, elastic press feedback.
     */
    public static void styleSecondaryButton(Button btn, Context ctx, boolean dark,
            CouiSpecs.PaletteSpec palette) {
        if (btn == null) return;
        int soft = dark ? CouiSpecs.DARK_SECONDARY_BTN : CouiSpecs.LIGHT_SECONDARY_BTN;
        int pressed = dark ? CouiSpecs.DARK_SECONDARY_BTN_PRESSED : CouiSpecs.LIGHT_SECONDARY_BTN_PRESSED;
        int fg = textPrimary(dark);
        CouiSquircleDrawable bg = CouiSquircleDrawable.capsule()
                .fill(soft)
                .pressedFill(pressed)
                .disabledFill(dark ? CouiSpecs.DARK_DISABLED_BG : CouiSpecs.LIGHT_DISABLED_BG);
        btn.setBackground(bg);
        btn.setTextColor(fg);
        btn.setCompoundDrawableTintList(ColorStateList.valueOf(fg));
        CouiPressFeedback.attach(btn);
    }

    /** ColorOS 17 floating white/elevated circular icon button (TopAppBarButton, contour glass). */
    public static void styleTopBarCircle(Button btn, Context ctx, boolean dark,
            Drawable centerIcon) {
        if (btn == null) return;
        int fill = dark ? 0xEB222224 : 0xF7FFFFFF;
        int rim = dark ? 0x2EFFFFFF : 0x16000000;
        CouiSquircleDrawable bg = CouiSquircleDrawable.capsule()
                .fill(fill)
                .stroke(rim, dp(ctx, 0.75f))
                .pressMask(dark ? CouiSpecs.DARK_PRESS_MASK : CouiSpecs.LIGHT_PRESS_MASK);
        if (centerIcon != null) {
            android.graphics.drawable.LayerDrawable layer =
                    new android.graphics.drawable.LayerDrawable(new Drawable[]{bg, centerIcon});
            int iconW = centerIcon.getIntrinsicWidth();
            int iconH = centerIcon.getIntrinsicHeight();
            if (iconW > 0 && iconH > 0) {
                layer.setLayerSize(1, iconW, iconH);
            }
            layer.setLayerGravity(1, android.view.Gravity.CENTER);
            btn.setBackground(layer);
        } else {
            btn.setBackground(bg);
        }
        btn.setCompoundDrawablesRelative(null, null, null, null);
        btn.setElevation(dark ? dp(ctx, 2) : dp(ctx, 3));
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            btn.setOutlineAmbientShadowColor(dark ? 0x66000000 : 0x22000000);
            btn.setOutlineSpotShadowColor(dark ? 0x80000000 : 0x2A000000);
        }
        CouiSquircleDrawable.applyOutline(btn, dp(ctx, 999), CouiSpecs.CIRCULAR_WEIGHT, true, false);
        CouiPressFeedback.attach(btn);
    }

    /** ColorOS 17 floating white/elevated header capsule button (e.g. TopBar Settings / Back). */
    public static void styleTopBarPill(Button btn, Context ctx, boolean dark,
            CouiIndicatorDrawable leadingIcon, CouiSpecs.PaletteSpec palette) {
        if (btn == null) return;
        CharSequence label = btn.getText();
        if ((label == null || label.length() == 0) && leadingIcon != null) {
            styleTopBarCircle(btn, ctx, dark, leadingIcon);
            return;
        }
        CouiSquircleDrawable bg = CouiSquircleDrawable.capsule()
                .fill(cardBg(dark))
                .pressMask(dark ? CouiSpecs.DARK_PRESS_MASK : CouiSpecs.LIGHT_PRESS_MASK);
        if (dark) bg.stroke(CouiSpecs.DARK_RIM_BORDER, dp(ctx, 1) * 0.75f);
        btn.setBackground(bg);
        btn.setTextColor(textPrimary(dark));
        if (leadingIcon != null) {
            btn.setCompoundDrawableTintList(null);
            btn.setCompoundDrawablesRelative(leadingIcon, null, null, null);
        } else {
            btn.setCompoundDrawableTintList(ColorStateList.valueOf(palette.accentText(dark)));
        }
        btn.setElevation(dark ? 0f : dp(ctx, 1.5f));
        CouiPressFeedback.attach(btn);
    }

    /**
     * ColorOS 17 real-device KPI / quick-example tile (`Battery performance mode` tile spec):
     * 16dp G2 squircle, soft `#F5F6F8` / `#262629` fill, smooth accent tint on press.
     */
    public static void styleQuickTile(Button btn, Context ctx, boolean dark,
            CouiSpecs.PaletteSpec palette, CouiIndicatorDrawable icon) {
        if (btn == null) return;
        float r = dp(ctx, 16);
        CouiSquircleDrawable bg = CouiSquircleDrawable.tile(r)
                .fill(innerBg(dark))
                .pressedFill(palette.primarySoft(dark))
                .pressedStroke(palette.primary(dark), dp(ctx, 1.5f));
        btn.setBackground(bg);
        btn.setTextColor(textPrimary(dark));
        if (icon != null) {
            btn.setCompoundDrawableTintList(null);
            btn.setCompoundDrawablesRelative(icon, null, null, null);
        }
        CouiPressFeedback.attach(btn);
    }

    /**
     * ColorOS 17 grouped list row (`CouiPageComponents.Item`): sits inside a 24dp card with
     * press mask (`#12000000` / `#1EFFFFFF`), dual-tone borderless leading icon, trailing `>`.
     */
    public static void styleGroupRow(TextView row, Context ctx, boolean dark,
            CouiIndicatorDrawable leadingIcon, boolean trailingChevron) {
        if (row == null) return;
        CouiSquircleDrawable bg = CouiSquircleDrawable.tile(dp(ctx, 12))
                .fill(Color.TRANSPARENT)
                .pressMask(dark ? CouiSpecs.DARK_LIST_PRESS_MASK : CouiSpecs.LIGHT_LIST_PRESS_MASK);
        row.setBackground(bg);
        row.setTextColor(textPrimary(dark));
        Drawable end = trailingChevron
                ? CouiIndicatorDrawable.icon(ctx, CouiIndicatorDrawable.Glyph.CHEVRON_RIGHT, dark, 16)
                : null;
        row.setCompoundDrawableTintList(null);
        row.setCompoundDrawablesRelative(leadingIcon, null, end, null);
        CouiPressFeedback.attachListRow(row);
    }

    /** ColorOS 17 borderless soft-filled EditText (zero harsh gray box; clean focus accent rim). */
    public static void styleInput(EditText et, Context ctx, boolean dark,
            CouiSpecs.PaletteSpec palette) {
        if (et == null) return;
        float r = dp(ctx, 14);
        CouiSquircleDrawable bg = CouiSquircleDrawable.tile(r)
                .fill(innerBg(dark))
                .focusedStroke(palette.primary(dark), dp(ctx, 1.5f));
        et.setBackground(bg);
        et.setTextColor(textPrimary(dark));
        et.setHintTextColor(textHint(dark));
    }

    /**
     * Floating COUI-Demo glass capsule/circle container (used by NavigationBar & theme ball):
     * translucent surface + crisp contour rim + soft ambient elevation shadow.
     */
    public static void styleFloatingGlass(View v, Context ctx, boolean dark) {
        if (v == null) return;
        int fill = dark ? 0xEB1C1C1E : 0xF5FFFFFF;
        int rim = dark ? 0x33FFFFFF : 0x18000000;
        CouiSquircleDrawable bg = CouiSquircleDrawable.capsule()
                .fill(fill)
                .stroke(rim, dp(ctx, 0.8f));
        v.setBackground(bg);
        v.setElevation(dark ? dp(ctx, 4) : dp(ctx, 8));
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            v.setOutlineAmbientShadowColor(dark ? 0x80000000 : 0x1F000000);
            v.setOutlineSpotShadowColor(dark ? 0x99000000 : 0x2E000000);
        }
        CouiSquircleDrawable.applyOutline(v, dp(ctx, 999), CouiSpecs.CIRCULAR_WEIGHT, true, false);
    }

    /** Floating COUI-Demo colored circular FAB with tinted caustic shadow. */
    public static void styleFloatingFab(View v, Context ctx, boolean dark, int accentColor) {
        if (v == null) return;
        CouiSquircleDrawable bg = CouiSquircleDrawable.capsule()
                .fill(accentColor)
                .stroke(0x38FFFFFF, dp(ctx, 0.8f))
                .pressMask(0x22000000);
        v.setBackground(bg);
        v.setElevation(dp(ctx, 8));
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            int glow = (accentColor & 0x00FFFFFF) | 0x66000000;
            v.setOutlineAmbientShadowColor(glow);
            v.setOutlineSpotShadowColor(glow);
        }
        CouiSquircleDrawable.applyOutline(v, dp(ctx, 999), CouiSpecs.CIRCULAR_WEIGHT, true, false);
        CouiPressFeedback.attach(v);
    }

    /** Top progressive fade scrim so scrolled content dissolves smoothly beneath the status bar. */
    public static void styleTopFade(View fadeView, boolean dark) {
        if (fadeView == null) return;
        int bg = pageBg(dark);
        int mid = (bg & 0x00FFFFFF) | 0xCC000000;
        int zero = bg & 0x00FFFFFF;
        android.graphics.drawable.GradientDrawable gd = new android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{bg, mid, zero});
        fadeView.setBackground(gd);
    }

    /** Semantic status pill (OK / Warn / Error / Info / Neutral) in G2 squircle style. */
    public static void styleStatusPill(View v, Context ctx, boolean dark,
            int bgColor, int strokeColor, float strokeDp) {
        if (v == null) return;
        CouiSquircleDrawable bg = CouiSquircleDrawable.tile(dp(ctx, 16)).fill(bgColor);
        if (strokeDp > 0f && strokeColor != 0) bg.stroke(strokeColor, dp(ctx, strokeDp));
        v.setBackground(bg);
    }

    /** ColorOS 17 Warning Banner Card (24dp G2 squircle, warm container, subtle 1dp accent rim). */
    public static void styleWarningCard(View v, Context ctx, boolean dark) {
        if (v == null) return;
        float r = dp(ctx, 24);
        CouiSquircleDrawable bg = CouiSquircleDrawable.card(r)
                .fill(warnBg(dark))
                .stroke(dark ? CouiSpecs.DARK_WARN_BORDER : CouiSpecs.LIGHT_WARN_BORDER, dp(ctx, 1.5f));
        v.setBackground(bg);
        CouiSquircleDrawable.applyOutline(v, r, CouiSpecs.CARD_SQUIRCLE_WEIGHT, false, false);
    }

    /** ColorOS 17 in-card segmented control track + active/inactive segment button. */
    public static void styleSegmentTrack(View track, Context ctx, boolean dark) {
        if (track == null) return;
        CouiSquircleDrawable bg = CouiSquircleDrawable.capsule()
                .fill(dark ? CouiSpecs.DARK_SEGMENT_TRACK : CouiSpecs.LIGHT_SEGMENT_TRACK);
        track.setBackground(bg);
    }

    public static void styleSegmentItem(Button btn, Context ctx, boolean dark, boolean selected) {
        if (btn == null) return;
        if (selected) {
            CouiSquircleDrawable bg = CouiSquircleDrawable.capsule()
                    .fill(dark ? CouiSpecs.DARK_SURFACE_TOP : CouiSpecs.LIGHT_CARD_BG);
            btn.setBackground(bg);
            btn.setTextColor(textPrimary(dark));
            btn.setElevation(dark ? 0f : dp(ctx, 1.5f));
        } else {
            CouiSquircleDrawable bg = CouiSquircleDrawable.capsule()
                    .fill(Color.TRANSPARENT)
                    .pressMask(dark ? CouiSpecs.DARK_LIST_PRESS_MASK : CouiSpecs.LIGHT_LIST_PRESS_MASK);
            btn.setBackground(bg);
            btn.setTextColor(textSecondary(dark));
            btn.setElevation(0f);
        }
        CouiPressFeedback.attach(btn, true, false);
    }

    /** ColorOS 17 `个性化 → 颜色` superellipse palette card (16dp G2 squircle, 2dp accent frame when active). */
    public static void stylePaletteCard(Button btn, Context ctx, boolean dark,
            CouiSpecs.PaletteSpec item, boolean selected) {
        if (btn == null) return;
        float r = dp(ctx, 16);
        CouiSquircleDrawable bg = CouiSquircleDrawable.tile(r)
                .fill(selected ? item.primarySoft(dark) : innerBg(dark))
                .pressMask(dark ? CouiSpecs.DARK_LIST_PRESS_MASK : CouiSpecs.LIGHT_LIST_PRESS_MASK);
        if (selected) {
            bg.stroke(item.primary(dark), dp(ctx, 2));
        }
        btn.setBackground(bg);
        btn.setTextColor(selected ? item.accentText(dark) : textPrimary(dark));
        CouiIndicatorDrawable dots = CouiIndicatorDrawable.paletteDots(ctx, item.previewDots, 48, 16);
        btn.setCompoundDrawableTintList(null);
        btn.setCompoundDrawablesRelative(null, dots, null, null);
        CouiPressFeedback.attach(btn);
    }

    public static void styleCheckBox(CheckBox cb, boolean dark, CouiSpecs.PaletteSpec palette) {
        if (cb == null) return;
        cb.setTextColor(textPrimary(dark));
        cb.setButtonTintList(ColorStateList.valueOf(palette.primary(dark)));
    }

    public static void styleSwitch(Switch sw, Context ctx, boolean dark, CouiSpecs.PaletteSpec palette) {
        CouiSwitchStyler.apply(sw, ctx, dark, palette);
    }

    public static void styleDivider(View divider, boolean dark) {
        if (divider != null) divider.setBackgroundColor(dividerColor(dark));
    }

    /** Dialog window background (40dp G2 superellipse surface, ColorOS 17 CouiDialogDefaults). */
    public static Drawable dialogBackground(Context ctx, boolean dark) {
        CouiSquircleDrawable bg = CouiSquircleDrawable.dialog(dp(ctx, 40)).fill(panelBg(dark));
        if (dark) bg.stroke(CouiSpecs.DARK_RIM_BORDER, dp(ctx, 1));
        return bg;
    }

    /** Bottom sheet background (45dp top-only G2 superellipse, ColorOS 17 BottomSheet spec). */
    public static Drawable bottomSheetBackground(Context ctx, boolean dark) {
        CouiSquircleDrawable bg = CouiSquircleDrawable.topSheet(dp(ctx, 45)).fill(panelBg(dark));
        if (dark) bg.stroke(CouiSpecs.DARK_RIM_BORDER, dp(ctx, 1));
        return bg;
    }

    /**
     * Recursively applies COUI 17 surfaces, typography, capsule buttons, soft inputs, switches,
     * and dividers across a phone layout using semantic {@code android:tag} markers.
     *
     * <p>Allows complete Light / OLED Dark / 8-Palette theming on every page (including
     * {@code activity_login.xml}) without adding extra {@code @+id} entries.
     */
    public static void applyTree(View root, Context ctx, boolean dark, CouiSpecs.PaletteSpec palette) {
        if (root == null || ctx == null) return;
        Object tagObj = root.getTag();
        String tag = tagObj instanceof String ? (String) tagObj : "";

        if ("coui_page".equals(tag)) {
            root.setBackgroundColor(pageBg(dark));
            if (ctx instanceof Activity) applySystemBars((Activity) ctx, dark);
        } else if ("coui_card".equals(tag)) {
            styleCard(root, ctx, dark);
        } else if ("coui_card_inner".equals(tag)) {
            styleInnerTile(root, ctx, dark);
        } else if ("coui_warn_card".equals(tag)) {
            styleWarningCard(root, ctx, dark);
        } else if ("coui_divider".equals(tag)) {
            styleDivider(root, dark);
        } else if ("coui_sheet".equals(tag)) {
            root.setBackground(bottomSheetBackground(ctx, dark));
            CouiSquircleDrawable.applyOutline(root, dp(ctx, 45),
                    CouiSpecs.DIALOG_SQUIRCLE_WEIGHT, false, true);
        } else if ("coui_sheet_handle".equals(tag)) {
            root.setBackground(CouiSquircleDrawable.capsule()
                    .fill(dark ? 0x4DFFFFFF : 0x33000000));
        } else if ("coui_scrim".equals(tag)) {
            root.setBackgroundColor(dark ? CouiSpecs.DARK_SCRIM : CouiSpecs.LIGHT_SCRIM);
            if (ctx instanceof Activity) applySystemBars((Activity) ctx, dark);
        } else if ("coui_neutral_pill".equals(tag)) {
            styleStatusPill(root, ctx, dark, innerBg(dark), 0, 0f);
            if (root instanceof TextView) ((TextView) root).setTextColor(textPrimary(dark));
        } else if ("coui_btn_primary".equals(tag) && root instanceof Button) {
            stylePrimaryButton((Button) root, ctx, dark, palette);
        } else if ("coui_btn_secondary".equals(tag) && root instanceof Button) {
            styleSecondaryButton((Button) root, ctx, dark, palette);
        } else if ("coui_btn_danger".equals(tag) && root instanceof Button) {
            styleDangerButton((Button) root, ctx, dark);
        } else if ("coui_btn_back".equals(tag) && root instanceof Button) {
            styleTopBarPill((Button) root, ctx, dark,
                    CouiIndicatorDrawable.icon(ctx, CouiIndicatorDrawable.Glyph.BACK_ARROW, dark, 20),
                    palette);
        } else if ("coui_text_secondary".equals(tag) && root instanceof TextView) {
            ((TextView) root).setTextColor(textSecondary(dark));
        } else if ("coui_text_warn".equals(tag) && root instanceof TextView) {
            ((TextView) root).setTextColor(warnText(dark));
        } else if (root instanceof EditText) {
            styleInput((EditText) root, ctx, dark, palette);
        } else if (root instanceof Switch) {
            styleSwitch((Switch) root, ctx, dark, palette);
        } else if (root instanceof CheckBox) {
            styleCheckBox((CheckBox) root, dark, palette);
        } else if (root instanceof TextView && !(root instanceof Button)) {
            // Default non-button TextViews follow primary text unless explicitly tagged secondary/warn
            if (!"coui_text_keep".equals(tag)) {
                ((TextView) root).setTextColor(textPrimary(dark));
            }
        }

        if (root instanceof android.view.ViewGroup) {
            android.view.ViewGroup g = (android.view.ViewGroup) root;
            for (int i = 0; i < g.getChildCount(); i++) {
                applyTree(g.getChildAt(i), ctx, dark, palette);
            }
        }
    }

    public static float dp(Context ctx, float v) {
        return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                ctx.getResources().getDisplayMetrics());
    }

    private static int brighten(int argb, float amount) {
        int a = (argb >>> 24) & 0xFF;
        int r = (argb >> 16) & 0xFF;
        int g = (argb >> 8) & 0xFF;
        int b = argb & 0xFF;
        r = Math.min(255, Math.round(r + (255 - r) * amount));
        g = Math.min(255, Math.round(g + (255 - g) * amount));
        b = Math.min(255, Math.round(b + (255 - b) * amount));
        return (a << 24) | (r << 16) | (g << 8) | b;
    }
}
