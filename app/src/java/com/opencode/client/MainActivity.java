package com.opencode.client;

import android.app.Activity;
import android.graphics.Color;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.Locale;

/**
 * Phase 2: session list + create. No external deps.
 */
public class MainActivity extends Activity {

    static final String BASE_URL = "http://127.0.0.1:4097";
    private static final String SERVER_USER = "opencode";
    // 密码不写死在源码里（本仓库公开）。优先读 PASSWORD_FILE 第一行；读不到用占位符，
    // 你也可以把下面这行直接改成自己的密码（但别把改后的版本推上来）。
    private static final String PASSWORD_FILE =
            "/sdcard/Download/opencode/server_password.txt";
    private static final String SERVER_PASSWORD = loadServerPassword();
    static final String SERVE_CMD =
            "termux-wake-lock; OPENCODE_SERVER_PASSWORD=" + SERVER_PASSWORD
                    + " opencode serve --hostname 127.0.0.1 --port 4097 --print-logs";
    private static final String INSTALL_ACTION = "com.opencode.client.INSTALL_RESULT";

    /** 读密码文件首行；不存在/为空/无权限一律回落占位符（0.21.6 起，公开仓库不带真实密码）。 */
    private static String loadServerPassword() {
        BufferedReader in = null;
        try {
            in = new BufferedReader(new InputStreamReader(
                    new FileInputStream(new File(PASSWORD_FILE)), StandardCharsets.UTF_8));
            String line = in.readLine();
            if (line != null) {
                line = line.trim();
                if (line.length() > 0) return line;
            }
        } catch (Throwable ignored) {
            // 文件缺失或读不到：走占位符
        } finally {
            if (in != null) {
                try { in.close(); } catch (Throwable ignored) { }
            }
        }
        return "YOUR_SERVER_PASSWORD";
    }

    /** V2 server needs HTTP Basic auth (loopback only, same trust as before). */
    static void auth(HttpURLConnection c) {
        String cred = SERVER_USER + ":" + SERVER_PASSWORD;
        String b64 = android.util.Base64.encodeToString(
                cred.getBytes(StandardCharsets.UTF_8), android.util.Base64.NO_WRAP);
        c.setRequestProperty("Authorization", "Basic " + b64);
        // 0.22.9：所有短请求都禁用 keep-alive 复用。
        // 根因（实测 OpenCode 2.1.4）：服务端约 6 秒空闲就静默关闭 keep-alive 连接
        // （原始 socket 探针：FIN @6.03s），但 Android 的 HttpURLConnection 连接池
        // 仍会把这条死连接拿给下一个请求，一直等到 8 秒读超时才失败；而
        // SocketTimeoutException 在「请求已发出」后不会被自动重试。于是只要两次
        // 操作间隔超过几秒，下一次请求就必"连不上"，重启 App 清空连接池才恢复。
        // 本机回环重新建连几乎零成本，直接让服务端回完就关，彻底绕开死连接复用。
        c.setRequestProperty("Connection", "close");
    }

    private static String apkPath() {
        return android.os.Environment.getExternalStorageDirectory()
                + "/opencode伪安卓版/app/OpenCodeClient.apk";
    }

    /** One-tap update: installs the APK sitting next to this project via PackageInstaller. */
    static void installUpdate(final Activity a) {
        final java.io.File apk = new java.io.File(apkPath());
        if (!apk.exists()) {
            Toast.makeText(a, "没找到安装包，请确认项目还在手机存储", Toast.LENGTH_LONG).show();
            return;
        }
        if (android.os.Build.VERSION.SDK_INT >= 30
                && !android.os.Environment.isExternalStorageManager()) {
            try {
                a.startActivity(new android.content.Intent(
                        android.provider.Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION));
            } catch (Exception e) {
                a.startActivity(new android.content.Intent(
                        android.provider.Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                        android.net.Uri.parse("package:" + a.getPackageName())));
            }
            Toast.makeText(a, "请打开“所有文件访问权限”，然后回来再点一次安装更新",
                    Toast.LENGTH_LONG).show();
            return;
        }
        if (android.os.Build.VERSION.SDK_INT >= 26
                && !a.getPackageManager().canRequestPackageInstalls()) {
            a.startActivity(new android.content.Intent(
                    android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    android.net.Uri.parse("package:" + a.getPackageName())));
            Toast.makeText(a, "请允许“安装未知应用”，然后回来再点一次安装更新",
                    Toast.LENGTH_LONG).show();
            return;
        }
        // install result comes back to MainActivity (singleTop + onNewIntent below)
        new Thread(() -> {
            try {
                android.content.pm.PackageInstaller pi = a.getPackageManager().getPackageInstaller();
                android.content.pm.PackageInstaller.SessionParams params =
                        new android.content.pm.PackageInstaller.SessionParams(
                                android.content.pm.PackageInstaller.SessionParams.MODE_FULL_INSTALL);
                int sid = pi.createSession(params);
                android.content.pm.PackageInstaller.Session session = pi.openSession(sid);
                try (java.io.OutputStream out = session.openWrite("apk", 0, apk.length());
                     java.io.InputStream in = new java.io.FileInputStream(apk)) {
                    byte[] buf = new byte[65536];
                    int n;
                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                    session.fsync(out);
                }
                android.content.Intent result = new android.content.Intent(a, MainActivity.class);
                result.setAction(INSTALL_ACTION);
                int flags = android.app.PendingIntent.FLAG_UPDATE_CURRENT;
                if (android.os.Build.VERSION.SDK_INT >= 31) {
                    flags |= android.app.PendingIntent.FLAG_MUTABLE;
                }
                android.app.PendingIntent pi2 = android.app.PendingIntent.getActivity(
                        a, 1001, result, flags);
                session.commit(pi2.getIntentSender());
                session.close();
                a.runOnUiThread(() -> Toast.makeText(a, "正在安装，看系统弹窗确认",
                        Toast.LENGTH_SHORT).show());
            } catch (Exception e) {
                a.runOnUiThread(() -> Toast.makeText(a, "安装失败：" + e.getMessage(),
                        Toast.LENGTH_LONG).show());
            }
        }).start();
    }

    @Override
    protected void onNewIntent(android.content.Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleInstallResult(intent);
    }

    private void handleInstallResult(android.content.Intent intent) {
        if (intent == null || !INSTALL_ACTION.equals(intent.getAction())) return;
        if (!intent.hasExtra(android.content.pm.PackageInstaller.EXTRA_STATUS)) return;
        int status = intent.getIntExtra(android.content.pm.PackageInstaller.EXTRA_STATUS, -1);
        if (status == android.content.pm.PackageInstaller.STATUS_PENDING_USER_ACTION) {
            // System asks the user to confirm: the confirm dialog NEVER shows
            // by itself, the app MUST start EXTRA_INTENT (0.11.5: this branch
            // was missing, so every install ended as "安装返回：null" with no
            // dialog — the button never worked once).
            android.content.Intent confirm =
                    intent.getParcelableExtra(android.content.Intent.EXTRA_INTENT);
            if (confirm != null) {
                try {
                    startActivity(confirm);
                    return;
                } catch (Exception e) {
                    Toast.makeText(this, "拉不起确认框：" + e.getMessage(),
                            Toast.LENGTH_LONG).show();
                    return;
                }
            }
            Toast.makeText(this, "系统要确认但没给确认框，请重试", Toast.LENGTH_LONG).show();
            return;
        }
        String msg = intent.getStringExtra(android.content.pm.PackageInstaller.EXTRA_STATUS_MESSAGE);
        Toast.makeText(this,
                status == android.content.pm.PackageInstaller.STATUS_SUCCESS
                        ? "安装成功" : "安装返回(" + status + ")：" + msg,
                Toast.LENGTH_LONG).show();
    }

