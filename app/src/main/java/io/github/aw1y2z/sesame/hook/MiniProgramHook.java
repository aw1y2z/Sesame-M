package io.github.aw1y2z.sesame.hook;

import io.github.aw1y2z.sesame.data.AppConfig;
import io.github.aw1y2z.sesame.util.Log;
import io.github.aw1y2z.sesame.util.XHelpers;
import io.github.aw1y2z.sesame.util.compat.XC_MethodHook;

import org.json.JSONArray;
import org.json.JSONObject;

import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.net.URLDecoder;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 小程序网络抓包（只读不改请求与响应）：插件网络类延迟加载，需同时 hook 已加载类与 ClassLoader.loadClass。
 * 开关沿用日志页「抓包记录」（AppConfig.enableDebugLog），与 RPC 抓包共用并可即时装卸。
 */
public final class MiniProgramHook {

    private MiniProgramHook() {
    }

    private static final String MINI_RESP_CLASS =
            "com.alipay.android.phone.event.ariver.network.HttpRequestResponseTrigger";
    private static final String ASYNC_REQUEST_HANDLER_CLASS =
            "com.alipay.android.phone.wallet.aompnetwork.request.AsyncRequestHandler";
    private static final String CRV_REQUEST_PROXY_CLASS =
            "com.alibaba.xriver.android.proxy.CRVRequestProxy";
    private static final String TINY_REQUEST_EXT_CLASS =
            "com.alipay.android.phone.wallet.aompnetwork.request.TinyAppRequestExtension";

    /** 单条日志最大长度，防止走子记录等超长内容刷爆日志 */
    private static final int MAX_LOG_LEN = 20000;

    /** 非业务域名：日志埋点/监控/小程序包静态资源 CDN，命中即不记录 */
    private static final String[] MINI_HOST_BLACKLIST = {
            "hybrid.alipay-eco.com", "xxl-log", "mmstat", "amdc.", "arms",
            "alicdn.com", "tbcdn.cn", "alipayobjects.com", "gtimg.cn",
            "shushu-receiver", "gravity-engine"
    };

    /** 静态资源后缀（按 ? 之前的路径判断）：命中即不记录 */
    private static final String[] MINI_STATIC_SUFFIX = {
            ".js", ".css", ".png", ".jpg", ".jpeg", ".gif", ".webp", ".ico",
            ".svg", ".woff", ".woff2", ".ttf", ".html", ".htm", ".mp4", ".mp3", ".json",
            // 游戏引擎资源后缀（AssetBundle、贴图、骨骼、材质、manifest 等），非接口报文
            ".txt", ".ab", ".dat", ".bin", ".bytes", ".atlas", ".skel", ".plist", ".prefab", ".asset",
            ".assetbundle", ".unityweb", ".data", ".mf", ".bundle", ".wasm"
    };

    /** 游戏资源目录：命中即不记录（CDN 路径里 Assets/ab 包占绝大多数） */
    private static final String[] MINI_STATIC_PATH = {
            "/assets/", "/res/", "/static/", "/textures/", "/audio/"
    };

    /** 已 hook 过的类名（跨 loadClass 多次回调去重） */
    private static final Set<String> deferredHookedClasses =
            Collections.synchronizedSet(new HashSet<String>());

