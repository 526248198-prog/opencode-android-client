package com.opencode.client;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * 0.25.0：模型供应商管理页（主界面抽屉进入）。
 *
 * 统一管理内置供应商（OpenCode 集成目录 + 凭据）与自定义 OpenAI 兼容供应商
 * （Base URL + API Key + /models 自动获取/手动补充）。
 * - API Key 只通过 ProvidersApi 存入 OpenCode 凭据库；不写入 opencode.json、
 *   共享存储、日志或界面回显。
 * - 自定义供应商配置由 Termux 助手脚本修改 ~/.config/opencode/opencode.json；
 *   首次使用弹窗给出明确配置步骤与一键复制安装命令。
 * 纯 Java 视图、无 XML、无第三方依赖；内部类全部 static 具名（D8 8.2.2-dev 坑）。
 */
public class ProvidersActivity extends Activity {

    private static final Pattern ID_RE = Pattern.compile("^[A-Za-z0-9][A-Za-z0-9._-]{0,63}$");

    private LinearLayout content;
    private int themeGen;

    private boolean loading;
    private boolean loadedOnce;
    private boolean helperReady;
    private boolean helperDialogShown;
    private String loadError;
    private String helperError;

    private final ArrayList<IntegrationInfo> integrations = new ArrayList<>();
    private final ArrayList<ProviderRow> customProviders = new ArrayList<>();
    private final HashSet<String> credIntegrations = new HashSet<>();
    private final HashMap<String, Integer> modelCounts = new HashMap<>();

    static final class IntegrationInfo {
        String id;
        String name;
        String connectionDesc;
        String statusWarn;
        boolean hasKey;
        boolean connected;
    }

    static final class ProviderRow {
        String id;
        String name;
        String baseURL;
        final ArrayList<String> models = new ArrayList<>();
    }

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

        // ---------- 顶栏：返回 + 标题 + 刷新 ----------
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
        title.setText("模型供应商");
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        title.setTextColor(Palette.text());
        title.setTypeface(Ui.medium());
        LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        tLp.leftMargin = Ui.dp(this, 2);
        top.addView(title, tLp);

        ImageButton refresh = Ui.iconButton(this, R.drawable.ic_refresh,
                Palette.textWeak(), "刷新", 44, 20);
        refresh.setOnClickListener(v -> loadData());
        top.addView(refresh, new LinearLayout.LayoutParams(Ui.dp(this, 44), Ui.dp(this, 44)));

