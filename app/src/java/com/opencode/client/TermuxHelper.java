package com.opencode.client;

import android.content.Context;
import android.content.Intent;
import android.content.res.AssetManager;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.UUID;

/**
 * 0.25.0：通过 Termux RUN_COMMAND 调用 ~/.config/opencode/opencode-provider-helper.py。
 *
 * 约束：
 * - 传给 Termux 的参数里永远只有非密钥 JSON（base64url 编码）；
 *   API Key 由 App 直接 POST /api/credential 存入 OpenCode 凭据库，本类不接触 Key。
 * - 助手脚本从 APK assets 导出到 /sdcard/Download/opencode/，App 不直接读写 Termux 私有目录。
 * - 结果文件 /sdcard/Download/opencode/provider_helper_result.json 用 requestId 匹配。
 */
public final class TermuxHelper {

    static final String DOWNLOAD_DIR = "/sdcard/Download/opencode";
    static final String SCRIPT_PATH = DOWNLOAD_DIR + "/opencode-provider-helper.py";
    static final String RESULT_PATH = DOWNLOAD_DIR + "/provider_helper_result.json";

    static final String TERMUX_PKG = "com.termux";
    private static final String TERMUX_SERVICE = "com.termux.app.RunCommandService";
    private static final String TERMUX_ACTION = "com.termux.RUN_COMMAND";
    static final String TERMUX_HOME = "/data/data/com.termux/files/home";
    static final String TERMUX_PYTHON = "/data/data/com.termux/files/usr/bin/python3";
    static final String TERMUX_SCRIPT =
            TERMUX_HOME + "/.config/opencode/opencode-provider-helper.py";

    static final String ERR_TIMEOUT = "helper_timeout";
    static final String ERR_MISSING = "helper_missing";

    private TermuxHelper() {
    }

    static boolean isHelperError(String msg) {
        if (msg == null) return false;
        return msg.startsWith(ERR_TIMEOUT) || msg.startsWith(ERR_MISSING);
    }

    static String friendlyError(String msg) {
        if (msg == null) return "未知错误";
        if (msg.startsWith(ERR_TIMEOUT)) return "Termux 助手没有响应（首次使用请先完成配置）";
        if (msg.startsWith(ERR_MISSING)) return "无法调用 Termux：请确认已安装 Termux 并完成助手配置";
        return msg;
    }

    /** 把 APK assets 里的助手脚本导出到共享目录（Termux 可读）。内容相同则跳过。 */
    static void exportScript(Context ctx) throws Exception {
        AssetManager am = ctx.getAssets();
        InputStream in = am.open("opencode-provider-helper.py");
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        try {
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
        } finally {
            try { in.close(); } catch (Exception ignored) { }
        }
        byte[] bytes = bos.toByteArray();
        File dir = new File(DOWNLOAD_DIR);
        if (!dir.exists() && !dir.mkdirs()) {
            throw new Exception("无法创建共享目录 " + DOWNLOAD_DIR);
        }
        File f = new File(SCRIPT_PATH);
        if (f.exists() && f.length() == bytes.length) {
            byte[] old = readBytes(f);
            if (Arrays.equals(old, bytes)) return;
        }
        File tmp = new File(SCRIPT_PATH + ".tmp");
        OutputStream out = new FileOutputStream(tmp);
        try {
            out.write(bytes);
            out.flush();
        } finally {
            try { out.close(); } catch (Exception ignored) { }
        }
        if (f.exists()) f.delete();
        if (!tmp.renameTo(f)) {
            // 部分共享存储挂载不支持 rename，退回直接覆写
            OutputStream o2 = new FileOutputStream(f);
            try {
                o2.write(bytes);
                o2.flush();
            } finally {
                try { o2.close(); } catch (Exception ignored) { }
            }
            tmp.delete();
        }
    }

    private static byte[] readBytes(File f) {
        FileInputStream in = null;
        try {
            in = new FileInputStream(f);
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
            return bos.toByteArray();
        } catch (Exception e) {
            return null;
        } finally {
            if (in != null) {
                try { in.close(); } catch (Exception ignored) { }
            }
        }
    }

    /** 首次配置说明里的单行安装命令（用户复制到 Termux 粘贴回车，幂等）。 */
    static String installCommand() {
        return "mkdir -p ~/.config/opencode ~/.termux && cp " + SCRIPT_PATH + " " + TERMUX_SCRIPT
                + " && chmod 700 " + TERMUX_SCRIPT
                + " && (grep -qE '^[[:space:]]*allow-external-apps[[:space:]]*=[[:space:]]*true'"
                + " ~/.termux/termux.properties 2>/dev/null"
                + " || echo 'allow-external-apps = true' >> ~/.termux/termux.properties)"
                + " && termux-reload-settings";
    }

    /**
     * 调用助手脚本并等待结果文件。payload 里绝对不能放 API Key。
     * @return 助手返回的 JSON（含 ok/message/providers）
     */
    static JSONObject run(Context ctx, String action, JSONObject payload, long timeoutMs)
            throws Exception {
        String requestId = UUID.randomUUID().toString();
        JSONObject req = new JSONObject();
        if (payload != null) {
            java.util.Iterator<String> it = payload.keys();
            while (it.hasNext()) {
                String k = it.next();
                req.put(k, payload.opt(k));
            }
        }
        req.put("requestId", requestId);
        String arg = android.util.Base64.encodeToString(
                req.toString().getBytes(StandardCharsets.UTF_8),
                android.util.Base64.URL_SAFE | android.util.Base64.NO_WRAP
                        | android.util.Base64.NO_PADDING);

        Intent i = new Intent();
        i.setClassName(TERMUX_PKG, TERMUX_SERVICE);
        i.setAction(TERMUX_ACTION);
        i.putExtra("com.termux.RUN_COMMAND_PATH", TERMUX_PYTHON);
        i.putExtra("com.termux.RUN_COMMAND_ARGUMENTS",
                new String[]{TERMUX_SCRIPT, action, arg});
        i.putExtra("com.termux.RUN_COMMAND_WORKDIR", TERMUX_HOME);
        i.putExtra("com.termux.RUN_COMMAND_BACKGROUND", false);
        i.putExtra("com.termux.RUN_COMMAND_SESSION_ACTION", "0");
        try {
            if (ctx.startService(i) == null) {
                throw new Exception(ERR_MISSING + ": Termux RUN_COMMAND 服务不可用");
            }
        } catch (SecurityException se) {
            throw new Exception(ERR_MISSING + ": 无权限调用 Termux 服务");
        } catch (Exception e) {
            if (e.getMessage() != null && e.getMessage().startsWith(ERR_MISSING)) throw e;
            throw new Exception(ERR_MISSING + ": " + e.getMessage());
        }

        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            JSONObject res = readResult();
            if (res != null && requestId.equals(res.optString("requestId", ""))) {
                return res;
            }
            try {
                Thread.sleep(150);
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                throw new Exception(ERR_TIMEOUT + ": 已取消");
            }
        }
        throw new Exception(ERR_TIMEOUT + ": Termux 助手 " + (timeoutMs / 1000) + " 秒内没有响应");
    }

    private static JSONObject readResult() {
        File f = new File(RESULT_PATH);
        if (!f.exists()) return null;
        FileInputStream in = null;
        try {
            in = new FileInputStream(f);
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
            String s = bos.toString("UTF-8").trim();
            if (s.isEmpty()) return null;
            return new JSONObject(s);
        } catch (Exception e) {
            return null;
        } finally {
            if (in != null) {
                try { in.close(); } catch (Exception ignored) { }
            }
        }
    }
}