    /** 已暂存未配对请求：精确 URL -> {时间, 方法行, 请求体}（LRU 上限，防止无响应请求堆积） */
    private static final Map<String, String[]> pendingMiniRequests =
            Collections.synchronizedMap(new LinkedHashMap<String, String[]>(128, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, String[]> eldest) {
                    return size() > 128;
                }
            });

    /** 各类实例字段缓存（含父类链），避免网络热路径重复反射 */
    private static final Map<Class<?>, List<Field>> modelFieldsCache = new ConcurrentHashMap<>();

    private static volatile ClassLoader sClassLoader = null;
    private static volatile String sProcessName = "";

    /** 已安装的 unhook 句柄，便于「抓包记录」关闭时卸载 */
    private static final List<XC_MethodHook.Unhook> sUnhooks =
            Collections.synchronizedList(new ArrayList<XC_MethodHook.Unhook>());

    /** CRV my.request 暂存队列（URL -> FIFO），等 handleResponse 配对一次输出 */
    private static final Map<String, List<String[]>> crvPendingByUrl =
            Collections.synchronizedMap(new LinkedHashMap<String, List<String[]>>(64, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, List<String[]>> eldest) {
                    return size() > 200;
                }
            });

    /** 已由 CRV 输出的 URL：CRV 响应同样会广播到 ariver 响应扩展点，需去重防 Java 侧再记一条 */
    private static final Map<String, Long> crvHandledUrls =
            Collections.synchronizedMap(new LinkedHashMap<String, Long>(64, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, Long> eldest) {
                    return size() > 300;
                }
            });

    /** 额外抓包目标类（按 Class 去重，兼容插件多 ClassLoader 各加载一份） */
    private static final Set<Class<?>> hookedCaptureClasses =
            Collections.newSetFromMap(new ConcurrentHashMap<Class<?>, Boolean>());
    private static final Set<ClassLoader> probedLoaders =
            Collections.synchronizedSet(Collections.newSetFromMap(new IdentityHashMap<ClassLoader, Boolean>()));
    private static volatile boolean hooksInstalled;
    private static volatile long lastProbeAt;

    /**
     * 安装小程序抓包 hook（幂等）。开关为日志页「抓包记录」，未开启时卸载已有 hook。
     */
    public static synchronized void install(ClassLoader classLoader, String processName) {
        if (!miniDebugEnabled()) {
            uninstall();
            return;
        }
        sClassLoader = classLoader;
        sProcessName = processName == null ? "" : processName;
        if (!hooksInstalled) {
            hooksInstalled = true;
            tryHookMiniNetworkClass(MINI_RESP_CLASS);
            tryHookMiniNetworkClass(ASYNC_REQUEST_HANDLER_CLASS);
            installDeferredNetworkHook();
        }
        for (String clsName : new String[]{CRV_REQUEST_PROXY_CLASS, TINY_REQUEST_EXT_CLASS}) {
            try {
                hookCaptureClassIfTarget(Class.forName(clsName, false, classLoader));
            } catch (Throwable ignored) {
            }
        }
        probeLoader(classLoader);
    }

    /** 卸载已安装的 hook；「抓包记录」关闭时调用 */
    public static synchronized void uninstall() {
        synchronized (sUnhooks) {
            for (XC_MethodHook.Unhook unhook : sUnhooks) {
                try {
                    unhook.unhook();
                } catch (Throwable ignored) {
                }
            }
            sUnhooks.clear();
        }
        hooksInstalled = false;
        deferredHookedClasses.clear();
        hookedCaptureClasses.clear();
        probedLoaders.clear();
        crvPendingByUrl.clear();
        crvHandledUrls.clear();
        pendingMiniRequests.clear();
        modelFieldsCache.clear();
    }

    private static void tryHookMiniNetworkClass(String className) {
        if (deferredHookedClasses.contains(className)) {
            return;
        }
        try {
            Class<?> clazz = XHelpers.findClassIfExists(className, sClassLoader);
            if (clazz != null) {
                hookMiniNetworkClass(clazz);
            }
        } catch (Throwable ignored) {
            // 类尚未加载，交给 loadClass 延迟监听
        }
    }

    /** 请求暂存：域名白名单过滤后按精确 URL 保存，等待 onHandleResponse 配对（只读，不修改原请求） */
    private static void pendingMiniRequest(String url, String method, String data) {
        if (url == null || url.length() == 0 || !isGameApi(url)) {
            return;
        }
        String body = "";
        if (data != null && data.length() > 0) {
            body = data;
            // rantu 走 application/x-www-form-urlencoded：data=<urlencoded JSON>；
            // gamesapi2 等接口直接是裸 JSON，不能 URLDecoder 解码（'+' 会被误转为空格）
            if (body.startsWith("data=")) {
                body = body.substring(5);
                try {
                    body = URLDecoder.decode(body, "UTF-8");
                } catch (Throwable ignored) {
                }
            }
            body = clip(deepPrettyJson(body));
        }
        // timestamp+sign 使每次请求的完整 URL 唯一，天然可作为请求/响应配对键
        pendingMiniRequests.put(url, new String[]{
                String.valueOf(System.currentTimeMillis()),
                "MINI " + (method == null || method.length() == 0 ? "?" : method) + " " + url,
                body
        });
    }

    /** 记录小程序响应：与暂存请求按 URL 配对，按 时间/方法/参数/数据 单条输出，只保留游戏业务接口 */
    private static void logMiniResponse(Object[] args, Object thisObject) {
        if (!miniDebugEnabled() || args == null || args.length < 2 || args[0] == null) {
            return;
        }
        String url = args[0].toString();
        if (!isGameApi(url)) {
            return;
        }
        Long crvAt = crvHandledUrls.remove(url);
        if (crvAt != null && System.currentTimeMillis() - crvAt < 10_000) {
            return;
        }
        long now = System.currentTimeMillis();
        if (now - lastProbeAt > 10_000) {
            lastProbeAt = now;
            probeLoader(thisObject != null ? thisObject.getClass().getClassLoader() : sClassLoader);
        }
        ensureAsyncRequestHook(thisObject != null ? thisObject.getClass().getClassLoader() : sClassLoader);
        String body = args[1] != null ? clip(deepPrettyJson(args[1].toString())) : "";
        String[] record = pendingMiniRequests.remove(url);
        String time;
        String methodLine;
        String params;
        if (record != null) {
            time = record[0];
            methodLine = record[1];
            params = record[2];
        } else {
            // 请求先于 hook 安装等情况下没有暂存，仍单独记录响应
            time = String.valueOf(System.currentTimeMillis());
            methodLine = "MINI ? " + url;
            params = "";
        }
        Log.debug("记录\n时间: " + time + "\n方法: " + methodLine + "\n参数: " + params + "\n数据: " + body + "\n");
    }

    /**
     * 响应首包到达时兜底补装 AsyncRequestHandler hook（正常情况下类加载时已在
     * hookMiniNetworkClass 中装好；此处防止 loadClass 监听漏回调）。
     */
    private static void ensureAsyncRequestHook(ClassLoader loader) {
        if (deferredHookedClasses.contains(ASYNC_REQUEST_HANDLER_CLASS)) {
            return;
        }
        try {
            Class<?> clazz = Class.forName(ASYNC_REQUEST_HANDLER_CLASS, false, loader);
            if (!deferredHookedClasses.add(ASYNC_REQUEST_HANDLER_CLASS)) {
                return;
            }
            installAsyncRequestHookOnClass(clazz);
        } catch (Throwable ignored) {
            // 类尚未加载：loadClass 监听命中后会安装，这里不打日志避免噪音
        }
    }

    /**
     * 定点 hook 真实请求入口（由响应调用栈与方法清单确认）：
     * AsyncRequestHandler.processAsyncRequest(ApiContext,App,Page,RequestModel,ParamsModel,...,String,...)
     * paramsJson 在到达此处前已被拆进 RequestModel/ParamsModel 的字段，故递归收集模型中的字符串。
     */
    private static void installAsyncRequestHookOnClass(Class<?> clazz) {
        hookAllMethodsByName(clazz, "processAsyncRequest", new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam p) {
                try {
                    logRequestFromModels(p.args);
                } catch (Throwable ignored) {
                }
            }
        });
        if (miniDebugEnabled()) {
            Log.debug("小程序抓包hook已安装: AsyncRequestHandler.processAsyncRequest 进程=" + sProcessName);
        }
    }

    /** 从 processAsyncRequest 的模型参数中提取游戏请求（先找完整 paramsJson，再按 url/body 拼装） */
    private static void logRequestFromModels(Object[] args) {
        if (!miniDebugEnabled() || args == null) {
            return;
        }
        List<String> strings = new ArrayList<>();
        Set<Object> visited = Collections.newSetFromMap(new IdentityHashMap<Object, Boolean>());
        for (Object arg : args) {
            collectStrings(arg, 3, visited, strings);
            if (strings.size() > 256) {
                break;
            }
        }
        // 1) 模型里若仍保留完整 paramsJson
        for (String s : strings) {
            if (s.length() >= 8 && s.indexOf('"') >= 0) {
                try {
                    JSONObject jo = new JSONObject(s);
                    String u = jo.optString("url");
                    if (u.length() > 0 && isGameApi(u)) {
                        pendingMiniRequest(u, jo.optString("method", "GET"), jo.optString("data"));
                        return;
                    }
                } catch (Throwable ignored) {
                }
            }
        }
        // 2) url 与 body 被拆成独立字段：模型里可能有多个 URL（referer/广告配置等），
        //    给所有候选 URL 登记同一份暂存，响应回来时精确 URL 自然命中真实请求
        String method = null;
        for (String s : strings) {
            if ("GET".equals(s) || "POST".equals(s) || "PUT".equals(s) || "DELETE".equals(s)) {
                method = s;
                break;
            }
        }
        String body = null;
        for (String s : strings) {
            if (s.startsWith("data=")) {
                body = s;
                break;
            }
        }
        if (body == null) {
            for (String s : strings) {
                if (s.startsWith("{") && s.length() > 16 && (body == null || s.length() > body.length())) {
                    body = s;
                }
            }
        }
        Set<String> candidates = new LinkedHashSet<>();
        for (String s : strings) {
            if (s.startsWith("http") && isGameApi(s)) {
                candidates.add(s.trim());
                if (candidates.size() >= 3) {
                    break;
                }
            }
        }
        for (String url : candidates) {
            pendingMiniRequest(url, method, body);
        }
    }

    /**
     * 递归收集对象图中的 String：字段读取含父类链，com.alipay 模型对象继续下钻，
     * Map/Collection 取元素，深度与对象数双重上限，只读。
     */
    private static void collectStrings(Object obj, int depth, Set<Object> visited, List<String> out) {
        if (obj == null || depth < 0 || visited.size() > 128) {
            return;
        }
        if (obj instanceof String) {
            String s = (String) obj;
            if (s.length() > 0) {
                out.add(s);
            }
            return;
        }
        Class<?> c = obj.getClass();
        if (c.isPrimitive() || c.isArray() || obj instanceof Number || obj instanceof Boolean
                || obj instanceof Character || obj instanceof Enum) {
            return;
        }
        if (obj instanceof Map) {
            if (!visited.add(obj)) {
                return;
            }
            for (Object v : ((Map<?, ?>) obj).values()) {
                collectStrings(v, depth - 1, visited, out);
            }
            return;
        }
        if (obj instanceof Collection) {
            if (!visited.add(obj)) {
                return;
            }
            for (Object v : (Collection<?>) obj) {
                collectStrings(v, depth - 1, visited, out);
            }
            return;
        }
        if (!c.getName().startsWith("com.alipay") || !visited.add(obj)) {
            return;
        }
        for (Field f : modelFieldsCache.computeIfAbsent(c, MiniProgramHook::resolveInstanceFields)) {
            try {
                collectStrings(f.get(obj), depth - 1, visited, out);
            } catch (Throwable ignored) {
            }
        }
    }

    private static List<Field> resolveInstanceFields(Class<?> clazz) {
        List<Field> list = new ArrayList<>();
        Class<?> cur = clazz;
        int guard = 0;
        while (cur != null && cur != Object.class && guard++ < 6) {
            for (Field fld : cur.getDeclaredFields()) {
                int mods = fld.getModifiers();
                if (Modifier.isStatic(mods)) {
                    continue;
                }
                Class<?> t = fld.getType();
                if (t == String.class || t.getName().startsWith("com.alipay")
                        || Map.class.isAssignableFrom(t) || Collection.class.isAssignableFrom(t)) {
                    try {
                        fld.setAccessible(true);
                        list.add(fld);
                    } catch (Throwable ignored) {
                    }
                }
            }
            cur = cur.getSuperclass();
        }
        return list;
    }

    /**
     * 是否记录该小程序请求：抓包开关打开期间默认记录全部小程序 API 请求，
     * 仅排除埋点/日志/监控域名和静态资源，避免白名单域名导致其他游戏抓不到。
     */
    private static boolean isGameApi(String url) {
        if (url == null || url.length() < 8) {
            return false;
        }
        String lower = url.toLowerCase();
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) {
            return false;
        }
        for (String host : MINI_HOST_BLACKLIST) {
            if (lower.contains(host)) {
                return false;
            }
        }
        int query = lower.indexOf('?');
        String path = query >= 0 ? lower.substring(0, query) : lower;
        int slash = path.indexOf('/', 8);
        if (slash >= 0) {
            path = path.substring(slash);
        }
        for (String suffix : MINI_STATIC_SUFFIX) {
            if (path.endsWith(suffix)) {
                return false;
            }
        }
        for (String dir : MINI_STATIC_PATH) {
            if (path.contains(dir)) {
                return false;
            }
        }
        return true;
    }

    /** 把 JSON 中嵌套转义的 JSON 字符串逐层展开为单行紧凑形式；非 JSON 原样返回并折掉换行 */
    private static String deepPrettyJson(String raw) {
        if (raw == null) {
            return "";
        }
        String s = raw.trim();
        try {
            Object parsed;
            if (s.startsWith("{")) {
                parsed = deepParseJson(new JSONObject(s));
            } else if (s.startsWith("[")) {
                parsed = deepParseJson(new JSONArray(s));
            } else {
                return raw.replaceAll("\\r?\\n", " ");
            }
            // toString() 为单行紧凑输出，保证每条日志只占一行
            String out = (parsed instanceof JSONObject)
                    ? ((JSONObject) parsed).toString()
                    : ((JSONArray) parsed).toString();
            return out.replaceAll("\\r?\\n", " ");
        } catch (Throwable t) {
            return raw.replaceAll("\\r?\\n", " ");
        }
    }

    private static Object deepParseJson(Object value) {
        try {
            if (value instanceof JSONObject) {
                JSONObject obj = (JSONObject) value;
                JSONObject out = new JSONObject();
                JSONArray names = obj.names();
                if (names != null) {
                    for (int i = 0; i < names.length(); i++) {
                        String key = names.optString(i);
                        out.put(key, deepParseJson(obj.opt(key)));
                    }
                }
                return out;
            }
            if (value instanceof JSONArray) {
                JSONArray arr = (JSONArray) value;
                JSONArray out = new JSONArray();
                for (int i = 0; i < arr.length(); i++) {
                    out.put(deepParseJson(arr.opt(i)));
                }
                return out;
            }
            if (value instanceof String) {
                String str = ((String) value).trim();
                boolean jsonObj = str.startsWith("{") && str.endsWith("}");
                boolean jsonArr = str.startsWith("[") && str.endsWith("]");
                if (jsonObj || jsonArr) {
                    return jsonObj ? deepParseJson(new JSONObject(str)) : deepParseJson(new JSONArray(str));
                }
            }
        } catch (Throwable ignored) {
        }
        return value;
    }

    private static String clip(String s) {
        if (s != null && s.length() > MAX_LOG_LEN) {
            return s.substring(0, MAX_LOG_LEN) + "...(truncated)";
        }
        return s;
    }

    /**
     * 监听 ClassLoader.loadClass：小程序插件 dex 中的网络类被加载时动态安装 hook。
     * 同时 hook ClassLoader 和 BaseDexClassLoader（后者重写了 loadClass）。
     */
    private static void installDeferredNetworkHook() {
        XC_MethodHook loadClassHook = new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam p) {
                try {
                    Object result = p.getResult();
                    if (result instanceof Class) {
                        hookMiniNetworkClass((Class<?>) result);
                        hookCaptureClassIfTarget((Class<?>) result);
                    }
                } catch (Throwable ignored) {
                }
            }
        };
        try {
            addUnhook(XHelpers.findAndHookMethod(ClassLoader.class, "loadClass", String.class, loadClassHook));
        } catch (Throwable ignored) {
        }
        try {
            Class<?> baseDexClassLoader = XHelpers.findClassIfExists("dalvik.system.BaseDexClassLoader", null);
            if (baseDexClassLoader != null) {
                addUnhook(XHelpers.findAndHookMethod(baseDexClassLoader, "loadClass", String.class, loadClassHook));
            }
        } catch (Throwable ignored) {
        }
    }

    /** 对小程序网络请求/响应类安装定点 hook（只记录，不修改参数和返回值） */
    private static void hookMiniNetworkClass(Class<?> clazz) {
        String name = clazz.getName();
        if (!MINI_RESP_CLASS.equals(name) && !ASYNC_REQUEST_HANDLER_CLASS.equals(name)) {
            return;
        }
        if (!deferredHookedClasses.add(name)) {
            return;
        }
        try {
            if (MINI_RESP_CLASS.equals(name)) {
                int hooked = hookMethodInHierarchy(clazz, "onHandleResponse", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam p) {
                        try {
                            logMiniResponse(p.args, p.thisObject);
                        } catch (Throwable ignored) {
                        }
                    }
                });
                if (miniDebugEnabled()) {
                    Log.debug("小程序抓包hook已安装: " + name + " onHandleResponse方法=" + hooked + " 进程=" + sProcessName);
                }
            } else {
                installAsyncRequestHookOnClass(clazz);
            }
        } catch (Throwable t) {
            if (miniDebugEnabled()) {
                Log.debug("小程序抓包hook安装失败: " + name + " " + t.getMessage());
            }
        }
    }

    /**
     * 沿继承链逐层 hook 同名方法并返回 hook 到的方法总数。
     * onHandleResponse 可能定义在父类上，必须向上追溯。
     */
    private static int hookMethodInHierarchy(Class<?> clazz, String methodName, XC_MethodHook callback) {
        int count = 0;
        Class<?> current = clazz;
        while (current != null && current != Object.class) {
            count += hookAllMethodsByName(current, methodName, callback);
            current = current.getSuperclass();
        }
        return count;
    }

    /** 等价于 XposedBridge.hookAllMethods：遍历本类声明的同名方法逐个挂载 */
    private static int hookAllMethodsByName(Class<?> clazz, String methodName, XC_MethodHook callback) {
        int count = 0;
        for (Method m : clazz.getDeclaredMethods()) {
            if (!m.getName().equals(methodName)) {
                continue;
            }
            try {
                m.setAccessible(true);
                addUnhook(XHelpers.hookMember(m, callback));
                count++;
            } catch (Throwable ignored) {
            }
        }
        return count;
    }

    /** 是否记录小程序抓包：沿用日志页「抓包记录」开关，与 RPC 抓包一致 */
    private static boolean miniDebugEnabled() {
        try {
            return AppConfig.INSTANCE.getEnableDebugLog();
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** 对扩展抓包类挂载对应入口；按 Class 去重 */
    private static void hookCaptureClassIfTarget(Class<?> clazz) {
        if (clazz == null || !miniDebugEnabled()) {
            return;
        }
        String name = clazz.getName();
        boolean isCrV = CRV_REQUEST_PROXY_CLASS.equals(name);
        boolean isTinyHttp = TINY_REQUEST_EXT_CLASS.equals(name);
        if (!isCrV && !isTinyHttp) {
            return;
        }
        if (!hookedCaptureClasses.add(clazz)) {
            return;
        }
        try {
            if (isCrV) {
                hookAllMethodsByName(clazz, "handleRequest", crvReqHook);
                hookAllMethodsByName(clazz, "handleResponse", crvRespHook);
            } else {
                hookAllMethodsByName(clazz, "request", tinyHttpReqHook);
                hookAllMethodsByName(clazz, "httpRequest", tinyHttpReqHook);
            }
            Log.debug("小程序抓包扩展hook已安装: " + name + " 进程=" + sProcessName);
        } catch (Throwable t) {
            Log.debug("小程序抓包扩展hook安装失败: " + name + " " + t);
        }
    }

    /** 插件类可能在独立 bundle ClassLoader 下：沿已知 loader 父链用 Class.forName 探测补挂（不钩 Class.forName/loadClass 两参方法） */
    private static void probeLoader(ClassLoader loader) {
        if (!miniDebugEnabled()) {
            return;
        }
        String[] names = {CRV_REQUEST_PROXY_CLASS, TINY_REQUEST_EXT_CLASS,
                MINI_RESP_CLASS, ASYNC_REQUEST_HANDLER_CLASS};
        ClassLoader cl = loader;
        int hops = 0;
        while (cl != null && hops++ < 8 && probedLoaders.size() < 128) {
            if (probedLoaders.contains(cl)) {
                cl = cl.getParent();
                continue;
            }
            probedLoaders.add(cl);
            for (String name : names) {
                try {
                    Class<?> c = Class.forName(name, false, cl);
                    if (MINI_RESP_CLASS.equals(name) || ASYNC_REQUEST_HANDLER_CLASS.equals(name)) {
                        hookMiniNetworkClass(c);
                    } else {
                        hookCaptureClassIfTarget(c);
                    }
                } catch (Throwable ignored) {
                }
            }
            try {
                cl = cl.getParent();
            } catch (Throwable t) {
                break;
            }
        }
    }

    /** 插件请求扩展只暂存参数，统一由 HttpRequestResponseTrigger.onHandleResponse 配对输出，避免多处重复记日志 */
    private static final XC_MethodHook tinyHttpReqHook = new XC_MethodHook() {
        @Override
        protected void beforeHookedMethod(MethodHookParam p) {
            try {
                if (!miniDebugEnabled() || p.args == null) {
                    return;
                }
                Map<?, ?> params = null;
                for (Object arg : p.args) {
                    if (arg instanceof Map) {
                        params = (Map<?, ?>) arg;
                        break;
                    }
                }
                if (params == null || params.get("url") == null) {
                    return;
                }
                Object data = params.get("data") != null ? params.get("data") : params.get("body");
                String dataStr = data == null ? "" : (data instanceof String ? (String) data : toJsonStringSafe(data));
                pendingMiniRequest(String.valueOf(params.get("url")),
                        params.get("method") == null ? "GET" : String.valueOf(params.get("method")), dataStr);
            } catch (Throwable ignored) {
            }
        }
    };

    /** C++ 内核 my.request 请求暂存：记录业务参数 data（无 data 时记完整参数表） */
    private static final XC_MethodHook crvReqHook = new XC_MethodHook() {
        @Override
        protected void beforeHookedMethod(MethodHookParam p) {
            try {
                if (!miniDebugEnabled() || p.args == null) {
                    return;
                }
                Object paramsObj = findParamsObject(p.args);
                Map<?, ?> params = paramsObj instanceof Map ? (Map<?, ?>) paramsObj : null;
                String url = "";
                String httpMethod = "GET";
                String dataJson = "";
                String headerJson = "";
                if (params != null) {
                    url = params.get("url") == null ? "" : String.valueOf(params.get("url"));
                    httpMethod = params.get("method") == null ? "GET" : String.valueOf(params.get("method"));
                    Object d = params.get("data");
                    if (d != null) {
                        dataJson = d instanceof String ? (String) d : toJsonStringSafe(d);
                    } else {
                        dataJson = toJsonStringSafe(params);
                    }
                    Object h = params.get("headers");
                    if (h == null) {
                        h = params.get("header");
                    }
                    if (h != null) {
                        headerJson = h instanceof String ? (String) h : toJsonStringSafe(h);
                    }
                } else if (paramsObj != null) {
                    dataJson = toJsonStringSafe(paramsObj);
                    try {
                        java.lang.reflect.Method opt = paramsObj.getClass().getMethod("opt", String.class);
                        Object u = opt.invoke(paramsObj, "url");
                        url = u == null ? "" : String.valueOf(u);
                        Object m = opt.invoke(paramsObj, "method");
                        if (m != null) {
                            httpMethod = String.valueOf(m);
                        }
                        Object h = opt.invoke(paramsObj, "headers");
                        if (h == null) {
                            h = opt.invoke(paramsObj, "header");
                        }
                        if (h != null) {
                            headerJson = toJsonStringSafe(h);
                        }
                    } catch (Throwable ignored) {
                    }
                }
                if (url.length() == 0 || !isGameApi(url)) {
                    return;
                }
                String body = dataJson.length() > 0 ? clip(deepPrettyJson(dataJson)) : "";
                if (headerJson.length() > 0) {
                    body = (body.length() > 0 ? body + "\n" : "")
                            + "头: " + clip(headerJson.replaceAll("\\r?\\n", " "));
                }
                synchronized (crvPendingByUrl) {
                    List<String[]> list = crvPendingByUrl.get(url);
                    if (list == null) {
                        list = new ArrayList<>();
                        crvPendingByUrl.put(url, list);
                    }
                    if (list.size() < 32) {
                        list.add(new String[]{httpMethod, body, String.valueOf(System.currentTimeMillis())});
                    }
                }
            } catch (Throwable ignored) {
            }
        }
    };

    private static Object findParamsObject(Object[] args) {
        for (Object arg : args) {
            if (arg != null && (arg instanceof Map || arg.getClass().getName().contains("JSONObject"))) {
                return arg;
            }
        }
        return null;
    }

    private static String procShort() {
        int colon = sProcessName == null ? -1 : sProcessName.indexOf(':');
        return colon >= 0 ? sProcessName.substring(colon + 1) : "main";
    }

    private static final XC_MethodHook crvRespHook = new XC_MethodHook() {
        @Override
        protected void beforeHookedMethod(MethodHookParam p) {
            try {
                if (!miniDebugEnabled() || p.args == null || p.args.length < 2 || p.args[0] == null) {
                    return;
                }
                String url = String.valueOf(p.args[0]);
                if (!isGameApi(url)) {
                    return;
                }
                // 无论是否配到暂存都标记已处理，防止随后到达的 Java 响应广播再记一条空参数记录
                crvHandledUrls.put(url, System.currentTimeMillis());
                String[] info = null;
                synchronized (crvPendingByUrl) {
                    List<String[]> list = crvPendingByUrl.get(url);
                    if (list != null && !list.isEmpty()) {
                        info = list.remove(0);
                        if (list.isEmpty()) {
                            crvPendingByUrl.remove(url);
                        }
                    }
                }
                String body = formatCrvBody(p.args[1] != null ? String.valueOf(p.args[1]) : "");
                String methodLine = "CRV[" + procShort() + "] "
                        + (info != null ? info[0] + " " : "") + url;
                String reqBody = info != null ? info[1] : "";
                long ts = info != null ? parseLongSafe(info[2]) : System.currentTimeMillis();
                Log.debug("记录\n时间: " + ts + "\n方法: " + methodLine + "\n参数: " + reqBody + "\n数据: " + body + "\n");
            } catch (Throwable ignored) {
            }
        }
    };

    /** 非 JSON 大响应多为未识别的二进制/文本资源，只留短预览防撑爆抓包日志 */
    private static String formatCrvBody(String raw) {
        if (raw == null || raw.isEmpty()) {
            return "";
        }
        String t = raw.trim();
        if (t.startsWith("{") || t.startsWith("[")) {
            return clip(deepPrettyJson(raw));
        }
        if (raw.length() > 500) {
            return raw.substring(0, 120).replaceAll("\\r?\\n", " ") + "...<非JSON响应，总长=" + raw.length() + ">";
        }
        return raw.replaceAll("\\r?\\n", " ");
    }

    private static long parseLongSafe(String s) {
        try {
            return Long.parseLong(s);
        } catch (Throwable ignored) {
            return System.currentTimeMillis();
        }
    }

    private static Set<Object> newVisitedSet() {
        return Collections.newSetFromMap(new IdentityHashMap<Object, Boolean>());
    }

    private static String toJsonStringSafe(Object obj) {
        try {
            Object t = toJsonTree(obj, 8, newVisitedSet());
            String s = t instanceof String ? (String) t : String.valueOf(t);
            return clip(s);
        } catch (Throwable ignored) {
            return "";
        }
    }

    /** 深度上限 8：外层参数嵌套可达 4~5 层，过浅会把内层列表截成类名 */
    private static Object toJsonTree(Object obj, int depth, Set<Object> visited) throws Exception {
        if (obj == null) {
            return JSONObject.NULL;
        }
        if (obj instanceof String) {
            String s = (String) obj;
            return s.length() > 6000 ? s.substring(0, 6000) + "...(clip)" : s;
        }
        if (obj instanceof Number || obj instanceof Boolean) {
            return obj;
        }
        if (obj instanceof JSONObject || obj instanceof JSONArray) {
            return obj;
        }
        if (obj instanceof Character || obj instanceof Enum) {
            return obj.toString();
        }
        if (obj instanceof byte[]) {
            byte[] data = (byte[]) obj;
            if (data.length == 0) {
                return "<byte[0]>";
            }
            int limit = Math.min(data.length, 8192);
            byte[] slice = limit == data.length ? data : java.util.Arrays.copyOf(data, limit);
            String b64 = android.util.Base64.encodeToString(slice, android.util.Base64.NO_WRAP);
            return "<byte[" + data.length + "] b64[" + limit + "]: " + b64
                    + (limit < data.length ? "...(clip)" : "") + ">";
        }
        if (depth <= 0 || visited.size() > 512) {
            return obj.getClass().getSimpleName();
        }
        if (!visited.add(obj)) {
            return "<ref>";
        }
        if (obj instanceof Map) {
            JSONObject jo = new JSONObject();
            int n = 0;
            for (Map.Entry<?, ?> e : ((Map<?, ?>) obj).entrySet()) {
                if (e.getKey() == null) {
                    continue;
                }
                jo.put(String.valueOf(e.getKey()), toJsonTree(e.getValue(), depth - 1, visited));
                if (++n >= 120) {
                    break;
                }
            }
            return jo;
        }
        if (obj instanceof Collection) {
            JSONArray arr = new JSONArray();
            int n = 0;
            for (Object v : (Collection<?>) obj) {
                arr.put(toJsonTree(v, depth - 1, visited));
                if (++n >= 120) {
                    break;
                }
            }
            return arr;
        }
        Class<?> cls = obj.getClass();
        if (cls.isArray()) {
            JSONArray arr = new JSONArray();
            int len = Math.min(Array.getLength(obj), 120);
            for (int i = 0; i < len; i++) {
                arr.put(toJsonTree(Array.get(obj, i), depth - 1, visited));
            }
            return arr;
        }
        String clsName = cls.getName();
        if (clsName.startsWith("android.") || clsName.startsWith("java.")) {
            return clip(String.valueOf(obj));
        }
        JSONObject jo = new JSONObject();
        Class<?> cur = cls;
        int guard = 0;
        int count = 0;
        while (cur != null && cur != Object.class && guard++ < 5 && count < 80) {
            for (Field f : cur.getDeclaredFields()) {
                int mods = f.getModifiers();
                if (Modifier.isStatic(mods) || f.isSynthetic()) {
                    continue;
                }
                String fn = f.getName();
                if (jo.has(fn)) {
                    continue;
                }
                try {
                    f.setAccessible(true);
                    jo.put(fn, toJsonTree(f.get(obj), depth - 1, visited));
                    count++;
                } catch (Throwable ignored) {
                }
                if (count >= 80) {
                    break;
                }
            }
            cur = cur.getSuperclass();
        }
        return jo;
    }

    private static void addUnhook(XC_MethodHook.Unhook unhook) {
        if (unhook != null) {
            sUnhooks.add(unhook);
        }
    }
}
