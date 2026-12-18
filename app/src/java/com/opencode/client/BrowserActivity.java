package com.opencode.client;

import android.app.Activity;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

/**
 * 0.17.0: AI 代操作网页・第1步——只装浏览器框。
 * 0.24.0（Phase 3b）：外观换成 0.24.0 设计系统（Palette/Ui tokens），
 * 业务一律不动：常驻页（singleTask + 静态 live/attach/detachWeb）、themeGen 跟随主题重建、
 * WebView cookie/登录态、读桥 127.0.0.1:4098 与 BridgeServer 全部保留。
 * 注意：禁止匿名内部类（D8 8.2.2-dev 内部崩溃），监听器一律 lambda/具名类。
 */
public class BrowserActivity extends Activity {

    /** 具名子类：链接留在本 WebView 内，不抛外部浏览器。 */
    static class StayClient extends WebViewClient {
    }

    private WebView web;
    private EditText urlBox;
    private BridgeServer bridge;
    private TextView bridgeStatus;
    /** 桥状态行左侧小圆点：桥在跑绿、不在跑红（纯展示）。 */
    private View bridgeDot;
    /** 进程级常驻：关页不断桥（0.18.2），随进程死或列表页手动停。 */
    static BridgeServer live;
    /** 0.22.0：本页创建时的调色板代号；onResume 发现变了就重建，避免半深半浅。 */
    private int themeGen;

    static void stopLive() {
        try {
            if (live != null) live.stop();
        } catch (Exception ignored) {
        }
        live = null;
    }

    static boolean liveOn() {
        try {
            return live != null && live.isBound();
        } catch (Exception e) {
            return false;
        }
    }

    private int dp(int v) {
        return (int) TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }

    @Override
    protected void onNewIntent(android.content.Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        // 0.21.14：聊天里点链接会带 url extra 再进来；常驻页不会重建，这里手动导航
        try {
            String u = intent != null ? intent.getStringExtra("url") : null;
            if (u != null && !u.trim().isEmpty() && urlBox != null && web != null) go(u);
        } catch (Exception ignored) {
        }
    }

    private void go(String raw) {
        String u = raw == null ? "" : raw.trim();
        if (u.isEmpty()) {
            Toast.makeText(this, "先输入网址", Toast.LENGTH_SHORT).show();
            return;
        }
        if (!u.startsWith("http://") && !u.startsWith("https://")) u = "https://" + u;
        urlBox.setText(u);
        web.loadUrl(u);
    }

    private void backToHome() {
        // 常驻页（0.19.1建，0.19.2修）：返回只把列表搬到前面，不销毁本页
        // （REORDER_TO_FRONT；之前误用 CLEAR_TOP，会把本页一起清掉等于白做）。
        android.content.Intent it = new android.content.Intent(this, MainActivity.class);
        it.addFlags(android.content.Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
        startActivity(it);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        CrashLogger.install(this); // 进程级崩溃日志（0.21.0）
        Palette.init(this);        // 0.22.0 深色模式
        Palette.apply(this);
        themeGen = Palette.gen();

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Palette.canvas());
        Edge.apply(root); // 0.22.3：状态栏/导航栏内边距

        // ---------- 0.24.0 顶栏（52dp）：返回 + 地址胶囊 + 刷新/更多 ----------
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(dp(4), 0, dp(4), 0);
        top.setBackgroundColor(Palette.canvas());
        root.addView(top, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(52)));

        ImageButton back = Ui.iconButton(this, R.drawable.ic_back,
                Palette.text(), "返回首页", 44, 22);
        back.setOnClickListener(v -> backToHome());
        top.addView(back, new LinearLayout.LayoutParams(dp(44), dp(44)));

