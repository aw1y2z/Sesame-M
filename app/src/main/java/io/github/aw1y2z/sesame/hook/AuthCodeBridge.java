package io.github.aw1y2z.sesame.hook;

import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import io.github.aw1y2z.sesame.util.ClassUtil;
import io.github.aw1y2z.sesame.util.Log;

/** 授权码跨进程文件通道：主进程写请求文件并读回结果，:lite* 容器进程取码写回（主进程直取 Oauth2AuthCodeServiceImpl 为 null） */
public final class AuthCodeBridge {

    private static final String REQ = "authcode_req.json";
    private static final String RES = "authcode_res.json";
    /** 结果有效期：授权码本身短期有效，这里只做进程间传递；给足 6 小时避免同一天反复取码 */
    private static final long TTL_MS = 6 * 60 * 60 * 1000L;
    /** 键格式：uid|appId。授权码与登录账号绑定，切号后不能复用上一个账号的码 */
    private static final String KEY_SEP = "|";
    private static final Object LOCK = new Object();
    private static volatile boolean loggedMissing;

    private AuthCodeBridge() {
    }

    private static String keyOf(String uid, String appId) {
        if (uid == null || uid.isEmpty() || appId == null || appId.isEmpty()) {
            return "";
        }
        return uid + KEY_SEP + appId;
    }

    /** 容器进程只拿到请求键，从中解析出 appId 去取码 */
    public static String appIdOfKey(String key) {
        if (key == null || key.isEmpty()) {
            return "";
        }
        int p = key.lastIndexOf(KEY_SEP);
        return p >= 0 && p + 1 < key.length() ? key.substring(p + 1) : "";
    }

    private static File dir() {
        try {
            android.content.Context ctx = ApplicationHook.getContext();
            File base = ctx != null
                    ? new File(ctx.getFilesDir(), "sesame-M")
                    : new File("/data/data/" + ClassUtil.PACKAGE_NAME + "/files/sesame-M");
            if (!base.exists()) {
                base.mkdirs();
            }
            return base;
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** 主进程：读已取到的码；过期或账号不匹配返回 null */
    public static String get(String uid, String appId) {
        String key = keyOf(uid, appId);
        if (key.isEmpty()) {
            return null;
        }
        synchronized (LOCK) {
            try {
                File f = new File(dir(), RES);
                if (!f.exists()) {
                    // 只记一次，避免每个 appId 都刷一行
                    if (!loggedMissing) {
                        loggedMissing = true;
                        Log.record("授权码桥⚠️结果文件不存在:" + f);
                    }
                    return null;
                }
                JSONObject obj = read(f);
                JSONObject item = obj.optJSONObject(key);
                if (item == null) {
                    return null;
                }
                if (!uid.equals(item.optString("uid", ""))) {
                    return null;
                }
                long ts = item.optLong("ts", 0);
                if (System.currentTimeMillis() - ts > TTL_MS) {
                    return null;
                }
                String code = item.optString("code", "");
                return code.isEmpty() ? null : code;
            } catch (Throwable ignored) {
                return null;
            }
        }
    }

    /** 主进程/容器进程：写入取到的码（按 uid+appId 隔离） */
    public static void put(String uid, String appId, String code) {
        String key = keyOf(uid, appId);
        if (key.isEmpty() || code == null || code.isEmpty()) {
            return;
        }
        synchronized (LOCK) {
            try {
                File f = new File(dir(), RES);
                JSONObject obj = f.exists() ? read(f) : new JSONObject();
                JSONObject item = new JSONObject();
                item.put("code", code);
                item.put("uid", uid);
                item.put("appId", appId);
                item.put("ts", System.currentTimeMillis());
                obj.put(key, item);
                write(f, obj);
            } catch (Throwable ignored) {
            }
        }
    }

    /** 容器进程：按请求键原样写回结果（键里带 uid+appId） */
    public static void putKey(String key, String code) {
        if (key == null || key.isEmpty() || code == null || code.isEmpty()) {
            return;
        }
        int p = key.indexOf(KEY_SEP);
        if (p <= 0 || p + 1 >= key.length()) {
            return;
        }
        put(key.substring(0, p), key.substring(p + 1), code);
    }

    /** 主进程：按当前账号登记一个待取码请求 */
    public static void request(String uid, String appId) {
        String key = keyOf(uid, appId);
        if (key.isEmpty()) {
            return;
        }
        synchronized (LOCK) {
            try {
                File f = new File(dir(), REQ);
                JSONObject obj = f.exists() ? read(f) : new JSONObject();
                if (obj.has(key)) {
                    return;
                }
                obj.put(key, System.currentTimeMillis());
                write(f, obj);
            } catch (Throwable ignored) {
            }
        }
    }

    /** 容器进程：取出待取码请求键列表（只含尚未消费的请求） */
    public static List<String> pending() {
        List<String> list = new ArrayList<>();
        synchronized (LOCK) {
            try {
                File f = new File(dir(), REQ);
                if (!f.exists()) {
                    return list;
                }
                JSONObject obj = read(f);
                java.util.Iterator<String> it = obj.keys();
                while (it.hasNext()) {
                    list.add(it.next());
                }
            } catch (Throwable t) {
                Log.record("授权码桥⚠️读取待取列表失败:" + t);
            }
        }
        return list;
    }

    /** 容器进程：消费一条待取码请求，保证同一请求只取一次、失败不无限重试 */
    public static void consume(String key) {
        if (key == null || key.isEmpty()) {
            return;
        }
        synchronized (LOCK) {
            try {
                File f = new File(dir(), REQ);
                if (!f.exists()) {
                    return;
                }
                JSONObject obj = read(f);
                if (!obj.has(key)) {
                    return;
                }
                obj.remove(key);
                write(f, obj);
            } catch (Throwable ignored) {
            }
        }
    }

    private static JSONObject read(File f) throws Exception {
        try (InputStream in = new FileInputStream(f)) {
            byte[] buf = new byte[(int) f.length()];
            int n = in.read(buf);
            return new JSONObject(new String(buf, 0, Math.max(n, 0), StandardCharsets.UTF_8));
        }
    }

    private static void write(File f, JSONObject obj) throws Exception {
        byte[] data = obj.toString().getBytes(StandardCharsets.UTF_8);
        // 先写临时文件再改名：主进程可能在子进程写到一半时来读，直接覆盖会读到半截 JSON
        File tmp = new File(f.getAbsolutePath() + ".tmp");
        try (FileOutputStream out = new FileOutputStream(tmp)) {
            out.write(data);
            out.getFD().sync();
        }
        if (!tmp.renameTo(f)) {
            try (FileOutputStream out = new FileOutputStream(f)) {
                out.write(data);
            }
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
        }
    }
}
