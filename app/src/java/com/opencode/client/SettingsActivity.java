package com.opencode.client;

import android.app.Activity;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

/**
 * 0.24.0：设置页（分组列表，承载主题三态 / 连接诊断 / 浏览器 / 更新 / 崩溃日志 / 版本信息）。
 * 纯 Java 视图、无 XML、无第三方依赖；每个 Drawable 每次新建，不跨 View 共享。
 */
public class SettingsActivity extends Activity {

    private LinearLayout content;
    private int themeGen;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        CrashLogger.install(this);
        Palette.init(this);
        Palette.apply(this);
        themeGen = Palette.gen();

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Palette.canvas());
        Edge.apply(root);

        // ---------- 顶栏：返回 + 标题（52dp + hairline） ----------
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(Ui.dp(this, 4), 0, Ui.dp(this, 8), 0);
        top.setBackgroundColor(Palette.canvas());
        root.addView(top, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(this, 52)));

        ImageButton back = Ui.iconButton(this, R.drawable.ic_back,
                Palette.text(), "返回", 44, 22);
        back.setOnClickListener(v -> finish());
        top.addView(back, new LinearLayout.LayoutParams(Ui.dp(this, 44), Ui.dp(this, 44)));

        TextView title = new TextView(this);
        title.setText("设置");
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        title.setTextColor(Palette.text());
        title.setTypeface(Ui.medium());
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        tLp.leftMargin = Ui.dp(this, 2);
        top.addView(title, tLp);

        View topLine = new View(this);
        topLine.setBackgroundColor(Palette.border());
        root.addView(topLine, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Ui.hairline()));

        // ---------- 可滚动内容 ----------
        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        sv.setClipToPadding(false);
        root.addView(sv, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(Ui.dp(this, 16), Ui.dp(this, 4), Ui.dp(this, 16), Ui.dp(this, 24));
        sv.addView(content, new ScrollView.LayoutParams(
                ScrollView.LayoutParams.MATCH_PARENT, ScrollView.LayoutParams.WRAP_CONTENT));

        buildAppearance();
        buildService();
        buildAbout();

        setContentView(root);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (themeGen != Palette.gen()) {
            // 主题从别处（如抽屉）改了：整页重建避免半深半浅
            recreate();
        }
    }

    // ---------- 分组 ----------

    private void buildAppearance() {
        addGroupTitle("外观");
        LinearLayout card = newCard();

        int mode = Palette.mode();
        card.addView(themeRow(mode, Palette.MODE_SYSTEM));
        card.addView(rowDivider());
        card.addView(themeRow(mode, Palette.MODE_LIGHT));
        card.addView(rowDivider());
        card.addView(themeRow(mode, Palette.MODE_DARK));

        addCard(card);
        addGroupNote("主题会同时应用到首页、聊天页和浏览器页。");
    }

    private void buildService() {
        addGroupTitle("服务");
        LinearLayout card = newCard();

        card.addView(actionRow("连接/诊断", diagSubtitle(), v -> MainActivity.showDiagDialog(this)));
        card.addView(rowDivider());
        card.addView(actionRow("浏览器", browserSubtitle(),
                v -> startActivity(new android.content.Intent(this, BrowserActivity.class))));
        card.addView(rowDivider());
        card.addView(infoRow("服务器地址", "127.0.0.1:4097"));
        card.addView(rowDivider());
        card.addView(infoRow("浏览器读桥", "127.0.0.1:4098"));

        addCard(card);
    }

    private void buildAbout() {
        addGroupTitle("关于");
        LinearLayout card = newCard();

        card.addView(actionRow("安装更新", "安装手机存储中的最新安装包",
                v -> MainActivity.installUpdate(this)));

        boolean hasCrash = false;
        try {
            hasCrash = CrashLogger.latest(this) != null;
        } catch (Exception ignored) {
        }
        if (hasCrash) {
            card.addView(rowDivider());
            card.addView(actionRow("查看崩溃日志", "有最近一次崩溃记录",
                    v -> MainActivity.showCrashLog(this)));
        }

        card.addView(rowDivider());
        card.addView(infoRow("版本", "v" + MainActivity.appVersionName(this)));

        addCard(card);
    }

    private String diagSubtitle() {
        boolean hasCrash = false;
        boolean bridge = false;
        try { hasCrash = CrashLogger.latest(this) != null; } catch (Exception ignored) { }
        try { bridge = BrowserActivity.liveOn(); } catch (Exception ignored) { }
        StringBuilder sb = new StringBuilder("启动指令 · 安装更新");
        if (bridge) sb.append(" · 桥运行中");
        if (hasCrash) sb.append(" · 有崩溃日志");
        return sb.toString();
    }

    private String browserSubtitle() {
        boolean bridge = false;
        try { bridge = BrowserActivity.liveOn(); } catch (Exception ignored) { }
        return bridge ? "读桥运行中 · 127.0.0.1:4098" : "内置浏览器（Agent 代操作网页）";
    }

    // ---------- 行与卡片 ----------

    private void addGroupTitle(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        tv.setTextColor(Palette.textTertiary());
        tv.setTypeface(Ui.medium());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = Ui.dp(this, 4);
        lp.topMargin = Ui.dp(this, 16);
        lp.bottomMargin = Ui.dp(this, 8);
        content.addView(tv, lp);
    }

    private void addGroupNote(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        tv.setTextColor(Palette.textTertiary());
        tv.setLineSpacing(Ui.dp(this, 2), 1f);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = Ui.dp(this, 4);
        lp.topMargin = Ui.dp(this, 8);
        content.addView(tv, lp);
    }

    private LinearLayout newCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(Ui.roundStroke(Palette.canvasWeak(),
                Palette.border(), Ui.dpf(this, 12)));
        card.setClipToOutline(true);
        return card;
    }

    private void addCard(LinearLayout card) {
        content.addView(card, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
    }

    private View rowDivider() {
        View line = new View(this);
        line.setBackgroundColor(Palette.border());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Ui.hairline());
        lp.leftMargin = Ui.dp(this, 16);
        lp.rightMargin = Ui.dp(this, 16);
        line.setLayoutParams(lp);
        return line;
    }

    /** 列表行骨架：左列（主文案 + 可选副文案）+ 可选行尾视图。圆角水波。 */
    private LinearLayout baseRow(String label, String sub, View trailing, View.OnClickListener click) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(Ui.dp(this, 52));
        row.setPadding(Ui.dp(this, 16), Ui.dp(this, 10), Ui.dp(this, 16), Ui.dp(this, 10));
        row.setBackground(Ui.ripple(Palette.canvasWeak(), 0f, Palette.highlight()));

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        row.addView(col, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView title = new TextView(this);
        title.setText(label);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        title.setTextColor(Palette.text());
        col.addView(title, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        if (sub != null && !sub.isEmpty()) {
            TextView st = new TextView(this);
            st.setText(sub);
            st.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            st.setTextColor(Palette.textWeak());
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            slp.topMargin = Ui.dp(this, 2);
            col.addView(st, slp);
        }

        if (trailing != null) {
            LinearLayout.LayoutParams trLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            trLp.leftMargin = Ui.dp(this, 10);
            row.addView(trailing, trLp);
        }

        if (click != null) {
            row.setOnClickListener(click);
            row.setClickable(true);
        }
        return row;
    }

    private View actionRow(String label, String sub, View.OnClickListener click) {
        ImageView chevron = new ImageView(this);
        chevron.setImageDrawable(Ui.tinted(this, R.drawable.ic_chevron_right, Palette.textTertiary()));
        chevron.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(this, 18), Ui.dp(this, 18)));
        return baseRow(label, sub, chevron, click);
    }

    private View infoRow(String label, String value) {
        TextView tv = new TextView(this);
        tv.setText(value);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        tv.setTextColor(Palette.textWeak());
        tv.setSingleLine(true);
        return baseRow(label, null, tv, null);
    }

    private View themeRow(int currentMode, int targetMode) {
        String sub;
        if (targetMode == Palette.MODE_SYSTEM) sub = "跟随手机系统的深色/浅色设置";
        else if (targetMode == Palette.MODE_LIGHT) sub = "始终使用浅色界面";
        else sub = "始终使用深色界面";

        ImageView check = new ImageView(this);
        check.setImageDrawable(Ui.tinted(this, R.drawable.ic_check,
                currentMode == targetMode ? Palette.accent() : Palette.textTertiary()));
        check.setAlpha(currentMode == targetMode ? 1f : 0.25f);
        check.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(this, 20), Ui.dp(this, 20)));

        return baseRow(Palette.label(targetMode), sub, check, v -> {
            if (Palette.mode() == targetMode) return;
            Palette.setMode(this, targetMode);
            themeGen = Palette.gen();
            Toast.makeText(this, "主题：" + Palette.label(targetMode), Toast.LENGTH_SHORT).show();
            recreate();
        });
    }
}
