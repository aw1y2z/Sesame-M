package io.github.aw1y2z.sesame.util;

import java.util.Map;

import org.json.JSONObject;

import io.github.aw1y2z.sesame.hook.ApplicationHook;

/** 支付宝侧游戏行为兜底上报（不依赖厂商协议）：游戏中心 RPC 事件序列 + AntEvent 104221 boot_flow 事件 */
public final class GameEventReporter {

    private static final String SCENE_FOREST_LEYUAN = "lianyun_senlin_leyuan";

    private GameEventReporter() {
    }

    /** 按森林乐园场景上报一次模拟游玩行为序列。 */
    public static void reportPlayBehavior(String appId) {
        reportPlayBehavior(appId, SCENE_FOREST_LEYUAN);
    }

    public static void reportPlayBehavior(String appId, String sceneId) {
        reportPlayBehavior(appId, sceneId, sceneId);
    }

    /**
     * sceneId 对应启动 query.channel（写 SCENE_ID）；chInfo 写 CH_INFO 与时长 source，空时回退 sceneId。
     */
    public static void reportPlayBehavior(String appId, String sceneId, String chInfo) {
        reportPlayBehaviorInternal(appId, sceneId, chInfo, "", "2.1.95", "2.2.17", 3000L);
    }

    /** 战令动作上报前置会话：引擎与包版本须对齐客户端序列，否则厂商动作卡末格不计完成 */
    public static void reportScenePlaySession(String appId, String sceneId, String chInfo, String gameVersion) {
        reportPlayBehaviorInternal(appId, sceneId, chInfo, gameVersion, "2.2.19", "2.2.19", 30000L);
    }

    private static void reportPlayBehaviorInternal(String appId, String sceneId, String chInfo,
                                                   String gameVersion, String actionEngineVer,
                                                   String eventEngineVer, long playElapsed) {
        if (appId == null || appId.isEmpty()) {
            return;
        }
        String scene = sceneId == null || sceneId.isEmpty() ? SCENE_FOREST_LEYUAN : sceneId;
        String ch = chInfo == null || chInfo.isEmpty() ? scene : chInfo;
        try {
            JSONObject body = new JSONObject();
            body.put("actionCode", "enterGame");
            body.put("gameId", appId);
            body.put("paladinxVersion", actionEngineVer);
            body.put("source", "gameFramework");
            rpc("com.alipay.gamecenteruprod.biz.rpc.v3.submitUserAction", body.toString());
            reportGameEvent(appId, scene, ch, "GAME_FIRST_FRAME", 0, "paladinx_auto", gameVersion, eventEngineVer);
            reportGameEvent(appId, scene, ch, "loading_completed", 0, "my.reportLoadingCompleted", gameVersion, eventEngineVer);
            reportGameEvent(appId, scene, ch, "game_character_created", 0, "my.reportGameCharacterCreated", gameVersion, eventEngineVer);
            JSONObject dur = new JSONObject();
            dur.put("gameAppId", appId);
            dur.put("playTime", 30);
            dur.put("source", ch);
            dur.put("statisticTag", "");
            rpc("com.alipay.gamecenteruprod.biz.rpc.v3.submitUserPlayDurationAction", dur.toString());
            reportGameEvent(appId, scene, ch, "game_play", playElapsed, "my.reportGamePlay", gameVersion, eventEngineVer);
            reportGameEvent(appId, scene, ch, "authorized", 0, "my.reportAuthorized", gameVersion, eventEngineVer);
        } catch (Throwable t) {
            Log.i("游戏行为⚠️游戏中心上报异常:" + t);
        }
        for (String flow : new String[]{"loading_completed", "game_character_created",
                "game_play", "authorized"}) {
            reportGameBootFlow(appId, flow);
        }
        Log.i("游戏行为📣已上报#" + appId + "#scene=" + scene + "#chInfo=" + ch);
    }

