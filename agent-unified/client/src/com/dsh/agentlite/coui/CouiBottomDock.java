// SPDX-License-Identifier: Apache-2.0

package com.dsh.agentlite.coui;

import android.content.Context;
import android.graphics.Typeface;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Pure-Java ColorOS 17 {@code NavigationBar} floating 3-piece dock matching {@code COUI-Demo}:
 * <ul>
 *   <li>Left 52dp floating glass circle: one-tap Light / OLED Dark theme toggle ({@code HALF_MOON})</li>
 *   <li>Center 56dp floating glass capsule: 3 borderless tabs (icon 22dp + 10sp label, no pill highlight)</li>
 *   <li>Right 52dp colored floating circular FAB: accent-tinted caustic glow + voice trigger</li>
 * </ul>
 */
public final class CouiBottomDock {

    public interface Callbacks {
        void onToggleDark();
        void onTabSelected(int index);
        void onVoiceFab();
    }

    private final Context ctx;
    private final LinearLayout row;
    private final FrameLayout leftBall;
    private final ImageView leftIcon;
    private final LinearLayout centerPill;
    private final FrameLayout rightFab;
    private final ImageView rightIcon;
    private final ImageView[] tabIcons = new ImageView[3];
    private final TextView[] tabLabels = new TextView[3];

    private int activeTab = 0;
    private boolean dark;
    private CouiSpecs.PaletteSpec palette;

    private CouiBottomDock(Context ctx, Callbacks cb) {
        this.ctx = ctx;
        this.dark = CouiThemeEngine.isDark(ctx);
        this.palette = CouiThemeEngine.palette(ctx);

        row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setClipChildren(false);
        row.setClipToPadding(false);
        int hPad = dp(16);
        int vPad = dp(10);
        row.setPadding(hPad, vPad, hPad, vPad);

        // 1) Left 52dp floating theme-toggle glass ball (matches COUI-Demo bottom-left)
        int ballSize = dp(52);
        leftBall = new FrameLayout(ctx);
        leftBall.setContentDescription("切换浅色与深色模式");
        leftIcon = new ImageView(ctx);
        leftIcon.setScaleType(ImageView.ScaleType.CENTER);
        FrameLayout.LayoutParams iconLp = new FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER);
        leftBall.addView(leftIcon, iconLp);
        leftBall.setOnClickListener(v -> { if (cb != null) cb.onToggleDark(); });
        CouiPressFeedback.attach(leftBall);
        row.addView(leftBall, new LinearLayout.LayoutParams(ballSize, ballSize));

        // 2) Center 56dp floating glass capsule with 3 COUI tabs
        centerPill = new LinearLayout(ctx);
        centerPill.setOrientation(LinearLayout.HORIZONTAL);
        centerPill.setGravity(Gravity.CENTER_VERTICAL);
        centerPill.setPadding(dp(10), dp(4), dp(10), dp(4));
        String[] titles = new String[]{"助手", "功能", "设置"};
        for (int i = 0; i < 3; i++) {
            final int idx = i;
            LinearLayout tab = new LinearLayout(ctx);
            tab.setOrientation(LinearLayout.VERTICAL);
            tab.setGravity(Gravity.CENTER);
            tab.setPadding(dp(4), dp(2), dp(4), dp(2));

            ImageView iv = new ImageView(ctx);
            iv.setScaleType(ImageView.ScaleType.CENTER);
            tab.addView(iv, new LinearLayout.LayoutParams(dp(22), dp(22)));

            TextView tv = new TextView(ctx);
            tv.setText(titles[i]);
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f);
            tv.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            tv.setIncludeFontPadding(false);
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            tlp.topMargin = dp(2);
            tab.addView(tv, tlp);

