package com.opencode.client;

import android.app.Activity;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Build;
import android.view.View;
import android.view.Window;
import android.view.WindowInsetsController;

/**
 * 0.24.0 设计系统调色板（零第三方依赖）。
 *
 * 0.22.0 起所有颜色从语义名取，内部存浅/深两套值，模式三态（跟随系统/浅色/深色）
 * 存 SharedPreferences(opencode_theme)。0.24.0 按 OpenCode 桌面 tokens（--v2-*）
 * 重定色值：中性黑白画布、弱化边框、中性主按钮；旧语义方法全部保留并映射到新色，
 * 让尚未改版的页面也能一起换上统一配色。
 *
 * 用法：每个 Activity 的 onCreate 里 super.onCreate 之后立刻
 *   Palette.init(this); Palette.apply(this);
 * 取色一律 Palette.xxx()，禁止再写 Color.parseColor("#…")。
 */
public final class Palette {

    public static final int MODE_SYSTEM = 0;
    public static final int MODE_LIGHT = 1;
    public static final int MODE_DARK = 2;

    private static final String PREF = "opencode_theme";
    private static final String KEY_MODE = "mode";

    private static int mode = MODE_SYSTEM;
    private static boolean dark = false;
    /** 模式每次变化 +1：常驻页 onResume 发现代号变了就自行重建，避免半深半浅。 */
    private static int gen = 0;

    private Palette() {
    }

    // ---------- 模式 ----------

    public static void init(Context ctx) {
        mode = readMode(ctx);
        dark = mode == MODE_DARK
                || (mode == MODE_SYSTEM && systemDark(ctx));
    }

