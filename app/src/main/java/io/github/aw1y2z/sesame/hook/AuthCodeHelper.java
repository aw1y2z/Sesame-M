package io.github.aw1y2z.sesame.hook;

import io.github.aw1y2z.sesame.util.XHelpers;
import io.github.aw1y2z.sesame.util.Log;
import io.github.aw1y2z.sesame.util.idMap.UserIdMap;
import java.util.HashMap;
import java.util.Collections;

/**
 * OAuth2 授权码服务助手类
 * 用于调用目标应用的 OpenAuthExtension.getAuthCode 方法
 */
public class AuthCodeHelper {
    private static final String TAG = "Oauth2AuthCodeHelper";
    private static ClassLoader classLoader;

    /** 取码失败计数：只在前几次记录，避免日志被刷爆 */
    private static final java.util.concurrent.atomic.AtomicInteger FAIL_COUNT =
            new java.util.concurrent.atomic.AtomicInteger();
    
    /**
     * 初始化 Oauth2AuthCodeHelper
     * @param loader 应用类加载器
     */
    public static void init(ClassLoader loader) {
        classLoader = loader;
    }
    
    /** 同一 appId 取码请求最小间隔：失败或缓存缺失时最多每分钟登记一次，避免高频取码又不长时间拖住其它游戏 */
    private static final long REQUEST_COOLDOWN_MS = 60 * 1000L;
    private static final java.util.Map<String, Long> LAST_REQUEST =
            new java.util.concurrent.ConcurrentHashMap<>();

    /** 优先读当前账号对应的容器取码结果，本进程能取则取并共享，取不到则登记请求（授权码按 uid+appId 隔离） */
    public static String getAuthCode(String appId) {
        String uid = UserIdMap.getCurrentUid();
        if (uid == null || uid.isEmpty()) {
            // 没有账号上下文时不读写跨进程缓存，避免把上一个账号的授权码带到下一个账号
            return fetchDirect(appId);
        }
        String cached = AuthCodeBridge.get(uid, appId);
        if (cached != null) {
            return cached;
        }
        // 本进程能直接取则直接取；取不到才登记给容器进程取回
        String direct = fetchDirect(appId);
        if (direct != null) {
            AuthCodeBridge.put(uid, appId, direct);
            return direct;
        }
        long now = System.currentTimeMillis();
        String reqKey = uid + "|" + appId;
        Long last = LAST_REQUEST.get(reqKey);
        if (last == null || now - last > REQUEST_COOLDOWN_MS) {
            LAST_REQUEST.put(reqKey, now);
            AuthCodeBridge.request(uid, appId);
        }
        return null;
    }

    /** 本进程直接反射取码：仅 ariver 容器进程环境可成功，失败返回 null */
    public static String fetchDirect(String appId) {
        try {
            if (classLoader == null) {
                Log.error("Oauth2AuthCodeHelper 未初始化，请先调用 init 方法");
                return null;
            }
            // 1. 获取并实例化 Oauth2AuthCodeServiceImpl 类
            Class<?> oauth2AuthCodeServiceImplClass = XHelpers.findClass(
                    "com.alibaba.ariver.rpc.biz.proxy.Oauth2AuthCodeServiceImpl",
                    classLoader
            );
            Object oauth2AuthCodeServiceImpl = XHelpers.newInstance(oauth2AuthCodeServiceImplClass);
            
            // 2. 获取并实例化 AuthSkipRequestModel 类
            Class<?> authSkipRequestModelClass = XHelpers.findClass(
                    "com.alibaba.ariver.permission.openauth.model.request.AuthSkipRequestModel",
                    classLoader
            );
            Object authSkipRequestModel = XHelpers.newInstance(authSkipRequestModelClass);
            
            // 3. 设置 AuthSkipRequestModel 的参数
            XHelpers.callMethod(authSkipRequestModel, "setAppId", appId);
            XHelpers.callMethod(
                    authSkipRequestModel,
                    "setCurrentPageUrl",
                    "https://" + appId + ".hybrid.alipay-eco.com/index.html"
            );
            XHelpers.callMethod(authSkipRequestModel, "setFromSystem", "mobilegw_android");
            // Java 中 List.of 是不可变列表，对应 Kotlin 的 listOf
            XHelpers.callMethod(authSkipRequestModel, "setScopeNicks", Collections.singletonList("auth_base"));
            XHelpers.callMethod(
                    authSkipRequestModel,
                    "setState",
                    "QnJpbmcgc21hbGwgYW5kIGJlYXV0aWZ1bCBjaGFuZ2VzIHRvIHRoZSB3b3JsZA=="
            );
            XHelpers.callMethod(authSkipRequestModel, "setIsvAppId", "");
            XHelpers.callMethod(authSkipRequestModel, "setExtInfo", new HashMap<String, String>());
            
            // 构建并设置 appExtInfo 参数
            HashMap<String, String> appExtInfo = new HashMap<>();
            appExtInfo.put("channel", "tinyapp");
            appExtInfo.put("clientAppId", appId);
            XHelpers.callMethod(authSkipRequestModel, "setAppExtInfo", appExtInfo);
            // 4. 调用 getAuthSkipResult 方法获取授权结果
            Object authSkipResult = XHelpers.callMethod(
                    oauth2AuthCodeServiceImpl,
                    "getAuthSkipResult",
                    "AP",
                    null,
                    authSkipRequestModel
            );
            
            // 5. 解析返回结果中的授权码
            if (authSkipResult != null) {
                Object authExecuteResult = XHelpers.callMethod(authSkipResult, "getAuthExecuteResult");
                if (authExecuteResult != null) {
                    Object authCodeObj = XHelpers.callMethod(authExecuteResult, "getAuthCode");
                    return authCodeObj instanceof String ? (String) authCodeObj : null;
                }
            }
            
            return null;
        } catch (Throwable e) {
            // 持续失败的 appId 只记前 3 次异常，避免刷爆日志
            if (FAIL_COUNT.incrementAndGet() <= 3) {
                Log.printStackTrace(TAG + " 获取授权码失败", e);
            }
            return null;
        }
    }
    
    /**
     * 私有化构造方法，避免类被实例化（对应 Kotlin 的 object 单例）
     */
    private AuthCodeHelper() {
        throw new UnsupportedOperationException("Utility class cannot be instantiated");
    }
}