            tab.setOnClickListener(v -> {
                setActiveTab(idx);
                if (cb != null) cb.onTabSelected(idx);
            });
            CouiPressFeedback.attach(tab);
            centerPill.addView(tab, new LinearLayout.LayoutParams(0, dp(48), 1f));
            tabIcons[i] = iv;
            tabLabels[i] = tv;
        }
        LinearLayout.LayoutParams pillLp = new LinearLayout.LayoutParams(0, dp(56), 1f);
        pillLp.leftMargin = dp(12);
        pillLp.rightMargin = dp(12);
        row.addView(centerPill, pillLp);

        // 3) Right 52dp colored floating circular voice FAB (matches COUI-Demo bottom-right)
        rightFab = new FrameLayout(ctx);
        rightFab.setContentDescription("语音输入");
        rightIcon = new ImageView(ctx);
        rightIcon.setScaleType(ImageView.ScaleType.CENTER);
        rightFab.addView(rightIcon, new FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER));
        rightFab.setOnClickListener(v -> { if (cb != null) cb.onVoiceFab(); });
        row.addView(rightFab, new LinearLayout.LayoutParams(ballSize, ballSize));

        applyTheme(dark, palette);
    }

    public static CouiBottomDock attach(FrameLayout container, Callbacks cb) {
        CouiBottomDock dock = new CouiBottomDock(container.getContext(), cb);
        container.setClipChildren(false);
        container.setClipToPadding(false);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM);
        container.removeAllViews();
        container.addView(dock.row, lp);
        return dock;
    }

    public void setActiveTab(int index) {
        activeTab = Math.max(0, Math.min(2, index));
        renderTabs();
    }

    public void applyTheme(boolean dark, CouiSpecs.PaletteSpec palette) {
        this.dark = dark;
        this.palette = palette;
        CouiThemeEngine.styleFloatingGlass(leftBall, ctx, dark);
        leftIcon.setImageDrawable(CouiIndicatorDrawable.icon(ctx,
                CouiIndicatorDrawable.Glyph.HALF_MOON, dark, 22));
        CouiThemeEngine.styleFloatingGlass(centerPill, ctx, dark);
        setVoiceRecording(false);
        renderTabs();
    }

    public void setVoiceRecording(boolean recording) {
        int fabColor = recording ? CouiThemeEngine.dangerFill(dark) : palette.primary(dark);
        CouiThemeEngine.styleFloatingFab(rightFab, ctx, dark, fabColor);
        rightIcon.setImageDrawable(CouiIndicatorDrawable.tinted(ctx,
                CouiIndicatorDrawable.Glyph.FAB_MIC, dark, 22, 0xFFFFFFFF));
    }

    private void renderTabs() {
        int activeText = dark ? 0xFFFFFFFF : 0xFF141414;
        int inactiveText = dark ? 0xB3FFFFFF : 0x8A000000;
        CouiIndicatorDrawable.Glyph[] filled = new CouiIndicatorDrawable.Glyph[]{
                CouiIndicatorDrawable.Glyph.NAV_HOME_FILLED,
                CouiIndicatorDrawable.Glyph.NAV_MANAGE_FILLED,
                CouiIndicatorDrawable.Glyph.NAV_SETTINGS_FILLED
        };
        CouiIndicatorDrawable.Glyph[] outline = new CouiIndicatorDrawable.Glyph[]{
                CouiIndicatorDrawable.Glyph.NAV_HOME_OUTLINE,
                CouiIndicatorDrawable.Glyph.NAV_MANAGE_OUTLINE,
                CouiIndicatorDrawable.Glyph.NAV_SETTINGS_OUTLINE
        };
        for (int i = 0; i < 3; i++) {
            boolean sel = (i == activeTab);
            tabIcons[i].setImageDrawable(CouiIndicatorDrawable.icon(
                    ctx, sel ? filled[i] : outline[i], dark, 22));
            tabLabels[i].setTextColor(sel ? activeText : inactiveText);
        }
    }

    private int dp(int v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                ctx.getResources().getDisplayMetrics()));
    }
}
