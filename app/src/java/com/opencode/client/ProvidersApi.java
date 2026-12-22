package com.opencode.client;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.UUID;

/**
 * 0.25.0：供应商 / 凭据 / 模型列表相关的 HTTP 封装。
 *
 * 安全约定：GET /api/credential 的响应里含明文 key。本类只提取
 * id / integrationID / label / active 等元数据；任何异常信息、日志、UI
 * 都不允许带入 value/key。activeKeyForIntegration() 是唯一读取 key 的方法，
 * 仅供编辑自定义供应商时内存内拉取 /models，返回值不得打印或持久化。
 */
public final class ProvidersApi {

    private static final int CONNECT_TIMEOUT = 5000;

    private ProvidersApi() {
    }

    static final class Resp {
        int code;
        String body;
    }

    static final class Cred {
        String id;
        String integrationID;
        String label;
        boolean active;
    }

    // ---------- HTTP 基础 ----------

    static Resp request(String method, String path, String body, int readTimeoutMs)
            throws Exception {
        URL url = new URL(MainActivity.BASE_URL + path);
        HttpURLConnection c = (HttpURLConnection) url.openConnection();
        MainActivity.auth(c);
        c.setConnectTimeout(CONNECT_TIMEOUT);
        c.setReadTimeout(readTimeoutMs);
        c.setRequestMethod(method);
        if (body != null) {
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            c.setFixedLengthStreamingMode(bytes.length);
            OutputStream out = c.getOutputStream();
            try {
                out.write(bytes);
                out.flush();
            } finally {
                try { out.close(); } catch (Exception ignored) { }
            }
        }
        Resp r = new Resp();
        r.code = c.getResponseCode();
        InputStream in = r.code >= 400 ? c.getErrorStream() : c.getInputStream();
        r.body = readAll(in);
        try { c.disconnect(); } catch (Exception ignored) { }
        return r;
    }