        View topLine = new View(this);
        topLine.setBackgroundColor(Palette.border());
        root.addView(topLine, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Ui.hairline()));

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

        setContentView(root);
        loadData();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (themeGen != Palette.gen()) {
            recreate();
        }
    }

    // ---------- 数据加载 ----------

    private void loadData() {
        if (loading) return;
        loading = true;
        loadError = null;
        content.removeAllViews();
        TextView loadingTv = new TextView(this);
        loadingTv.setText("正在读取供应商配置…");
        loadingTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        loadingTv.setTextColor(Palette.textWeak());
        loadingTv.setPadding(Ui.dp(this, 4), Ui.dp(this, 24), Ui.dp(this, 4), Ui.dp(this, 4));
        content.addView(loadingTv);

        new Thread(() -> {
            try {
                TermuxHelper.exportScript(ProvidersActivity.this);
            } catch (Exception ignored) {
            }

            String err = null;
            ArrayList<IntegrationInfo> ints = new ArrayList<>();
            HashSet<String> credSet = new HashSet<>();
            HashMap<String, Integer> counts = new HashMap<>();
            try {
                JSONArray arr = ProvidersApi.listIntegrations();
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.optJSONObject(i);
                    if (o == null) continue;
                    IntegrationInfo info = new IntegrationInfo();
                    info.id = o.optString("id", "");
                    if (info.id.isEmpty()) continue;
                    info.name = o.optString("name", info.id);
                    JSONArray methods = o.optJSONArray("methods");
                    if (methods != null) {
                        for (int j = 0; j < methods.length(); j++) {
                            JSONObject m = methods.optJSONObject(j);
                            if (m != null && "key".equals(m.optString("type", ""))) {
                                info.hasKey = true;
                                break;
                            }
                        }
                    }
                    JSONArray conns = o.optJSONArray("connections");
                    if (conns != null && conns.length() > 0) {
                        info.connected = true;
                        StringBuilder desc = new StringBuilder();
                        for (int j = 0; j < conns.length(); j++) {
                            JSONObject cn = conns.optJSONObject(j);
                            if (cn == null) continue;
                            String type = cn.optString("type", "");
                            String piece;
                            if ("credential".equals(type)) {
                                piece = cn.optString("label", "已连接密钥");
                                JSONObject status = cn.optJSONObject("status");
                                if (status != null && !status.optString("status", "").isEmpty()) {
                                    String st = status.optString("status", "");
                                    String msg = status.optString("message", "");
                                    if ("needs_auth".equals(st)) {
                                        piece = piece + "（需重新认证）";
                                    } else if (!msg.isEmpty()) {
                                        piece = piece + "（" + msg + "）";
                                    }
                                    info.statusWarn = msg.isEmpty() ? st : msg;
                                }
                            } else if ("env".equals(type)) {
                                piece = "环境变量";
                            } else {
                                piece = type.isEmpty() ? "连接" : type;
                            }
                            if (desc.length() > 0) desc.append("、");
                            desc.append(piece);
                        }
                        info.connectionDesc = desc.toString();
                    }
                    ints.add(info);
                }
                for (ProvidersApi.Cred c : ProvidersApi.listCredentials()) {
                    credSet.add(c.integrationID);
                }
                JSONArray models = ProvidersApi.listModels();
                for (int i = 0; i < models.length(); i++) {
                    JSONObject m = models.optJSONObject(i);
                    if (m == null) continue;
                    String pid = m.optString("providerID", "");
                    if (pid.isEmpty()) continue;
                    Integer old = counts.get(pid);
                    counts.put(pid, old == null ? 1 : old + 1);
                }
            } catch (Exception e) {
                err = "无法连接 OpenCode 服务：" + e.getMessage();
            }

            boolean hReady = false;
            String hErr = "";
            ArrayList<ProviderRow> customs = new ArrayList<>();
            if (err == null) {
                try {
                    JSONObject res = TermuxHelper.run(ProvidersActivity.this, "list",
                            new JSONObject(), 4500);
                    if (res.optBoolean("ok", false)) {
                        hReady = true;
                        JSONArray provs = res.optJSONArray("providers");
                        if (provs != null) {
                            for (int i = 0; i < provs.length(); i++) {
                                JSONObject p = provs.optJSONObject(i);
                                if (p == null) continue;
                                ProviderRow row = new ProviderRow();
                                row.id = p.optString("id", "");
                                if (row.id.isEmpty()) continue;
                                row.name = p.optString("name", row.id);
                                row.baseURL = p.optString("baseURL", "");
                                JSONArray ms = p.optJSONArray("models");
                                if (ms != null) {
                                    for (int j = 0; j < ms.length(); j++) {
                                        JSONObject mo = ms.optJSONObject(j);
                                        if (mo != null) {
                                            String mid = mo.optString("id", "");
                                            if (!mid.isEmpty()) row.models.add(mid);
                                        } else {
                                            String mid = ms.optString(j, "");
                                            if (!mid.isEmpty()) row.models.add(mid);
                                        }
                                    }
                                }
                                customs.add(row);
                            }
                        }
                    } else {
                        hErr = res.optString("message", "助手返回错误");
                    }
                } catch (Exception e) {
                    hErr = TermuxHelper.friendlyError(e.getMessage());
                }
            }

            final String fErr = err;
            final ArrayList<IntegrationInfo> fInts = ints;
            final HashSet<String> fCreds = credSet;
            final HashMap<String, Integer> fCounts = counts;
            final boolean fHReady = hReady;
            final String fHErr = hErr;
            final ArrayList<ProviderRow> fCustoms = customs;
            runOnUiThread(() -> {
                if (isFinishing()) return;
                loading = false;
                loadedOnce = true;
                loadError = fErr;
                helperReady = fHReady;
                helperError = fHErr;
                integrations.clear();
                integrations.addAll(fInts);
                credIntegrations.clear();
                credIntegrations.addAll(fCreds);
                modelCounts.clear();
                modelCounts.putAll(fCounts);
                customProviders.clear();
                customProviders.addAll(fCustoms);
                buildUi();
                if (loadError == null && !helperReady && !helperDialogShown) {
                    helperDialogShown = true;
                    showHelperDialog(false);
                }
            });
        }).start();
    }

    // ---------- 页面构建 ----------

    private void buildUi() {
        content.removeAllViews();
        if (!loadedOnce) return;

        if (loadError != null) {
            LinearLayout card = newCard();
            TextView tv = new TextView(this);
            tv.setText(loadError);
            tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
            tv.setTextColor(Palette.error());
            tv.setLineSpacing(Ui.dp(this, 2), 1f);
            tv.setPadding(Ui.dp(this, 16), Ui.dp(this, 16), Ui.dp(this, 16), Ui.dp(this, 8));
            card.addView(tv);
            Button retry = Ui.pillButton(this, "重试", Ui.BTN_NEUTRAL);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(this, 44));
            rlp.leftMargin = Ui.dp(this, 16);
            rlp.rightMargin = Ui.dp(this, 16);
            rlp.bottomMargin = Ui.dp(this, 14);
            retry.setOnClickListener(v -> loadData());
            card.addView(retry, rlp);
            addCard(card);
            buildHelperEntry();
            return;
        }

        if (!helperReady) addHelperBanner();
        buildCustomSection();
        buildBuiltinSection();
        buildHelperEntry();

        addGroupNote("API Key 只存入本机 OpenCode 凭据库，不写入 opencode.json、公共存储或日志；配置文件权限 600。");
    }

    private void addHelperBanner() {
        LinearLayout card = newCard();
        TextView title = new TextView(this);
        title.setText("Termux 助手未配置");
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        title.setTextColor(Palette.text());
        title.setTypeface(Ui.medium());
        title.setPadding(Ui.dp(this, 16), Ui.dp(this, 14), Ui.dp(this, 16), 0);
        card.addView(title);

        TextView body = new TextView(this);
        body.setText("添加或修改自定义供应商需要一次性配置 Termux 助手脚本（内置供应商管理不受影响）。");
        body.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        body.setTextColor(Palette.textWeak());
        body.setLineSpacing(Ui.dp(this, 2), 1f);
        body.setPadding(Ui.dp(this, 16), Ui.dp(this, 6), Ui.dp(this, 16), Ui.dp(this, 4));
        card.addView(body);

        if (helperError != null && !helperError.isEmpty()) {
            TextView err = new TextView(this);
            err.setText("检测结果：" + helperError);
            err.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            err.setTextColor(Palette.textTertiary());
            err.setPadding(Ui.dp(this, 16), 0, Ui.dp(this, 16), Ui.dp(this, 6));
            card.addView(err);
        }

        card.addView(actionRow("查看配置步骤", "复制安装命令 → 粘贴到 Termux → 回来重试",
                v -> showHelperDialog(true)));
        addCard(card);
    }

    private void buildCustomSection() {
        addGroupTitle("自定义供应商");
        if (customProviders.isEmpty()) {
            LinearLayout card = newCard();
            TextView note = new TextView(this);
            note.setText("还没有自定义供应商。支持任意 OpenAI 兼容接口（Base URL + API Key），"
                    + "模型可从 /models 自动获取，也可手动补充。");
            note.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            note.setTextColor(Palette.textWeak());
            note.setLineSpacing(Ui.dp(this, 2), 1f);
            note.setPadding(Ui.dp(this, 16), Ui.dp(this, 14), Ui.dp(this, 16), Ui.dp(this, 14));
            card.addView(note);
            addCard(card);
        } else {
            LinearLayout card = newCard();
            for (int i = 0; i < customProviders.size(); i++) {
                if (i > 0) card.addView(rowDivider());
                final ProviderRow p = customProviders.get(i);
                boolean hasCred = credIntegrations.contains(p.id);

                LinearLayout trailing = new LinearLayout(this);
                trailing.setOrientation(LinearLayout.HORIZONTAL);
                trailing.setGravity(Gravity.CENTER_VERTICAL);

                TextView st = new TextView(this);
                st.setText(hasCred ? "已配置密钥" : "未配置密钥");
                st.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
                st.setTextColor(hasCred ? Palette.success() : Palette.textTertiary());
                trailing.addView(st);

                ImageButton del = Ui.iconButton(this, R.drawable.ic_delete,
                        Palette.error(), "删除供应商", 44, 20);
                del.setOnClickListener(v -> confirmDeleteCustom(p));
                trailing.addView(del);

                String sub = p.id + " · " + p.models.size() + " 个模型"
                        + (p.baseURL.isEmpty() ? "" : "\n" + p.baseURL);
                card.addView(baseRow(p.name, sub, trailing, v -> showCustomForm(p)));
            }
            addCard(card);
        }
        Button add = Ui.pillButton(this, "添加自定义供应商", Ui.BTN_PRIMARY);
        addSectionButton(add, v -> showCustomForm(null));
    }

    private void buildBuiltinSection() {
        addGroupTitle("内置供应商");
        ArrayList<IntegrationInfo> connected = new ArrayList<>();
        int keyCount = 0;
        for (IntegrationInfo in : integrations) {
            if (in.hasKey) keyCount++;
            if (in.connected) connected.add(in);
        }
        if (connected.isEmpty()) {
            LinearLayout card = newCard();
            TextView note = new TextView(this);
            note.setText("还没有连接内置供应商。点下方「添加内置供应商」选择并填入 API Key。");
            note.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            note.setTextColor(Palette.textWeak());
            note.setLineSpacing(Ui.dp(this, 2), 1f);
            note.setPadding(Ui.dp(this, 16), Ui.dp(this, 14), Ui.dp(this, 16), Ui.dp(this, 14));
            card.addView(note);
            addCard(card);
        } else {
            LinearLayout card = newCard();
            for (int i = 0; i < connected.size(); i++) {
                if (i > 0) card.addView(rowDivider());
                final IntegrationInfo info = connected.get(i);
                Integer cnt = modelCounts.get(info.id);
                int mc = cnt == null ? 0 : cnt;
                String sub = info.id;
                if (info.connectionDesc != null && !info.connectionDesc.isEmpty()) {
                    sub += " · " + info.connectionDesc;
                }
                sub += " · " + mc + " 个模型";
                if (info.statusWarn != null && !info.statusWarn.isEmpty()) {
                    sub += "\n提示：" + info.statusWarn;
                }
                card.addView(actionRow(info.name, sub, v -> showBuiltinKeyDialog(info)));
            }
            addCard(card);
        }
        Button add = Ui.pillButton(this, "添加内置供应商", Ui.BTN_NEUTRAL);
        addSectionButton(add, v -> showIntegrationPicker());
        addGroupNote("内置供应商来自 OpenCode 集成目录（共 " + keyCount + " 个支持 API Key）。点击已连接的供应商可替换或移除凭据。");
    }

    private void buildHelperEntry() {
        addGroupTitle("Termux 助手");
        LinearLayout card = newCard();
        card.addView(actionRow("Termux 助手配置说明",
                helperReady ? "已就绪 · 用于写入自定义供应商配置" : "未配置 · 首次使用请点此查看步骤",
                v -> showHelperDialog(true)));
        addCard(card);
    }

    // ---------- 自定义供应商表单 ----------

    private void showCustomForm(final ProviderRow existing) {
        final boolean isEdit = existing != null;

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(Ui.dp(this, 20), Ui.dp(this, 6), Ui.dp(this, 20), Ui.dp(this, 4));

        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        box.addView(sv, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(0, 0, 0, Ui.dp(this, 4));
        sv.addView(form, new ScrollView.LayoutParams(
                ScrollView.LayoutParams.MATCH_PARENT, ScrollView.LayoutParams.WRAP_CONTENT));

        final EditText idEt = makeInput("例如 antdigital", InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        idEt.setSingleLine(true);
        if (isEdit) {
            idEt.setText(existing.id);
            idEt.setEnabled(false);
            idEt.setAlpha(0.6f);
        }
        addField(form, isEdit ? "供应商 ID（不可修改）" : "供应商 ID", idEt);

        final EditText nameEt = makeInput("例如 蚂蚁数科 DTMaaS",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        nameEt.setSingleLine(true);
        if (isEdit) nameEt.setText(existing.name);
        addField(form, "显示名称", nameEt);

        final EditText urlEt = makeInput("https://api.example.com/v1",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI
                        | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        urlEt.setSingleLine(true);
        if (isEdit) urlEt.setText(existing.baseURL);
        addField(form, "Base URL（OpenAI 兼容）", urlEt);

        final EditText keyEt = makeInput(
                isEdit ? "留空则保持原 Key 不变" : "粘贴 API Key（可留空，适用于无鉴权接口）",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        keyEt.setSingleLine(true);
        addField(form, "API Key", keyEt);

        TextView ml = fieldLabel("模型");
        LinearLayout.LayoutParams mlLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        mlLp.topMargin = Ui.dp(this, 12);
        form.addView(ml, mlLp);

        LinearLayout fetchRow = new LinearLayout(this);
        fetchRow.setOrientation(LinearLayout.HORIZONTAL);
        fetchRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams frLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        frLp.topMargin = Ui.dp(this, 6);
        form.addView(fetchRow, frLp);

        final Button fetchBtn = Ui.pillButton(this, "从 /models 获取", Ui.BTN_NEUTRAL);
        fetchRow.addView(fetchBtn, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, Ui.dp(this, 40)));
        TextView fetchHint = new TextView(this);
        fetchHint.setText("自动获取，也可在下方手动补充/删除");
        fetchHint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        fetchHint.setTextColor(Palette.textTertiary());
        LinearLayout.LayoutParams fhLp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        fhLp.leftMargin = Ui.dp(this, 8);
        fetchRow.addView(fetchHint, fhLp);

        final EditText modelsEt = makeInput("每行一个模型 ID，可手动补充",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                        | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        modelsEt.setSingleLine(false);
        modelsEt.setGravity(Gravity.TOP | Gravity.START);
        modelsEt.setMinLines(4);
        modelsEt.setMaxLines(8);
        modelsEt.setHorizontallyScrolling(false);
        if (isEdit && !existing.models.isEmpty()) {
            modelsEt.setText(joinLines(existing.models));
        }
        LinearLayout.LayoutParams meLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        meLp.topMargin = Ui.dp(this, 6);
        form.addView(modelsEt, meLp);

        TextView keyNote = new TextView(this);
        keyNote.setText("API Key 直接存入 OpenCode 凭据库，不写入配置文件、共享存储或日志。");
        keyNote.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        keyNote.setTextColor(Palette.textTertiary());
        keyNote.setLineSpacing(Ui.dp(this, 2), 1f);
        LinearLayout.LayoutParams knLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        knLp.topMargin = Ui.dp(this, 10);
        form.addView(keyNote, knLp);

        fetchBtn.setOnClickListener(v -> {
            String base = urlEt.getText().toString().trim();
            if (!isValidBaseUrl(base)) {
                Toast.makeText(this, "请先填写合法的 Base URL（http:// 或 https:// 开头）",
                        Toast.LENGTH_SHORT).show();
                return;
            }
            final String enteredKey = keyEt.getText().toString().trim();
            fetchBtn.setEnabled(false);
            fetchBtn.setText("获取中…");
            new Thread(() -> {
                String err = null;
                ArrayList<String> fetched = null;
                try {
                    String k = enteredKey;
                    if (k.isEmpty() && isEdit) {
                        k = ProvidersApi.activeKeyForIntegration(existing.id);
                    }
                    if (k.isEmpty()) throw new Exception("请先在 API Key 输入框填写 Key");
                    fetched = ProvidersApi.fetchModels(base, k, 12000);
                } catch (Exception e) {
                    err = e.getMessage() == null ? "获取失败" : e.getMessage();
                }
                final String ferr = err;
                final ArrayList<String> ff = fetched;
                runOnUiThread(() -> {
                    if (isFinishing()) return;
                    fetchBtn.setEnabled(true);
                    fetchBtn.setText("从 /models 获取");
                    if (ferr != null) {
                        Toast.makeText(this, ferr, Toast.LENGTH_LONG).show();
                        return;
                    }
                    LinkedHashSet<String> merged = new LinkedHashSet<>();
                    if (ff != null) merged.addAll(ff);
                    for (String line : modelsEt.getText().toString().split("\n")) {
                        String s = line.trim();
                        if (!s.isEmpty()) merged.add(s);
                    }
                    modelsEt.setText(joinLines(merged));
                    int fetchedCount = ff == null ? 0 : ff.size();
                    int extra = merged.size() - fetchedCount;
                    Toast.makeText(this, "已获取 " + fetchedCount + " 个模型"
                            + (extra > 0 ? "（保留手动项 " + extra + " 个）" : ""),
                            Toast.LENGTH_LONG).show();
                });
            }).start();
        });

        AlertDialog.Builder bb = new AlertDialog.Builder(this)
                .setTitle(isEdit ? "编辑自定义供应商" : "添加自定义供应商")
                .setView(box)
                .setNegativeButton("取消", null)
                .setPositiveButton("保存", null);
        if (isEdit) bb.setNeutralButton("删除", null);
        final AlertDialog dlg = bb.create();
        dlg.show();
        try {
            if (dlg.getWindow() != null) {
                dlg.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
            }
        } catch (Exception ignored) {
        }

        final Button saveBtn = dlg.getButton(AlertDialog.BUTTON_POSITIVE);
        if (isEdit) {
            Button delBtn = dlg.getButton(AlertDialog.BUTTON_NEUTRAL);
            if (delBtn != null) {
                delBtn.setTextColor(Palette.error());
                delBtn.setOnClickListener(v -> {
                    dlg.dismiss();
                    confirmDeleteCustom(existing);
                });
            }
        }
        saveBtn.setOnClickListener(v -> {
            String pid = idEt.getText().toString().trim();
            String name = nameEt.getText().toString().trim();
            String base = urlEt.getText().toString().trim();
            String key = keyEt.getText().toString().trim();
            if (pid.isEmpty()) {
                Toast.makeText(this, "请填写供应商 ID", Toast.LENGTH_SHORT).show();
                return;
            }
            if (!ID_RE.matcher(pid).matches()) {
                Toast.makeText(this, "供应商 ID 只能用字母/数字开头，可含字母数字 . _ -，最长 64 位",
                        Toast.LENGTH_LONG).show();
                return;
            }
            if (!isEdit && idTaken(pid)) {
                Toast.makeText(this, "供应商 ID 已存在（与内置或已有自定义供应商冲突）",
                        Toast.LENGTH_LONG).show();
                return;
            }
            if (name.isEmpty()) {
                Toast.makeText(this, "请填写显示名称", Toast.LENGTH_SHORT).show();
                return;
            }
            if (!isValidBaseUrl(base)) {
                Toast.makeText(this, "Base URL 必须以 http:// 或 https:// 开头且包含主机名",
                        Toast.LENGTH_LONG).show();
                return;
            }
            ArrayList<String> models = new ArrayList<>();
            LinkedHashSet<String> seen = new LinkedHashSet<>();
            for (String line : modelsEt.getText().toString().split("\n")) {
                String s = line.trim();
                if (!s.isEmpty() && seen.add(s)) models.add(s);
            }

            saveBtn.setEnabled(false);
            saveBtn.setText("保存中…");
            final String fpid = pid, fname = name, fbase = base, fkey = key;
            final ArrayList<String> fmodels = models;
            new Thread(() -> {
                boolean saved = false;
                boolean helperErr = false;
                String showErr = null;
                String warn = null;
                try {
                    JSONObject payload = new JSONObject();
                    payload.put("providerID", fpid);
                    payload.put("name", fname);
                    payload.put("baseURL", fbase);
                    JSONArray ma = new JSONArray();
                    for (String m : fmodels) ma.put(m);
                    payload.put("models", ma);
                    JSONObject res = TermuxHelper.run(ProvidersActivity.this, "upsert",
                            payload, 8000);
                    if (!res.optBoolean("ok", false)) {
                        throw new Exception(res.optString("message", "保存配置失败"));
                    }
                    saved = true;
                    if (!fkey.isEmpty()) {
                        try {
                            ProvidersApi.replaceCredential(fpid, fname, fkey);
                        } catch (Exception e) {
                            warn = "配置已保存，但 API Key 保存失败：" + e.getMessage();
                        }
                    }
                    try {
                        ProvidersApi.reloadLocation();
                    } catch (Exception e) {
                        if (warn == null) warn = "配置已保存，但重新加载失败：" + e.getMessage();
                    }
                    try {
                        Thread.sleep(350);
                    } catch (InterruptedException ignored) {
                    }
                } catch (Exception e) {
                    String raw = e.getMessage();
                    helperErr = TermuxHelper.isHelperError(raw);
                    showErr = helperErr ? TermuxHelper.friendlyError(raw)
                            : (raw == null ? "保存失败" : raw);
                }
                final boolean fsaved = saved;
                final boolean fhelper = helperErr;
                final String ferr = showErr;
                final String fwarn = warn;
                runOnUiThread(() -> {
                    if (isFinishing()) return;
                    if (fsaved) {
                        helperReady = true;
                        dlg.dismiss();
                        Toast.makeText(ProvidersActivity.this,
                                fwarn == null ? "已保存" : fwarn, Toast.LENGTH_LONG).show();
                        loadData();
                    } else {
                        saveBtn.setEnabled(true);
                        saveBtn.setText("保存");
                        Toast.makeText(ProvidersActivity.this,
                                ferr == null ? "保存失败" : ferr, Toast.LENGTH_LONG).show();
                        if (fhelper) showHelperDialog(true);
                    }
                });
            }).start();
        });
    }

    private void confirmDeleteCustom(final ProviderRow p) {
        new AlertDialog.Builder(this)
                .setTitle("删除供应商")
                .setMessage("删除「" + p.name + "」（" + p.id + "）？\n\n"
                        + "将移除 opencode.json 中的供应商配置，并删除该供应商的 API Key，不可恢复。")
                .setNegativeButton("取消", null)
                .setPositiveButton("删除", (d, w) -> doDeleteCustom(p))
                .show();
    }

    private void doDeleteCustom(final ProviderRow p) {
        new Thread(() -> {
            boolean done = false;
            boolean helperErr = false;
            String showErr = null;
            String warn = null;
            try {
                JSONObject payload = new JSONObject();
                payload.put("providerID", p.id);
                JSONObject res = TermuxHelper.run(ProvidersActivity.this, "delete", payload, 8000);
                if (!res.optBoolean("ok", false)) {
                    throw new Exception(res.optString("message", "删除配置失败"));
                }
                done = true;
                try {
                    ProvidersApi.deleteCredentialsForIntegration(p.id);
                } catch (Exception e) {
                    warn = "配置已删除，但清理 API Key 失败：" + e.getMessage();
                }
                try {
                    ProvidersApi.reloadLocation();
                } catch (Exception e) {
                    if (warn == null) warn = "配置已删除，但重新加载失败：" + e.getMessage();
                }
                try {
                    Thread.sleep(300);
                } catch (InterruptedException ignored) {
                }
            } catch (Exception e) {
                String raw = e.getMessage();
                helperErr = TermuxHelper.isHelperError(raw);
                showErr = helperErr ? TermuxHelper.friendlyError(raw)
                        : (raw == null ? "删除失败" : raw);
            }
            final boolean fdone = done;
            final boolean fhelper = helperErr;
            final String ferr = showErr;
            final String fwarn = warn;
            runOnUiThread(() -> {
                if (isFinishing()) return;
                if (fdone) {
                    helperReady = true;
                    Toast.makeText(ProvidersActivity.this,
                            fwarn == null ? "已删除供应商" : fwarn, Toast.LENGTH_LONG).show();
                    loadData();
                } else {
                    Toast.makeText(ProvidersActivity.this,
                            ferr == null ? "删除失败" : ferr, Toast.LENGTH_LONG).show();
                    if (fhelper) showHelperDialog(true);
                }
            });
        }).start();
    }

    // ---------- 内置供应商：选择 / 凭据管理 ----------

    private void showIntegrationPicker() {
        if (integrations.isEmpty()) {
            Toast.makeText(this, "供应商列表还没加载好，请稍后重试", Toast.LENGTH_SHORT).show();
            return;
        }
        final ArrayList<IntegrationInfo> all = new ArrayList<>();
        for (IntegrationInfo in : integrations) {
            if (in.hasKey) all.add(in);
        }
        all.sort((a, b) -> a.name.compareToIgnoreCase(b.name));

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(Ui.dp(this, 16), Ui.dp(this, 8), Ui.dp(this, 16), Ui.dp(this, 4));

        final EditText query = makeInput("搜索供应商名称 / ID", InputType.TYPE_CLASS_TEXT);
        query.setSingleLine(true);
        box.addView(query);

        final ArrayList<IntegrationInfo> hits = new ArrayList<>();
        final ArrayAdapter<String> ad = new ArrayAdapter<>(this,
                android.R.layout.simple_list_item_1, new ArrayList<String>());
        ListView list = new ListView(this);
        list.setAdapter(ad);
        LinearLayout.LayoutParams listLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(this, 380));
        listLp.topMargin = Ui.dp(this, 8);
        box.addView(list, listLp);

        final AlertDialog dlg = new AlertDialog.Builder(this)
                .setTitle("添加内置供应商")
                .setView(box)
                .setNegativeButton("取消", null)
                .create();
        fillIntegrationPicker("", all, hits, ad);
        query.addTextChangedListener(new PickerWatcher(this, all, hits, ad));
        list.setOnItemClickListener((parent, view, position, id) -> {
            if (position < 0 || position >= hits.size()) return;
            IntegrationInfo info = hits.get(position);
            dlg.dismiss();
            showBuiltinKeyDialog(info);
        });
        dlg.show();
    }

    private void fillIntegrationPicker(String q, ArrayList<IntegrationInfo> all,
                                       ArrayList<IntegrationInfo> hits,
                                       ArrayAdapter<String> ad) {
        String s = q == null ? "" : q.trim().toLowerCase(Locale.ROOT);
        hits.clear();
        ArrayList<String> labels = new ArrayList<>();
        for (IntegrationInfo in : all) {
            if (!s.isEmpty()) {
                String name = in.name == null ? "" : in.name.toLowerCase(Locale.ROOT);
                String id = in.id == null ? "" : in.id.toLowerCase(Locale.ROOT);
                if (!name.contains(s) && !id.contains(s)) continue;
            }
            hits.add(in);
            labels.add(in.name + "  ·  " + in.id + (in.connected ? "（已连接）" : ""));
        }
        ad.clear();
        ad.addAll(labels);
        ad.notifyDataSetChanged();
    }

    private static class PickerWatcher implements TextWatcher {
        private final ProvidersActivity act;
        private final ArrayList<IntegrationInfo> all;
        private final ArrayList<IntegrationInfo> hits;
        private final ArrayAdapter<String> ad;

        PickerWatcher(ProvidersActivity a, ArrayList<IntegrationInfo> allList,
                      ArrayList<IntegrationInfo> hitsList, ArrayAdapter<String> adapter) {
            act = a;
            all = allList;
            hits = hitsList;
            ad = adapter;
        }

        @Override
        public void beforeTextChanged(CharSequence s, int start, int count, int after) {
        }

        @Override
        public void onTextChanged(CharSequence s, int start, int before, int count) {
        }

        @Override
        public void afterTextChanged(Editable s) {
            act.fillIntegrationPicker(s == null ? "" : s.toString(), all, hits, ad);
        }
    }

    private void showBuiltinKeyDialog(final IntegrationInfo info) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(Ui.dp(this, 20), Ui.dp(this, 8), Ui.dp(this, 20), Ui.dp(this, 4));

        TextView desc = new TextView(this);
        StringBuilder sb = new StringBuilder();
        sb.append("供应商 ID：").append(info.id);
        if (info.connected) {
            sb.append("\n当前连接：").append(info.connectionDesc == null ? "已连接" : info.connectionDesc);
            if (info.statusWarn != null && !info.statusWarn.isEmpty()) {
                sb.append("\n提示：").append(info.statusWarn);
            }
        }
        sb.append("\nAPI Key 直接存入 OpenCode 凭据库，不写入配置、共享存储或日志。");
        desc.setText(sb.toString());
        desc.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        desc.setTextColor(Palette.textWeak());
        desc.setLineSpacing(Ui.dp(this, 2), 1f);
        box.addView(desc);

        final EditText keyEt = makeInput(info.connected ? "粘贴新的 API Key 以替换" : "粘贴 API Key",
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        keyEt.setSingleLine(true);
        addField(box, "API Key", keyEt);

        AlertDialog.Builder bb = new AlertDialog.Builder(this)
                .setTitle(info.name)
                .setView(box)
                .setNegativeButton("取消", null)
                .setPositiveButton("保存并启用", null);
        if (info.connected) bb.setNeutralButton("移除凭据", null);
        final AlertDialog dlg = bb.create();
        dlg.show();
        try {
            if (dlg.getWindow() != null) {
                dlg.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
            }
        } catch (Exception ignored) {
        }

        if (info.connected) {
            Button rmBtn = dlg.getButton(AlertDialog.BUTTON_NEUTRAL);
            if (rmBtn != null) {
                rmBtn.setTextColor(Palette.error());
                rmBtn.setOnClickListener(v -> {
                    dlg.dismiss();
                    confirmRemoveBuiltin(info);
                });
            }
        }
        final Button saveBtn = dlg.getButton(AlertDialog.BUTTON_POSITIVE);
        saveBtn.setOnClickListener(v -> {
            final String key = keyEt.getText().toString().trim();
            if (key.isEmpty()) {
                Toast.makeText(this, "请粘贴 API Key", Toast.LENGTH_SHORT).show();
                return;
            }
            saveBtn.setEnabled(false);
            saveBtn.setText("保存中…");
            new Thread(() -> {
                boolean done = false;
                String showErr = null;
                String warn = null;
                try {
                    ProvidersApi.replaceCredential(info.id, info.name, key);
                    done = true;
                    try {
                        ProvidersApi.reloadLocation();
                    } catch (Exception e) {
                        warn = "凭据已保存，但重新加载失败：" + e.getMessage();
                    }
                    try {
                        Thread.sleep(350);
                    } catch (InterruptedException ignored) {
                    }
                } catch (Exception e) {
                    showErr = e.getMessage() == null ? "保存失败" : e.getMessage();
                }
                final boolean fdone = done;
                final String ferr = showErr;
                final String fwarn = warn;
                runOnUiThread(() -> {
                    if (isFinishing()) return;
                    if (fdone) {
                        dlg.dismiss();
                        Toast.makeText(ProvidersActivity.this,
                                fwarn == null ? "已保存并启用" : fwarn, Toast.LENGTH_LONG).show();
                        loadData();
                    } else {
                        saveBtn.setEnabled(true);
                        saveBtn.setText("保存并启用");
                        Toast.makeText(ProvidersActivity.this,
                                ferr == null ? "保存失败" : ferr, Toast.LENGTH_LONG).show();
                    }
                });
            }).start();
        });
    }

    private void confirmRemoveBuiltin(final IntegrationInfo info) {
        new AlertDialog.Builder(this)
                .setTitle("移除凭据")
                .setMessage("移除「" + info.name + "」（" + info.id + "）的 API Key？\n\n"
                        + "该供应商会断开，相关模型不再可用；之后可重新添加。")
                .setNegativeButton("取消", null)
                .setPositiveButton("移除", (d, w) -> doRemoveBuiltin(info))
                .show();
    }

    private void doRemoveBuiltin(final IntegrationInfo info) {
        new Thread(() -> {
            boolean done = false;
            String showErr = null;
            String warn = null;
            try {
                int n = ProvidersApi.deleteCredentialsForIntegration(info.id);
                done = true;
                try {
                    ProvidersApi.reloadLocation();
                } catch (Exception e) {
                    warn = "凭据已移除，但重新加载失败：" + e.getMessage();
                }
                try {
                    Thread.sleep(300);
                } catch (InterruptedException ignored) {
                }
                if (n == 0 && warn == null) {
                    warn = "没有找到可移除的凭据（可能当前连接来自环境变量）";
                }
            } catch (Exception e) {
                showErr = e.getMessage() == null ? "移除失败" : e.getMessage();
            }
            final boolean fdone = done;
            final String ferr = showErr;
            final String fwarn = warn;
            runOnUiThread(() -> {
                if (isFinishing()) return;
                if (fdone) {
                    Toast.makeText(ProvidersActivity.this,
                            fwarn == null ? "已移除凭据" : fwarn, Toast.LENGTH_LONG).show();
                    loadData();
                } else {
                    Toast.makeText(ProvidersActivity.this,
                            ferr == null ? "移除失败" : ferr, Toast.LENGTH_LONG).show();
                }
            });
        }).start();
    }

    // ---------- Termux 助手配置说明 ----------

    private void showHelperDialog(boolean manual) {
        if (!manual) helperDialogShown = true;
        try {
            TermuxHelper.exportScript(this);
        } catch (Exception ignored) {
        }
        final String cmd = TermuxHelper.installCommand();

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(Ui.dp(this, 20), Ui.dp(this, 8), Ui.dp(this, 20), Ui.dp(this, 4));

        TextView steps = new TextView(this);
        steps.setText("自定义供应商配置保存在 Termux 私有目录，App 不能直接写入，需要一次性安装一个小助手脚本：\n\n"
                + "1. 点下方「复制安装命令」\n"
                + "2. 打开 Termux，长按粘贴并回车\n"
                + "3. 回到本页点「重新检测」\n\n"
                + "脚本只修改 opencode.json 里的非密钥配置；API Key 不经过脚本，直接存入 OpenCode 凭据库。");
        steps.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        steps.setTextColor(Palette.bodyText());
        steps.setLineSpacing(Ui.dp(this, 2), 1f);
        box.addView(steps);

        TextView cmdTv = new TextView(this);
        cmdTv.setText(cmd);
        cmdTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        cmdTv.setTypeface(Typeface.MONOSPACE);
        cmdTv.setTextColor(Palette.bodyText());
        cmdTv.setBackground(Ui.round(Palette.codeBand(), Ui.dpf(this, 8)));
        cmdTv.setPadding(Ui.dp(this, 10), Ui.dp(this, 10), Ui.dp(this, 10), Ui.dp(this, 10));
        cmdTv.setTextIsSelectable(true);
        cmdTv.setLineSpacing(Ui.dp(this, 2), 1f);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        clp.topMargin = Ui.dp(this, 12);
        box.addView(cmdTv, clp);

        final TextView stateTv = new TextView(this);
        stateTv.setText(helperReady ? "当前状态：已就绪" : "当前状态：未就绪");
        stateTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        stateTv.setTextColor(helperReady ? Palette.success() : Palette.textTertiary());
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        slp.topMargin = Ui.dp(this, 10);
        box.addView(stateTv, slp);

        final AlertDialog dlg = new AlertDialog.Builder(this)
                .setTitle("配置 Termux 助手")
                .setView(box)
                .setNegativeButton("关闭", null)
                .setNeutralButton("复制安装命令", (d, w) -> {
                    copyToClipboard("opencode_provider_helper", cmd);
                    Toast.makeText(this, "已复制，去 Termux 粘贴回车", Toast.LENGTH_SHORT).show();
                })
                .setPositiveButton("重新检测", null)
                .create();
        dlg.show();

        final Button pos = dlg.getButton(AlertDialog.BUTTON_POSITIVE);
        pos.setOnClickListener(v -> {
            pos.setEnabled(false);
            pos.setText("检测中…");
            stateTv.setText("正在检测…");
            stateTv.setTextColor(Palette.textWeak());
            new Thread(() -> {
                boolean ok = false;
                String msg = "";
                try {
                    JSONObject res = TermuxHelper.run(ProvidersActivity.this, "ping",
                            new JSONObject(), 5000);
                    if (res.optBoolean("ok", false)) ok = true;
                    else msg = res.optString("message", "助手返回错误");
                } catch (Exception e) {
                    msg = TermuxHelper.friendlyError(e.getMessage());
                }
                final boolean fok = ok;
                final String fmsg = msg;
                runOnUiThread(() -> {
                    if (isFinishing()) return;
                    if (fok) {
                        helperReady = true;
                        helperError = "";
                        stateTv.setText("当前状态：已就绪");
                        stateTv.setTextColor(Palette.success());
                        Toast.makeText(ProvidersActivity.this, "Termux 助手已就绪",
                                Toast.LENGTH_SHORT).show();
                        dlg.dismiss();
                        loadData();
                    } else {
                        pos.setEnabled(true);
                        pos.setText("重新检测");
                        stateTv.setText("仍未就绪：" + fmsg);
                        stateTv.setTextColor(Palette.error());
                        Toast.makeText(ProvidersActivity.this,
                                "还没配置好：请先在 Termux 执行上面复制的命令",
                                Toast.LENGTH_LONG).show();
                    }
                });
            }).start();
        });
    }

    private void copyToClipboard(String label, String text) {
        try {
            ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            cm.setPrimaryClip(ClipData.newPlainText(label, text));
        } catch (Exception e) {
            Toast.makeText(this, "复制失败：" + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    // ---------- 通用校验 ----------

    private boolean idTaken(String pid) {
        for (IntegrationInfo in : integrations) {
            if (pid.equals(in.id)) return true;
        }
        for (ProviderRow p : customProviders) {
            if (pid.equals(p.id)) return true;
        }
        return false;
    }

    private static boolean isValidBaseUrl(String s) {
        if (s == null) return false;
        String t = s.trim();
        if (t.isEmpty()) return false;
        try {
            Uri u = Uri.parse(t);
            String scheme = u.getScheme();
            String host = u.getHost();
            return ("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme))
                    && host != null && !host.isEmpty();
        } catch (Exception e) {
            return false;
        }
    }

    private static String joinLines(Iterable<String> items) {
        StringBuilder sb = new StringBuilder();
        for (String s : items) {
            if (s == null) continue;
            if (sb.length() > 0) sb.append('\n');
            sb.append(s);
        }
        return sb.toString();
    }

    // ---------- 行与卡片（沿用 SettingsActivity 0.24.x 风格） ----------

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

    private void addSectionButton(Button b, View.OnClickListener click) {
        b.setOnClickListener(click);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(this, 46));
        lp.topMargin = Ui.dp(this, 10);
        content.addView(b, lp);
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
        title.setText(label == null ? "" : label);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        title.setTextColor(Palette.text());
        title.setSingleLine(true);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        col.addView(title, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        if (sub != null && !sub.isEmpty()) {
            TextView st = new TextView(this);
            st.setText(sub);
            st.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            st.setTextColor(Palette.textWeak());
            st.setLineSpacing(Ui.dp(this, 2), 1f);
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            slp.topMargin = Ui.dp(this, 2);
            col.addView(st, slp);
        }

        if (trailing != null) {
            LinearLayout.LayoutParams trLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            trLp.leftMargin = Ui.dp(this, 8);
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

    private TextView fieldLabel(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        tv.setTextColor(Palette.textWeak());
        tv.setTypeface(Ui.medium());
        return tv;
    }

    private void addField(LinearLayout form, String label, EditText input) {
        TextView tv = fieldLabel(label);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(this, 12);
        form.addView(tv, lp);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        ilp.topMargin = Ui.dp(this, 6);
        form.addView(input, ilp);
    }

    private EditText makeInput(String hint, int inputType) {
        EditText et = new EditText(this);
        et.setHint(hint);
        et.setHintTextColor(Palette.textTertiary());
        et.setTextColor(Palette.text());
        et.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        et.setInputType(inputType);
        et.setBackground(Ui.roundStroke(Palette.canvas(), Palette.border(), Ui.dpf(this, 10)));
        et.setPadding(Ui.dp(this, 12), Ui.dp(this, 10), Ui.dp(this, 12), Ui.dp(this, 10));
        return et;
    }
}