    private TextView statusView;
    private ImageButton refreshBtn;   // 0.24.0：抽屉头部的刷新图标按钮
    private ImageButton newBtn;       // 0.24.0：顶栏新建会话图标按钮
    private TextView connStatus;      // 0.24.0：抽屉头部连接状态
    private LinearLayout connectPanel; // 0.24.4：断线卡片（直接复制启动指令）
    private TextView connectErr;       // 0.24.4：断线卡片里的错误原因
    private LinearLayout drawerCondBox; // 0.24.4：抽屉条件区（停桥/崩溃日志）
    private LinearLayout drawerStopRow; // 0.24.4：桥运行中才显示
    private LinearLayout drawerCrashRow; // 0.24.4：有崩溃日志才显示
    private boolean connFailed = false; // 0.24.4：当前是否未连上服务器
    private TextView themeValue;      // 0.24.0：抽屉主题行右侧当前档位
    private EditText searchBox;
    private LinearLayout searchWrap;  // 0.24.0：可收起的圆角搜索条
    private ImageButton searchClearBtn;
    private LinearLayout emptyView;   // 0.24.0：空列表占位
    private TextView emptyTitle;
    private TextView emptySub;
    private FrameLayout drawerOverlay; // 0.24.0：左侧抽屉（遮罩 + 面板）
    private LinearLayout drawerPanel;
    private boolean drawerOpen = false;
    private boolean hasLoadedOnce = false;
    private int themeGen;
    private ListView listView;
    private SessionAdapter adapter;
    // 0.23.0：结构化会话行（标题 / 次级信息分层），allRows 为全量，shownRows 为搜索过滤后
    private final ArrayList<SessionRow> allRows = new ArrayList<>();
    private final ArrayList<SessionRow> shownRows = new ArrayList<>();
    private String searchQuery = "";
    // 跑完叫你（功能2）：在等结果的会话 + 刚完成的绿勾 + 15秒轮询
    private final android.os.Handler doneHandler = new android.os.Handler(android.os.Looper.getMainLooper());
    private Runnable doneTask = null;
    private boolean listVisible = false;
    // 0.22.10：列表加载失败自动重试（Termux 暂时被冻结时不用手动刷新/重启）
    private int sessionsRetry = 0;
    private Runnable sessionsRetryTask = null;

    /** SharedPreferences：await_<sid>=标题（在等结果），done_<sid>=1（刚完成待看）。 */
    private static android.content.SharedPreferences prefs(android.content.Context ctx) {
        return ctx.getSharedPreferences("opencode_done", MODE_PRIVATE);
    }

    static void markAwaiting(android.content.Context ctx, String sid, String title) {
        if (sid == null || sid.isEmpty()) return;
        prefs(ctx).edit().putString("await_" + sid, title != null ? title : sid).apply();
        WatchService.ensureStarted(ctx); // 0.22.6：前台时刻起兜底服务（后台起 FGS 是被禁的，这里必在前台）
    }

    static void clearAwaiting(android.content.Context ctx, String sid) {
        if (sid == null || sid.isEmpty()) return;
        prefs(ctx).edit().remove("await_" + sid).apply();
    }

    static java.util.Map<String, String> awaitingMap(android.content.Context ctx) {
        java.util.Map<String, String> out = new java.util.HashMap<>();
        for (java.util.Map.Entry<String, ?> e : prefs(ctx).getAll().entrySet()) {
            if (e.getKey().startsWith("await_") && e.getValue() instanceof String) {
                out.put(e.getKey().substring(6), (String) e.getValue());
            }
        }
        return out;
    }

    static void markJustDone(android.content.Context ctx, String sid) {
        if (sid == null || sid.isEmpty()) return;
        prefs(ctx).edit().putString("done_" + sid, "1").apply();
    }

    static boolean isJustDone(android.content.Context ctx, String sid) {
        return prefs(ctx).contains("done_" + sid);
    }

    static void clearJustDone(android.content.Context ctx, String sid) {
        prefs(ctx).edit().remove("done_" + sid).apply();
    }

    // 0.22.6 双通知防重：列表页轮询（checkDoneOnce）与 WatchService 轮询都会发现
    // 「await 消失」，谁先 claim 谁出通知；进程死后集合丢失，但 await_ 已被清，
    // 再时对账靠 awaitingMap 非空判断，不会二次通知。
    private static final java.util.Set<String> CLAIMED =
            java.util.Collections.synchronizedSet(new java.util.HashSet<String>());

    static boolean claimDone(String sid) {
        return CLAIMED.add(sid);
    }

    /** 系统通知：点之回到该会话聊天页。无通知权限时系统直接丢弃，不崩。 */
    static void notifyDone(android.content.Context ctx, String sid, String title) {
        try {
            String name = "跑完提醒";
            android.app.NotificationManager nm =
                    (android.app.NotificationManager) ctx.getSystemService(NOTIFICATION_SERVICE);
            if (android.os.Build.VERSION.SDK_INT >= 26) {
                android.app.NotificationChannel ch = new android.app.NotificationChannel(
                        "done", name, android.app.NotificationManager.IMPORTANCE_DEFAULT);
                nm.createNotificationChannel(ch);
            }
            android.content.Intent it = new android.content.Intent(ctx, ChatActivity.class);
            it.putExtra("sessionID", sid);
            it.putExtra("title", title != null ? title : sid);
            int flags = android.app.PendingIntent.FLAG_UPDATE_CURRENT;
            if (android.os.Build.VERSION.SDK_INT >= 31) flags |= android.app.PendingIntent.FLAG_IMMUTABLE;
            android.app.PendingIntent pi = android.app.PendingIntent.getActivity(
                    ctx, sid.hashCode(), it, flags);
            android.app.Notification.Builder b =
                    android.os.Build.VERSION.SDK_INT >= 26
                            ? new android.app.Notification.Builder(ctx, "done")
                            : new android.app.Notification.Builder(ctx);
            b.setContentTitle("AI 跑完了")
                    .setContentText(title != null ? title : sid)
                    .setSmallIcon(android.R.drawable.ic_dialog_info)
                    .setContentIntent(pi)
                    .setAutoCancel(true);
            try {
                b.setDefaults(android.app.Notification.DEFAULT_ALL);
            } catch (Exception ignored) {
            }
            nm.notify(sid.hashCode(), b.build());
        } catch (Exception ignored) {
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        CrashLogger.install(this); // 进程级崩溃日志（0.21.0）：闪退写 /sdcard/Download/opencode/crash-*.txt
        Palette.init(this);        // 0.22.0 深色模式：先定主题再建视图
        Palette.apply(this);
        themeGen = Palette.gen();

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Palette.canvas());
        Edge.apply(root);

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        root.addView(content, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        // ---------- 0.24.0 顶栏：☰ + 会话标题 + 搜索 / 新建（52dp + hairline） ----------
        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setPadding(dp(4), 0, dp(4), 0);
        content.addView(topBar, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(52)));

        ImageButton menuBtn = Ui.iconButton(this, R.drawable.ic_menu,
                Palette.text(), "打开菜单", 44, 22);
        menuBtn.setOnClickListener(v -> openDrawer());
        topBar.addView(menuBtn, new LinearLayout.LayoutParams(dp(44), dp(44)));

        TextView title = new TextView(this);
        title.setText("会话");
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        title.setTextColor(Palette.text());
        title.setTypeface(Ui.medium());
        title.setSingleLine(true);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        tLp.leftMargin = dp(4);
        topBar.addView(title, tLp);

        ImageButton searchToggle = Ui.iconButton(this, R.drawable.ic_search,
                Palette.textWeak(), "搜索会话", 44, 21);
        searchToggle.setOnClickListener(v -> toggleSearch());
        topBar.addView(searchToggle, new LinearLayout.LayoutParams(dp(44), dp(44)));

        newBtn = Ui.iconButton(this, R.drawable.ic_plus,
                Palette.text(), "新建会话", 44, 22);
        newBtn.setOnClickListener(v -> createSession());
        topBar.addView(newBtn, new LinearLayout.LayoutParams(dp(44), dp(44)));

        View topLine = new View(this);
        topLine.setBackgroundColor(Palette.border());
        content.addView(topLine, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Ui.hairline()));