    /**
     * 支付宝自定义游戏事件（my.gameBiz.reportCustomEvent）：动作码即事件码，适用于经该通道上报的厂商。
     * <p>同时发 boot_flow 104221（type 为自定义事件码），与官方 SDK 行为一致。
     */
    public static boolean reportCustomGameEvent(String appId, String sceneId, String chInfo,
                                                String eventId, String gameVersion) {
        if (appId == null || appId.isEmpty() || eventId == null || eventId.isEmpty()) {
            return false;
        }
        String scene = sceneId == null || sceneId.isEmpty() ? SCENE_FOREST_LEYUAN : sceneId;
        String ch = chInfo == null || chInfo.isEmpty() ? scene : chInfo;
        reportGameEvent(appId, scene, ch, eventId, 0, "my.reportCustomEvent", gameVersion, "2.2.17");
        reportGameBootFlow(appId, eventId);
        return true;
    }

    private static void reportGameEvent(String appId, String scene, String chInfo, String eventId,
                                        long elapsed, String source, String gameVersion, String engineVer) {
        try {
            JSONObject attrs = new JSONObject();
            attrs.put("CPS_ID", "unknown");
            attrs.put("SCENE_ID", scene);
            attrs.put("CH_INFO", chInfo);
            attrs.put("PALADINX_VERSION", engineVer);
            attrs.put("PLAY_SCENE", "NORMAL");
            attrs.put("GAME_VERSION", gameVersion == null ? "" : gameVersion);
            if ("GAME_FIRST_FRAME".equals(eventId)) {
                attrs.put("ALIVE_ENTER", "0");
            }
            if (elapsed > 0) {
                attrs.put("GAME_ELAPASED_TIME", elapsed);
            }
            JSONObject ev = new JSONObject();
            ev.put("appId", appId);
            ev.put("eventAttrMap", attrs);
            ev.put("eventId", eventId);
            ev.put("idempotentNo", "platform_" + System.currentTimeMillis() + "_"
                    + (int) (Math.random() * 100000));
            ev.put("source", source != null ? source : "my.reportGamePlay");
            rpc("com.alipay.gameevent.biz.rpc.submitEvent", ev.toString());
        } catch (Throwable ignored) {
        }
    }

    /** boot_flow 事件（104221，bizType=middle）：flowType 取 game_play/loading_completed/game_character_created/authorized */
    public static boolean reportGameBootFlow(String appId, String flowType) {
        if (appId == null || appId.isEmpty() || flowType == null || flowType.isEmpty()) {
            return false;
        }
        try {
            ClassLoader cl = ApplicationHook.getClassLoader();
            if (cl == null) {
                return false;
            }
            Class<?> antEvent = Class.forName(
                    "com.alipay.mobile.common.logging.api.antevent.AntEvent", false, cl);
            Class<?> builderCls = Class.forName(
                    "com.alipay.mobile.common.logging.api.antevent.AntEvent$Builder", false, cl);
            Object builder = builderCls.getDeclaredConstructor().newInstance();

            builderCls.getMethod("setEventID", String.class).invoke(builder, "104221");
            builderCls.getMethod("setBizType", String.class).invoke(builder, "middle");
            builderCls.getMethod("setLoggerLevel", int.class).invoke(builder, 2);

            Object event = builderCls.getMethod("build").invoke(builder);
            Object mapObj = antEvent.getMethod("getExtParams").invoke(event);
            if (mapObj instanceof Map) {
                @SuppressWarnings("unchecked")
                Map<String, String> ext = (Map<String, String>) mapObj;
                JSONObject flow = new JSONObject();
                flow.put("type", flowType);
                flow.put("params", new JSONObject());
                ext.put("third_party_game_boot_flow", flow.toString());
                ext.put("appId", appId);
            }
            antEvent.getMethod("send").invoke(event);
            return true;
        } catch (Throwable t) {
            Log.i("游戏行为⚠️boot_flow上报异常[" + flowType + "]:" + t);
            return false;
        }
    }

    private static void rpc(String method, String body) {
        ApplicationHook.requestString(method, "[" + body + "]");
    }
}
