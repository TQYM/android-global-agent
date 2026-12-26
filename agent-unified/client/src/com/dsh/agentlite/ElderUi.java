// SPDX-License-Identifier: Apache-2.0

package com.dsh.agentlite;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.InsetDrawable;
import android.os.Build;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.ListAdapter;
import android.widget.ListView;
import android.widget.TextView;

import com.dsh.agentlite.coui.CouiPressFeedback;
import com.dsh.agentlite.coui.CouiSpecs;
import com.dsh.agentlite.coui.CouiSquircleDrawable;
import com.dsh.agentlite.coui.CouiThemeEngine;

/**
 * 适老化 × ColorOS 17 (COUI 17) 界面工具（手机形态）：
 * 主题切换（浅色高对比 / OLED 纯黑增强暗色 / 跟随系统）+ COUI 36dp 超椭圆大字对话框 + 大字列表。
 *
 * <p>为什么集中在这里：系统 AlertDialog 的正文 / 按钮 / 列表项字号由平台主题写死（约 14–16sp），
 * 主题属性改不动；老年用户恰恰在这些弹窗里做「清空 / 撤回 / 退出」这类关键决定。
 * 所有弹窗统一经 {@link #show} 放大并赋予 ColorOS 17 超椭圆卡片、胶囊按钮与按压弹性，不必在每个调用点各写一遍。
 *
 * <p>手表形态一律原样返回（小屏放大会把内容挤出圆形表盘），行为与改版前完全一致。
 */
public final class ElderUi {

    private ElderUi() { }

    /** 适老化 + COUI 17 界面只在手机形态启用；手表保持原深色紧凑界面。 */
    public static boolean enabled(Context c) {
        return !UiForm.isWatch(c);
    }

    /** 在 setContentView 之前调用：手机形态按用户偏好切到 COUI 浅色或 OLED 纯黑主题。 */
    public static void applyTheme(Activity a) {
        if (!enabled(a)) return;
        boolean dark = CouiThemeEngine.isDark(a);
        a.setTheme(dark ? R.style.Theme_AgentLite_Elder_Dark : R.style.Theme_AgentLite_Elder);
        CouiThemeEngine.applySystemBars(a, dark);
    }

    /** 透明召唤页（AssistActivity）用的 COUI 底部抽屉主题。 */
    public static void applyTranslucentTheme(Activity a) {
        if (!enabled(a)) return;
        boolean dark = CouiThemeEngine.isDark(a);
        a.setTheme(dark ? R.style.Theme_AgentLite_Elder_Translucent_Dark
                : R.style.Theme_AgentLite_Elder_Translucent);
        CouiThemeEngine.applySystemBars(a, dark);
    }

    /** 返回当前 COUI 外观签名（用于 onResume 检测是否从设置页切换了深浅色或配色）。 */
    public static String appearanceSignature(Context c) {
        return (CouiThemeEngine.isDark(c) ? "dark" : "light") + ":" + CouiThemeEngine.palette(c).id;
    }

    /** 显示并放大对话框（COUI 17 36dp 超椭圆窗口、标题/正文/胶囊按钮/列表/输入框）。 */
    public static AlertDialog show(AlertDialog.Builder b) {
        AlertDialog d = b.show();
        enlarge(d);
        return d;
    }

    /** 放大已显示的对话框并套用 ColorOS 17 视觉规范。必须在 show() 之后调用。 */
    public static void enlarge(AlertDialog d) {
        if (d == null || !enabled(d.getContext())) return;
        Context c = d.getContext();
        boolean dark = CouiThemeEngine.isDark(c);
        CouiSpecs.PaletteSpec palette = CouiThemeEngine.palette(c);
        try {
            Window w = d.getWindow();
            if (w != null) {
                // Exact COUI-Demo BottomWarning Dialog: anchored at bottom, 44dp G2 squircle, 16dp side margin
                w.setGravity(android.view.Gravity.BOTTOM | android.view.Gravity.CENTER_HORIZONTAL);
                int insetH = Math.round(CouiThemeEngine.dp(c, 16));
                int insetB = Math.round(CouiThemeEngine.dp(c, 22));
                CouiSquircleDrawable dlgBg = CouiSquircleDrawable.dialog(CouiThemeEngine.dp(c, 42))
                        .fill(CouiThemeEngine.panelBg(dark));
                if (dark) dlgBg.stroke(CouiSpecs.DARK_RIM_BORDER, CouiThemeEngine.dp(c, 0.8f));
                w.setBackgroundDrawable(new InsetDrawable(dlgBg, insetH, insetH, insetH, insetB));
                w.setDimAmount(dark ? 0.60f : 0.22f);
                WindowManager.LayoutParams lp = w.getAttributes();
                lp.width = WindowManager.LayoutParams.MATCH_PARENT;
                w.setAttributes(lp);
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    try {
                        w.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND);
                        w.getAttributes().setBlurBehindRadius(dark ? 36 : 28);
                        w.setAttributes(w.getAttributes());
                    } catch (Throwable ignored) {
                        // Optional platform blur; gracefully no-ops when unsupported
                    }
                }
            }