    static String readAll(InputStream in) throws Exception {
        if (in == null) return "";
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        try {
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                bos.write(buf, 0, n);
                if (bos.size() > 4 * 1024 * 1024) throw new Exception("响应过大");
            }
        } finally {
            try { in.close(); } catch (Exception ignored) { }
        }
        return bos.toString("UTF-8");
    }

    private static String shortMsg(String body) {
        if (body == null) return "";
        try {
            JSONObject o = new JSONObject(body);
            String m = o.optString("message", o.optString("_tag", ""));
            if (m.length() > 140) m = m.substring(0, 140) + "…";
            return m;
        } catch (Exception e) {
            return "";
        }
    }

    private static JSONArray dataArray(String path) throws Exception {
        Resp r = request("GET", path, null, 12000);
        if (r.code != 200) throw new Exception("HTTP " + r.code);
        JSONObject o = new JSONObject(r.body);
        JSONArray arr = o.optJSONArray("data");
        if (arr == null) throw new Exception("响应缺少 data");
        return arr;
    }

    // ---------- 供应商 / 模型 ----------

    static JSONArray listIntegrations() throws Exception {
        return dataArray("/api/integration");
    }

    static JSONArray listModels() throws Exception {
        return dataArray("/api/model");
    }

    // ---------- 凭据（不读取 value） ----------

    static ArrayList<Cred> listCredentials() throws Exception {
        ArrayList<Cred> out = new ArrayList<>();
        JSONArray arr = dataArray("/api/credential");
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            Cred c = new Cred();
            c.id = o.optString("id", "");
            c.integrationID = o.optString("integrationID", "");
            c.label = o.optString("label", "");
            c.active = o.optBoolean("active", false);
            if (!c.id.isEmpty()) out.add(c);
        }
        return out;
    }

    private static String createCredentialInternal(String integrationID, String label,
                                                   String key, boolean activate) throws Exception {
        if (integrationID == null || integrationID.isEmpty()) {
            throw new Exception("缺少供应商 ID");
        }
        if (key == null || key.trim().isEmpty()) {
            throw new Exception("API Key 为空");
        }
        JSONObject value = new JSONObject();
        value.put("type", "key");
        value.put("key", key.trim());
        JSONObject body = new JSONObject();
        body.put("id", "cred_" + UUID.randomUUID().toString().replace("-", ""));
        body.put("integrationID", integrationID);
        body.put("label", (label == null || label.isEmpty()) ? integrationID : label);
        body.put("value", value);
        body.put("activate", activate);
        Resp r = request("POST", "/api/credential", body.toString(), 12000);
        if (r.code != 200) {
            String msg = shortMsg(r.body);
            if (msg.contains(key.trim())) msg = msg.replace(key.trim(), "***");
            throw new Exception("保存 API Key 失败（HTTP " + r.code
                    + (msg.isEmpty() ? "" : "：" + msg) + "）");
        }
        try {
            JSONObject data = new JSONObject(r.body).optJSONObject("data");
            if (data != null) {
                String id = data.optString("id", "");
                if (!id.isEmpty()) return id;
            }
        } catch (Exception ignored) {
        }
        return body.optString("id", "");
    }

    static void deleteCredential(String id) throws Exception {
        if (id == null || id.isEmpty()) return;
        Resp r = request("DELETE", "/api/credential/" + android.net.Uri.encode(id), null, 10000);
        if (r.code != 200 && r.code != 204 && r.code != 404) {
            throw new Exception("删除凭据失败（HTTP " + r.code + "）");
        }
    }

    static int deleteCredentialsForIntegration(String integrationID) throws Exception {
        if (integrationID == null || integrationID.isEmpty()) return 0;
        ArrayList<Cred> creds = listCredentials();
        int removed = 0;
        for (Cred c : creds) {
            if (integrationID.equals(c.integrationID)) {
                deleteCredential(c.id);
                removed++;
            }
        }
        return removed;
    }

    /** 新建凭据并激活，然后删除该供应商的旧凭据（替换 Key / 首次连接共用）。 */
    static void replaceCredential(String integrationID, String label, String key)
            throws Exception {
        String newId = createCredentialInternal(integrationID, label, key, true);
        ArrayList<Cred> creds = listCredentials();
        for (Cred c : creds) {
            if (integrationID.equals(c.integrationID) && !c.id.equals(newId)) {
                try {
                    deleteCredential(c.id);
                } catch (Exception ignored) {
                    // 新凭据已激活，旧凭据残留不影响使用
                }
            }
        }
    }

    /**
     * 仅用于编辑自定义供应商且 Key 输入框留空时，在内存里取已存 key 去请求 /models。
     * 调用方不得打印/保存返回值。
     */
    static String activeKeyForIntegration(String integrationID) {
        try {
            Resp r = request("GET", "/api/credential", null, 10000);
            if (r.code != 200) return "";
            JSONArray arr = new JSONObject(r.body).optJSONArray("data");
            if (arr == null) return "";
            String fallback = "";
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                if (!integrationID.equals(o.optString("integrationID", ""))) continue;
                JSONObject value = o.optJSONObject("value");
                if (value == null) continue;
                String k = "";
                if ("key".equals(value.optString("type", ""))) {
                    k = value.optString("key", "");
                }
                if (k.isEmpty()) continue;
                if (o.optBoolean("active", false)) return k;
                if (fallback.isEmpty()) fallback = k;
            }
            return fallback;
        } catch (Exception e) {
            return "";
        }
    }

    // ---------- 热加载 ----------

    static void reloadLocation() throws Exception {
        Resp r = request("POST", "/api/location/reload", "{}", 12000);
        if (r.code != 200 && r.code != 204) {
            throw new Exception("重新加载配置失败（HTTP " + r.code + "）");
        }
    }

    // ---------- 拉取 OpenAI 兼容 /models ----------

    static ArrayList<String> fetchModels(String baseURL, String apiKey, int timeoutMs)
            throws Exception {
        String base = baseURL == null ? "" : baseURL.trim();
        while (base.endsWith("/")) base = base.substring(0, base.length() - 1);
        if (base.isEmpty()) throw new Exception("Base URL 为空");
        ArrayList<String> urls = new ArrayList<>();
        urls.add(base + "/models");
        if (!base.endsWith("/v1")) urls.add(base + "/v1/models");

        String lastErr = null;
        for (String u : urls) {
            try {
                return fetchModelsFromUrl(u, apiKey, timeoutMs);
            } catch (ModelFetchException mfe) {
                lastErr = mfe.getMessage();
                if (!mfe.tryNext) throw new Exception(lastErr);
            } catch (Exception e) {
                lastErr = e.getMessage();
            }
        }
        throw new Exception(lastErr == null ? "获取模型列表失败" : lastErr);
    }

    private static final class ModelFetchException extends Exception {
        final boolean tryNext;
        ModelFetchException(String msg, boolean tryNext) {
            super(msg);
            this.tryNext = tryNext;
        }
    }

    private static ArrayList<String> fetchModelsFromUrl(String urlStr, String apiKey, int timeoutMs)
            throws Exception {
        URL url = new URL(urlStr);
        HttpURLConnection c = (HttpURLConnection) url.openConnection();
        c.setRequestMethod("GET");
        c.setConnectTimeout(CONNECT_TIMEOUT);
        c.setReadTimeout(timeoutMs);
        c.setRequestProperty("Accept", "application/json");
        c.setRequestProperty("Connection", "close");
        if (apiKey != null && !apiKey.trim().isEmpty()) {
            c.setRequestProperty("Authorization", "Bearer " + apiKey.trim());
        }
        int code;
        String body;
        try {
            code = c.getResponseCode();
            InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
            body = readAll(in);
        } finally {
            try { c.disconnect(); } catch (Exception ignored) { }
        }
        if (code == 401 || code == 403) {
            throw new ModelFetchException("鉴权失败（HTTP " + code + "），请检查 API Key", false);
        }
        if (code == 404 || code == 405) {
            throw new ModelFetchException("接口不存在（HTTP " + code + "）", true);
        }
        if (code != 200) {
            String msg = shortMsg(body);
            throw new ModelFetchException("获取模型列表失败（HTTP " + code
                    + (msg.isEmpty() ? "" : "：" + msg) + "）", false);
        }
        LinkedHashSet<String> ids = new LinkedHashSet<>();
        String trimmed = body == null ? "" : body.trim();
        if (trimmed.startsWith("[")) {
            JSONArray arr = new JSONArray(trimmed);
            collectIds(arr, ids);
        } else {
            Object obj = new JSONObject(trimmed).opt("data");
            if (obj instanceof JSONArray) {
                collectIds((JSONArray) obj, ids);
            } else if (obj instanceof JSONObject) {
                collectIdsFromMap((JSONObject) obj, ids);
            }
        }
        if (ids.isEmpty()) throw new ModelFetchException("返回中没有模型 ID", false);
        return new ArrayList<>(ids);
    }

    private static void collectIds(JSONArray arr, LinkedHashSet<String> ids) {
        for (int i = 0; i < arr.length(); i++) {
            Object item = arr.opt(i);
            if (item instanceof String) {
                String s = ((String) item).trim();
                if (!s.isEmpty()) ids.add(s);
            } else if (item instanceof JSONObject) {
                JSONObject o = (JSONObject) item;
                String id = o.optString("id", "");
                if (id.isEmpty()) id = o.optString("modelID", "");
                if (id.isEmpty()) id = o.optString("name", "");
                id = id.trim();
                if (!id.isEmpty()) ids.add(id);
            }
        }
    }

    private static void collectIdsFromMap(JSONObject map, LinkedHashSet<String> ids) {
        java.util.Iterator<String> it = map.keys();
        while (it.hasNext()) {
            String k = it.next();
            if (k != null && !k.trim().isEmpty()) ids.add(k.trim());
        }
    }
}
