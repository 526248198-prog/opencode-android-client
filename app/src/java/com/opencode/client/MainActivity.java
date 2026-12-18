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
import android.widget.LinearLayout;
import android.widget.ListView;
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
    private static final String SERVE_CMD =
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
    private void installUpdate() {
        final java.io.File apk = new java.io.File(apkPath());
        if (!apk.exists()) {
            Toast.makeText(this, "没找到安装包，请确认项目还在手机存储", Toast.LENGTH_LONG).show();
            return;
        }
        if (android.os.Build.VERSION.SDK_INT >= 30
                && !android.os.Environment.isExternalStorageManager()) {
            try {
                startActivity(new android.content.Intent(
                        android.provider.Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION));
            } catch (Exception e) {
                startActivity(new android.content.Intent(
                        android.provider.Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                        android.net.Uri.parse("package:" + getPackageName())));
            }
            Toast.makeText(this, "请打开“所有文件访问权限”，然后回来再点一次安装更新",
                    Toast.LENGTH_LONG).show();
            return;
        }
        if (android.os.Build.VERSION.SDK_INT >= 26
                && !getPackageManager().canRequestPackageInstalls()) {
            startActivity(new android.content.Intent(
                    android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    android.net.Uri.parse("package:" + getPackageName())));
            Toast.makeText(this, "请允许“安装未知应用”，然后回来再点一次安装更新",
                    Toast.LENGTH_LONG).show();
            return;
        }
        // install result comes back to this activity (singleTop + onNewIntent below)
        new Thread(() -> {
            try {
                android.content.pm.PackageInstaller pi = getPackageManager().getPackageInstaller();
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
                android.content.Intent result = new android.content.Intent(this, MainActivity.class);
                result.setAction(INSTALL_ACTION);
                int flags = android.app.PendingIntent.FLAG_UPDATE_CURRENT;
                if (android.os.Build.VERSION.SDK_INT >= 31) {
                    flags |= android.app.PendingIntent.FLAG_MUTABLE;
                }
                android.app.PendingIntent pi2 = android.app.PendingIntent.getActivity(
                        this, 1001, result, flags);
                session.commit(pi2.getIntentSender());
                session.close();
                runOnUiThread(() -> Toast.makeText(this, "正在安装，看系统弹窗确认",
                        Toast.LENGTH_SHORT).show());
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(this, "安装失败：" + e.getMessage(),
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
    private TextView refreshBtn;
    private Button newBtn;
    private Button themeBtn; // 0.22.0 配色切换
    private Button diagToggle; // 0.23.0：连接/诊断入口（点击弹窗：启动指令/复制/安装更新/停桥/崩溃日志）
    private EditText searchBox;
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

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(16);
        root.setPadding(pad, dp(8), pad, dp(8));
        root.setBackgroundColor(Palette.pageBg());
        Edge.apply(root); // 0.22.3：状态栏/导航栏内边距

        // 标题行：左标题，右刷新 + 配色切换（跟随系统 / 浅色 / 深色，点一下换一档）
        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        root.addView(titleRow);

        TextView title = new TextView(this);
        title.setText("OpenCode 会话");
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        title.setTextColor(Palette.textPrimary());
        title.setSingleLine(true);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        titleRow.addView(title, new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        // 刷新：紧凑小方块（原 Button 默认最小宽度太大，把标题挤成两行）
        refreshBtn = new TextView(this);
        refreshBtn.setText("⟳");
        refreshBtn.setContentDescription("刷新会话列表");
        refreshBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        refreshBtn.setTextColor(Palette.textSecondary());
        refreshBtn.setGravity(Gravity.CENTER);
        refreshBtn.setMinWidth(dp(40));
        refreshBtn.setMinHeight(dp(40));
        refreshBtn.setPadding(dp(8), dp(4), dp(8), dp(4));
        android.graphics.drawable.GradientDrawable rbg =
                new android.graphics.drawable.GradientDrawable();
        rbg.setColor(Palette.card());
        rbg.setCornerRadius(dp(10));
        rbg.setStroke(dp(1), Palette.cardBorder());
        refreshBtn.setBackground(rbg);
        LinearLayout.LayoutParams rfLp = new LinearLayout.LayoutParams(
                dp(40), dp(40));
        rfLp.rightMargin = dp(6);
        titleRow.addView(refreshBtn, rfLp);
        refreshBtn.setOnClickListener(v -> loadSessions());

        themeBtn = new Button(this);
        themeBtn.setText(Palette.currentLabel());
        themeBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        themeBtn.setMinHeight(dp(40));
        themeBtn.setMinimumWidth(dp(44));
        themeBtn.setPadding(dp(4), 0, dp(4), 0);
        LinearLayout.LayoutParams thLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(40));
        titleRow.addView(themeBtn, thLp);
        themeBtn.setOnClickListener(v -> {
            Palette.cycle(this);
            Toast.makeText(this, "配色：" + Palette.currentLabel(), Toast.LENGTH_SHORT).show();
            recreate(); // 已建的视图颜色改不动，重建最省事（主题/对话框一起换）
        });

        statusView = new TextView(this);
        statusView.setText("正在连接服务器…");
        statusView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        statusView.setTextColor(Palette.textMuted());
        LinearLayout.LayoutParams stLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        stLp.topMargin = dp(2);
        root.addView(statusView, stLp);

        // 0.23.0：搜索框（会话多了靠搜，不用滚半天）
        searchBox = new EditText(this);
        searchBox.setHint("搜索会话标题 / 模型");
        searchBox.setSingleLine(true);
        searchBox.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        searchBox.setTextColor(Palette.textPrimary());
        searchBox.setHintTextColor(Palette.textMuted());
        LinearLayout.LayoutParams sbLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        sbLp.topMargin = dp(6);
        root.addView(searchBox, sbLp);
        searchBox.addTextChangedListener(new SearchWatcher(this));

        // 主操作：新建会话占满一行，大按钮防误触
        newBtn = new Button(this);
        newBtn.setText("＋ 新建会话");
        newBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        newBtn.setTextColor(Palette.onAccent());
        android.graphics.drawable.GradientDrawable newBg =
                new android.graphics.drawable.GradientDrawable();
        newBg.setColor(Palette.accent());
        newBg.setCornerRadius(dp(12));
        newBtn.setBackground(newBg);
        LinearLayout.LayoutParams nLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(52));
        nLp.topMargin = dp(8);
        root.addView(newBtn, nLp);
        newBtn.setOnClickListener(v -> createSession());

        listView = new ListView(this);
        listView.setDivider(new android.graphics.drawable.ColorDrawable(0x00000000));
        listView.setDividerHeight(dp(8));
        listView.setClipToPadding(false);
        listView.setPadding(0, dp(4), 0, dp(8));
        listView.setSelector(new android.graphics.drawable.ColorDrawable(0x00000000));
        listView.setDrawSelectorOnTop(false);
        LinearLayout.LayoutParams lLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f);
        lLp.topMargin = dp(4);
        root.addView(listView, lLp);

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

        // 0.23.0：底栏只留常用入口：🌐 浏览器 + ⚙ 连接/诊断（点击弹标准对话框，
        // 启动指令/复制/安装更新/停桥/崩溃日志都在里面；对话框有「关闭」和点外部收起，好找）
        LinearLayout foot = new LinearLayout(this);
        foot.setOrientation(LinearLayout.VERTICAL);
        foot.setPadding(dp(0), dp(6), dp(0), dp(2));
        root.addView(foot);

        LinearLayout footRow = new LinearLayout(this);
        footRow.setOrientation(LinearLayout.HORIZONTAL);
        footRow.setGravity(Gravity.CENTER_VERTICAL);

        Button browserBtn = new Button(this);
        browserBtn.setText("🌐 浏览器");
        browserBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        browserBtn.setMinHeight(dp(44));
        LinearLayout.LayoutParams bbLp = new LinearLayout.LayoutParams(0, dp(44), 1f);
        bbLp.rightMargin = dp(6);
        footRow.addView(browserBtn, bbLp);
        browserBtn.setOnClickListener(v -> startActivity(
                new android.content.Intent(this, BrowserActivity.class)));

        diagToggle = new Button(this);
        diagToggle.setText("⚙ 连接/诊断");
        diagToggle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        diagToggle.setMinHeight(dp(44));
        LinearLayout.LayoutParams dtLp = new LinearLayout.LayoutParams(0, dp(44), 1f);
        dtLp.leftMargin = dp(6);
        footRow.addView(diagToggle, dtLp);
        diagToggle.setOnClickListener(v -> showDiagDialog());

        // 0.21.10：版本号小字，装没装上、装的是哪版一眼能看出来
        TextView verTv = new TextView(this);
        verTv.setText("v" + appVersionName());
        verTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        verTv.setTextColor(Palette.textMuted());
        verTv.setPadding(dp(8), 0, dp(2), 0);
        footRow.addView(verTv, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        foot.addView(footRow);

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
    protected void onResume() {
        super.onResume();
        listVisible = true;
        refreshDiagLabel(false);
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

    /** 0.23.0：底栏「连接/诊断」按钮外露提示（有崩溃日志 / 桥在跑 / 连接失败）。 */
    private void refreshDiagLabel(boolean failed) {
        if (diagToggle == null) return;
        boolean hasCrash = false;
        boolean bridge = false;
        try { hasCrash = CrashLogger.latest(this) != null; } catch (Exception ignored) { }
        try { bridge = BrowserActivity.liveOn(); } catch (Exception ignored) { }
        String t = "⚙ 连接/诊断";
        if (hasCrash) t += " 🐞";
        if (bridge) t += " · 桥运行中";
        diagToggle.setText(t);
        try {
            diagToggle.setTextColor(failed ? Palette.error() : Palette.textPrimary());
        } catch (Exception ignored) {
        }
    }

    /**
     * 0.23.0：连接/诊断对话框（0.23.1：由内联折叠面板改成标准对话框——
     * 折叠面板「怎么收回去」不明显，对话框有固定「关闭」按钮和点外部/返回键收起）。
     * 里面：启动指令（可选中复制）、复制启动指令、安装更新、停桥（桥活着才显示）、崩溃日志（有才显示）。
     */
    private void showDiagDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(8), dp(16), dp(4));

        TextView hint = new TextView(this);
        hint.setText("服务器没跑？复制下面指令到 Termux 粘贴回车：");
        hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        hint.setTextColor(Palette.textSecondary());
        box.addView(hint);

        TextView cmdView = new TextView(this);
        cmdView.setText(SERVE_CMD);
        cmdView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        cmdView.setTextColor(Palette.textPrimary());
        cmdView.setTextIsSelectable(true);
        android.graphics.drawable.GradientDrawable cb =
                new android.graphics.drawable.GradientDrawable();
        cb.setColor(Palette.codeBg());
        cb.setCornerRadius(dp(8));
        cmdView.setBackground(cb);
        cmdView.setPadding(dp(10), dp(8), dp(10), dp(8));
        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        cLp.topMargin = dp(6);
        box.addView(cmdView, cLp);

        final android.app.AlertDialog dlg = new android.app.AlertDialog.Builder(this)
                .setTitle("连接/诊断")
                .setView(box)
                .setPositiveButton("关闭", null)
                .create();

        Button copyBtn = new Button(this);
        copyBtn.setText("复制启动指令");
        copyBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        copyBtn.setMinHeight(dp(48));
        LinearLayout.LayoutParams b1 = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(48));
        b1.topMargin = dp(10);
        box.addView(copyBtn, b1);
        copyBtn.setOnClickListener(v -> {
            try {
                android.content.ClipboardManager cm =
                        (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                cm.setPrimaryClip(android.content.ClipData.newPlainText("opencode", SERVE_CMD));
                Toast.makeText(this, "已复制，去 Termux 粘贴回车就行", Toast.LENGTH_LONG).show();
            } catch (Exception e) {
                Toast.makeText(this, "复制失败：" + e.getMessage(), Toast.LENGTH_SHORT).show();
            }
        });

        Button updateBtn = new Button(this);
        updateBtn.setText("安装更新");
        updateBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        updateBtn.setMinHeight(dp(48));
        LinearLayout.LayoutParams b2 = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(48));
        b2.topMargin = dp(4);
        box.addView(updateBtn, b2);
        updateBtn.setOnClickListener(v -> {
            dlg.dismiss();
            installUpdate();
        });

        boolean bridge = false;
        try { bridge = BrowserActivity.liveOn(); } catch (Exception ignored) { }
        if (bridge) {
            Button stopBtn = new Button(this);
            stopBtn.setText("停桥（浏览器读桥运行中）");
            stopBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
            stopBtn.setMinHeight(dp(48));
            LinearLayout.LayoutParams b3 = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, dp(48));
            b3.topMargin = dp(4);
            box.addView(stopBtn, b3);
            stopBtn.setOnClickListener(v -> {
                BrowserActivity.stopLive();
                refreshDiagLabel(false);
                Toast.makeText(this, "桥已停", Toast.LENGTH_SHORT).show();
                dlg.dismiss();
            });
        }

        boolean hasCrash = false;
        try { hasCrash = CrashLogger.latest(this) != null; } catch (Exception ignored) { }
        if (hasCrash) {
            Button crashBtn = new Button(this);
            crashBtn.setText("🐞 查看崩溃日志");
            crashBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
            crashBtn.setMinHeight(dp(48));
            LinearLayout.LayoutParams b4 = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, dp(48));
            b4.topMargin = dp(4);
            box.addView(crashBtn, b4);
            crashBtn.setOnClickListener(v -> {
                dlg.dismiss();
                showCrashLog();
            });
        }

        dlg.show();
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
    private String appVersionName() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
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
        statusView.setText("正在加载会话…");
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
                    allRows.clear();
                    allRows.addAll(rows);
                    applyFilter();
                    updateListStatus();
                    refreshDiagLabel(false);
                    setBusy(false);
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    setBusy(false);
                    refreshDiagLabel(true);
                    // 0.22.10：服务器可能只是被系统暂时冻住，别让用户手动刷新/重启。
                    if (listVisible && sessionsRetry < 4) {
                        sessionsRetry++;
                        statusView.setText("加载失败：" + e.getMessage()
                                + "，3 秒后自动重试（" + sessionsRetry + "/4）…");
                        if (sessionsRetryTask != null) doneHandler.removeCallbacks(sessionsRetryTask);
                        sessionsRetryTask = () -> {
                            sessionsRetryTask = null;
                            if (listVisible) loadSessions();
                        };
                        doneHandler.postDelayed(sessionsRetryTask, 3000);
                    } else {
                        statusView.setText("加载失败：" + e.getMessage()
                                + "，请确认服务器开着；点「连接/诊断」复制指令去 Termux 跑");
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
    private void showCrashLog() {
        new Thread(() -> {
            final java.io.File f = CrashLogger.latest(this);
            final String txt = CrashLogger.read(f);
            runOnUiThread(() -> {
                if (txt == null || txt.isEmpty()) {
                    Toast.makeText(this, "没有崩溃日志", Toast.LENGTH_SHORT).show();
                    return;
                }
                TextView tv = new TextView(this);
                String shown = txt.length() > 20000
                        ? txt.substring(0, 20000) + "\n…（已截断，完整见 " + f.getAbsolutePath() + "）"
                        : txt;
                tv.setText(shown);
                tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
                tv.setTextIsSelectable(true);
                android.widget.ScrollView sv = new android.widget.ScrollView(this);
                sv.setPadding(dp(12), dp(4), dp(12), dp(4));
                sv.addView(tv);
                new android.app.AlertDialog.Builder(this)
                        .setTitle("崩溃日志（最新）")
                        .setView(sv)
                        .setPositiveButton("关闭", null)
                        .setNeutralButton("复制全文", (d, w) -> copyToClipboard(txt))
                        .show();
            });
        }).start();
    }

    private void copyToClipboard(String s) {
        try {
            android.content.ClipboardManager cm =
                    (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            cm.setPrimaryClip(android.content.ClipData.newPlainText("opencode", s));
            Toast.makeText(this, "已复制", Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            Toast.makeText(this, "复制失败：" + e.getMessage(), Toast.LENGTH_SHORT).show();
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

    /** 0.23.0：会话卡片视图。必须 static（D8 8.2.2-dev 坑，见 DEVELOPER.md）。 */
    static class RowView extends LinearLayout {
        private final TextView titleView;
        private final TextView metaView;
        private final TextView modelView;
        private final View strip;

        RowView(android.content.Context ctx) {
            super(ctx);
            setOrientation(LinearLayout.VERTICAL);
            int pad = dpC(ctx, 12);
            setPadding(pad, dpC(ctx, 10), pad, dpC(ctx, 10));

            LinearLayout inner = new LinearLayout(ctx);
            inner.setOrientation(LinearLayout.HORIZONTAL);
            inner.setGravity(Gravity.CENTER_VERTICAL);
            addView(inner, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

            strip = new View(ctx);
            LinearLayout.LayoutParams sLp = new LinearLayout.LayoutParams(dpC(ctx, 3), dpC(ctx, 46));
            sLp.rightMargin = dpC(ctx, 10);
            inner.addView(strip, sLp);

            LinearLayout col = new LinearLayout(ctx);
            col.setOrientation(LinearLayout.VERTICAL);
            inner.addView(col, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

            titleView = new TextView(ctx);
            titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
            titleView.setSingleLine(true);
            titleView.setEllipsize(android.text.TextUtils.TruncateAt.END);
            col.addView(titleView, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

            metaView = new TextView(ctx);
            metaView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            metaView.setMaxLines(2);
            metaView.setEllipsize(android.text.TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams mLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            mLp.topMargin = dpC(ctx, 4);
            col.addView(metaView, mLp);

            modelView = new TextView(ctx);
            modelView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
            modelView.setSingleLine(true);
            modelView.setEllipsize(android.text.TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams mdLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            mdLp.topMargin = dpC(ctx, 2);
            col.addView(modelView, mdLp);
        }

        void bind(SessionRow r) {
            android.graphics.drawable.GradientDrawable bg =
                    new android.graphics.drawable.GradientDrawable();
            bg.setColor(Palette.card());
            bg.setCornerRadius(dpC(getContext(), 12));
            bg.setStroke(dpC(getContext(), 1), Palette.cardBorder());
            // 用 Ripple 做按下的水波反馈（之前 drawSelectorOnTop 的选中灰底会一直留在某一项上）
            android.content.res.ColorStateList ripple =
                    android.content.res.ColorStateList.valueOf(Palette.highlight());
            setBackground(new android.graphics.drawable.RippleDrawable(ripple, bg, null));

            titleView.setText(r.title);
            titleView.setTextColor(Palette.textPrimary());
            metaView.setText(r.meta);
            metaView.setTextColor(Palette.textSecondary());
            if (r.modelInfo == null || r.modelInfo.isEmpty()) {
                modelView.setVisibility(GONE);
            } else {
                modelView.setVisibility(VISIBLE);
                modelView.setText(r.modelInfo);
                modelView.setTextColor(Palette.textMuted());
            }

            android.graphics.drawable.GradientDrawable sg =
                    new android.graphics.drawable.GradientDrawable();
            sg.setCornerRadius(dpC(getContext(), 2));
            int color = Palette.border();
            if (r.state == SessionRow.STATE_DONE) color = Palette.okText();
            else if (r.state == SessionRow.STATE_AWAIT) color = Palette.accent();
            sg.setColor(color);
            strip.setBackground(sg);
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
            rv.bind(rows.get(position));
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
            act.onSearchChanged(s == null ? "" : s.toString());
        }
    }
}
