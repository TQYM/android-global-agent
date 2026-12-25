// SPDX-License-Identifier: Apache-2.0
package com.dsh.agentlite;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.util.AttributeSet;
import android.view.View;

import com.dsh.agentlite.coui.CouiSpecs;
import com.dsh.agentlite.coui.CouiThemeEngine;

/** 手机状态图。沿轨道的标记只随状态切换，无定时刷新。文本状态由相邻控件朗读。 */
public final class OrbitView extends View {
    private final Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path grid = new Path();
    private boolean connected, running;

    public OrbitView(Context context, AttributeSet attrs) {
        super(context, attrs);
        // 正交投影到半径 48 的球面，背面不描线。
        for (int degree = -75; degree <= 75; degree += 15) {
            double a = Math.toRadians(degree);
            float y = (float) (48 * Math.sin(a));
            float x = (float) (48 * Math.cos(a));
            grid.moveTo(-x, y);
            grid.lineTo(x, y);
            grid.moveTo(0, -48);
            for (int i = -87; i <= 90; i += 3) {
                double lat = Math.toRadians(i);
                grid.lineTo((float) (y * Math.cos(lat)), (float) (48 * Math.sin(lat)));
            }
        }
    }

    void setState(boolean connected, boolean running) {
        if (this.connected == connected && this.running == running) return;
        this.connected = connected;
        this.running = running;
        invalidate();
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float scale = Math.min(getWidth() / 184f, getHeight() / 160f);
        boolean dark = CouiThemeEngine.isDark(getContext());
        CouiSpecs.PaletteSpec palette = CouiThemeEngine.palette(getContext());
        int signal = !connected ? CouiThemeEngine.errText(dark)
                : running ? CouiThemeEngine.okText(dark) : palette.accentText(dark);
        // COUI 17：浅色用轻灰轨道 + 主题色信号，OLED 深色保留深空球体 + 高亮主题信号。
        int dotColor = dark ? 0xff495861 : 0xffCDD6E1;
        int tickMajor = dark ? 0xffa3b4bd : 0xff94A6B8;
        int tickMinor = dark ? 0xff52636b : 0xffC5D0DC;
        int orbFill = dark ? 0xff10171b : 0xffF1F4F8;
        int gridColor = dark ? 0xff729098 : 0xffB7C4D2;
        int rimColor = dark ? 0xffadc3cc : 0xffC4D0DC;
        canvas.save();
        canvas.translate(getWidth() * .48f, getHeight() * .5f);
        canvas.scale(scale, scale);
        ink.setStyle(Paint.Style.STROKE);
        ink.setStrokeWidth(.8f);
        ink.setColor(dotColor);
        for (int i = -80; i <= 80; i += 20) {
            for (int j = -60; j <= 60; j += 20) {
                if (i*i + j*j > 4800) {
                    canvas.drawLine(i-2, j, i+2, j, ink);
                    canvas.drawLine(i, j-2, i, j+2, ink);
                }
            }
        }
        canvas.save();
        for (int i = 0; i < 90; i++) {
            ink.setColor(i % 5 == 0 ? tickMajor : tickMinor);
            canvas.drawLine(0, -65, 0, i % 5 == 0 ? -71 : -67, ink);
            canvas.rotate(4);
        }
        canvas.restore();
        canvas.rotate(-24);
        ink.setColor(signal);
        ink.setStrokeWidth(1.2f);
        canvas.drawOval(-89, -20, 89, 20, ink);
        ink.setStyle(Paint.Style.FILL);
        ink.setColor(orbFill);
        canvas.drawCircle(0, 0, 48, ink);
        ink.setStyle(Paint.Style.STROKE);
        ink.setColor(gridColor);
        ink.setStrokeWidth(.65f);
        canvas.drawPath(grid, ink);
        ink.setColor(rimColor);
        canvas.drawCircle(0, 0, 48, ink);
        ink.setColor(signal);
        ink.setStrokeWidth(1.6f);
        canvas.drawArc(-89, -20, 89, 20, 0, 180, false, ink);
        canvas.drawArc(-58, -58, 58, 58, running ? 275 : 185, connected ? 84 : 25, false, ink);
        double a = Math.toRadians(!connected ? 154 : running ? 21 : 54);
        float x = (float) (89 * Math.cos(a)), y = (float) (20 * Math.sin(a));
        canvas.drawCircle(x, y, 8, ink);
        ink.setStyle(Paint.Style.FILL);
        canvas.drawCircle(x, y, 4, ink);
        canvas.restore();
    }
}