    private static int readMode(Context ctx) {
        try {
            return ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE)
                    .getInt(KEY_MODE, MODE_SYSTEM);
        } catch (Exception e) {
            return MODE_SYSTEM;
        }
    }

    private static boolean systemDark(Context ctx) {
        try {
            int ui = ctx.getResources().getConfiguration().uiMode
                    & Configuration.UI_MODE_NIGHT_MASK;
            return ui == Configuration.UI_MODE_NIGHT_YES;
        } catch (Exception e) {
            return false;
        }
    }

    public static int mode() {
        return mode;
    }

    public static int gen() {
        return gen;
    }

    public static boolean isDark() {
        return dark;
    }

    /** 循环切换：跟随系统 → 浅色 → 深色 → 跟随系统。返回新模式。 */
    public static int cycle(Context ctx) {
        int m = (mode + 1) % 3;
        setMode(ctx, m);
        return m;
    }

    /** 0.24.0：直接设定主题模式（设置页单选列表用），持久化到同一份 prefs，gen+1。 */
    public static void setMode(Context ctx, int m) {
        mode = ((m % 3) + 3) % 3;
        try {
            ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE)
                    .edit().putInt(KEY_MODE, mode).apply();
        } catch (Exception ignored) {
        }
        dark = mode == MODE_DARK
                || (mode == MODE_SYSTEM && systemDark(ctx));
        gen++;
    }

    public static String label(int m) {
        if (m == MODE_LIGHT) return "浅色";
        if (m == MODE_DARK) return "深色";
        return "跟随系统";
    }

    public static String currentLabel() {
        return label(mode);
    }

    /**
     * 给 Activity 套主题 + 系统栏。必须在 super.onCreate 之后、建视图之前调用。
     * 用框架主题切换，AlertDialog / Spinner 弹层 / EditText / Button 的默认配色才会跟着变；
     * 只改自己的背景色会得到「黑底白框浅按钮」的拼接效果。
     */
    public static void apply(Activity a) {
        try {
            a.setTheme(dark
                    ? android.R.style.Theme_Material_NoActionBar
                    : android.R.style.Theme_Material_Light_NoActionBar);
        } catch (Exception ignored) {
        }
        Window w = a.getWindow();
        if (w == null) return;
        try {
            w.setBackgroundDrawable(new ColorDrawable(pageBg()));
            w.setStatusBarColor(barBg());
            w.setNavigationBarColor(barBg());
        } catch (Exception ignored) {
        }
        try {
            if (Build.VERSION.SDK_INT >= 30) {
                WindowInsetsController c = w.getInsetsController();
                if (c != null) {
                    int mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                            | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                    c.setSystemBarsAppearance(dark ? 0 : mask, mask);
                }
            } else {
                int vis = w.getDecorView().getSystemUiVisibility();
                int flags = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
                        | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
                vis = dark ? (vis & ~flags) : (vis | flags);
                w.getDecorView().setSystemUiVisibility(vis);
            }
        } catch (Exception ignored) {
        }
    }

    private static int c(boolean d, String light, String darkHex) {
        return Color.parseColor(d ? darkHex : light);
    }

    // ---------- 设计系统色（0.24.0，来源 OpenCode desktop tokens） ----------

    /** 页面主画布。 */
    public static int canvas() {
        return c(dark, "#FFFFFF", "#161616");
    }

    /** 次级底：输入栏、卡片、面板。 */
    public static int canvasWeak() {
        return c(dark, "#FAFAFA", "#101010");
    }

    /** 代码块 / 工具输出 / 推理块底。 */
    public static int codeBand() {
        return c(dark, "#FAFAFA", "#1C1C1C");
    }

    /** 强底：选中项、chip、表头。 */
    public static int surfaceStrong() {
        return c(dark, "#EEEEEE", "#3A3A3A");
    }

    /** 主文字（标题/控件）。 */
    public static int text() {
        return c(dark, "#161616", "#EDEDED");
    }

    /** 长正文（消息内容）。 */
    public static int bodyText() {
        return c(dark, "#242424", "#DDDDDD");
    }

    /** 强调正文。 */
    public static int textStrong() {
        return c(dark, "#0A0A0A", "#FAFAFA");
    }

    /** 次要文字。 */
    public static int textWeak() {
        return c(dark, "#5C5C5C", "#AEAEAE");
    }

    /** 弱化文字（占位、时间、meta）。 */
    public static int textTertiary() {
        return c(dark, "#6E6E6E", "#8A8A8A");
    }

    /** 深分隔线/强描边。 */
    public static int borderStrong() {
        return c(dark, "#CCCCCC", "#454545");
    }

    /** 成功/完成。 */
    public static int success() {
        return c(dark, "#17813E", "#6BD586");
    }

    /** 危险浅底。 */
    public static int dangerFill() {
        return c(dark, "#FCECEB", "#461516");
    }

    /** 主按钮上的水波纹（深底浅浪 / 浅底深浪）。 */
    public static int onAccentRipple() {
        return dark ? 0x33000000 : 0x40FFFFFF;
    }

    // ---------- 兼容旧语义（0.22–0.23 调用点，值已映射到新 tokens） ----------

    /** 页面底色（滚动区、根布局）。 */
    public static int pageBg() {
        return canvas();
    }

    /** 顶栏 / 底栏 / 未选中选项底。 */
    public static int surface() {
        return canvasWeak();
    }

    /** 顶栏底栏。 */
    public static int barBg() {
        return canvasWeak();
    }

    /** 卡片底色（0.23.0）：浅灰底 + cardBorder hairline。 */
    public static int card() {
        return c(dark, "#FAFAFA", "#1C1C1C");
    }

    /** 卡片 1px 描边。 */
    public static int cardBorder() {
        return border();
    }

    /** 用户气泡。 */
    public static int userBubble() {
        return c(dark, "#F2F2F2", "#2E2E2E");
    }

    /** 正文（旧名）。 */
    public static int textPrimary() {
        return text();
    }

    /** 次要文字（旧名）。 */
    public static int textSecondary() {
        return textWeak();
    }

    /** 弱化文字（旧名）。 */
    public static int textMuted() {
        return textTertiary();
    }

    /** 模型/Agent/改动 行底色、表头底（旧名）。 */
    public static int rowBg() {
        return surfaceStrong();
    }

    /** 代码块 / 工具行 / 附件占位底色（旧名）。 */
    public static int codeBg() {
        return codeBand();
    }

    /** 分隔线 / 描边。 */
    public static int border() {
        return c(dark, "#E6E6E6", "#2D2D2D");
    }

    /** 权限审批条底色。 */
    public static int permBg() {
        return c(dark, "#FFF6E5", "#2A2113");
    }

    /** 权限审批条文字。 */
    public static int permText() {
        return c(dark, "#7A4A00", "#E8C07A");
    }

    /** 提问条底色。 */
    public static int questionBg() {
        return c(dark, "#EEF2FF", "#1B2238");
    }

    /** 提问标题。 */
    public static int questionText() {
        return c(dark, "#1E3A8A", "#B9C8FF");
    }

    /** 错误 / 拒绝 / 失败。 */
    public static int error() {
        return c(dark, "#C62828", "#F17471");
    }

    /** 运行状态横幅底色。 */
    public static int okBg() {
        return c(dark, "#E9F7EC", "#14361D");
    }

    /** 运行状态横幅文字。 */
    public static int okText() {
        return success();
    }

    /** 已停止（中性）。 */
    public static int interrupted() {
        return c(dark, "#8A6D3B", "#D0B88F");
    }

    /** 主按钮底色（中性黑白）。 */
    public static int accent() {
        return c(dark, "#242424", "#DBDBDB");
    }

    /** 主按钮上的文字（随 accent 反转）。 */
    public static int onAccent() {
        return dark ? 0xFF161616 : 0xFFFFFFFF;
    }

    /** 正文链接。 */
    public static int link() {
        return c(dark, "#3A5BF6", "#A2BCFF");
    }

    /** 悬浮按钮半透明底。 */
    public static int scrim() {
        return c(dark, "#99000000", "#B3000000");
    }

    /** 文本选中高亮 / 按压水波。 */
    public static int highlight() {
        return c(dark, "#33000000", "#33FFFFFF");
    }
}
