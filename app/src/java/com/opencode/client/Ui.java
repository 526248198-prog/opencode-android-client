package com.opencode.client;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.widget.Button;
import android.widget.ImageButton;

/**
 * 0.24.0 设计系统轻量工具（纯 UI，零依赖）。
 *
 * 只放「每次调用新建实例」的小工具：圆角背景/水波、hairline、图标按钮、药丸按钮。
 * 注意：这里返回的 Drawable 都不可跨 View 共享（GradientDrawable 可变，
 * 共享后一处改色会串到别处）；需要不同 View 时每次重新调用生成新实例。
 */
public final class Ui {

    public static final int BTN_PRIMARY = 0;
    public static final int BTN_NEUTRAL = 1;
    public static final int BTN_DANGER = 2;

    private Ui() {
    }

    public static int dp(Context c, float v) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, v, c.getResources().getDisplayMetrics()));
    }

    /** 圆角半径用 px（dpf 转换后传给 GradientDrawable.setCornerRadius）。 */
    public static float dpf(Context c, float v) {
        return TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, v, c.getResources().getDisplayMetrics());
    }

    /** 发丝线：1 物理像素（不随密度放大）。 */
    public static int hairline() {
        return 1;
    }

    /** 新建圆角填充背景（每次调用都是新实例）。 */
    public static GradientDrawable round(int fill, float radiusPx) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.RECTANGLE);
        g.setColor(fill);
        g.setCornerRadius(radiusPx);
        return g;
    }

    /** 新建圆角 + 1px 描边背景（每次调用都是新实例）。 */
    public static GradientDrawable roundStroke(int fill, int strokeColor, float radiusPx) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.RECTANGLE);
        g.setColor(fill);
        g.setCornerRadius(radiusPx);
        g.setStroke(hairline(), strokeColor);
        return g;
    }

    /** 圆角填充 + 按压水波。 */
    public static RippleDrawable ripple(int fill, float radiusPx, int rippleColor) {
        return new RippleDrawable(ColorStateList.valueOf(rippleColor),
                round(fill, radiusPx), null);
    }

    /** 圆角描边 + 按压水波。 */
    public static RippleDrawable rippleStroke(int fill, int strokeColor, float radiusPx, int rippleColor) {
        return new RippleDrawable(ColorStateList.valueOf(rippleColor),
                roundStroke(fill, strokeColor, radiusPx), null);
    }

    /** 无底色的圆形水波（图标按钮用）。 */
    public static RippleDrawable rippleBorderless(int rippleColor) {
        return new RippleDrawable(ColorStateList.valueOf(rippleColor),
                new ColorDrawable(Color.TRANSPARENT), null);
    }

    /** 取矢量/位图 drawable 并着色（mutate 后单独着色，不污染全局缓存）。 */
    public static Drawable tinted(Context c, int resId, int color) {
        Drawable d = c.getResources().getDrawable(resId, c.getTheme());
        d = d.mutate();
        d.setTint(color);
        return d;
    }

    /**
     * 图标按钮：可点击区域 touchDp（44~48dp），图标视觉尺寸 iconDp（20~24dp）。
     * 通过 padding 居中实现，背景默认无底色圆形水波。
     */
    public static ImageButton iconButton(Context c, int resId, int tintColor,
                                         String desc, int touchDp, int iconDp) {
        ImageButton b = new ImageButton(c);
        int touch = dp(c, touchDp);
        int icon = dp(c, iconDp);
        int pad = Math.max(0, (touch - icon) / 2);
        b.setPadding(pad, pad, pad, pad);
        b.setMinimumWidth(0);
        b.setMinimumHeight(0);
        b.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);
        b.setBackground(rippleBorderless(Palette.highlight()));
        b.setImageDrawable(tinted(c, resId, tintColor));
        b.setContentDescription(desc);
        return b;
    }

    /** 运行中替换图标并着色。 */
    public static void setIcon(ImageButton b, Context c, int resId, int tintColor) {
        if (b == null) return;
        b.setImageDrawable(tinted(c, resId, tintColor));
    }

    /**
     * 药丸按钮（统一 44dp 高、12dp 圆角、去默认全大写/阴影）。
     * 样式：BTN_PRIMARY 强调底；BTN_NEUTRAL 描边；BTN_DANGER 描边红字。
     */
    public static Button pillButton(Context c, String text, int style) {
        Button b = new Button(c);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        b.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        b.setGravity(Gravity.CENTER);
        b.setStateListAnimator(null);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        b.setPadding(dp(c, 12), 0, dp(c, 12), 0);
        float r = dpf(c, 12);
        if (style == BTN_PRIMARY) {
            b.setBackground(ripple(Palette.accent(), r, Palette.onAccentRipple()));
            b.setTextColor(Palette.onAccent());
        } else if (style == BTN_DANGER) {
            b.setBackground(rippleStroke(Palette.canvas(), Palette.border(), r, Palette.highlight()));
            b.setTextColor(Palette.error());
        } else {
            b.setBackground(rippleStroke(Palette.canvas(), Palette.border(), r, Palette.highlight()));
            b.setTextColor(Palette.text());
        }
        return b;
    }

    /** 小号幽灵文字按钮（收起/展开/重试等低干扰操作），44dp 触控。 */
    public static Button ghostButton(Context c, String text) {
        Button b = new Button(c);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        b.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        b.setGravity(Gravity.CENTER);
        b.setStateListAnimator(null);
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        b.setPadding(dp(c, 10), 0, dp(c, 10), 0);
        b.setBackground(rippleBorderless(Palette.highlight()));
        b.setTextColor(Palette.textWeak());
        return b;
    }

    /** sans-serif-medium（近似 500 字重）。 */
    public static Typeface medium() {
        return Typeface.create("sans-serif-medium", Typeface.NORMAL);
    }
}