        // ---------- 搜索条（点顶栏放大镜展开，默认收起） ----------
        searchWrap = new LinearLayout(this);
        searchWrap.setOrientation(LinearLayout.HORIZONTAL);
        searchWrap.setGravity(Gravity.CENTER_VERTICAL);
        searchWrap.setBackground(Ui.roundStroke(Palette.canvasWeak(), Palette.border(), Ui.dpf(this, 22)));
        searchWrap.setPadding(dp(12), 0, dp(4), 0);
        searchWrap.setMinimumHeight(dp(44));
        searchWrap.setVisibility(View.GONE);
        LinearLayout.LayoutParams swLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        swLp.leftMargin = dp(12);
        swLp.rightMargin = dp(12);
        swLp.topMargin = dp(8);
        content.addView(searchWrap, swLp);

        ImageView sIcon = new ImageView(this);
        sIcon.setImageDrawable(Ui.tinted(this, R.drawable.ic_search, Palette.textTertiary()));
        searchWrap.addView(sIcon, new LinearLayout.LayoutParams(dp(18), dp(18)));

        searchBox = new EditText(this);
        searchBox.setHint("搜索会话标题 / 模型");
        searchBox.setSingleLine(true);
        searchBox.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        searchBox.setTextColor(Palette.text());
        searchBox.setHintTextColor(Palette.textTertiary());
        searchBox.setBackground(null);
        searchBox.setPadding(dp(8), dp(10), dp(4), dp(10));
        searchWrap.addView(searchBox, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        searchBox.addTextChangedListener(new SearchWatcher(this));

        searchClearBtn = Ui.iconButton(this, R.drawable.ic_close,
                Palette.textTertiary(), "清空搜索", 36, 16);
        searchClearBtn.setVisibility(View.GONE);
        searchClearBtn.setOnClickListener(v -> searchBox.setText(""));
        searchWrap.addView(searchClearBtn, new LinearLayout.LayoutParams(dp(36), dp(36)));

        statusView = new TextView(this);
        statusView.setText("正在连接服务器…");
        statusView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        statusView.setTextColor(Palette.textTertiary());
        statusView.setPadding(dp(16), dp(6), dp(16), dp(2));
        content.addView(statusView);

        // ---------- 会话列表（扁平行 + 底部分隔 hairline） ----------
        FrameLayout listFrame = new FrameLayout(this);
        LinearLayout.LayoutParams lfLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f);
        content.addView(listFrame, lfLp);