        // 地址胶囊：圆角描边输入区（去「前往」按钮，键盘回车即跳转）
        LinearLayout addrWrap = new LinearLayout(this);
        addrWrap.setOrientation(LinearLayout.HORIZONTAL);
        addrWrap.setGravity(Gravity.CENTER_VERTICAL);
        addrWrap.setBackground(Ui.roundStroke(Palette.canvasWeak(), Palette.border(), Ui.dpf(this, 19)));
        addrWrap.setPadding(dp(10), 0, dp(2), 0);
        LinearLayout.LayoutParams addrLp = new LinearLayout.LayoutParams(
                0, dp(38), 1f);
        addrLp.leftMargin = dp(2);
        addrLp.rightMargin = dp(2);
        top.addView(addrWrap, addrLp);

        ImageView globe = new ImageView(this);
        globe.setImageDrawable(Ui.tinted(this, R.drawable.ic_globe, Palette.textTertiary()));
        addrWrap.addView(globe, new LinearLayout.LayoutParams(dp(16), dp(16)));

        urlBox = new EditText(this);
        urlBox.setHint("输入网址…");
        urlBox.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        urlBox.setTextColor(Palette.text());
        urlBox.setHintTextColor(Palette.textTertiary());
        urlBox.setSingleLine(true);
        urlBox.setBackground(null);
        urlBox.setPadding(dp(8), 0, dp(4), 0);
        urlBox.setImeOptions(EditorInfo.IME_ACTION_GO);
        urlBox.setOnEditorActionListener((v, actionId, ev) -> {
            if (actionId == EditorInfo.IME_ACTION_GO) {
                go(urlBox.getText().toString());
                return true;
            }
            return false;
        });
        addrWrap.addView(urlBox, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.MATCH_PARENT, 1f));

        ImageButton goBtn = Ui.iconButton(this, R.drawable.ic_chevron_right,
                Palette.textWeak(), "前往", 34, 18);
        goBtn.setOnClickListener(v -> go(urlBox.getText().toString()));
        addrWrap.addView(goBtn, new LinearLayout.LayoutParams(dp(34), dp(34)));

        ImageButton reloadTop = Ui.iconButton(this, R.drawable.ic_refresh,
                Palette.textWeak(), "刷新", 44, 20);
        reloadTop.setOnClickListener(v -> {
            if (web != null) web.reload();
        });
        top.addView(reloadTop, new LinearLayout.LayoutParams(dp(44), dp(44)));

        ImageButton moreBtn = Ui.iconButton(this, R.drawable.ic_more,
                Palette.textWeak(), "更多", 44, 20);
        moreBtn.setOnClickListener(v -> showMoreMenu());
        top.addView(moreBtn, new LinearLayout.LayoutParams(dp(44), dp(44)));

        View topLine = new View(this);
        topLine.setBackgroundColor(Palette.border());
        root.addView(topLine, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Ui.hairline()));

        // ---------- 桥状态行（12sp，点开看详情） ----------
        LinearLayout statusRow = new LinearLayout(this);
        statusRow.setOrientation(LinearLayout.HORIZONTAL);
        statusRow.setGravity(Gravity.CENTER_VERTICAL);
        statusRow.setMinimumHeight(dp(30));
        statusRow.setPadding(dp(16), 0, dp(16), 0);
        statusRow.setBackground(Ui.rippleBorderless(Palette.highlight()));
        statusRow.setOnClickListener(v -> showBridgeInfo());
        root.addView(statusRow, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        bridgeDot = new View(this);
        bridgeDot.setBackground(Ui.round(Palette.textTertiary(), Ui.dpf(this, 3)));
        statusRow.addView(bridgeDot, new LinearLayout.LayoutParams(dp(6), dp(6)));

        // 桥状态行：监听中/失败原因/收到的请求都显示在这里，AI 排障看这行
        bridgeStatus = new TextView(this);
        bridgeStatus.setText("桥：启动中…");
        bridgeStatus.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        bridgeStatus.setTextColor(Palette.textWeak());
        bridgeStatus.setSingleLine(true);
        bridgeStatus.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams bsLp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        bsLp.leftMargin = dp(6);
        statusRow.addView(bridgeStatus, bsLp);

        // ---------- 中间：网页 ----------
        web = new WebView(this);
        LinearLayout.LayoutParams wLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f);
        root.addView(web, wLp);
        web.getSettings().setJavaScriptEnabled(true);
        web.getSettings().setDomStorageEnabled(true);
        applyWebDark();
        web.setWebViewClient(new StayClient());

        // 0.18.0 读桥：随本页生死，AI 用 curl 调 127.0.0.1:4098
        if (live == null) {
            live = new BridgeServer(this, web);
            live.setListener(s -> runOnUiThread(() -> {
                if (bridgeStatus != null) bridgeStatus.setText(s);
                updateBridgeDot();
            }));
            live.start();
        } else {
            live.attach(this, web);
        }
        bridge = live;
        if (bridgeStatus != null) bridgeStatus.setText("桥：常驻中（已开 token 校验，关页不断）");
        updateBridgeDot();
        Toast.makeText(this, "AI 读桥已开：127.0.0.1:4098（需 token，见 Download/opencode/bridge_token.txt）",
                Toast.LENGTH_LONG).show();

        // ---------- 0.24.0 底栏（44dp 高，hairline 分隔）：后退/前进/刷新/关页 ----------
        View bottomLine = new View(this);
        bottomLine.setBackgroundColor(Palette.border());
        root.addView(bottomLine, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Ui.hairline()));

        LinearLayout bottom = new LinearLayout(this);
        bottom.setOrientation(LinearLayout.HORIZONTAL);
        bottom.setGravity(Gravity.CENTER_VERTICAL);
        bottom.setPadding(dp(4), dp(2), dp(4), dp(2));
        bottom.setBackgroundColor(Palette.canvasWeak());
        root.addView(bottom);

        Button backBtn = Ui.ghostButton(this, "后退");
        LinearLayout.LayoutParams b1 = new LinearLayout.LayoutParams(0, dp(44), 1f);
        b1.leftMargin = dp(2);
        b1.rightMargin = dp(2);
        bottom.addView(backBtn, b1);
        backBtn.setOnClickListener(v -> {
            if (web.canGoBack()) web.goBack();
            else Toast.makeText(this, "没有上一页了", Toast.LENGTH_SHORT).show();
        });

        Button fwdBtn = Ui.ghostButton(this, "前进");
        LinearLayout.LayoutParams b2 = new LinearLayout.LayoutParams(0, dp(44), 1f);
        b2.leftMargin = dp(2);
        b2.rightMargin = dp(2);
        bottom.addView(fwdBtn, b2);
        fwdBtn.setOnClickListener(v -> {
            if (web.canGoForward()) web.goForward();
            else Toast.makeText(this, "没有下一页了", Toast.LENGTH_SHORT).show();
        });

        Button reloadBtn = Ui.ghostButton(this, "刷新");
        LinearLayout.LayoutParams b3 = new LinearLayout.LayoutParams(0, dp(44), 1f);
        b3.leftMargin = dp(2);
        b3.rightMargin = dp(2);
        bottom.addView(reloadBtn, b3);
        reloadBtn.setOnClickListener(v -> web.reload());

        Button closeBtn = Ui.ghostButton(this, "关页");
        LinearLayout.LayoutParams b4 = new LinearLayout.LayoutParams(0, dp(44), 1f);
        b4.leftMargin = dp(2);
        b4.rightMargin = dp(2);
        bottom.addView(closeBtn, b4);
        closeBtn.setOnClickListener(v -> closePage());

        setContentView(root);

        String start = getIntent().getStringExtra("url");
        go(start != null ? start : "https://github.com");
    }

    /** 桥状态小圆点：桥在跑绿、不在跑红（纯展示，不影响桥逻辑）。 */
    private void updateBridgeDot() {
        if (bridgeDot == null) return;
        int color = liveOn() ? Palette.success() : Palette.error();
        bridgeDot.setBackground(Ui.round(color, Ui.dpf(this, 3)));
    }

    /** 更多菜单：导航/关页收进图标按钮，不再占底栏。 */
    private void showMoreMenu() {
        String[] items = {"后退", "前进", "刷新", "复制桥地址", "关闭本页（桥继续常驻）"};
        android.app.AlertDialog.Builder b = new android.app.AlertDialog.Builder(this);
        b.setTitle("浏览器");
        b.setItems(items, (d, which) -> {
            if (which == 0) {
                if (web.canGoBack()) web.goBack();
                else Toast.makeText(this, "没有上一页了", Toast.LENGTH_SHORT).show();
            } else if (which == 1) {
                if (web.canGoForward()) web.goForward();
                else Toast.makeText(this, "没有下一页了", Toast.LENGTH_SHORT).show();
            } else if (which == 2) {
                web.reload();
            } else if (which == 3) {
                MainActivity.copyToClipboard(this, "http://127.0.0.1:4098");
            } else {
                closePage();
            }
        });
        b.setNegativeButton("取消", null);
        b.show();
    }

    /**
     * 0.24.3：关页 = 关掉本浏览器页（finish → detachWeb，桥继续常驻）+ 把首页拉到前台。
     * 根因：BrowserActivity 是 singleTask，通常活在自己的 task 里，单独 finish() 就回桌面，
     * 用户体感「整个 App 被关掉」；首页其实还在另一个 task。REORDER_TO_FRONT 拉回首页。
     */
    private void closePage() {
        finish();
        backToHome();
    }

    /** 桥状态详情：显示完整状态 + token 文件位置（AI 排障常用）。 */
    private void showBridgeInfo() {
        String status = bridgeStatus != null ? bridgeStatus.getText().toString() : "未知";
        String msg = status + "\n\n地址：http://127.0.0.1:4098"
                + "\nToken：/sdcard/Download/opencode/bridge_token.txt 首行"
                + "\n请求头：X-Bridge-Token: <token>"
                + "\n关页不断桥；停桥用首页「连接/诊断 → 停桥」。";
        android.app.AlertDialog.Builder b = new android.app.AlertDialog.Builder(this);
        b.setTitle("读桥状态");
        b.setMessage(msg);
        b.setPositiveButton("复制地址", (d, w) -> MainActivity.copyToClipboard(this, "http://127.0.0.1:4098"));
        b.setNegativeButton("关闭", null);
        b.show();
    }

    /** 0.22.0：网页跟随深色（尽力而为）。API 33+ 算法暗化，29–32 用 force dark。 */
    private void applyWebDark() {
        try {
            if (web == null) return;
            android.webkit.WebSettings s = web.getSettings();
            if (android.os.Build.VERSION.SDK_INT >= 33) {
                s.setAlgorithmicDarkeningAllowed(Palette.isDark());
            } else if (android.os.Build.VERSION.SDK_INT >= 29) {
                s.setForceDark(Palette.isDark()
                        ? android.webkit.WebSettings.FORCE_DARK_ON
                        : android.webkit.WebSettings.FORCE_DARK_OFF);
            }
        } catch (Exception ignored) {
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        // 列表页切了配色：本页是 singleTask 常驻，不重建就会「黑底配浅色控件」。
        // recreate 会重建 WebView，但 cookie/登录态在磁盘上，不掉登录。
        if (themeGen != Palette.gen()) {
            recreate();
            return;
        }
        applyWebDark();
        updateBridgeDot();
    }

    @Override
    public void onBackPressed() {
        // 常驻页：先退网页历史，退完不销毁，回列表（页活着，桥一直绑着）
        if (web != null && web.canGoBack()) {
            web.goBack();
            return;
        }
        backToHome();
    }

    @Override
    protected void onDestroy() {
        try {
            if (live != null) live.detachWeb(); // 关页不断桥，socket 留给进程
            bridge = null;
        } catch (Exception ignored) {
        }
        try {
            if (web != null) {
                if (web.getParent() != null) ((ViewGroup) web.getParent()).removeView(web);
                web.destroy();
                web = null;
            }
        } catch (Exception ignored) {
        }
        super.onDestroy();
    }
}
