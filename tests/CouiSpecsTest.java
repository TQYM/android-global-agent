// SPDX-License-Identifier: Apache-2.0

import com.dsh.agentlite.coui.CouiSpecs;

/**
 * Desktop JVM unit tests for pure-Java ColorOS 17 (COUI 17) math, physics, and WCAG AA contrast.
 */
public final class CouiSpecsTest {

    private static int pass = 0;
    private static int fail = 0;

    private static void check(String name, boolean ok) {
        if (ok) {
            System.out.println("  PASS " + name);
            pass++;
        } else {
            System.out.println("  FAIL " + name);
            fail++;
        }
    }

    public static void main(String[] args) {
        System.out.println("== COUI 17 纯 Java 规范单测（几何 / 物理 / WCAG 对比度） ==");

        // 1. Curated palettes: 8 palettes, unique IDs, 4 preview dots, WCAG AA in Light & OLED Dark
        check("内置 8 套 ColorOS 17 精选主题色", CouiSpecs.CURATED_PALETTES.length == 8);
        for (CouiSpecs.PaletteSpec p : CouiSpecs.CURATED_PALETTES) {
            double lightOnPrimary = CouiSpecs.contrastRatio(0xFFFFFFFF, p.lightPrimary);
            double lightPrimaryOnSoft = CouiSpecs.contrastRatio(p.lightPrimary, p.lightPrimarySoft);
            double darkOnPrimary = CouiSpecs.contrastRatio(0xFFFFFFFF, p.darkPrimary);
            double darkTextOnCard = CouiSpecs.contrastRatio(p.darkAccentText, CouiSpecs.DARK_CARD_BG);
            double darkTextOnSoft = CouiSpecs.contrastRatio(p.darkAccentText, p.darkPrimarySoft);
            check("色板 " + p.id + " 浅/深色全部通过 WCAG AA 且含 4 枚预览色点",
                    p.previewDots != null && p.previewDots.length == 4
                            && lightOnPrimary >= 4.0
                            && lightPrimaryOnSoft >= 4.0
                            && darkOnPrimary >= 4.0
                            && darkTextOnCard >= 4.5
                            && darkTextOnSoft >= 4.5);
        }

        // 2. Light & OLED Dark surface / text contrast
        check("浅色正文 ≥7:1、次文 ≥4.5:1（白卡与 #F0F1F2 画布）",
                CouiSpecs.contrastRatio(CouiSpecs.LIGHT_TEXT_PRIMARY, CouiSpecs.LIGHT_CARD_BG) >= 7.0
                        && CouiSpecs.contrastRatio(CouiSpecs.LIGHT_TEXT_PRIMARY, CouiSpecs.LIGHT_PAGE_BG) >= 7.0
                        && CouiSpecs.contrastRatio(CouiSpecs.LIGHT_TEXT_SECONDARY, CouiSpecs.LIGHT_CARD_BG) >= 4.5
                        && CouiSpecs.contrastRatio(CouiSpecs.LIGHT_TEXT_SECONDARY, CouiSpecs.LIGHT_PAGE_BG) >= 4.5);
        check("OLED 深色正文 ≥7:1、次文 ≥4.5:1（#1A1A1A 卡片与 #000000 画布）",
                CouiSpecs.contrastRatio(CouiSpecs.DARK_TEXT_PRIMARY, CouiSpecs.DARK_CARD_BG) >= 7.0
                        && CouiSpecs.contrastRatio(CouiSpecs.DARK_TEXT_PRIMARY, CouiSpecs.DARK_PAGE_BG) >= 7.0
                        && CouiSpecs.contrastRatio(CouiSpecs.DARK_TEXT_SECONDARY, CouiSpecs.DARK_CARD_BG) >= 4.5);

        // 3. Resolution & normalization fallbacks
        check("resolvePalette 未知 ID 回退默认主题蓝",
                "blue".equals(CouiSpecs.resolvePalette("unknown").id)
                        && "blue".equals(CouiSpecs.resolvePalette(null).id)
                        && "purple".equals(CouiSpecs.resolvePalette("purple").id));
        check("normalizeThemeMode 规范化三态与兜底 light",
                CouiSpecs.MODE_LIGHT.equals(CouiSpecs.normalizeThemeMode(null))
                        && CouiSpecs.MODE_LIGHT.equals(CouiSpecs.normalizeThemeMode("invalid"))
                        && CouiSpecs.MODE_DARK.equals(CouiSpecs.normalizeThemeMode("dark"))
                        && CouiSpecs.MODE_SYSTEM.equals(CouiSpecs.normalizeThemeMode("system")));

        // 4. G2 Continuous Superellipse math
        check("clampWeight 钳制在 [2.0, 8.0] 且防 NaN",
                CouiSpecs.clampWeight(Float.NaN) == CouiSpecs.NORMAL_SQUIRCLE_WEIGHT
                        && CouiSpecs.clampWeight(1.0f) == 2.0f
                        && CouiSpecs.clampWeight(12.0f) == 8.0f);
        check("effectiveRadius 不超过最小边一半",
                Math.abs(CouiSpecs.effectiveRadius(45f, 60f, 100f) - 30f) < 1e-4f
                        && CouiSpecs.effectiveRadius(-5f, 60f, 100f) == 0f);
        CouiSpecs.HalfCornerSample sample = CouiSpecs.sampleHalfCorner(72f, CouiSpecs.CARD_SQUIRCLE_WEIGHT);
        boolean mono = sample.segments >= 4
                && Math.abs(sample.halfCorner[0] - 1.0) < 1e-6
                && Math.abs(sample.halfCorner[sample.segments] - sample.diagonal) < 1e-6;
        for (int i = 1; i <= sample.segments; i++) {
            if (sample.halfCorner[i] > sample.halfCorner[i - 1] + 1e-9) mono = false;
        }
        check("G2 超椭圆半角采样单调递减且端点精确命中对角点", mono);

        // 5. COUI 17 Switch thumb stretch curve & press-scale physics
        check("COUISwitch 滑块拉伸曲线在 34.73% 达峰值 1.30x、两端为 1.0x",
                Math.abs(CouiSpecs.switchThumbStretch(0f) - 1.0f) < 1e-5f
                        && Math.abs(CouiSpecs.switchThumbStretch(1f) - 1.0f) < 1e-5f
                        && Math.abs(CouiSpecs.switchThumbStretch(0.34725848f) - 1.30f) < 1e-4f);
        float smallScale = CouiSpecs.pressTargetScale(80f, 80f, 3f);
        float largeScale = CouiSpecs.pressTargetScale(900f, 240f, 3f);
        check("CouiPressMotion 按压缩放随面积平滑递增（小控件更灵敏、大按钮沉稳）",
                smallScale >= 0.85f && smallScale < largeScale && largeScale <= 0.99f
                        && CouiSpecs.isCandyAspect(900f, 240f)
                        && !CouiSpecs.isCandyAspect(120f, 120f));

        System.out.println("------------------------------------------------------------");
        System.out.println("结果：" + pass + " 通过 / " + fail + " 失败");
        if (fail > 0) System.exit(1);
    }
}