            int titleId = c.getResources().getIdentifier("alertTitle", "id", "android");
            if (titleId != 0) {
                View tvTitle = d.findViewById(titleId);
                size(tvTitle, R.dimen.coui_text_topbar);
                if (tvTitle instanceof TextView) {
                    TextView tt = (TextView) tvTitle;
                    tt.setTextColor(CouiThemeEngine.textPrimary(dark));
                    tt.setGravity(android.view.Gravity.CENTER_HORIZONTAL);
                    tt.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);
                }
            }
            TextView msg = d.findViewById(android.R.id.message);
            if (msg != null) {
                size(msg, R.dimen.coui_text_seg);
                msg.setTextColor(CouiThemeEngine.textSecondary(dark));
                msg.setLineSpacing(0, 1.25f);
                // Short confirmation copy centered like COUI-Demo; long multi-line guides stay left-aligned
                CharSequence mc = msg.getText();
                if (mc != null && mc.length() <= 48 && !mc.toString().contains("\n")) {
                    msg.setGravity(android.view.Gravity.CENTER_HORIZONTAL);
                    msg.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);
                }
            }

            ListView lv = d.getListView();
            if (lv != null) {
                lv.setDivider(new android.graphics.drawable.ColorDrawable(
                        CouiThemeEngine.dividerColor(dark)));
                lv.setDividerHeight(Math.max(1, Math.round(CouiThemeEngine.dp(c, 0.5f))));
                lv.setSelector(android.R.color.transparent);
            }

            // Equal-width COUI-Demo capsule action bar (left neutral cancel pill, right solid primary/danger pill)
            int btnPadH = Math.round(CouiThemeEngine.dp(c, 12));
            int btnPadV = Math.round(CouiThemeEngine.dp(c, 8));
            int btnGap = Math.round(CouiThemeEngine.dp(c, 10));
            Button posBtn = d.getButton(AlertDialog.BUTTON_POSITIVE);
            Button negBtn = d.getButton(AlertDialog.BUTTON_NEGATIVE);
            Button neuBtn = d.getButton(AlertDialog.BUTTON_NEUTRAL);
            int visibleCount = 0;
            ViewGroup btnParent = null;
            for (Button btn : new Button[]{negBtn, neuBtn, posBtn}) {
                if (btn != null && btn.getVisibility() == View.VISIBLE) {
                    visibleCount++;
                    if (btn.getParent() instanceof ViewGroup) btnParent = (ViewGroup) btn.getParent();
                }
            }
            if (btnParent instanceof android.widget.LinearLayout && visibleCount >= 1) {
                android.widget.LinearLayout bar = (android.widget.LinearLayout) btnParent;
                int pH = Math.round(CouiThemeEngine.dp(c, 16));
                int pB = Math.round(CouiThemeEngine.dp(c, 16));
                bar.setPadding(pH, Math.round(CouiThemeEngine.dp(c, 8)), pH, pB);
                // Hide platform spacer view inside ButtonBarLayout so pills evenly fill 100% width
                for (int i = 0; i < bar.getChildCount(); i++) {
                    View child = bar.getChildAt(i);
                    if (!(child instanceof Button)) child.setVisibility(View.GONE);
                }
            }

            int idx = 0;
            for (int which : new int[]{AlertDialog.BUTTON_NEGATIVE,
                    AlertDialog.BUTTON_NEUTRAL, AlertDialog.BUTTON_POSITIVE}) {
                Button btn = d.getButton(which);
                if (btn == null || btn.getVisibility() != View.VISIBLE) continue;
                size(btn, R.dimen.elder_text_button);
                btn.setAllCaps(false);
                btn.setMinHeight(px(c, R.dimen.elder_touch));
                btn.setTypeface(android.graphics.Typeface.create("sans-serif-medium",
                        android.graphics.Typeface.NORMAL));
                btn.setPadding(btnPadH, btnPadV, btnPadH, btnPadV);
                btn.setStateListAnimator(null);

                CharSequence t = btn.getText();
                boolean danger = t != null && isDangerWord(t.toString());
                int neutralFill = dark ? 0x1FFFFFFF : 0x14000000;
                int pressMask = dark ? CouiSpecs.DARK_PRESS_MASK : CouiSpecs.LIGHT_PRESS_MASK;
                if (danger) {
                    btn.setTextColor(Color.WHITE);
                    btn.setBackground(CouiSquircleDrawable.capsule()
                            .fill(CouiThemeEngine.dangerFill(dark))
                            .pressedFill(CouiThemeEngine.dangerPressed(dark)));
                } else if (which == AlertDialog.BUTTON_POSITIVE) {
                    btn.setTextColor(Color.WHITE);
                    btn.setBackground(CouiSquircleDrawable.capsule()
                            .fill(palette.primary(dark))
                            .pressedFill(palette.primaryPressed(dark)));
                } else {
                    btn.setTextColor(CouiThemeEngine.textPrimary(dark));
                    btn.setBackground(CouiSquircleDrawable.capsule()
                            .fill(neutralFill)
                            .pressMask(pressMask));
                }
                if (btn.getParent() instanceof android.widget.LinearLayout && visibleCount <= 2) {
                    android.widget.LinearLayout.LayoutParams blp =
                            new android.widget.LinearLayout.LayoutParams(
                                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                    if (idx > 0) blp.setMarginStart(btnGap);
                    btn.setLayoutParams(blp);
                }
                idx++;
                CouiPressFeedback.attach(btn);
            }
            enlargeEdits(d.getWindow() == null ? null : d.getWindow().getDecorView(), c, dark, palette);
        } catch (Throwable ignored) {
            // 放大与 COUI 视觉属于增强层：任何 ROM 差异导致找不到控件时，保持系统默认外观即可
        }
    }

    /**
     * COUI 17 大字号列表适配器（替代 setItems）：每项 20sp、最小高度 64dp，长文案自动换行，
     * 按压采用 ColorOS 柔和蒙层（无水波纹）。手表形态退回平台默认列表项布局。
     */
    public static ListAdapter list(Context c, String[] items) {
        final boolean big = enabled(c);
        final boolean dark = big && CouiThemeEngine.isDark(c);
        return new ArrayAdapter<String>(c, android.R.layout.simple_list_item_1, items) {
            @Override
            public View getView(int position, View convertView, ViewGroup parent) {
                View v = super.getView(position, convertView, parent);
                if (big && v instanceof TextView) {
                    TextView tv = (TextView) v;
                    size(tv, R.dimen.elder_text_body);
                    tv.setTextColor(CouiThemeEngine.textPrimary(dark));
                    tv.setMinHeight(px(c, R.dimen.coui_row_min));
                    tv.setSingleLine(false);
                    tv.setMaxLines(4);
                    int padV = px(c, R.dimen.elder_gap_s);
                    int padH = px(c, R.dimen.elder_card_padding);
                    tv.setPadding(padH, padV, padH, padV);
                    tv.setBackground(CouiSquircleDrawable.tile(CouiThemeEngine.dp(c, 12))
                            .fill(Color.TRANSPARENT)
                            .pressMask(dark ? CouiSpecs.DARK_LIST_PRESS_MASK : CouiSpecs.LIGHT_LIST_PRESS_MASK));
                }
                return v;
            }
        };
    }

    /** 文案里出现这些字的按钮按危险操作着色。 */
    static boolean isDangerWord(String s) {
        return s.contains("清空") || s.contains("删除") || s.contains("退出")
                || s.contains("重置") || s.contains("撤回") || s.contains("不执行");
    }

    private static void enlargeEdits(View v, Context c, boolean dark, CouiSpecs.PaletteSpec palette) {
        if (v instanceof android.widget.EditText) {
            android.widget.EditText et = (android.widget.EditText) v;
            size(et, R.dimen.elder_text_body);
            et.setMinHeight(px(c, R.dimen.elder_input_min));
            int pad = px(c, R.dimen.elder_gap);
            et.setPadding(pad, px(c, R.dimen.elder_gap_s), pad, px(c, R.dimen.elder_gap_s));
            CouiThemeEngine.styleInput(et, c, dark, palette);
            return;
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) enlargeEdits(g.getChildAt(i), c, dark, palette);
        }
    }

    private static void size(View v, int dimenRes) {
        if (v instanceof TextView) {
            ((TextView) v).setTextSize(TypedValue.COMPLEX_UNIT_PX,
                    v.getResources().getDimension(dimenRes));
        }
    }

    private static int px(Context c, int dimenRes) {
        return c.getResources().getDimensionPixelSize(dimenRes);
    }
}