        listView = new ListView(this);
        listView.setDivider(null);
        listView.setDividerHeight(0);
        listView.setClipToPadding(false);
        listView.setPadding(0, dp(2), 0, dp(12));
        listView.setSelector(Ui.rippleBorderless(Palette.highlight()));
        listView.setDrawSelectorOnTop(false);
        listFrame.addView(listView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        emptyView = new LinearLayout(this);
        emptyView.setOrientation(LinearLayout.VERTICAL);
        emptyView.setGravity(Gravity.CENTER);
        emptyView.setPadding(dp(32), dp(32), dp(32), dp(32));
        emptyView.setVisibility(View.GONE);
        emptyTitle = new TextView(this);
        emptyTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        emptyTitle.setTextColor(Palette.text());
        emptyTitle.setTypeface(Ui.medium());
        emptyTitle.setGravity(Gravity.CENTER);
        emptyView.addView(emptyTitle);
        emptySub = new TextView(this);
        emptySub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        emptySub.setTextColor(Palette.textWeak());
        emptySub.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams esLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        esLp.topMargin = dp(6);
        emptyView.addView(emptySub, esLp);
        listFrame.addView(emptyView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        // ---------- 0.24.4 断线卡片：连不上时直接给「复制启动指令」，连上自动消失 ----------
        connectPanel = new LinearLayout(this);
        connectPanel.setOrientation(LinearLayout.VERTICAL);
        connectPanel.setGravity(Gravity.CENTER);
        connectPanel.setPadding(dp(16), dp(16), dp(16), dp(16));
        connectPanel.setBackgroundColor(Palette.canvas());
        connectPanel.setVisibility(View.GONE);
        listFrame.addView(connectPanel, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        LinearLayout connCard = new LinearLayout(this);
        connCard.setOrientation(LinearLayout.VERTICAL);
        connCard.setBackground(Ui.roundStroke(Palette.canvasWeak(), Palette.border(), Ui.dpf(this, 16)));
        connCard.setPadding(dp(18), dp(18), dp(18), dp(18));
        FrameLayout.LayoutParams connCardLp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT);
        connCardLp.gravity = Gravity.CENTER;
        connectPanel.addView(connCard, connCardLp);

        TextView connTitle = new TextView(this);
        connTitle.setText("连不上 OpenCode 服务器");
        connTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        connTitle.setTextColor(Palette.text());
        connTitle.setTypeface(Ui.medium());
        connTitle.setGravity(Gravity.CENTER);
        connCard.addView(connTitle);

        connectErr = new TextView(this);
        connectErr.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        connectErr.setTextColor(Palette.textWeak());
        connectErr.setGravity(Gravity.CENTER);
        connectErr.setMaxLines(3);
        connectErr.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams ceLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        ceLp.topMargin = dp(6);
        connCard.addView(connectErr, ceLp);

        Button connCopyBtn = Ui.pillButton(this, "复制启动指令", Ui.BTN_PRIMARY);
        LinearLayout.LayoutParams ccLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(46));
        ccLp.topMargin = dp(14);
        connCard.addView(connCopyBtn, ccLp);
        connCopyBtn.setOnClickListener(v -> copyStartCommand(this));

        TextView connHint = new TextView(this);
        connHint.setText("复制后去 Termux 粘贴回车。\nApp 每 3 秒自动重试，连上后直接显示会话列表。");
        connHint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        connHint.setTextColor(Palette.textTertiary());
        connHint.setGravity(Gravity.CENTER);
        connHint.setLineSpacing(dp(2), 1f);
        LinearLayout.LayoutParams chLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        chLp.topMargin = dp(10);
        connCard.addView(connHint, chLp);

        adapter = new SessionAdapter(this);
        listView.setAdapter(adapter);
        listView.setOnItemClickListener((parent, view, position, id) -> {
            if (position < 0 || position >= shownRows.size()) return;
            SessionRow r = shownRows.get(position);
            clearJustDone(this, r.id); // 点进去看了，绿勾清掉；等结果标记由聊天页按 active 对账
            if (r.state == SessionRow.STATE_DONE) r.state = SessionRow.STATE_NONE;
            adapter.notifyDataSetChanged();
            android.content.Intent it = new android.content.Intent(this, ChatActivity.class);
            it.putExtra("sessionID", r.id);
            it.putExtra("title", r.title);
            startActivity(it);
        });
        listView.setOnItemLongClickListener((parent, view, position, id) -> {
            showSessionMenu(position);
            return true;
        });

        // ---------- 0.24.0 左侧抽屉（遮罩 + 圆角面板） ----------
        drawerOverlay = new FrameLayout(this);
        drawerOverlay.setVisibility(View.GONE);
        root.addView(drawerOverlay, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        View scrim = new View(this);
        scrim.setBackgroundColor(Palette.scrim());
        scrim.setOnClickListener(v -> closeDrawer());
        drawerOverlay.addView(scrim, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        int drawerW = Math.min(dp(320), (int) (getResources().getDisplayMetrics().widthPixels * 0.84f));
        drawerPanel = new LinearLayout(this);
        drawerPanel.setOrientation(LinearLayout.VERTICAL);
        drawerPanel.setPadding(dp(12), dp(12), dp(12), dp(10));
        android.graphics.drawable.GradientDrawable pbg = new android.graphics.drawable.GradientDrawable();
        pbg.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        pbg.setColor(Palette.canvasWeak());
        float pr = Ui.dpf(this, 18);
        pbg.setCornerRadii(new float[]{0, 0, pr, pr, pr, pr, 0, 0});
        drawerPanel.setBackground(pbg);
        drawerPanel.setElevation(dp(12));
        FrameLayout.LayoutParams dpLp = new FrameLayout.LayoutParams(
                drawerW, FrameLayout.LayoutParams.MATCH_PARENT);
        dpLp.gravity = Gravity.START;
        drawerOverlay.addView(drawerPanel, dpLp);

        LinearLayout drawerHead = new LinearLayout(this);
        drawerHead.setOrientation(LinearLayout.HORIZONTAL);
        drawerHead.setGravity(Gravity.CENTER_VERTICAL);
        drawerHead.setPadding(dp(6), dp(2), dp(0), dp(2));
        drawerPanel.addView(drawerHead, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        TextView appName = new TextView(this);
        appName.setText("OpenCode");
        appName.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        appName.setTextColor(Palette.text());
        appName.setTypeface(Ui.medium());
        drawerHead.addView(appName, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        refreshBtn = Ui.iconButton(this, R.drawable.ic_refresh,
                Palette.textWeak(), "刷新会话列表", 44, 20);
        refreshBtn.setOnClickListener(v -> loadSessions());
        drawerHead.addView(refreshBtn, new LinearLayout.LayoutParams(dp(44), dp(44)));

        connStatus = new TextView(this);
        connStatus.setText("正在连接 127.0.0.1:4097…");
        connStatus.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        connStatus.setTextColor(Palette.textTertiary());
        connStatus.setPadding(dp(6), 0, dp(6), dp(8));
        drawerPanel.addView(connStatus);

        View dLine1 = new View(this);
        dLine1.setBackgroundColor(Palette.border());
        LinearLayout.LayoutParams dl1 = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Ui.hairline());
        dl1.leftMargin = dp(6);
        dl1.rightMargin = dp(6);
        drawerPanel.addView(dLine1, dl1);

        ScrollView drawerScroll = new ScrollView(this);
        drawerScroll.setVerticalScrollBarEnabled(false);
        LinearLayout.LayoutParams dsLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f);
        dsLp.topMargin = dp(6);
        drawerPanel.addView(drawerScroll, dsLp);

        LinearLayout drawerMenu = new LinearLayout(this);
        drawerMenu.setOrientation(LinearLayout.VERTICAL);
        drawerScroll.addView(drawerMenu);

        TextView lNew = plainLabel("新建会话");
        drawerMenu.addView(drawerRow(lNew, R.drawable.ic_plus, v -> {
            closeDrawer();
            createSession();
        }));
        TextView lSearch = plainLabel("搜索会话");
        drawerMenu.addView(drawerRow(lSearch, R.drawable.ic_search, v -> {
            closeDrawer();
            showSearch(true);
        }));

        drawerMenu.addView(drawerDivider());

        // 0.25.0：模型供应商管理入口（统一管理内置/自定义供应商，空间更大放抽屉）
        TextView lProviders = plainLabel("模型供应商");
        drawerMenu.addView(drawerRow(lProviders, R.drawable.ic_provider, v -> {
            closeDrawer();
            startActivity(new android.content.Intent(this, ProvidersActivity.class));
        }));
        TextView lSettings = plainLabel("设置");
        drawerMenu.addView(drawerRow(lSettings, R.drawable.ic_settings, v -> {
            closeDrawer();
            startActivity(new android.content.Intent(this, SettingsActivity.class));
        }));
        TextView lBrowser = plainLabel("浏览器");
        drawerMenu.addView(drawerRow(lBrowser, R.drawable.ic_globe, v -> {
            closeDrawer();
            startActivity(new android.content.Intent(this, BrowserActivity.class));
        }));
        TextView lUpdate = plainLabel("安装更新");
        drawerMenu.addView(drawerRow(lUpdate, R.drawable.ic_arrow_down, v -> {
            closeDrawer();
            installUpdate(this);
        }));

        drawerMenu.addView(drawerDivider());

        TextView lTheme = plainLabel("主题");
        LinearLayout themeRow = drawerRow(lTheme, R.drawable.ic_theme, v -> {
            Palette.cycle(this);
            Toast.makeText(this, "配色：" + Palette.currentLabel(), Toast.LENGTH_SHORT).show();
            recreate();
        });
        themeValue = new TextView(this);
        themeValue.setText(Palette.currentLabel());
        themeValue.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        themeValue.setTextColor(Palette.textTertiary());
        themeRow.addView(themeValue);
        drawerMenu.addView(themeRow);

        // 0.24.4：条件行（桥运行中才显示「停桥」、有崩溃日志才显示「查看崩溃日志」）
        drawerCondBox = new LinearLayout(this);
        drawerCondBox.setOrientation(LinearLayout.VERTICAL);
        drawerCondBox.setVisibility(View.GONE);
        drawerMenu.addView(drawerCondBox);
        drawerCondBox.addView(drawerDivider());
        TextView lStop = plainLabel("停桥（读桥运行中）");
        drawerStopRow = drawerRow(lStop, R.drawable.ic_stop, v -> {
            BrowserActivity.stopLive();
            refreshDrawerStatus(connFailed);
            Toast.makeText(this, "桥已停", Toast.LENGTH_SHORT).show();
        });
        drawerCondBox.addView(drawerStopRow);
        TextView lCrashRow = plainLabel("查看崩溃日志");
        drawerCrashRow = drawerRow(lCrashRow, R.drawable.ic_bug, v -> {
            closeDrawer();
            showCrashLog(this);
        });
        drawerCondBox.addView(drawerCrashRow);

        View dLine2 = new View(this);
        dLine2.setBackgroundColor(Palette.border());
        LinearLayout.LayoutParams dl2 = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Ui.hairline());
        dl2.leftMargin = dp(6);
        dl2.rightMargin = dp(6);
        drawerPanel.addView(dLine2, dl2);

        TextView verTv = new TextView(this);
        verTv.setText("v" + appVersionName(this) + " · 127.0.0.1:4097");
        verTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        verTv.setTextColor(Palette.textTertiary());
        verTv.setPadding(dp(8), dp(10), dp(8), dp(2));
        drawerPanel.addView(verTv);

        setContentView(root);
        loadSessions();
        handleInstallResult(getIntent());
        // Android 13+ 发通知要运行时权限：没给则通知被静默丢弃，列表绿勾不受影响
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            try {
                if (checkSelfPermission("android.permission.POST_NOTIFICATIONS")
                        != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                    requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 9001);
                }
            } catch (Exception ignored) {
            }
        }
    }

    @Override
    public void onBackPressed() {
        if (drawerOpen) {
            closeDrawer();
            return;
        }
        super.onBackPressed();
    }

    /** 0.24.0：抽屉打开（遮罩淡入 + 面板滑入）。 */
    private void openDrawer() {
        if (drawerOverlay == null || drawerOpen) return;
        refreshDrawerStatus(connFailed); // 0.24.4：每次开抽屉按最新状态显隐停桥/崩溃日志行
        drawerOpen = true;
        drawerOverlay.setVisibility(View.VISIBLE);
        int w = drawerPanel.getWidth() > 0 ? drawerPanel.getWidth() : Math.min(dp(320),
                (int) (getResources().getDisplayMetrics().widthPixels * 0.84f));
        drawerPanel.setTranslationX(-w);
        drawerPanel.animate().translationX(0f).setDuration(180).start();
        View scrim = drawerOverlay.getChildAt(0);
        if (scrim != null) {
            scrim.setAlpha(0f);
            scrim.animate().alpha(1f).setDuration(180).start();
        }
    }

    /** 0.24.0：抽屉关闭（面板滑出 + 遮罩淡出后隐藏）。 */
    private void closeDrawer() {
        if (drawerOverlay == null || !drawerOpen) return;
        drawerOpen = false;
        int w = drawerPanel.getWidth() > 0 ? drawerPanel.getWidth() : dp(320);
        drawerPanel.animate().translationX(-w).setDuration(160).start();
        View scrim = drawerOverlay.getChildAt(0);
        if (scrim != null) {
            scrim.animate().alpha(0f).setDuration(160).start();
        }
        drawerOverlay.postDelayed(() -> {
            if (!drawerOpen && drawerOverlay != null) drawerOverlay.setVisibility(View.GONE);
        }, 180);
    }

    /** 抽屉里的纯文字标签（字号/颜色由 drawerRow 统一设置）。 */
    private TextView plainLabel(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        return tv;
    }

    /** 抽屉菜单行：22dp 图标 + 15sp 标签（weight=1，方便右侧再挂小字）+ 圆角水波。 */
    private LinearLayout drawerRow(TextView label, int iconRes, View.OnClickListener click) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(48));
        row.setPadding(dp(12), 0, dp(12), 0);
        row.setBackground(Ui.ripple(Palette.canvasWeak(), Ui.dpf(this, 12), Palette.highlight()));
        ImageView ic = new ImageView(this);
        ic.setImageDrawable(Ui.tinted(this, iconRes, Palette.textWeak()));
        LinearLayout.LayoutParams icLp = new LinearLayout.LayoutParams(dp(22), dp(22));
        icLp.rightMargin = dp(14);
        row.addView(ic, icLp);
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        label.setTextColor(Palette.text());
        row.addView(label, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        row.setOnClickListener(click);
        return row;
    }

    private View drawerDivider() {
        View line = new View(this);
        line.setBackgroundColor(Palette.border());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Ui.hairline());
        lp.leftMargin = dp(12);
        lp.rightMargin = dp(12);
        lp.topMargin = dp(6);
        lp.bottomMargin = dp(6);
        line.setLayoutParams(lp);
        return line;
    }

    private void toggleSearch() {
        boolean showing = searchWrap != null && searchWrap.getVisibility() == View.VISIBLE;
        showSearch(!showing);
    }

    /** 展开/收起搜索条；收起时清空关键词并恢复完整列表。 */
    private void showSearch(boolean show) {
        if (searchWrap == null) return;
        searchWrap.setVisibility(show ? View.VISIBLE : View.GONE);
        if (show) {
            searchBox.requestFocus();
            try {
                android.view.inputmethod.InputMethodManager imm =
                        (android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
                if (imm != null) imm.showSoftInput(searchBox,
                        android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT);
            } catch (Exception ignored) {
            }
        } else {
            if (searchBox != null) searchBox.setText("");
            searchBox.clearFocus();
            try {
                android.view.inputmethod.InputMethodManager imm =
                        (android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
                if (imm != null) imm.hideSoftInputFromWindow(searchBox.getWindowToken(), 0);
            } catch (Exception ignored) {
            }
        }
    }

    /** 0.24.0：搜索框清空按钮随输入显隐。 */
    private void updateSearchClear(CharSequence s) {
        if (searchClearBtn == null) return;
        boolean has = s != null && s.length() > 0;
        searchClearBtn.setVisibility(has ? View.VISIBLE : View.GONE);
    }

    /** 0.24.0：空列表/无匹配占位（首次加载完成前不显示）。 */
    private void updateEmptyState() {
        if (emptyView == null) return;
        if (connFailed) {
            emptyView.setVisibility(View.GONE);
            return;
        }
        if (!hasLoadedOnce) {
            emptyView.setVisibility(View.GONE);
            return;
        }
        if (allRows.isEmpty()) {
            emptyView.setVisibility(View.VISIBLE);
            emptyTitle.setText("还没有会话");
            emptySub.setText("点右上角 ＋ 新建一个会话");
        } else if (shownRows.isEmpty()) {
            emptyView.setVisibility(View.VISIBLE);
            emptyTitle.setText("没有匹配的会话");
            emptySub.setText("换个关键词试试");
        } else {
            emptyView.setVisibility(View.GONE);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (themeGen != Palette.gen()) {
            // 0.24.0：设置页/抽屉改了主题，整页重建避免半深半浅
            recreate();
            return;
        }
        listVisible = true;
        refreshDrawerStatus(connFailed);
        loadSessions(); // 回来即重拉，刚完成的绿勾第一时间可见
        WatchService.ensureStarted(this); // 0.22.6：还有在等项但兜底服务没在跑（进程被杀过）就补起
        startDoneWatch();
    }

    @Override
    protected void onPause() {
        listVisible = false;
        stopDoneWatch();
        if (sessionsRetryTask != null) {
            try { doneHandler.removeCallbacks(sessionsRetryTask); } catch (Exception ignored) { }
            sessionsRetryTask = null;
        }
        super.onPause();
    }

    /** 列表页 visible 时每 15 秒对一次账：在等但已不在 active 表 = 跑完了。 */
    private void startDoneWatch() {
        stopDoneWatch();
        doneTask = () -> checkDoneOnce();
        doneHandler.postDelayed(doneTask, 15000);
        checkDoneOnce(); // 回来立刻查一次，不用等 15 秒
    }

    private void stopDoneWatch() {
        if (doneTask != null) {
            try {
                doneHandler.removeCallbacks(doneTask);
            } catch (Exception ignored) {
            }
            doneTask = null;
        }
    }

    private void checkDoneOnce() {
        doneTask = null;
        new Thread(() -> {
            try {
                java.util.Map<String, String> awaiting = awaitingMap(this);
                if (awaiting.isEmpty()) return;
                URL url = new URL(BASE_URL + "/api/session/active");
                HttpURLConnection c = (HttpURLConnection) url.openConnection();
                auth(c);
                c.setConnectTimeout(5000);
                c.setReadTimeout(8000);
                c.setRequestMethod("GET");
                if (c.getResponseCode() != 200) return;
                JSONObject data = new JSONObject(readAll(c.getInputStream())).optJSONObject("data");
                final java.util.ArrayList<String> finished = new java.util.ArrayList<>();
                for (String sid : awaiting.keySet()) {
                    if (data == null || !data.has(sid)) finished.add(sid);
                }
                if (finished.isEmpty()) return;
                runOnUiThread(() -> {
                    for (String sid : finished) {
                        if (!claimDone(sid)) continue; // 0.22.6：可能与 WatchService 重复发现
                        String t = awaiting.get(sid);
                        clearAwaiting(this, sid);
                        markJustDone(this, sid);
                        notifyDone(this, sid, t);
                    }
                    loadSessions(); // 刷新绿勾
                    Toast.makeText(this, "有 " + finished.size() + " 个会话跑完了", Toast.LENGTH_SHORT).show();
                });
            } catch (Exception ignored) {
            } finally {
                if (doneTask == null && listVisible) {
                    doneTask = () -> checkDoneOnce();
                    try {
                        doneHandler.postDelayed(doneTask, 15000);
                    } catch (Exception ignored) {
                    }
                }
            }
        }).start();
    }

    /** 0.24.4：抽屉连接状态 + 条件行（桥运行中显示停桥 / 有崩溃日志显示查看）。 */
    private void refreshDrawerStatus(boolean failed) {
        boolean hasCrash = false;
        boolean bridge = false;
        try { hasCrash = CrashLogger.latest(this) != null; } catch (Exception ignored) { }
        try { bridge = BrowserActivity.liveOn(); } catch (Exception ignored) { }
        if (connStatus != null) {
            if (failed) {
                connStatus.setText("未连接 · 看首页「复制启动指令」");
                connStatus.setTextColor(Palette.error());
            } else {
                connStatus.setText("已连接 · 127.0.0.1:4097");
                connStatus.setTextColor(Palette.success());
            }
        }
        if (drawerStopRow != null) drawerStopRow.setVisibility(bridge ? View.VISIBLE : View.GONE);
        if (drawerCrashRow != null) drawerCrashRow.setVisibility(hasCrash ? View.VISIBLE : View.GONE);
        if (drawerCondBox != null) drawerCondBox.setVisibility((bridge || hasCrash) ? View.VISIBLE : View.GONE);
    }

    /** 0.24.4：断线卡片显示（遮住列表，直接给复制启动指令）。 */
    private void showConnectPanel(String err) {
        connFailed = true;
        if (connectErr != null) connectErr.setText(err == null ? "" : err);
        if (listView != null) listView.setVisibility(View.INVISIBLE);
        if (emptyView != null) emptyView.setVisibility(View.GONE);
        if (connectPanel != null) connectPanel.setVisibility(View.VISIBLE);
    }

    /** 0.24.4：连上后自动收起断线卡片，直接回到会话列表。 */
    private void hideConnectPanel() {
        connFailed = false;
        if (connectPanel != null) connectPanel.setVisibility(View.GONE);
        if (listView != null) listView.setVisibility(View.VISIBLE);
        if (statusView != null) statusView.setTextColor(Palette.textTertiary());
    }

    /** 0.24.4：复制启动指令（首页断线卡片与设置页共用；旧「连接/诊断」弹窗已去掉）。 */
    static void copyStartCommand(Activity a) {
        try {
            android.content.ClipboardManager cm =
                    (android.content.ClipboardManager) a.getSystemService(a.CLIPBOARD_SERVICE);
            cm.setPrimaryClip(android.content.ClipData.newPlainText("opencode", SERVE_CMD));
            Toast.makeText(a, "已复制，去 Termux 粘贴回车就行", Toast.LENGTH_LONG).show();
        } catch (Exception e) {
            Toast.makeText(a, "复制失败：" + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    private void onSearchChanged(String q) {
        String nq = q == null ? "" : q;
        if (nq.equals(searchQuery)) return;
        searchQuery = nq;
        applyFilter();
        updateListStatus();
    }

    /**
     * 0.23.0：按搜索关键字过滤会话（标题 / 模型 / 时间任一段包含即命中，不区分大小写）。
     * 数据都来自已拉到的 /api/session，纯本地过滤，不额外发请求。
     */
    private void applyFilter() {
        shownRows.clear();
        String q = searchQuery.trim().toLowerCase(Locale.ROOT);
        for (SessionRow r : allRows) {
            if (q.isEmpty() || (r.searchText != null && r.searchText.contains(q))) {
                shownRows.add(r);
            }
        }
        if (adapter != null) adapter.notifyDataSetChanged();
    }

    private void updateListStatus() {
        if (statusView == null) return;
        if (!searchQuery.trim().isEmpty()) {
            statusView.setText("筛选出 " + shownRows.size() + " / " + allRows.size() + " 个会话");
        } else {
            statusView.setText("共 " + allRows.size() + " 个会话");
        }
        updateEmptyState();
    }

    private void showSessionMenu(int position) {
        if (position < 0 || position >= shownRows.size()) return;
        SessionRow r = shownRows.get(position);
        String sid = r.id;
        String cur = r.title;
        String[] items = {"改名", "删除", "取消"};
        new android.app.AlertDialog.Builder(this)
                .setTitle(cur)
                .setItems(items, (d, which) -> {
                    if (which == 0) showRenameDialog(sid, cur);
                    else if (which == 1) showDeleteConfirm(sid, cur);
                })
                .show();
    }

    private void showRenameDialog(String sid, String cur) {
        final android.widget.EditText et = new android.widget.EditText(this);
        et.setText(cur);
        et.setSingleLine(true);
        new android.app.AlertDialog.Builder(this)
                .setTitle("改名")
                .setView(et)
                .setPositiveButton("确定", (d, w) -> renameSession(sid, et.getText().toString().trim()))
                .setNegativeButton("取消", null)
                .show();
    }

    private void renameSession(String sid, String name) {
        if (name.isEmpty()) {
            Toast.makeText(this, "名字不能为空", Toast.LENGTH_SHORT).show();
            return;
        }
        setBusy(true);
        statusView.setText("正在改名…");
        new Thread(() -> {
            try {
                URL url = new URL(BASE_URL + "/api/session/" + sid);
                HttpURLConnection c = (HttpURLConnection) url.openConnection();
                auth(c);
                c.setConnectTimeout(5000);
                c.setReadTimeout(8000);
                c.setRequestMethod("PATCH");
                c.setRequestProperty("Content-Type", "application/json");
                c.setDoOutput(true);
                JSONObject body = new JSONObject();
                body.put("title", name);
                byte[] out = body.toString().getBytes(StandardCharsets.UTF_8);
                OutputStream os = c.getOutputStream();
                os.write(out);
                os.flush();
                os.close();
                int rc = c.getResponseCode();
                if (rc != 200 && rc != 204) throw new Exception("HTTP " + rc);
                runOnUiThread(() -> {
                    Toast.makeText(this, "已改名", Toast.LENGTH_SHORT).show();
                    loadSessions();
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    statusView.setText("改名失败：" + e.getMessage());
                    setBusy(false);
                });
            }
        }).start();
    }

    private void showDeleteConfirm(String sid, String cur) {
        new android.app.AlertDialog.Builder(this)
                .setTitle("删除会话？")
                .setMessage(cur + "\n删除后聊天记录无法恢复。")
                .setPositiveButton("删除", (d, w) -> deleteSession(sid))
                .setNegativeButton("取消", null)
                .show();
    }

    private void deleteSession(String sid) {
        setBusy(true);
        statusView.setText("正在删除…");
        new Thread(() -> {
            try {
                URL url = new URL(BASE_URL + "/api/session/" + sid);
                HttpURLConnection c = (HttpURLConnection) url.openConnection();
                auth(c);
                c.setConnectTimeout(5000);
                c.setReadTimeout(8000);
                c.setRequestMethod("DELETE");
                int dcode = c.getResponseCode();
                if (dcode != 200 && dcode != 204) throw new Exception("HTTP " + dcode);
                runOnUiThread(() -> {
                    Toast.makeText(this, "已删除", Toast.LENGTH_SHORT).show();
                    loadSessions();
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    statusView.setText("删除失败：" + e.getMessage());
                    setBusy(false);
                });
            }
        }).start();
    }

    /** 0.21.10：读当前安装版本号，底部小字显示，便于确认「安装更新」是否真装上。 */
    static String appVersionName(android.content.Context ctx) {
        try {
            return ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "?";
        }
    }

    private int dp(int v) {
        return (int) TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }

    /** tokens compact: 9500 -> "9500", 46000 -> "4.6万". */
    static String formatTokens(long n) {
        if (n < 10000) return String.valueOf(n);
        double w = n / 10000.0;
        String s = String.format(Locale.US, "%.1f", w);
        if (s.endsWith(".0")) s = s.substring(0, s.length() - 2);
        return s + "万";
    }

    /** cost compact: 0 -> "$0", 0.0042 -> "$0.0042", 1.2 -> "$1.20". */
    static String formatCost(double c) {
        if (c == 0) return "$0";
        if (c < 0.01) return "$" + String.format(Locale.US, "%.4f", c);
        return "$" + String.format(Locale.US, "%.2f", c);
    }

    /** " · tokens 4.6万 · $0.12", empty when session has no usage yet. */
    static String sessionCostLine(JSONObject s) {
        double cost = s.optDouble("cost", 0);
        JSONObject t = s.optJSONObject("tokens");
        long total = 0;
        if (t != null) total = t.optLong("input", 0) + t.optLong("output", 0);
        if (total <= 0 && cost == 0) return "";
        return " · tokens " + formatTokens(total) + " · " + formatCost(cost);
    }

    private void setBusy(boolean busy) {
        refreshBtn.setEnabled(!busy);
        refreshBtn.setAlpha(busy ? 0.4f : 1f);
        newBtn.setEnabled(!busy);
        newBtn.setAlpha(busy ? 0.6f : 1f);
    }

    private void loadSessions() {
        setBusy(true);
        if (!connFailed) statusView.setText("正在加载会话…");
        new Thread(() -> {
            try {
                URL url = new URL(BASE_URL + "/api/session");
                HttpURLConnection c = (HttpURLConnection) url.openConnection();
                auth(c);
                c.setConnectTimeout(5000);
                c.setReadTimeout(8000);
                c.setRequestMethod("GET");
                int code = c.getResponseCode();
                if (code != 200) throw new Exception("HTTP " + code);
                String body = readAll(c.getInputStream());
                JSONArray arr = new JSONObject(body).getJSONArray("data");
                final ArrayList<SessionRow> rows = new ArrayList<>();
                SimpleDateFormat fmt = new SimpleDateFormat("MM-dd HH:mm", Locale.getDefault());
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject s = arr.getJSONObject(i);
                    SessionRow r = new SessionRow();
                    r.id = s.optString("id", "?");
                    r.title = s.optString("title", "(无标题)");
                    long updated = s.optJSONObject("time") != null
                            ? s.optJSONObject("time").optLong("updated", 0) : 0;
                    String when = updated > 0 ? fmt.format(new Date(updated)) : "";
                    String model = "";
                    JSONObject m = s.optJSONObject("model");
                    if (m != null) {
                        model = m.optString("id", "");
                        if (model.isEmpty()) {
                            String mp = m.optString("providerID", "");
                            String mm = m.optString("modelID", "");
                            if (!mm.isEmpty()) model = (mp.isEmpty() ? "" : mp + "/") + mm;
                        }
                    }
                    StringBuilder meta = new StringBuilder();
                    if (isJustDone(MainActivity.this, r.id)) {
                        r.state = SessionRow.STATE_DONE;
                        meta.append("✅ 刚完成");
                    } else if (prefs(MainActivity.this).contains("await_" + r.id)) {
                        r.state = SessionRow.STATE_AWAIT;
                        meta.append("⏳ 等结果");
                    }
                    if (!when.isEmpty()) {
                        if (meta.length() > 0) meta.append(" · ");
                        meta.append(when);
                    }
                    // 0.23.1：tokens/费用固定放第二行且优先展示——0.23.0 把模型放前面，
                    // 结果长模型名把 tokens 挤成「tokens 18…」看不见了；模型挪到第三行。
                    String extra = sessionCostLine(s); // " · tokens 4.6万 · $0.12" 或 ""
                    if (!extra.isEmpty()) {
                        if (meta.length() > 0) meta.append(" · ");
                        String costPart = extra.startsWith(" · ") ? extra.substring(3) : extra.trim();
                        meta.append(costPart);
                    }
                    r.meta = meta.toString();
                    r.modelInfo = model;
                    r.searchText = (r.title + " " + r.meta + " " + model).toLowerCase(Locale.ROOT);
                    rows.add(r);
                }
                runOnUiThread(() -> {
                    sessionsRetry = 0;
                    hasLoadedOnce = true;
                    hideConnectPanel(); // 0.24.4：连上即收起断线卡片，直接显示会话列表
                    allRows.clear();
                    allRows.addAll(rows);
                    applyFilter();
                    updateListStatus();
                    refreshDrawerStatus(false);
                    setBusy(false);
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    setBusy(false);
                    // 0.24.4：连不上时首页直接显示「复制启动指令」卡片；可见期间每 3 秒自动重试，
                    // 连上后卡片自动消失、直接进会话列表（不再限制 4 次、不再需要点连接/诊断）。
                    showConnectPanel("127.0.0.1:4097 · " + e.getMessage());
                    refreshDrawerStatus(true);
                    statusView.setTextColor(Palette.textTertiary());
                    statusView.setText("未连接 · 每 3 秒自动重试，连上后自动进入");
                    if (listVisible) {
                        sessionsRetry++;
                        if (sessionsRetryTask != null) doneHandler.removeCallbacks(sessionsRetryTask);
                        sessionsRetryTask = () -> {
                            sessionsRetryTask = null;
                            if (listVisible) loadSessions();
                        };
                        doneHandler.postDelayed(sessionsRetryTask, 3000);
                    }
                });
            }
        }).start();
    }

    private void createSession() {
        setBusy(true);
        statusView.setText("正在新建会话…");
        new Thread(() -> {
            try {
                URL url = new URL(BASE_URL + "/api/session");
                HttpURLConnection c = (HttpURLConnection) url.openConnection();
                auth(c);
                c.setConnectTimeout(5000);
                c.setReadTimeout(8000);
                c.setRequestMethod("POST");
                c.setRequestProperty("Content-Type", "application/json");
                c.setDoOutput(true);
                byte[] out = "{}".getBytes(StandardCharsets.UTF_8);
                OutputStream os = c.getOutputStream();
                os.write(out);
                os.flush();
                os.close();
                int code = c.getResponseCode();
                if (code != 200 && code != 201) throw new Exception("HTTP " + code);
                String resp = readAll(c.getInputStream());
                // New sessions default to opencode free so the app never depends on
                // the server default (currently openrouter free). Best effort: ignore switch failure.
                try {
                    JSONObject data = new JSONObject(resp).optJSONObject("data");
                    String nid = data != null ? data.optString("id", "") : "";
                    if (!nid.isEmpty()) switchSessionModel(nid);
                } catch (Exception ignored) {
                }
                runOnUiThread(() -> {
                    Toast.makeText(this, "新建成功", Toast.LENGTH_SHORT).show();
                    loadSessions();
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    statusView.setText("新建失败：" + e.getMessage());
                    setBusy(false);
                });
            }
        }).start();
    }

    /**
     * New sessions start on an opencode free model (keyless). The model name is
     * NOT hard-coded any more: the old fledge-alpha-free vanished from the server
     * list (2026-10, /api/model has no fledge), so the write was silently failing
     * and new sessions fell back to the server default (openrouter). Now pick a
     * providerID==opencode + all-zero-cost model from /api/model: prefer the old
     * fledge-alpha-free if it ever returns, else the first free one in server
     * order. Best effort.
     */
    private static void switchSessionModel(String sid) {
        try {
            URL mu = new URL(BASE_URL + "/api/model");
            HttpURLConnection mc = (HttpURLConnection) mu.openConnection();
            auth(mc);
            mc.setConnectTimeout(5000);
            mc.setReadTimeout(10000);
            mc.setRequestMethod("GET");
            if (mc.getResponseCode() != 200) return;
            JSONArray models = new JSONObject(readAll(mc.getInputStream())).optJSONArray("data");
            if (models == null) return;
            ArrayList<JSONObject> free = new ArrayList<>();
            for (int i = 0; i < models.length(); i++) {
                JSONObject m = models.optJSONObject(i);
                if (m == null) continue;
                if (!"opencode".equals(m.optString("providerID", ""))) continue;
                if (m.optString("modelID", "").isEmpty()) continue;
                if (!isFreeModel(m)) continue;
                free.add(m);
            }
            if (free.isEmpty()) return;
            // 优先沿用旧默认 fledge-alpha-free（若它回来了）；否则取 /api/model 返回顺序里第一个免费模型。
            JSONObject pick = null;
            for (JSONObject m : free) {
                if ("fledge-alpha-free".equals(m.optString("modelID", ""))) {
                    pick = m;
                    break;
                }
            }
            if (pick == null) pick = free.get(0);
            String pickMid = pick.optString("modelID", "");
            String pickId = pick.optString("id", pickMid);
            if (pickId.isEmpty()) return;

            URL url = new URL(BASE_URL + "/api/session/" + sid + "/model");
            HttpURLConnection c = (HttpURLConnection) url.openConnection();
            auth(c);
            c.setConnectTimeout(5000);
            c.setReadTimeout(8000);
            c.setRequestMethod("POST");
            c.setRequestProperty("Content-Type", "application/json");
            c.setDoOutput(true);
            JSONObject body = new JSONObject();
            JSONObject mr = new JSONObject();
            mr.put("providerID", "opencode");
            mr.put("id", pickId);
            body.put("model", mr);
            byte[] out = body.toString().getBytes(StandardCharsets.UTF_8);
            OutputStream os = c.getOutputStream();
            os.write(out);
            os.flush();
            os.close();
            c.getResponseCode();
            try {
                readAll(c.getInputStream());
            } catch (Exception ignored) {
            }
        } catch (Exception ignored) {
        }
    }

    /** Free = cost array present and every tier input==0 and output==0 (V2 Model.Info.cost). */
    private static boolean isFreeModel(JSONObject m) {
        JSONArray cost = m.optJSONArray("cost");
        if (cost == null || cost.length() == 0) return false;
        for (int i = 0; i < cost.length(); i++) {
            JSONObject t = cost.optJSONObject(i);
            if (t == null) return false;
            if (t.optDouble("input", 1) != 0) return false;
            if (t.optDouble("output", 1) != 0) return false;
        }
        return true;
    }

    /** 崩溃日志查看（0.21.0）：读最新一份，弹窗可选中/复制。I/O 放后台线程。 */
    static void showCrashLog(final Activity a) {
        new Thread(() -> {
            final java.io.File f = CrashLogger.latest(a);
            final String txt = CrashLogger.read(f);
            a.runOnUiThread(() -> {
                if (txt == null || txt.isEmpty()) {
                    Toast.makeText(a, "没有崩溃日志", Toast.LENGTH_SHORT).show();
                    return;
                }
                TextView tv = new TextView(a);
                String shown = txt.length() > 20000
                        ? txt.substring(0, 20000) + "\n…（已截断，完整见 " + f.getAbsolutePath() + "）"
                        : txt;
                tv.setText(shown);
                tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
                tv.setTextColor(Palette.bodyText());
                tv.setTextIsSelectable(true);
                android.widget.ScrollView sv = new android.widget.ScrollView(a);
                sv.setPadding(Ui.dp(a, 16), Ui.dp(a, 4), Ui.dp(a, 16), Ui.dp(a, 4));
                sv.addView(tv);
                new android.app.AlertDialog.Builder(a)
                        .setTitle("崩溃日志（最新）")
                        .setView(sv)
                        .setPositiveButton("关闭", null)
                        .setNeutralButton("复制全文", (d, w) -> copyToClipboard(a, txt))
                        .show();
            });
        }).start();
    }

    static void copyToClipboard(Activity a, String s) {
        try {
            android.content.ClipboardManager cm =
                    (android.content.ClipboardManager) a.getSystemService(a.CLIPBOARD_SERVICE);
            cm.setPrimaryClip(android.content.ClipData.newPlainText("opencode", s));
            Toast.makeText(a, "已复制", Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            Toast.makeText(a, "复制失败：" + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    private static String readAll(InputStream in) throws Exception {
        BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
        StringBuilder sb = new StringBuilder();
        String line;
        while ((line = r.readLine()) != null) sb.append(line);
        r.close();
        return sb.toString();
    }

    /**
     * 0.23.0：会话行数据（结构化，标题和次级信息分层显示，不再靠一个字符串拼换行）。
     * state：0 普通 / 1 刚完成（左侧绿条） / 2 在等结果（左侧蓝条）。
     */
    static class SessionRow {
        static final int STATE_NONE = 0;
        static final int STATE_DONE = 1;
        static final int STATE_AWAIT = 2;
        String id;
        String title;
        String meta;      // 状态 · 时间 · tokens · 费用（优先展示，最多两行）
        String modelInfo; // 模型名（第三行弱化）
        String searchText;
        int state = STATE_NONE;
    }

    private static int dpC(android.content.Context ctx, int v) {
        return (int) TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, v, ctx.getResources().getDisplayMetrics());
    }

    /** 0.24.0：会话扁平行（标题 15sp medium / 次级 12sp weak / 模型 11sp tertiary / 行尾 ⋯ 44dp）。static 守 D8 坑。 */
    static class RowView extends LinearLayout {
        private final TextView titleView;
        private final TextView metaView;
        private final TextView modelView;
        private final View dot;
        private final ImageButton moreBtn;

        RowView(android.content.Context ctx) {
            super(ctx);
            setOrientation(LinearLayout.VERTICAL);
            setMinimumHeight(dpC(ctx, 64));

            LinearLayout main = new LinearLayout(ctx);
            main.setOrientation(LinearLayout.HORIZONTAL);
            main.setGravity(Gravity.CENTER_VERTICAL);
            main.setPadding(dpC(ctx, 16), dpC(ctx, 10), dpC(ctx, 4), dpC(ctx, 10));
            addView(main, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

            dot = new View(ctx);
            LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(dpC(ctx, 8), dpC(ctx, 8));
            dLp.rightMargin = dpC(ctx, 10);
            main.addView(dot, dLp);

            LinearLayout col = new LinearLayout(ctx);
            col.setOrientation(LinearLayout.VERTICAL);
            main.addView(col, new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

            titleView = new TextView(ctx);
            titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
            titleView.setTypeface(Ui.medium());
            titleView.setSingleLine(true);
            titleView.setEllipsize(android.text.TextUtils.TruncateAt.END);
            col.addView(titleView, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

            metaView = new TextView(ctx);
            metaView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            metaView.setSingleLine(true);
            metaView.setEllipsize(android.text.TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams mLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            mLp.topMargin = dpC(ctx, 3);
            col.addView(metaView, mLp);

            modelView = new TextView(ctx);
            modelView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
            modelView.setSingleLine(true);
            modelView.setEllipsize(android.text.TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams mdLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            mdLp.topMargin = dpC(ctx, 2);
            col.addView(modelView, mdLp);

            moreBtn = Ui.iconButton(ctx, R.drawable.ic_more, Palette.textTertiary(),
                    "会话操作", 44, 20);
            // 0.24.1：ListView 行内可点击子控件必须非 focusable，否则 onTouchUp 的
            // child.hasExplicitFocusable() 为 true，整行 item click 被吞、点不进会话
            moreBtn.setFocusable(false);
            main.addView(moreBtn, new LinearLayout.LayoutParams(dpC(ctx, 44), dpC(ctx, 44)));

            View line = new View(ctx);
            line.setBackgroundColor(Palette.border());
            LinearLayout.LayoutParams lLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, Ui.hairline());
            lLp.leftMargin = dpC(ctx, 34);
            addView(line, lLp);
        }

        void bind(final MainActivity act, final int pos, SessionRow r) {
            titleView.setText(r.title);
            titleView.setTextColor(Palette.text());
            metaView.setText(r.meta);
            metaView.setTextColor(Palette.textWeak());
            if (r.modelInfo == null || r.modelInfo.isEmpty()) {
                modelView.setVisibility(GONE);
            } else {
                modelView.setVisibility(VISIBLE);
                modelView.setText(r.modelInfo);
                modelView.setTextColor(Palette.textTertiary());
            }
            if (r.state == SessionRow.STATE_NONE) {
                dot.setVisibility(INVISIBLE);
            } else {
                dot.setVisibility(VISIBLE);
                android.graphics.drawable.GradientDrawable dg =
                        new android.graphics.drawable.GradientDrawable();
                dg.setShape(android.graphics.drawable.GradientDrawable.OVAL);
                dg.setColor(r.state == SessionRow.STATE_DONE ? Palette.success() : Palette.link());
                dot.setBackground(dg);
            }
            moreBtn.setOnClickListener(v -> act.showSessionMenu(pos));
        }
    }

    /** 0.23.0：会话列表适配器（static 具名类，D8 坑见 DEVELOPER.md）。 */
    static class SessionAdapter extends android.widget.BaseAdapter {
        private final MainActivity act;
        private final java.util.List<SessionRow> rows;

        SessionAdapter(MainActivity a) {
            act = a;
            rows = a.shownRows;
        }

        @Override public int getCount() {
            return rows.size();
        }

        @Override public Object getItem(int position) {
            return rows.get(position);
        }

        @Override public long getItemId(int position) {
            return position;
        }

        @Override public View getView(int position, View convertView, android.view.ViewGroup parent) {
            RowView rv;
            if (convertView instanceof RowView) {
                rv = (RowView) convertView;
            } else {
                rv = new RowView(act);
            }
            rv.bind(act, position, rows.get(position));
            return rv;
        }
    }

    /** 0.23.0：搜索框输入监听（static 具名类，D8 坑见 DEVELOPER.md）。 */
    private static class SearchWatcher implements android.text.TextWatcher {
        private final MainActivity act;

        SearchWatcher(MainActivity a) {
            act = a;
        }

        @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {
        }

        @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
        }

        @Override public void afterTextChanged(android.text.Editable s) {
            act.updateSearchClear(s);
            act.onSearchChanged(s == null ? "" : s.toString());
        }
    }
}
