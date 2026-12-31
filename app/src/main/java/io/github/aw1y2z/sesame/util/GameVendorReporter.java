package io.github.aw1y2z.sesame.util;

import android.os.Build;
import android.util.Base64;
import io.github.aw1y2z.sesame.hook.ApplicationHook;
import io.github.aw1y2z.sesame.hook.AlipayMiniMarkHelper;
import io.github.aw1y2z.sesame.hook.AuthCodeHelper;
import io.github.aw1y2z.sesame.model.task.antGame.GameTask;
import io.github.aw1y2z.sesame.util.idMap.UserIdMap;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.*;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;
import javax.crypto.Cipher;
import javax.crypto.spec.SecretKeySpec;

/** 厂商单次登录及动作协议。批次、账号会话和业务回查由 GameTask 管理。 */
public final class GameVendorReporter {
    private static final Random RANDOM = new Random();
    private static final ThreadLocal<RequestState> REQUEST = new ThreadLocal<>();

    private static final class Meta {
        final String name, version, channel, oid, gcid, appKey, nebulaAppId, companyId, channelId;
        Meta(GameTask game, String channel) {
            name = game.getTitle();
            version = game.getVersion();
            this.channel = channel;
            oid = param(game.getAppId(), "oid");
            gcid = param(game.getAppId(), "gcid");
            String nebulaKey = param(game.getAppId(), "nbAppKey");
            appKey = nebulaKey.isEmpty() ? param(game.getAppId(), "appKey") : nebulaKey;
            nebulaAppId = param(game.getAppId(), "nebulaAppId");
            String group = param(game.getAppId(), "bgid");
            companyId = group.isEmpty() ? param(game.getAppId(), "companyId") : group;
            channelId = param(game.getAppId(), "channelId");
        }
    }

    public static final class Result {
        public final boolean success;
        public final String message, raw, code;
        public final boolean stopCurrentRound, writeStarted, resultUnknown;
        Result(boolean success, String message, RequestState state) {
            this.success = success;
            this.message = message.isEmpty() ? "" : (state.reporting ? "动作上报：" : "厂商登录：") + message;
            writeStarted = state.writeStarted;
            resultUnknown = state.resultUnknown;
            raw = state.response;
            String resultCode = "";
            try {
                JSONObject json = state.sdk.equals("qmhd87") ? qmhdJson(raw) : new JSONObject(raw);
                if (json != null) {
                    for (String key : new String[]{"code", "errorCode", "resultCode", "errcode", "status"}) {
                        if (!json.isNull(key)) resultCode = json.optString(key);
                        if (!resultCode.isEmpty()) break;
                    }
                }
            } catch (Exception ignored) { }
            code = resultCode.isEmpty() && state.httpStatus != 0 ? String.valueOf(state.httpStatus) : resultCode;
            stopCurrentRound = state.stopped || state.httpStatus == 401 || state.httpStatus == 403;
        }
    }

    private static final class RequestState {
        final BooleanSupplier sessionCurrent;
        final String sdk;
        String response = "";
        int httpStatus;
        boolean stopped, reporting, writeStarted, resultUnknown;
        RequestState(BooleanSupplier sessionCurrent, String sdk) {
            this.sessionCurrent = sessionCurrent;
            this.sdk = sdk;
        }
        void requireCurrent() {
            if (Thread.currentThread().isInterrupted()) throw new CancellationException("游戏上报已取消");
            if (!sessionCurrent.getAsBoolean()) {
                stopped = true;
                throw new IllegalStateException("账号会话已变化或已离线，停止游戏上报");
            }
        }
    }

    public static Result reportOnce(GameTask game, String channel, String action,
                                    BooleanSupplier sessionCurrent) {
        RequestState state = new RequestState(sessionCurrent, game.getSdk());
        REQUEST.set(state);
        try {
            state.requireCurrent();
            Meta meta = new Meta(game, channel);
            String appId = game.getAppId();
            String sdk = game.getSdk();
            String authCode = ("yyxxgame".equals(sdk) || "vigame".equals(sdk)) ? "" : AuthCodeHelper.getAuthCode(appId);
            state.requireCurrent();
            if (!"yyxxgame".equals(sdk) && !"vigame".equals(sdk) && (authCode == null || authCode.isEmpty())) {
                state.stopped = true;
                return new Result(false, "厂商登录失败：授权码为空", state);
            }
            Map<String, String> headers = baseHeaders(meta, appId);
            boolean success;
            switch (game.getSdk()) {
                case "haligame": success = reportHaligame(meta, appId, action, authCode, headers); break;
                case "mmhygame": success = reportMmhygame(meta, appId, action, authCode, headers); break;
                case "dianwanshidai": success = reportDianwanshidai(meta, appId, action, authCode, headers); break;
                case "yyxxgame": success = reportYyxx(meta, appId, action, headers); break;
                case "nebula737": success = reportNebula(meta, action, authCode, headers); break;
                case "nebulamy": success = reportNebulaMy(meta, appId, action, authCode); break;
                case "mihuangame": success = reportMihuangame(meta, appId, action, authCode); break;
                case "moxigame": success = reportMoxigame(meta, appId, action, authCode); break;
                case "ewan": success = reportEwan(meta, appId, action, authCode); break;
                case "ckppx": success = reportCkppx(meta, action, authCode); break;
                case "msqyj": success = reportMsqyj(meta, appId, action, authCode); break;
                case "aidalan": success = reportAidalan(meta, appId, action, authCode); break;
                case "mg": success = reportMg(meta, appId, action, authCode); break;
                case "cpchxapi": success = reportCpchx(meta, appId, action, authCode, headers); break;
                case "hnycgames": success = reportHnyc(meta, action, authCode, headers); break;
                case "dianli100": success = reportDianli100(meta, appId, action, authCode, headers); break;
                case "tomato": success = reportTomato(meta, appId, action, authCode, headers); break;
                case "raiyantway": success = reportRaiyantway(meta, appId, action, authCode, headers); break;
                case "flourish": success = reportFlourish(meta, appId, action, authCode, headers); break;
                case "devourad": success = reportDevourad(meta, appId, action, authCode, headers); break;
                case "microfun": success = reportMicrofun(meta, appId, action, authCode, headers); break;
                case "qufang": success = reportQufang(meta, appId, action, authCode, headers); break;
                case "qmhd87": success = reportQmhd87(meta, appId, action, authCode, headers); break;
                case "lumosfun": success = reportLumosfun(meta, appId, action, authCode, headers); break;
                case "tanwan": success = reportTanwan(meta, appId, action, authCode, headers); break;
                case "lieyou": success = reportLieyou(meta, appId, action, authCode, headers); break;
                case "askb48": success = reportAskb48(meta, appId, action, authCode); break;
                case "awsdk": success = reportAwSdk(meta, appId, action, authCode, headers); break;
                case "huanyou7": success = reportHuanyou7(meta, appId, action, authCode, headers); break;
                case "zuiqiang": success = reportZuiqiang(meta, appId, action, authCode, headers); break;
                case "zysdk": success = reportZysdk(meta, appId, action, authCode, headers); break;
                case "tgpax": success = reportTgpax(meta, appId, action, authCode, headers); break;
                case "manyou": success = reportManyou(meta, appId, action, authCode); break;
                case "jysdk": success = reportJysdk(meta, appId, action, authCode, headers); break;
                case "vigame": success = reportVigame(meta, appId, action); break;
                default:
                    return new Result(false, "未支持的厂商协议：" + game.getSdk(), state);
            }
            state.requireCurrent();
            return new Result(success, success ? "" : "厂商登录或上报失败", state);
        } catch (CancellationException e) {
            throw e;
        } catch (Exception e) {
            state.resultUnknown = state.writeStarted && (state.httpStatus == 0 ||
                    (state.httpStatus >= 200 && state.httpStatus < 300));
            return new Result(false, "请求异常：" + e.getMessage(), state);
        } finally {
            REQUEST.remove();
        }
    }

    private static String param(String appId, String key) {
        GameTask game = GameTask.fromAppId(appId);
        return game == null ? "" : game.getProtocolParameters().getOrDefault(key, "");
    }

    private static String paramOr(String appId, String key, String fallback) {
        String value = param(appId, key);
        return value.isEmpty() ? fallback : value;
    }

    // ==================== 厂商盲试登录（识别归属用，不依赖 alipayminimark） ====================

    public static String probeAslkLogin(String appId, String authCode, String gid) {
        try {
            JSONObject body = new JSONObject();
            body.put("code", authCode);
            body.put("pf", "zfb");
            body.put("version", "1.0.0");
            body.put("gid", gid);
            Map<String, String> probeHeaders = new LinkedHashMap<>();
            probeHeaders.put("alipayMiniMark", AlipayMiniMarkHelper.getAlipayMiniMark(appId, "1.0.0"));
            String resp = probeSend("https://gamesapi2.aslk2018.com/v2/game/login", body.toString(),
                    "application/json", appId, false, probeHeaders);
            if (!resp.contains("\"code\":1")) {
                Log.debug("gid探测⏭️[" + appId + "][" + gid + "]" + shorten(resp));
                return null;
            }
            String openId = findString(resp, "openid", "openId");
            return openId.isEmpty() ? "ok" : openId;
        } catch (Throwable t) {
            Log.record("gid探测⚠️[" + gid + "]" + t.getMessage());
            return null;
        }
    }

    public static String probeHnycLogin(String appId, String authCode, String channel, String game) {
        try {
            String segments = "yxtGame/" + game + "/yxtChannel/myxyx/yxtSubChannel/myxyx";
            String body = "authCode=" + URLEncoder.encode(authCode, "UTF-8")
                    + "&scene=" + URLEncoder.encode(channel == null ? "" : channel, "UTF-8");
            String resp = probeSend("https://h5sdk.hnycgames.cn/Channel/login/" + segments, body,
                    "application/x-www-form-urlencoded", appId, true, null);
            String uid = findString(resp, "yxtChannelUserId");
            if (!uid.isEmpty()) {
                return uid;
            }
            Log.debug("厂商探测⏭️[hnycgames][" + game + "]" + shorten(resp));
        } catch (Throwable t) {
            Log.record("厂商探测⚠️[hnycgames] " + t.getMessage());
        }
        return null;
    }

    public static boolean probeCpchxLogin(String appId, String authCode) {
        try {
            JSONObject login = new JSONObject();
            login.put("appId", appId);
            login.put("code", authCode);
            login.put("anonymousCode", JSONObject.NULL);
            login.put("channel", 3);
            login.put("inviteId", "");
            String resp = probeSend("https://cpchxapi.dianwanshidai.com/app-api/game/auth/login-ali",
                    login.toString(), "application/json", appId, false, null);
            if (resp.contains("\"token\"")) {
                return true;
            }
            Log.debug("厂商探测⏭️[cpchxapi][" + appId + "]" + shorten(resp));
        } catch (Throwable t) {
            Log.record("厂商探测⚠️[cpchxapi] " + t.getMessage());
        }
        return false;
    }

    public static boolean probeDianli100Login(String appId, String authCode) {
        try {
            JSONObject login = new JSONObject();
            login.put("authCode", authCode);
            String resp = probeSend("https://alifunc.dianli100.com/majiang/alipay/farm/openid",
                    login.toString(), "application/json", appId, false, null);
            if (resp.contains("\"data\"") && !resp.contains("\"data\":null")) {
                return true;
            }
            Log.debug("厂商探测⏭️[dianli100][" + appId + "]" + shorten(resp));
        } catch (Throwable t) {
            Log.record("厂商探测⚠️[dianli100] " + t.getMessage());
        }
        return false;
    }

    /** bgid 为必填请求头，错误值返回 101；逐个已知 bgid 试登录，任一命中即可。 */
    private static final String[] KNOWN_BGIDS = {
            "6501", "6560", "6617", "6624", "6661", "6680", "6704", "6705",
            "6798", "6914", "6968", "6969",
    };

    public static boolean probeDianwanshidaiLogin(String appId, String authCode) {
        for (String bgid : KNOWN_BGIDS) {
            try {
                JSONObject login = new JSONObject();
                login.put("openid", "");
                login.put("code", authCode);
                login.put("query", new JSONObject());
                Map<String, String> extra = new LinkedHashMap<>();
                extra.put("appid", appId);
                extra.put("app-id", appId);
                extra.put("bgid", bgid);
                String resp = probeSend(
                        "https://platformv2.dianwanshidai.com/api_v2/v1/user/login",
                        login.toString(), "application/json; charset=utf-8", appId, true, extra);
                if (resp.contains("\"openid\"") || resp.contains("\"access_token\"")) {
                    Log.record("厂商探测✅[dianwanshidai][" + appId + "]#bgid=" + bgid);
                    return true;
                }
            } catch (Throwable t) {
                Log.record("厂商探测⚠️[dianwanshidai] " + t.getMessage());
                return false;
            }
        }
        Log.debug("厂商探测⏭️[dianwanshidai][" + appId + "]#已知 bgid 均不匹配");
        return false;
    }

    public static String probeTanwanLogin(String appId, String authCode) {
        if (authCode == null || authCode.isEmpty()) {
            return null;
        }
        try {
            long time = System.currentTimeMillis() / 1000L;
            String sign = md5("Basic_" + "18426" + "87cff45a979e4bece3d8cf55961cf696" + time);
            String trace = UUID.randomUUID().toString().replace("-", "");
            String req = UUID.randomUUID().toString().replace("-", "");
            String body = "agent_id=605386&appid=18426&site_id=40852549"
                    + "&time=" + time + "&sign=" + sign
                    + "&mini_type=ali&mtype=52302&sdk_version_code=3"
                    + "&trace_id=" + trace + "&request_id=" + req
                    + "&query_data=" + URLEncoder.encode("{}", "UTF-8")
                    + "&code=" + URLEncoder.encode(authCode, "UTF-8");
            String resp = probeSend("https://xyxapi.tanwan.com/ali/authorized", body,
                    "application/x-www-form-urlencoded", appId, true, null);
            if (resp.contains("access_token")) {
                String openId = findString(resp, "openId", "openid");
                return openId.isEmpty() ? "ok" : openId;
            }
            Log.debug("厂商探测⏭️[tanwan][" + appId + "]" + shorten(resp));
        } catch (Throwable t) {
            Log.record("厂商探测⚠️[tanwan] " + t.getMessage());
        }
        return null;
    }

    private static String probeSend(String url, String body, String contentType, String appId,
                                    boolean nebulaUa, Map<String, String> extraHeaders) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        try {
            conn.setRequestMethod("POST");
            conn.setConnectTimeout(8000);
            conn.setReadTimeout(8000);
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", contentType);
            conn.setRequestProperty("x-release-type", "ONLINE");
            String ver = ApplicationHook.getAlipayVersionString();
            String ua = System.getProperty("http.agent", "") + (nebulaUa
                    ? " NebulaSDK/1.8.100112 Nebula AliApp(AP/" + ver + ") AlipayClient/" + ver
                    : " AliApp(AP/" + ver + ") AlipayClient/" + ver);
            conn.setRequestProperty("user-agent", ua);
            if (appId != null && !appId.isEmpty()) {
                conn.setRequestProperty("referer",
                        "https://" + appId + ".hybrid.alipay-eco.com/" + appId + "//index.html");
            }
            if (extraHeaders != null) {
                for (Map.Entry<String, String> e : extraHeaders.entrySet()) {
                    conn.setRequestProperty(e.getKey(), e.getValue());
                }
            }
            try (OutputStream os = conn.getOutputStream()) {
                os.write(body.getBytes(StandardCharsets.UTF_8));
            }
            int code = conn.getResponseCode();
            InputStream in = code >= 200 && code < 300 ? conn.getInputStream() : conn.getErrorStream();
            if (in == null) {
                return "";
            }
            StringBuilder sb = new StringBuilder();
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(in, StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    sb.append(line);
                }
            }
            return sb.toString();
        } finally {
            conn.disconnect();
        }
    }

    private static String shorten(String text) {
        if (text == null) {
            return "null";
        }
        return text.length() > 120 ? text.substring(0, 120) : text;
    }

    private static Map<String, String> baseHeaders(Meta meta, String appId) {
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("alipayminimark", AlipayMiniMarkHelper.getAlipayMiniMark(appId, meta.version));
        headers.put("x-release-type", "ONLINE");
        headers.put("referer", "https://" + appId + ".hybrid.alipay-eco.com/" + appId + "/" + meta.version + "/index.html");
        String version = alipayVersion();
        headers.put("user-agent", System.getProperty("http.agent", "") + " AliApp(AP/" + version + ") AlipayClient/" + version);
        return headers;
    }

    /** haligame：get_openid → user_action_submit。 */
    /**
     * vigame（工匠小能手）：动作由游戏经支付宝自定义游戏事件上报（my.gameBiz.reportCustomEvent），
     * 动作码即事件码，无厂商动作 HTTP 接口。
     */
    private static boolean reportVigame(Meta meta, String appId, String action) {
        String channel = meta.channel == null || meta.channel.isEmpty() ? "other" : meta.channel;
        return GameEventReporter.reportCustomGameEvent(appId, channel, channel, action, meta.version);
    }

    private static boolean reportHaligame(Meta meta, String appId, String action, String authCode,
                                          Map<String, String> headers) throws Exception {
        JSONObject auth = new JSONObject();
        Map<String, String> jsonHeaders = new LinkedHashMap<>(headers);
        // get_openid.php 只读 GET query（POST body 会返回"缺少参数"）
        String openIdResp = request("GET", "https://zf.haligame.com/ajax/get_openid.php?auth_code="
                + URLEncoder.encode(authCode, "UTF-8"), "", jsonHeaders);
        String openId = findString(openIdResp, "open_id", "openid", "openId");
        if (openId.isEmpty()) {
            Log.record("游戏上报⏭️[haligame]未取到 open_id#响应=" + shorten(openIdResp));
            return false;
        }
        Map<String, String> submit = new LinkedHashMap<>();
        submit.put("action_code", action);
        submit.put("action_finish_channel", meta.channel);
        submit.put("open_id", openId);
        String reportHost = param(appId, "reportHost");
        Objects.requireNonNull(REQUEST.get()).reporting = true;
        String resp = postForm("https://" + reportHost + "/ajax/user_action_submit.php", submit, headers);
        // 成功格式 {"code":"10000","msg":"Success"}（code 是字符串）
        boolean ok = new JSONObject(resp).optString("code").equals("10000");
        // 动作只是记账，厂商要收到玩家上线/回流信号才把进度回传支付宝
        if (ok) {
            try {
                String uid = URLEncoder.encode(openId, "UTF-8");
                request("GET", "https://server8.haligame.com:39110/get_user_data?uid=" + uid, "", headers);
                request("GET", "https://zfbu2.haligame.com:39003/player_return?uid=" + uid, "", headers);
            } catch (Throwable ignored) {
            }
        }
        Log.debug("游戏任务🎮厂商上报[" + meta.name + "]#" + action + " 结果=" + (ok ? "成功" : "失败"));
        return ok;
    }

    /** mmhygame：签名登录换 Bearer token，再实时上报 zfbGameEvent（eventId + eventChannel）。 */
    private static boolean reportMmhygame(Meta meta, String appId, String action, String authCode,
                                          Map<String, String> headers) throws Exception {
        String serverUrl = paramOr(appId, "serverUrl", "https://sgxc.xyx.mmhygame.com/sgxc");
        String signKey = paramOr(appId, "signKey", "35301dd88a274e269");
        int packageType = 1;
        try {
            packageType = Integer.parseInt(paramOr(appId, "packageType", "1"));
        } catch (Throwable ignored) {
        }
        String version = meta.version == null || meta.version.isEmpty() ? "1.0.0" : meta.version;

        Map<String, String> reqHeaders = new LinkedHashMap<>(headers);
        reqHeaders.put("Content-Type", "application/json");
        reqHeaders.put("Accept-Encoding", "gzip,deflate");

        JSONObject loginBody = new JSONObject();
        loginBody.put("packageType", packageType);
        loginBody.put("code", authCode);
        loginBody.put("version", version);
        loginBody.put("type", 7);
        String loginResp = postMmhySigned(serverUrl + "/login", loginBody, reqHeaders, signKey, null);
        String token = findString(loginResp, "token");
        if (token.isEmpty()) {
            Log.record("游戏上报⏭️[" + meta.name + "]未取到登录凭证");
            Log.debug("游戏上报⏭️[" + meta.name + "]登录响应=" + shorten(loginResp));
            return false;
        }

        JSONObject eventBody = new JSONObject();
        eventBody.put("eventId", action);
        // eventChannel 与启动 query.channel 一致，缺失时官方回退 "other"
        eventBody.put("eventChannel", meta.channel == null || meta.channel.isEmpty() ? "other" : meta.channel);
        Objects.requireNonNull(REQUEST.get()).reporting = true;
        String resp = postMmhySigned(serverUrl + "/api/reqZfbGameEvent", eventBody, reqHeaders, signKey, token);
        JSONObject json = new JSONObject(resp);
        int code = json.optInt("code", 0);
        boolean ok = code == 0 || code == 200;
        if (!ok) {
            Log.debug("游戏上报⏭️[" + meta.name + "]动作未受理#响应=" + shorten(resp));
        }
        return ok;
    }

    private static String postMmhySigned(String url, JSONObject bodyObj, Map<String, String> baseHeaders,
                                         String signKey, String token) throws Exception {
        String bodyStr = bodyObj.toString();
        StringBuilder nonceSb = new StringBuilder(8);
        String alphabet = "0123456789abcdefghijklmnopqrstuvwxyz";
        for (int i = 0; i < 8; i++) {
            nonceSb.append(alphabet.charAt(RANDOM.nextInt(alphabet.length())));
        }
        String nonce = nonceSb.toString();
        String timestamp = String.valueOf(System.currentTimeMillis());
        String signRaw = "nonce=" + nonce + "&timestamp=" + timestamp + bodyStr + signKey;
        byte[] md5 = MessageDigest.getInstance("MD5").digest(signRaw.getBytes(StandardCharsets.UTF_8));
        String sign = Base64.encodeToString(md5, Base64.NO_WRAP);

        Map<String, String> reqHeaders = new LinkedHashMap<>(baseHeaders);
        reqHeaders.put("x-signature", sign);
        if (token != null && !token.isEmpty()) {
            reqHeaders.put("Authorization", "Bearer " + token);
        }
        return post(url + "?nonce=" + nonce + "&timestamp=" + timestamp, bodyStr, reqHeaders);
    }

    /** askb48（遮天）：get_ali_openid_1.php 换 open_id → ali_submit_1.php 上报动作码。 */
    private static boolean reportAskb48(Meta meta, String appId, String action, String authCode) throws Exception {
        if (authCode == null || authCode.isEmpty()) {
            return false;
        }
        String gameId = paramOr(appId, "gameId", "");
        if (gameId.isEmpty()) {
            return false;
        }
        String api = paramOr(appId, "api", "https://sdk.askb48.com/game/");
        if (!api.endsWith("/")) {
            api = api + "/";
        }
        String appIdNum = paramOr(appId, "appId", appId);
        Map<String, String> empty = new LinkedHashMap<>();
        String openResp = request("GET", api + "pc/get_ali_openid_1.php?code="
                + URLEncoder.encode(authCode, "UTF-8") + "&pf=zfb&gameid="
                + URLEncoder.encode(gameId, "UTF-8"), "", empty);
        String openId = findString(openResp, "open_id");
        if (openId.isEmpty()) {
            Log.debug("游戏任务⏭️[" + meta.name + "]#askb48 未取到 open_id，响应=" + shorten(openResp));
            return false;
        }
        String channel = meta.channel == null || meta.channel.isEmpty() ? "other" : meta.channel;
        Objects.requireNonNull(REQUEST.get()).reporting = true;
        String resp = request("GET", api + "pc/ali_submit_1.php?app_id="
                + URLEncoder.encode(appIdNum, "UTF-8") + "&open_id="
                + URLEncoder.encode(openId, "UTF-8") + "&action_code="
                + URLEncoder.encode(action, "UTF-8") + "&action_finish_date="
                + System.currentTimeMillis() + "&action_finish_channel="
                + URLEncoder.encode(channel, "UTF-8") + "&gameid="
                + URLEncoder.encode(gameId, "UTF-8"), "", empty);
        JSONObject json = new JSONObject(resp);
        JSONObject result = json.optJSONObject("alipay_user_gamecenter_incrementgameaction_submit_response");
        boolean ok = result != null && "10000".equals(result.optString("code"));
        Log.debug("游戏任务🎮厂商上报[" + meta.name + "]#" + action + " 结果=" + (ok ? "成功" : "失败")
                + (ok ? "" : "，响应=" + shorten(resp)));
        return ok;
    }

    /** lieyou（乐游/igame58）：getOpenId?code= 换 openid → ali/action/submit 上报 behaviour。 */
    private static boolean reportLieyou(Meta meta, String appId, String action, String authCode,
                                        Map<String, String> headers) throws Exception {
        if (authCode == null || authCode.isEmpty()) {
            return false;
        }
        String host = paramOr(appId, "host", "https://aam.igame58.com");
        String umid = paramOr(appId, "umid", "");
        Map<String, String> loginHeaders = new LinkedHashMap<>();
        loginHeaders.put("umid", umid);
        loginHeaders.put("channel", "zhifubao");
        loginHeaders.put("platform", "1");
        String openResp = request("GET", host + "/mini/three/getOpenId?code="
                + URLEncoder.encode(authCode, "UTF-8"), "", loginHeaders);
        String openId = findString(openResp, "open_id", "openId", "openid");
        if (openId.isEmpty()) {
            Log.debug("游戏任务⏭️[" + meta.name + "]#lieyou 未取到 openid，响应=" + shorten(openResp));
            return false;
        }
        JSONObject body = new JSONObject();
        body.put("actionCode", action);
        body.put("actionFinishChannel", meta.channel == null || meta.channel.isEmpty() ? "other" : meta.channel);
        Map<String, String> submitHeaders = new LinkedHashMap<>(headers);
        submitHeaders.put("Content-Type", "application/json; charset=utf-8");
        submitHeaders.put("Cache-Control", "no-cache");
        submitHeaders.put("channel", "zhifubao");
        submitHeaders.put("platform", "1");
        submitHeaders.put("umid", umid);
        submitHeaders.put("openid", openId);
        submitHeaders.put("versionCode", meta.version == null ? "" : meta.version);
        submitHeaders.put("language", "zh_CN");
        submitHeaders.put("h5Support", "1");
        submitHeaders.put("device", "{}");
        Objects.requireNonNull(REQUEST.get()).reporting = true;
        String resp = post(host + "/mini/three/ali/action/submit", body.toString(), submitHeaders);
        JSONObject json = new JSONObject(resp);
        JSONObject data = json.optJSONObject("data");
        boolean ok = json.optInt("code", 0) == 200
                && (data == null || data.optString("code", "10000").equals("10000"));
        Log.debug("游戏任务🎮厂商上报[" + meta.name + "]#" + action + " 结果=" + (ok ? "成功" : "失败")
                + (ok ? "" : "，响应=" + shorten(resp)));
        return ok;
    }

    /** dianwanshidai：user/login → ZfbSop/behavior。 */
    private static boolean reportDianwanshidai(Meta meta, String appId, String action, String authCode,
                                               Map<String, String> headers) throws Exception {
        JSONObject login = new JSONObject();
        login.put("openid", "");
        login.put("code", authCode);
        JSONObject query = new JSONObject();
        query.put("channel", "");
        login.put("query", query);
        Map<String, String> loginHeaders = new LinkedHashMap<>(headers);
        loginHeaders.put("content-type", "application/json; charset=utf-8");
        loginHeaders.put("appid", appId);
        loginHeaders.put("app-id", appId);
        loginHeaders.put("bgid", meta.companyId);
        String loginResp = post("https://platformv2.dianwanshidai.com/api_v2/v1/user/login",
                login.toString(), loginHeaders);
        String openId = findString(loginResp, "openid", "open_id", "openId");
        if (openId.isEmpty()) {
            Log.debug("游戏任务⏭️[" + meta.name + "]#dianwanshidai 未取到 openid，响应=" + loginResp);
            return false;
        }
        JSONObject behavior = new JSONObject();
        behavior.put("openid", openId);
        behavior.put("action_code", action);
        behavior.put("channel", meta.channel);
        Objects.requireNonNull(REQUEST.get()).reporting = true;
        String resp = post("https://platformv2.dianwanshidai.com/api_v2/v1/ZfbSop/behavior",
                behavior.toString(), loginHeaders);
        // 成功格式 {"code":200,"msg":"上报成功"}
        boolean ok = new JSONObject(resp).optString("code").equals("200");
        Log.debug("游戏任务🎮厂商上报[" + meta.name + "]#" + action + " 结果=" + (ok ? "成功" : "失败"));
        return ok;
    }

    /** yyxxgame：无登录，带支付宝 UID + md5 签名上报；域名取表 param[reportHost]，缺省回落默认域名。 */
    private static boolean reportYyxx(Meta meta, String appId, String action,
                                      Map<String, String> headers) throws Exception {
        // JSONObject.put(key, null) 会移除该键，服务端随即报 field "user_id" is not set，
        // 故先取 hook 的 UID，取不到再回落到模块缓存的当前 UID。
        String userId = UserIdMap.getCurrentUserId();
        if (userId == null || userId.isEmpty()) {
            userId = UserIdMap.getCurrentUserId();
        }
        if (userId == null || userId.isEmpty()) {
            Log.debug("游戏任务🎮厂商上报[" + meta.name + "]#" + action + "，跳过：未取到支付宝 UID");
            return false;
        }
        Log.debug("游戏任务🎮厂商上报[" + meta.name + "]#user_id=" + userId
                + "（len=" + userId.length() + "），oid=" + meta.oid + "，gcid=" + meta.gcid
                + "，channel=" + meta.channel);
        long time = System.currentTimeMillis();
        String signSrc = "action_code=" + action
                + "&action_finish_channel=" + meta.channel
                + "&gcid=" + meta.gcid
                + "&oid=" + meta.oid
                + "&user_id=" + userId
                + "&time=" + time
                + "undefined";
        // 服务端只按表单字段解析：发 JSON 会 400 field "user_id" is not set
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("user_id", userId);
        fields.put("action_code", action);
        fields.put("action_finish_channel", meta.channel);
        fields.put("oid", meta.oid);
        fields.put("gcid", meta.gcid);
        fields.put("sign", md5(signSrc));
        fields.put("time", String.valueOf(time));
        // 同族换域名（yxzygame 与 yyxxgame 同模板），差异走表 param，不硬编码
        String host = param(appId, "reportHost");
        if (host.isEmpty()) {
            host = "fumodasapi.yyxxgame.com";
        }
        String reportUrl = "https://" + host + "/alipay/alipay_game_report";
        Objects.requireNonNull(REQUEST.get()).reporting = true;
        String resp = postForm(reportUrl, fields, headers);
        // 成功格式 {"msg":"success","code":1}
        boolean ok = new JSONObject(resp).optString("code").equals("1");
        if (ok) {
            Log.debug("游戏任务🎮厂商上报[" + meta.name + "]#" + action + " 结果=成功");
        } else {
            Log.debug("游戏任务🎮厂商上报[" + meta.name + "]#" + action + " 结果=失败"
                    + "\n请求: POST " + reportUrl
                    + "\n参数: " + fields
                    + "\n响应: " + resp);
        }
        return ok;
    }

    /** nebula737（一步两步）：account/user/detail 登录 → behavior/report。 */
    private static boolean reportNebula(Meta meta, String action, String authCode,
                                        Map<String, String> headers) throws Exception {
        Map<String, String> params = new LinkedHashMap<>();
        params.put("app_id", meta.nebulaAppId);
        params.put("channel_id", meta.channelId);
        params.put("code", authCode);
        params.put("company_id", meta.companyId);
        params.put("data_version", "1");
        params.put("device_id", randomHex(32));
        params.put("device_type", Build.MODEL);
        params.put("extend", "");
        params.put("game_version", "1.6.13");
        params.put("is_debug", "0");
        params.put("network_mode", "0");
        params.put("open_id", "");
        params.put("os", "1");
        params.put("os_version", Build.VERSION.RELEASE);
        params.put("passport_code", "alipayminigame");
        params.put("payment_code", "alipayminigame");
        params.put("sdk_version", "3.4.35");
        params.put("sign_nonce", randomHexUpper(8));
        params.put("sign_type", "md5");
        params.put("sign_version", "1.0");
        params.put("startup_id", randomHex(32));
        params.put("timestamp", String.valueOf(System.currentTimeMillis() / 1000));
        params.put("union_id", "");
        params.put("user_id", "0");
        JSONObject login = new JSONObject();
        for (Map.Entry<String, String> entry : params.entrySet()) {
            login.put(entry.getKey(), entry.getValue());
        }
        login.put("sign", md5(encodedSorted(params) + "&" + meta.appKey));
        Map<String, String> jsonHeaders = new LinkedHashMap<>(headers);
        jsonHeaders.put("content-type", "application/json; charset=utf-8");
        String loginResp = post("https://gate-nebula.737.com/account/user/detail",
                login.toString(), jsonHeaders);
        String openId = findString(loginResp, "open_id", "openId");
        String userId = findString(loginResp, "user_id", "userId");
        if (openId.isEmpty() || userId.isEmpty()) {
            Log.debug("游戏任务⏭️[" + meta.name + "]#nebula 登录未取到 open_id/user_id，响应=" + loginResp);
            return false;
        }
        Map<String, String> report = new LinkedHashMap<>();
        report.put("action_code", action);
        report.put("action_finish_channel", meta.channel);
        report.put("action_finish_date", new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA)
                .format(new Date()));
        report.put("app_id", meta.nebulaAppId);
        report.put("channel_id", meta.channelId);
        report.put("open_id", openId);
        report.put("out_biz_no", randomHex(32));
        report.put("user_id", userId);
        JSONObject body = new JSONObject();
        for (Map.Entry<String, String> entry : report.entrySet()) {
            body.put(entry.getKey(), entry.getValue());
            if ("channel_id".equals(entry.getKey())) {
                body.put(entry.getKey(), Integer.parseInt(entry.getValue()));
            }
        }
        body.put("sign", md5(encodedSorted(report) + "&" + meta.appKey));
        Objects.requireNonNull(REQUEST.get()).reporting = true;
        String resp = post("https://api-combine.feiyu.com/v1/alipayMiniGame/behavior/report",
                body.toString(), jsonHeaders);
        JSONObject response = new JSONObject(resp);
        boolean ok = response.has("status") ? response.optInt("status", -1) == 0
                : response.optString("code").equals("2000");
        Log.debug("游戏任务🎮厂商上报[" + meta.name + "]#" + action + " 结果=" + (ok ? "成功" : "失败"));
        return ok;
    }

    /** moxigame（会员小庭院/农场萌小院/小鸡料理王）：pay 中台或直连登录 → 角色登录换 gameId/token → 动作上报。 */
    private static boolean reportMoxigame(Meta meta, String appId, String action,
                                          String authCode) throws Exception {
        if (authCode == null || authCode.isEmpty()) {
            return false;
        }
        Map<String, String> jsonHeaders = new LinkedHashMap<>();
        jsonHeaders.put("Content-Type", "application/json; charset=utf-8");
        String channel = meta.channel == null || meta.channel.isEmpty() ? "other" : meta.channel;
        String roleBase = paramOr(appId, "roleBase", "https://one-zfb-hy.moxigame.cn/hy-banhao-gameproxy");
        String actionBase = paramOr(appId, "actionBase", "https://one-zfb-hy.moxigame.cn/xmty-hy-banhao-a");
        String actionPath = paramOr(appId, "actionPath", "/api/api/redirectAlipay");
        String clientVersion = paramOr(appId, "clientVersion", "v2.47.0");
        String targetServer = paramOr(appId, "targetServer", "onlineA");
        boolean directAuth = "1".equals(param(appId, "directAuth"));
        JSONObject role = new JSONObject();
        if (directAuth) {
            role.put("authCode", authCode);
            role.put("entranceTags", channel);
            role.put("isMiniApp", true);
        } else {
            JSONObject pay = new JSONObject();
            pay.put("code", authCode);
            pay.put("appid", appId);
            String payResp = post("https://pay.moxigame.cn/auth/login", pay.toString(), jsonHeaders);
            JSONObject pr = new JSONObject(payResp);
            JSONObject middle = pr.optJSONObject("data");
            if (pr.optInt("code", -1) != 0 || middle == null) {
                Log.debug("游戏任务⏭️[" + meta.name + "]#moxigame 中台登录失败，响应=" + shorten(payResp));
                return false;
            }
            String openId = "";
            try {
                Object inner = middle.opt("data");
                JSONObject innerObj;
                if (inner instanceof String) {
                    innerObj = new JSONObject((String) inner);
                } else if (inner instanceof JSONObject) {
                    innerObj = (JSONObject) inner;
                } else {
                    innerObj = null;
                }
                if (innerObj != null) {
                    JSONObject detail = innerObj.optJSONObject("detail");
                    if (detail != null && !detail.optString("unionid", "").isEmpty()) {
                        openId = detail.optString("unionid");
                    } else {
                        openId = innerObj.optString("uid", "");
                    }
                }
            } catch (Throwable ignored) {
            }
            if (openId.isEmpty()) {
                return false;
            }
            role.put("middleLoginData", middle);
            role.put("channel", channel);
            role.put("gameId", openId);
            role.put("entranceTags", new JSONObject());
        }
        role.put("reqIdx", 1);
        role.put("targetServer", targetServer);
        role.put("clientVersion", clientVersion);
        String roleResp = post(roleBase + "/api/role/login",
                role.toString(), jsonHeaders);
        JSONObject rr = new JSONObject(roleResp);
        JSONObject wrap = rr;
        if (rr.optInt("code", -1) != 200) {
            JSONObject outer = rr.optJSONObject("data");
            if (outer != null && outer.optInt("code", -1) == 200) {
                wrap = outer;
            }
        }
        JSONObject roleData = wrap.optJSONObject("data");
        String gameId = roleData == null ? "" : roleData.optString("gameId", "");
        String token = roleData == null ? "" : roleData.optString("token", "");
        if (wrap.optInt("code", -1) != 200 || gameId.isEmpty() || token.isEmpty()) {
            Log.debug("游戏任务⏭️[" + meta.name + "]#moxigame 角色登录失败，响应=" + shorten(roleResp));
            return false;
        }
        JSONObject report = new JSONObject();
        report.put("reqIdx", 2);
        report.put("gameId", gameId);
        report.put("token", token);
        report.put("targetServer", targetServer);
        report.put("clientVersion", clientVersion);
        report.put("actionCode", action);
        report.put("finishChannel", channel);
        Objects.requireNonNull(REQUEST.get()).reporting = true;
        String resp = post(actionBase + actionPath,
                report.toString(), jsonHeaders);
        JSONObject json = new JSONObject(resp);
        JSONObject data = json.optJSONObject("data");
        boolean ok = json.optInt("code", -1) == 200 && data != null
                && (data.optString("code", "").equals("10000") || data.optInt("code", -1) == 200);
        Log.debug("游戏任务🎮厂商上报[" + meta.name + "]#" + action + " 结果=" + (ok ? "成功" : "失败")
                + (ok ? "" : "，响应=" + shorten(resp)));
        return ok;
    }

    /** zuiqiang（最强/农场火柴人）：alipay/login 换 user_id → gameActionSubmit 上报动作。 */
    private static boolean reportZuiqiang(Meta meta, String appId, String action, String authCode,
                                          Map<String, String> headers) throws Exception {
        if (authCode == null || authCode.isEmpty()) {
            return false;
        }
        String base = paramOr(appId, "base", "https://game.zuiqiangyingyu.net");
        String appName = paramOr(appId, "app_name", "nchcrzfb");
        String loginUrl = base + "/common/alipay/login?app_name=" + URLEncoder.encode(appName, "UTF-8")
                + "&authorization_code=" + URLEncoder.encode(authCode, "UTF-8") + "&scope=auth_base";
        String loginResp = request("GET", loginUrl, "", headers);
        JSONObject loginJson = new JSONObject(loginResp);
        JSONObject data = loginJson.optJSONObject("data");
        JSONObject token = data == null ? null : data.optJSONObject("alipay_system_oauth_token_response");
        String userId = token == null ? "" : token.optString("user_id", "");
        if (userId.isEmpty()) {
            Log.debug("游戏任务⏭️[" + meta.name + "]#zuiqiang 登录未取到 user_id，响应=" + shorten(loginResp));
            return false;
        }
        String channel = meta.channel == null || meta.channel.isEmpty() ? "other" : meta.channel;
        String timestamp = String.format(Locale.US, "%.3f", System.currentTimeMillis() / 1000.0);
        String submitUrl = base + "/common/alipay/gameActionSubmit?app_name="
                + URLEncoder.encode(appName, "UTF-8")
                + "&alipay_user_id=" + URLEncoder.encode(userId, "UTF-8")
                + "&action_code=" + URLEncoder.encode(action, "UTF-8")
                + "&channel=" + URLEncoder.encode(channel, "UTF-8")
                + "&timestamp=" + timestamp;
        Objects.requireNonNull(REQUEST.get()).reporting = true;
        String resp = request("GET", submitUrl, "", headers);
        JSONObject json = new JSONObject(resp);
        boolean ok = "success".equals(json.optString("data"));
        Log.debug("游戏任务🎮厂商上报[" + meta.name + "]#" + action + " 结果=" + (ok ? "成功" : "失败")
                + (ok ? "" : "，响应=" + shorten(resp)));
        return ok;
    }

    /** zysdk（农场叠叠叠）：Base64 JSON 登录 → alipayIncReport 上报动作，sign=md5(body+token)。 */
    private static boolean reportZysdk(Meta meta, String appId, String action, String authCode,
                                       Map<String, String> headers) throws Exception {
        if (authCode == null || authCode.isEmpty()) {
            return false;
        }
        String base = paramOr(appId, "base", "https://api.vip888888.top/");
        if (!base.endsWith("/")) {
            base = base + "/";
        }
        String zyAppId = paramOr(appId, "app_id", "7428");
        String platformId = paramOr(appId, "platform_id", "13");
        String version = paramOr(appId, "version", "20250331V1.0.0");
        String sdkVersion = paramOr(appId, "sdkVersion", "v1.0.1");
        String loginToken = paramOr(appId, "loginToken", "KsrPfSdfQsld56WaPnYj8nfIVEaa7LDk");
        String channel = meta.channel == null || meta.channel.isEmpty() ? "other" : meta.channel;
        JSONObject login = new JSONObject();
        login.put("platform_id", platformId);
        login.put("app_id", zyAppId);
        login.put("param1", authCode);
        login.put("param2", JSONObject.NULL);
        login.put("param3", JSONObject.NULL);
        login.put("channel_id", "");
        login.put("jump_id", -1);
        login.put("scene_id", 0);
        login.put("share_id", 0);
        login.put("version", version);
        login.put("wx_version", "12.12.68.8000");
        login.put("language", "zh-Hans");
        login.put("sdk_version", sdkVersion);
        login.put("wx_query", new JSONObject().put("channel", channel));
        login.put("time", System.currentTimeMillis());
        String loginBody = Base64.encodeToString(login.toString().getBytes(StandardCharsets.UTF_8),
                Base64.NO_WRAP);
        Map<String, String> loginHeaders = new LinkedHashMap<>(headers);
        loginHeaders.put("Content-Type", "application/json");
        loginHeaders.put("sign", md5(loginBody + loginToken));
        String loginResp = post(base + "v1/login", loginBody, loginHeaders);
        JSONObject lj = new JSONObject(loginResp);
        JSONObject ld = lj.optJSONObject("data");
        if (ld == null || ld.optString("token", "").isEmpty()) {
            Log.debug("游戏任务⏭️[" + meta.name + "]#zysdk 登录失败，响应=" + loginResp);
            return false;
        }
        String id = ld.optString("id", "");
        String token = ld.optString("token", "");
        JSONObject report = new JSONObject();
        report.put("action_code", action);
        report.put("action_finish_channel", channel);
        report.put("time", System.currentTimeMillis());
        String reportBody = Base64.encodeToString(report.toString().getBytes(StandardCharsets.UTF_8),
                Base64.NO_WRAP);
        Map<String, String> reportHeaders = new LinkedHashMap<>(headers);
        reportHeaders.put("Content-Type", "application/json");
        reportHeaders.put("sign", md5(reportBody + token));
        reportHeaders.put("id", id);
        reportHeaders.put("appid", zyAppId);
        Objects.requireNonNull(REQUEST.get()).reporting = true;
        String resp = post(base + "v1/alipayIncReport", reportBody, reportHeaders);
        JSONObject json = new JSONObject(resp);
        boolean ok = json.optInt("status", -1) == 200;
        Log.debug("游戏任务🎮厂商上报[" + meta.name + "]#" + action + " 结果=" + (ok ? "成功" : "失败")
                + (ok ? "" : "，响应=" + shorten(resp)));
        return ok;
    }

    /** tgpax（农场水排序）：token/alipay 换 JWT → login → alipay_api/increment_game_action。 */
    private static boolean reportTgpax(Meta meta, String appId, String action, String authCode,
                                       Map<String, String> headers) throws Exception {
        if (authCode == null || authCode.isEmpty()) {
            return false;
        }
        String base = paramOr(appId, "base", "https://zfbvip.tgpax.cn/game/v3");
        if (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        String version = paramOr(appId, "version", "1.2.0");
        String scene = paramOr(appId, "scene", "zfb_nc");
        String channel = meta.channel == null || meta.channel.isEmpty() ? "other" : meta.channel;
        Map<String, String> jsonHeaders = new LinkedHashMap<>(headers);
        jsonHeaders.put("content-type", "application/json");
        JSONObject tokenBody = new JSONObject();
        tokenBody.put("appid", appId);
        tokenBody.put("code", authCode);
        tokenBody.put("version", version);
        String tokenResp = post(base + "/token_api/token/alipay", tokenBody.toString(), jsonHeaders);
        JSONObject tj = new JSONObject(tokenResp);
        String token = tj.optString("token", "");
        if (!"ok".equals(tj.optString("status", "")) || token.isEmpty()) {
            Log.debug("游戏任务⏭️[" + meta.name + "]#tgpax 取 token 失败，响应=" + shorten(tokenResp));
            return false;
        }
        Map<String, String> authHeaders = new LinkedHashMap<>(jsonHeaders);
        authHeaders.put("Authorization", token);
        String loginResp = post(base + "/login_api/login",
                new JSONObject().put("scene", scene).toString(), authHeaders);
        JSONObject lj = new JSONObject(loginResp);
        if (!"ok".equals(lj.optString("status", ""))) {
            Log.debug("游戏任务⏭️[" + meta.name + "]#tgpax 登录失败，响应=" + shorten(loginResp));
            return false;
        }
        JSONObject report = new JSONObject();
        report.put("action_code", action);
        report.put("action_finish_channel", channel);
        Objects.requireNonNull(REQUEST.get()).reporting = true;
        String resp = post(base + "/alipay_api/increment_game_action", report.toString(), authHeaders);
        JSONObject json = new JSONObject(resp);
        JSONObject data = json.optJSONObject("data");
        boolean ok = "ok".equals(json.optString("status", "")) && data != null
                && "10000".equals(data.optString("code", ""));
        Log.debug("游戏任务🎮厂商上报[" + meta.name + "]#" + action + " 结果=" + (ok ? "成功" : "失败")
                + (ok ? "" : "，响应=" + shorten(resp)));
        return ok;
    }

    /** manyou（营救小鸡）：platformLogin → center/query → center/update → auth/login → alipay-report/report。 */
    private static boolean reportManyou(Meta meta, String appId, String action, String authCode) throws Exception {
        if (authCode == null || authCode.isEmpty()) {
            return false;
        }
        String mainBase = paramOr(appId, "mainBase", "https://jump.manyoukeji2024.com");
        String gameBase = paramOr(appId, "gameBase", "https://s1jump.manyoukeji2024.com");
        String secretKey = paramOr(appId, "secretKey", "wR98pbzVzdgF3p5AHMpZwaNU3WTuFVCn");
        String thirdType = paramOr(appId, "thirdPlatformType", "2");
        Map<String, String> p1 = new LinkedHashMap<>();
        p1.put("thirdCode", authCode);
        p1.put("thirdPlatformType", thirdType);
        String p1Resp = manyouPost(mainBase, "/auth/platformLogin", p1, secretKey, "");
        JSONObject j1 = new JSONObject(p1Resp);
        JSONObject d1 = j1.optJSONObject("data");
        String account = d1 == null ? "" : d1.optString("thirdAccount", "");
        if (account.isEmpty()) {
            Log.debug("游戏任务⏭️[" + meta.name + "]#manyou 平台登录失败，响应=" + shorten(p1Resp));
            return false;
        }
        Map<String, String> p2 = new LinkedHashMap<>();
        p2.put("accountName", account);
        manyouPost(mainBase, "/center/query", p2, secretKey, "");
        Map<String, String> p3 = new LinkedHashMap<>();
        p3.put("accountName", account);
        p3.put("sid", "1");
        manyouPost(gameBase, "/center/update", p3, secretKey, "");
        Map<String, String> p4 = new LinkedHashMap<>();
        p4.put("accountName", account);
        p4.put("password", "");
        p4.put("thirdCode", "");
        p4.put("thirdPlatformType", thirdType);
        String p4Resp = manyouPost(gameBase, "/auth/login", p4, secretKey, "");
        JSONObject j4 = new JSONObject(p4Resp);
        JSONObject d4 = j4.optJSONObject("data");
        String token = d4 == null ? "" : d4.optString("accessToken", "");
        String accountId = d4 == null ? "" : d4.optString("accountId", "");
        if (token.isEmpty() || accountId.isEmpty()) {
            Log.debug("游戏任务⏭️[" + meta.name + "]#manyou 登录失败，响应=" + shorten(p4Resp));
            return false;
        }
        String channel = meta.channel == null || meta.channel.isEmpty() ? "other" : meta.channel;
        Map<String, String> report = new LinkedHashMap<>();
        report.put("account_id", accountId);
        report.put("actionCode", action);
        report.put("actionFinishChannel", channel);
        Objects.requireNonNull(REQUEST.get()).reporting = true;
        String resp = manyouPost(gameBase, "/alipay-report/report", report, secretKey, token);
        JSONObject json = new JSONObject(resp);
        boolean ok = json.optInt("code", -1) == 0 && "success".equals(json.optString("data", ""));
        Log.debug("游戏任务🎮厂商上报[" + meta.name + "]#" + action + " 结果=" + (ok ? "成功" : "失败")
                + (ok ? "" : "，响应=" + shorten(resp)));
        return ok;
    }

    private static String manyouPost(String base, String path, Map<String, String> params,
                                     String secretKey, String token) throws Exception {
        Map<String, String> all = new LinkedHashMap<>(params);
        all.put("time", String.valueOf(System.currentTimeMillis()));
        List<String> keys = new ArrayList<>(all.keySet());
        java.util.Collections.sort(keys);
        StringBuilder raw = new StringBuilder();
        for (String k : keys) {
            if ("sign".equals(k)) {
                continue;
            }
            raw.append(k).append('=').append(all.get(k)).append('&');
        }
        raw.append("url=").append(path).append("&key=").append(secretKey);
        all.put("sign", md5(raw.toString()));
        StringBuilder form = new StringBuilder();
        for (Map.Entry<String, String> e : all.entrySet()) {
            if (form.length() > 0) {
                form.append('&');
            }
            form.append(URLEncoder.encode(e.getKey(), "UTF-8")).append('=')
                    .append(URLEncoder.encode(e.getValue(), "UTF-8"));
        }
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Content-Type", "application/x-www-form-urlencoded");
        if (token != null && !token.isEmpty()) {
            headers.put("Authorization", "Bearer " + token);
        }
        return post(base + path, form.toString(), headers);
    }

    /** jysdk（解压俄罗斯方块）：app/init → platform/login → platform/action_report。 */
    private static boolean reportJysdk(Meta meta, String appId, String action, String authCode,
                                       Map<String, String> headers) throws Exception {
        if (authCode == null || authCode.isEmpty()) {
            return false;
        }
        String base = paramOr(appId, "base", "https://pt-sdk-api.jingyougz.com");
        String appKey = paramOr(appId, "app_key", "ofHCFJVjdl7Wr169G5uSOmXjKaMEIniT");
        String jyAppId = paramOr(appId, "app_id", "1750390480");
        String channelId = paramOr(appId, "channel_id", "1036");
        String clientVer = paramOr(appId, "client_ver", "7.2.5");
        String sdkVer = paramOr(appId, "sdk_ver", "1.4.16");
        String channel = meta.channel == null || meta.channel.isEmpty() ? "other" : meta.channel;
        Map<String, String> jsonHeaders = new LinkedHashMap<>(headers);
        jsonHeaders.put("content-type", "application/json");
        String traceId = System.currentTimeMillis() / 1000L + randomAlnum(32);
        String deviceId = System.currentTimeMillis() / 1000L + randomAlnum(22);
        JSONObject deviceInfo = new JSONObject();
        deviceInfo.put("screenWidth", 1080);
        deviceInfo.put("screenHeight", 2400);
        deviceInfo.put("windowWidth", 392);
        deviceInfo.put("windowHeight", 872);
        deviceInfo.put("pixelRatio", 2.75);
        deviceInfo.put("model", Build.MODEL == null ? "" : Build.MODEL);
        deviceInfo.put("system", Build.VERSION.RELEASE == null ? "17" : Build.VERSION.RELEASE);
        deviceInfo.put("platform", "Android");
        deviceInfo.put("version", alipayVersion());
        deviceInfo.put("language", "zh-Hans");
        deviceInfo.put("isIphoneXSeries", false);

        JSONObject init = jysdkBase(jyAppId, channelId, clientVer, sdkVer, channel, traceId, deviceId,
                deviceInfo, appKey);
        init.remove("pf_session");
        init.remove("action_code");
        try {
            jysdkPost(base + "/api/v1/app/init", init.toString(), jsonHeaders);
        } catch (CancellationException e) {
            throw e;
        } catch (Throwable ignored) {
        }

        JSONObject login = jysdkBase(jyAppId, channelId, clientVer, sdkVer, channel, traceId, deviceId,
                deviceInfo, appKey);
        login.put("pf_session", authCode);
        String loginResp = jysdkPost(base + "/api/v1/platform/login", login.toString(), jsonHeaders);
        JSONObject lj = new JSONObject(loginResp);
        JSONObject ld = lj.optJSONObject("data");
        JSONObject user = ld == null ? null : ld.optJSONObject("user");
        String token = ld == null ? "" : ld.optString("token", "");
        if (lj.optInt("code", -1) != 0 || user == null || token.isEmpty()) {
            Log.debug("游戏任务⏭️[" + meta.name + "]#jysdk 登录失败，响应=" + shorten(loginResp));
            return false;
        }
        JSONObject report = jysdkBase(jyAppId, channelId, clientVer, sdkVer, channel, traceId, deviceId,
                deviceInfo, appKey);
        report.put("open_id", user.optString("open_id", ""));
        report.put("pf_openid", user.optString("pf_openid", ""));
        report.put("user_id", user.optString("user_id", ""));
        report.put("action_code", action);
        Map<String, String> authHeaders = new LinkedHashMap<>(jsonHeaders);
        authHeaders.put("Authorization", "Bearer " + token);
        Objects.requireNonNull(REQUEST.get()).reporting = true;
        String resp = jysdkPost(base + "/api/v1/platform/action_report", report.toString(), authHeaders);
        JSONObject json = new JSONObject(resp);
        boolean ok = json.optInt("code", -1) == 0;
        Log.debug("游戏任务🎮厂商上报[" + meta.name + "]#" + action + " 结果=" + (ok ? "成功" : "失败")
                + (ok ? "" : "，响应=" + shorten(resp)));
        return ok;
    }

    private static JSONObject jysdkBase(String jyAppId, String channelId, String clientVer, String sdkVer,
                                        String channel, String traceId, String deviceId, JSONObject deviceInfo,
                                        String appKey) throws Exception {
        long t = System.currentTimeMillis() / 1000L;
        JSONObject body = new JSONObject();
        body.put("action_finish_channel", channel);
        body.put("ad_group", 0);
        body.put("aid", 0);
        body.put("app_id", jyAppId);
        body.put("brand", "");
        body.put("channel_id", channelId);
        body.put("client_ver", clientVer);
        body.put("device_id", deviceId);
        body.put("device_info", deviceInfo);
        body.put("device_uuid", deviceId);
        body.put("from_share_ad_group", 0);
        body.put("from_share_aid", 0);
        body.put("from_share_id", "");
        body.put("from_share_image_id", 0);
        body.put("from_share_user", "");
        body.put("model", Build.MODEL == null ? "" : Build.MODEL);
        body.put("open_id", "");
        body.put("os", "android");
        body.put("os_ver", Build.VERSION.RELEASE == null ? "17" : Build.VERSION.RELEASE);
        body.put("pf_openid", "");
        body.put("query", new JSONObject().put("channel", channel));
        body.put("referrer", new JSONObject());
        body.put("scene", "unknown");
        body.put("sdk_type", "minigame");
        body.put("sdk_ver", sdkVer);
        body.put("t", t);
        body.put("trace_id", traceId);
        body.put("user_id", "");
        String sign = md5("ad_group=0&aid=0&app_id=" + jyAppId + "&channel_id=" + channelId
                + "&client_ver=" + clientVer + "&device_id=" + deviceId
                + "&os=android&os_ver=" + body.optString("os_ver")
                + "&sdk_type=minigame&sdk_ver=" + sdkVer + "&t=" + t
                + "&trace_id=" + traceId + appKey);
        body.put("sign", sign);
        return body;
    }

    private static final okhttp3.OkHttpClient JYSDK_HTTP = new okhttp3.OkHttpClient.Builder()
            .connectTimeout(10, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
            .build();

    /** JYSDK 服务端只接受 HTTP/2，普通 HttpURLConnection 会返回 500。 */
    private static String jysdkPost(String url, String body, Map<String, String> headers) throws Exception {
        RequestState state = Objects.requireNonNull(REQUEST.get());
        state.requireCurrent();
        okhttp3.Request.Builder builder = new okhttp3.Request.Builder()
                .url(url)
                .post(okhttp3.RequestBody.create(body,
                        okhttp3.MediaType.parse("application/json; charset=utf-8")));
        for (Map.Entry<String, String> entry : headers.entrySet()) {
            if (entry.getValue() != null && !entry.getValue().isEmpty()) {
                builder.header(entry.getKey(), entry.getValue());
            }
        }
        state.requireCurrent();
        if (state.reporting) {
            state.writeStarted = true;
        }
        try (okhttp3.Response response = JYSDK_HTTP.newCall(builder.build()).execute()) {
            state.httpStatus = response.code();
            String text = response.body() == null ? "" : response.body().string();
            state.response = text;
            if (response.code() < 200 || response.code() >= 300) {
                throw new IOException("厂商请求失败：HTTP=" + response.code() + " url=" + url);
            }
            return text;
        }
    }

    private static String randomAlnum(int len) {
        String alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789";
        StringBuilder sb = new StringBuilder(len);
        for (int i = 0; i < len; i++) {
            sb.append(alphabet.charAt(RANDOM.nextInt(alphabet.length())));
        }
        return sb.toString();
    }

    /** d3games 家族（msqyj/农场泡泡龙）：login 换 uid/openid/token → 动作提交；域名与接口由表 param 指定。 */
    private static boolean reportMsqyj(Meta meta, String appId, String action, String authCode) throws Exception {
        if (authCode == null || authCode.isEmpty()) {
            return false;
        }
        String appKey = paramOr(appId, "appkey", "192398bf853974a546a8e6c522d04b8a");
        String ver = paramOr(appId, "ver", "3.53.0");
        String gameId = paramOr(appId, "gameid", "10161");
        String base = paramOr(appId, "base", "https://msqyj.d3games.com");
        String loginPath = paramOr(appId, "loginPath", "/api/login");
        String submitPath = paramOr(appId, "submitPath", "/api/ali/incrementgameaction/submit");
        String channel = meta.channel == null || meta.channel.isEmpty() ? "other" : meta.channel;
        long now = System.currentTimeMillis() / 1000L;
        JSONObject login = new JSONObject();
        Map<String, String> props = new LinkedHashMap<>();
        putLoginProp(login, props, "channel", channel);
        putLoginProp(login, props, "model", Build.MODEL == null ? "" : Build.MODEL);
        putLoginProp(login, props, "version", "12.12.66.8000");
        putLoginProp(login, props, "system", Build.VERSION.RELEASE == null ? "" : Build.VERSION.RELEASE);
        putLoginProp(login, props, "platform", "Android");
        login.put("shareuid", 0);
        putLoginProp(login, props, "scene", "0");
        putLoginProp(login, props, "sharekey", "");
        putLoginProp(login, props, "shareid", "0");
        putLoginProp(login, props, "clue_token", "");
        putLoginProp(login, props, "creative_id", "");
        putLoginProp(login, props, "advertister_id", "");
        putLoginProp(login, props, "request_id", "");
        putLoginProp(login, props, "ip", "");
        putLoginProp(login, props, "code", authCode);
        putLoginProp(login, props, "ver", ver);
        putLoginProp(login, props, "gameid", gameId);
        putLoginProp(login, props, "appid", appId);
        putLoginProp(login, props, "sign_type", "md5");
        putLoginProp(login, props, "time_stamp", String.valueOf(now));
        login.put("sign", md5(d3Query(props) + appKey));
        Map<String, String> jsonHeaders = new LinkedHashMap<>();
        jsonHeaders.put("Content-Type", "application/json; charset=utf-8");
        String loginResp = post(base + loginPath, login.toString(), jsonHeaders);
        JSONObject lj = new JSONObject(loginResp);
        JSONObject ldata = lj.optJSONObject("data");
        if (!"0".equals(lj.optString("code")) || ldata == null) {
            Log.debug("游戏任务⏭️[" + meta.name + "]#msqyj 登录失败，响应=" + shorten(loginResp));
            return false;
        }
        long uid = ldata.optLong("uid", 0L);
        String openId = ldata.optString("openid", "");
        String token = ldata.optString("token", "");
        if (uid <= 0L || openId.isEmpty() || token.isEmpty()) {
            return false;
        }
        long ts = System.currentTimeMillis() / 1000L;
        JSONObject report = new JSONObject();
        Map<String, String> rp = new LinkedHashMap<>();
        report.put("uid", uid);
        rp.put("uid", String.valueOf(uid));
        report.put("token", token);
        rp.put("token", token);
        report.put("openid", openId);
        rp.put("openid", openId);
        report.put("action_code", action);
        rp.put("action_code", action);
        report.put("action_finish_channel", channel);
        rp.put("action_finish_channel", channel);
        report.put("ver", ver);
        rp.put("ver", ver);
        report.put("gameid", gameId);
        rp.put("gameid", gameId);
        if ("1".equals(param(appId, "submitAppid"))) {
            report.put("appid", appId);
            rp.put("appid", appId);
        }
        report.put("sign_type", "md5");
        rp.put("sign_type", "md5");
        report.put("time_stamp", String.valueOf(ts));
        rp.put("time_stamp", String.valueOf(ts));
        report.put("sign", md5(d3Query(rp) + appKey));
        Objects.requireNonNull(REQUEST.get()).reporting = true;
        String resp = post(base + submitPath, report.toString(), jsonHeaders);
        JSONObject rj = new JSONObject(resp);
        boolean ok = "0".equals(rj.optString("code"));
        Log.debug("游戏任务🎮厂商上报[" + meta.name + "]#" + action + " 结果=" + (ok ? "成功" : "失败")
                + (ok ? "" : "，响应=" + shorten(resp)));
        return ok;
    }

    /** aidalan（天命行者）：thirdOpenAuthorize 换 open_id → miniGame/gameAction。 */
    private static boolean reportAidalan(Meta meta, String appId, String action, String authCode) throws Exception {
        if (authCode == null || authCode.isEmpty()) {
            return false;
        }
        String gameId = paramOr(appId, "gameId", "200007250");
        String gameName = paramOr(appId, "gameName", meta.name == null ? "" : meta.name);
        String gameVer = paramOr(appId, "gameVer", meta.version == null || meta.version.isEmpty() ? "1.2.124" : meta.version);
        String sdkVer = paramOr(appId, "sdkVer", "1.9.9");
        String appKey = paramOr(appId, "appKey", "abcc5ca15e4a138a39cf65c59ab09c71");
        String channel = meta.channel == null || meta.channel.isEmpty() ? "other" : meta.channel;
        String virtualCode = new SimpleDateFormat("yyyyMMddHHmmss", Locale.CHINA).format(new Date())
                + "-" + (1000000000 + RANDOM.nextInt(900000000)) + "--" + (10000000 + RANDOM.nextInt(90000000));

        JSONObject game = new JSONObject();
        game.put("game_id", gameId);
        game.put("game_name", gameName);
        game.put("game_ver", gameVer);

        JSONObject device = new JSONObject();
        device.put("screen_height", 2400);
        device.put("screen_width", 1080);
        device.put("device_id", "h5");
        device.put("ios_idfa", "");
        device.put("android_imei", "");
        device.put("android_adv_id", "");
        device.put("android_id", "");
        device.put("device_name", "Android");
        device.put("os_ver", "undefined");
        device.put("sdk_ver", sdkVer);
        device.put("package_name", gameName);
        device.put("os_type", Build.VERSION.RELEASE == null ? "17" : Build.VERSION.RELEASE);
        device.put("net_type", "0");
        device.put("user_agent", "");
        device.put("imsi", "");
        device.put("wifi_name", "");
        device.put("mac", "");
        device.put("brand", "undefined");
        device.put("model", Build.MODEL == null ? "" : Build.MODEL);
        device.put("battery_level", "");
        device.put("screen_brightness", 0);
        device.put("virtual_code", virtualCode);
        JSONObject mini = new JSONObject();
        mini.put("channel", channel);
        JSONObject extra = new JSONObject();
        extra.put("minigame", mini);
        extra.put("minigame_scene", "");
        device.put("extra", extra.toString());

        JSONObject channelPlatform = new JSONObject();
        channelPlatform.put("ad_id", "minigames");
        channelPlatform.put("ios_channel_ad_id", "");
        channelPlatform.put("clue_token", "");

        JSONObject login = new JSONObject();
        login.put("game", game);
        login.put("device", device);
        JSONObject other = new JSONObject();
        other.put("client_time_zone", "+ 08:00");
        other.put("client_ts", System.currentTimeMillis() / 1000L);
        login.put("other", other);
        login.put("channel_platform", channelPlatform);
        JSONObject verify = new JSONObject();
        verify.put("third_open_id", "");
        verify.put("flag", 41);
        verify.put("code", authCode);
        login.put("verify", verify);
        login.put("sign", aidalanSign(login, appKey));
        Map<String, String> jsonHeaders = new LinkedHashMap<>();
        jsonHeaders.put("Content-Type", "application/json; charset=utf-8");
        String loginResp = post("https://member.aidalan.com/v2/oauth/thirdOpenAuthorize",
                login.toString(), jsonHeaders);
        JSONObject lj = new JSONObject(loginResp);
        JSONObject lc = lj.optJSONObject("content");
        String openId = lc == null ? "" : lc.optString("open_id");
        if (lj.optInt("ret") != 1 || openId.isEmpty()) {
            Log.debug("游戏任务⏭️[" + meta.name + "]#aidalan 登录失败，响应=" + shorten(loginResp));
            return false;
        }

        JSONObject report = new JSONObject();
        report.put("game", game);
        report.put("device", device);
        JSONObject other2 = new JSONObject();
        other2.put("client_time_zone", "+ 08:00");
        other2.put("client_ts", System.currentTimeMillis() / 1000L);
        report.put("other", other2);
        report.put("channel_platform", channelPlatform);
        JSONObject verify2 = new JSONObject();
        verify2.put("action_code", action);
        verify2.put("action_finish_channel", channel);
        verify2.put("open_id", openId);
        verify2.put("type", 41);
        report.put("verify", verify2);
        report.put("sign", aidalanSign(report, appKey));
        Objects.requireNonNull(REQUEST.get()).reporting = true;
        String resp = post("https://game.aidalan.com/v1/miniGame/gameAction",
                report.toString(), jsonHeaders);
        boolean ok = new JSONObject(resp).optInt("ret") == 1;
        Log.debug("游戏任务🎮厂商上报[" + meta.name + "]#" + action + " 结果=" + (ok ? "成功" : "失败")
                + (ok ? "" : "，响应=" + shorten(resp)));
        return ok;
    }

    /** aidalan 签名：统计整段 JSON 中各字母数字字符出现次数，按 A-Za-z0-9 顺序拼接后加 appKey 取 md5。 */
    private static String aidalanSign(JSONObject body, String appKey) throws Exception {
        String raw = body.toString();
        StringBuilder sb = new StringBuilder();
        for (char c = 'A'; c <= 'Z'; c++) {
            sb.append(countChar(raw, c));
        }
        for (char c = 'a'; c <= 'z'; c++) {
            sb.append(countChar(raw, c));
        }
        for (char c = '0'; c <= '9'; c++) {
            sb.append(countChar(raw, c));
        }
        return md5(sb.toString() + appKey);
    }

    private static int countChar(String s, char c) {
        int n = 0;
        for (int i = 0; i < s.length(); i++) {
            if (s.charAt(i) == c) {
                n++;
            }
        }
        return n;
    }

    private static void putLoginProp(JSONObject body, Map<String, String> props, String k, String v)
            throws Exception {
        body.put(k, v);
        props.put(k, v);
    }

    private static String d3Query(Map<String, String> params) {
        StringBuilder sb = new StringBuilder();
        for (String key : new java.util.TreeMap<>(params).keySet()) {
            String val = params.get(key);
            if (val == null || val.isEmpty() || "0".equals(val) || "ver".equals(key) || "pkv".equals(key)) {
                continue;
            }
            sb.append(key).append('=').append(val);
        }
        return sb.toString();
    }

    /** mg（我叫MT：崛起，masdk）：users/mgLogin/zfb 换 uid/token → miniGame/zfbGameAction。 */
    private static boolean reportMg(Meta meta, String appId, String action, String authCode) throws Exception {
        if (authCode == null || authCode.isEmpty()) {
            return false;
        }
        String channel = meta.channel == null || meta.channel.isEmpty() ? "lianyun_senlin_leyuan" : meta.channel;
        String gameId = paramOr(appId, "gameid", "60");
        String pkgId = paramOr(appId, "pkgid", "1600");
        String pkgBnd = paramOr(appId, "pkgbnd", "com.wjmtjq.aliminigame");
        String mgId = paramOr(appId, "mgid", "104");
        String devId = paramOr(appId, "devid", "f75f436ce62577e5c44325c0a0d7f472");
        String sdkHost = paramOr(appId, "host", "https://inland-sdk.lzgame.top");
        String logHost = paramOr(appId, "logHost", "https://inland-log.lzgame.top");
        String appVer = alipayVersion();
        String model = Build.MODEL == null ? "" : Build.MODEL;
        Map<String, String> formHeaders = new LinkedHashMap<>();
        formHeaders.put("Content-Type", "application/x-www-form-urlencoded; charset=utf-8");
        String launch = "{\"query\":{\"channel\":" + JSONObject.quote(channel) + "},\"referrerInfo\":{}}";
        JSONObject sys = new JSONObject();
        sys.put("screenWidth", 1080);
        sys.put("screenHeight", 2400);
        sys.put("windowWidth", 392);
        sys.put("windowHeight", 872);
        sys.put("pixelRatio", 2.75);
        sys.put("model", model);
        sys.put("system", Build.VERSION.RELEASE == null ? "" : Build.VERSION.RELEASE);
        sys.put("platform", "Android");
        sys.put("version", appVer);
        sys.put("language", "zh-Hans");
        sys.put("isIphoneXSeries", false);
        sys.put("_os", 0);
        sys.put("appName", "Alipay");
        StringBuilder login = new StringBuilder();
        mgAppend(login, "devid", "");
        mgAppend(login, "gameid", gameId);
        mgAppend(login, "pkgid", pkgId);
        mgAppend(login, "pkgbnd", pkgBnd);
        mgAppend(login, "adid", "");
        mgAppend(login, "promotion_id", "");
        mgAppend(login, "oaid", "");
        mgAppend(login, "imei", "");
        mgAppend(login, "androidid", "");
        mgAppend(login, "osver", "17");
        mgAppend(login, "exmodel", model);
        mgAppend(login, "versioncode", "1");
        mgAppend(login, "os", "0");
        mgAppend(login, "lang", "zh");
        mgAppend(login, "sdkver", "1.4.6");
        mgAppend(login, "appver", appVer);
        mgAppend(login, "apiver", "1");
        mgAppend(login, "reqid", System.currentTimeMillis() + Long.toString(RANDOM.nextInt(0x100000), 36));
        mgAppend(login, "mgquery[channel]", channel);
        mgAppend(login, "channel", channel);
        mgAppend(login, "mg_param[auth_code]", authCode);
        mgAppend(login, "mg_param[isadu]", "0");
        mgAppend(login, "type", "zfb");
        mgAppend(login, "mgid", mgId);
        mgAppend(login, "actived", "0");
        mgAppend(login, "scene", "");
        mgAppend(login, "launch_option", launch);
        mgAppend(login, "system_info", sys.toString());
        String loginResp = post(sdkHost + "/users/mgLogin/zfb", login.toString(), formHeaders);
        JSONObject lj = new JSONObject(loginResp);
        JSONObject ldata = lj.optJSONObject("result");
        if (lj.optInt("code", -1) != 200 || ldata == null) {
            Log.debug("游戏任务⏭️[" + meta.name + "]#mg 登录失败，响应=" + shorten(loginResp));
            return false;
        }
        String uid = ldata.optString("uid", "");
        String token = ldata.optString("token", "");
        if (uid.isEmpty() || token.isEmpty()) {
            return false;
        }
        StringBuilder report = new StringBuilder();
        mgAppend(report, "devid", devId);
        mgAppend(report, "gameid", gameId);
        mgAppend(report, "pkgid", pkgId);
        mgAppend(report, "pkgbnd", pkgBnd);
        mgAppend(report, "adid", "");
        mgAppend(report, "promotion_id", "");
        mgAppend(report, "oaid", "");
        mgAppend(report, "imei", "");
        mgAppend(report, "androidid", "");
        mgAppend(report, "osver", "17");
        mgAppend(report, "exmodel", model);
        mgAppend(report, "versioncode", "1");
        mgAppend(report, "os", "0");
        mgAppend(report, "lang", "zh");
        mgAppend(report, "sdkver", "1.4.6");
        mgAppend(report, "appver", appVer);
        mgAppend(report, "apiver", "1");
        mgAppend(report, "reqid", System.currentTimeMillis() + Long.toString(RANDOM.nextInt(0x100000), 36));
        mgAppend(report, "uid", uid);
        mgAppend(report, "mgid", mgId);
        mgAppend(report, "action_code", action);
        mgAppend(report, "action_finish_channel", channel);
        Map<String, String> reportHeaders = new LinkedHashMap<>(formHeaders);
        reportHeaders.put("Token", token);
        Objects.requireNonNull(REQUEST.get()).reporting = true;
        String resp = post(logHost + "/miniGame/zfbGameAction", report.toString(), reportHeaders);
        JSONObject rj = new JSONObject(resp);
        boolean ok = rj.optInt("code", -1) == 200;
        Log.debug("游戏任务🎮厂商上报[" + meta.name + "]#" + action + " 结果=" + (ok ? "成功" : "失败")
                + (ok ? "" : "，响应=" + shorten(resp)));
        return ok;
    }

    private static void mgAppend(StringBuilder sb, String key, String value) throws Exception {
        if (sb.length() > 0) {
            sb.append('&');
        }
        sb.append(URLEncoder.encode(key, "UTF-8")).append('=')
                .append(URLEncoder.encode(value == null ? "" : value, "UTF-8"));
    }

    /** ckppx（彩块砰砰消）：WebSocket 二进制帧（4字节大端 msgType + protobuf），1001 登录 → 30012 行为上报。 */
    private static boolean reportCkppx(Meta meta, String action, String authCode) {
        if (authCode == null || authCode.isEmpty()) {
            return false;
        }
        WsConn conn = null;
        try {
            conn = WsConn.connect("gz.alipaygames.com", 8090);
            if (conn == null) {
                return false;
            }
            ByteArrayOutputStream login = new ByteArrayOutputStream();
            pbString(login, 3, authCode);
            pbVarintField(login, 2, 3);
            pbVarintField(login, 4, 1);
            conn.send(ckppxMsg(1001, login.toByteArray()));
            long deadline = System.currentTimeMillis() + 8000L;
            byte[] ticket = null;
            while (System.currentTimeMillis() < deadline) {
                byte[] msg = conn.readMessage();
                if (msg == null || msg.length < 4) {
                    return false;
                }
                int type = ((msg[0] & 0xFF) << 24) | ((msg[1] & 0xFF) << 16)
                        | ((msg[2] & 0xFF) << 8) | (msg[3] & 0xFF);
                if (type == 1002) {
                    Map<Integer, Object> fields = pbParse(msg, 4);
                    Object code = fields.get(1);
                    long codeVal = code instanceof Number ? ((Number) code).longValue() : -1;
                    Object t = fields.get(4);
                    ticket = t instanceof byte[] ? (byte[]) t : null;
                    if (codeVal != 0 || ticket == null) {
                        Log.debug("游戏任务⏭️[" + meta.name + "]#ckppx 登录失败 code=" + codeVal);
                        return false;
                    }
                    break;
                }
            }
            if (ticket == null) {
                return false;
            }
            String channel = meta.channel == null || meta.channel.isEmpty() ? "other" : meta.channel;
            String date = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA).format(new Date());
            String outBizNo = "ckppx-" + System.currentTimeMillis() + "-" + randomHex(8);
            ByteArrayOutputStream report = new ByteArrayOutputStream();
            pbString(report, 1, action);
            pbString(report, 2, channel);
            pbString(report, 3, date);
            pbString(report, 4, outBizNo);
            Objects.requireNonNull(REQUEST.get()).reporting = true;
            conn.send(ckppxMsg(30012, report.toByteArray()));
            boolean ok = false;
            deadline = System.currentTimeMillis() + 8000L;
            while (System.currentTimeMillis() < deadline) {
                byte[] msg = conn.readMessage();
                if (msg == null || msg.length < 4) {
                    break;
                }
                int type = ((msg[0] & 0xFF) << 24) | ((msg[1] & 0xFF) << 16)
                        | ((msg[2] & 0xFF) << 8) | (msg[3] & 0xFF);
                if (type == 30013) {
                    Map<Integer, Object> fields = pbParse(msg, 4);
                    Object status = fields.get(1);
                    ok = status instanceof Number && ((Number) status).longValue() == 0L;
                    break;
                }
            }
            Log.debug("游戏任务🎮厂商上报[" + meta.name + "]#" + action + " 结果=" + (ok ? "成功" : "失败"));
            return ok;
        } catch (Throwable t) {
            Log.debug("游戏任务⏭️[" + meta.name + "]#ckppx 异常:" + t.getMessage());
            return false;
        } finally {
            if (conn != null) {
                conn.close();
            }
        }
    }

    private static byte[] ckppxMsg(int type, byte[] pb) {
        byte[] out = new byte[pb.length + 4];
        out[0] = (byte) (type >>> 24);
        out[1] = (byte) (type >>> 16);
        out[2] = (byte) (type >>> 8);
        out[3] = (byte) type;
        System.arraycopy(pb, 0, out, 4, pb.length);
        return out;
    }

    private static void pbVarint(ByteArrayOutputStream out, long v) {
        while ((v & ~0x7FL) != 0) {
            out.write((int) ((v & 0x7F) | 0x80));
            v >>>= 7;
        }
        out.write((int) v);
    }

    private static void pbVarintField(ByteArrayOutputStream out, int field, long v) {
        pbVarint(out, field << 3);
        pbVarint(out, v);
    }

    private static void pbString(ByteArrayOutputStream out, int field, String s) {
        byte[] b = s.getBytes(StandardCharsets.UTF_8);
        pbVarint(out, (field << 3) | 2);
        pbVarint(out, b.length);
        out.write(b, 0, b.length);
    }

    private static Map<Integer, Object> pbParse(byte[] buf, int off) {
        Map<Integer, Object> map = new HashMap<>();
        int pos = off;
        while (pos < buf.length) {
            long tag = 0;
            int shift = 0;
            while (pos < buf.length) {
                int b = buf[pos++] & 0xFF;
                tag |= (long) (b & 0x7F) << shift;
                if ((b & 0x80) == 0) {
                    break;
                }
                shift += 7;
            }
            int field = (int) (tag >>> 3);
            int wire = (int) (tag & 7);
            if (wire == 0) {
                long val = 0;
                shift = 0;
                while (pos < buf.length) {
                    int b = buf[pos++] & 0xFF;
                    val |= (long) (b & 0x7F) << shift;
                    if ((b & 0x80) == 0) {
                        break;
                    }
                    shift += 7;
                }
                map.put(field, val);
            } else if (wire == 2) {
                long len = 0;
                shift = 0;
                while (pos < buf.length) {
                    int b = buf[pos++] & 0xFF;
                    len |= (long) (b & 0x7F) << shift;
                    if ((b & 0x80) == 0) {
                        break;
                    }
                    shift += 7;
                }
                int l = (int) len;
                if (l < 0 || pos + l > buf.length) {
                    break;
                }
                byte[] data = new byte[l];
                System.arraycopy(buf, pos, data, 0, l);
                pos += l;
                map.put(field, data);
            } else if (wire == 1) {
                pos += 8;
            } else if (wire == 5) {
                pos += 4;
            } else {
                break;
            }
        }
        return map;
    }

    private static final class WsConn {
        final javax.net.ssl.SSLSocket socket;
        final InputStream in;
        final OutputStream out;

        WsConn(javax.net.ssl.SSLSocket socket) throws IOException {
            this.socket = socket;
            this.in = new BufferedInputStream(socket.getInputStream());
            this.out = socket.getOutputStream();
        }

        static WsConn connect(String host, int port) throws Exception {
            javax.net.ssl.SSLSocket sock = (javax.net.ssl.SSLSocket)
                    javax.net.ssl.SSLSocketFactory.getDefault().createSocket(host, port);
            sock.setSoTimeout(8000);
            sock.startHandshake();
            String key = Base64.encodeToString(randomHex(16).getBytes(StandardCharsets.UTF_8),
                    Base64.NO_WRAP);
            String req = "GET / HTTP/1.1\r\nHost: " + host + ":" + port
                    + "\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Key: " + key
                    + "\r\nSec-WebSocket-Version: 13\r\n\r\n";
            OutputStream os = sock.getOutputStream();
            os.write(req.getBytes(StandardCharsets.UTF_8));
            os.flush();
            InputStream is = new BufferedInputStream(sock.getInputStream());
            ByteArrayOutputStream head = new ByteArrayOutputStream();
            int b;
            while ((b = is.read()) >= 0) {
                head.write(b);
                byte[] arr = head.toByteArray();
                if (arr.length >= 4 && arr[arr.length - 4] == '\r' && arr[arr.length - 3] == '\n'
                        && arr[arr.length - 2] == '\r' && arr[arr.length - 1] == '\n') {
                    break;
                }
                if (arr.length > 4096) {
                    break;
                }
            }
            String resp = new String(head.toByteArray(), StandardCharsets.UTF_8);
            if (!resp.contains(" 101")) {
                sock.close();
                return null;
            }
            return new WsConn(sock);
        }

        void send(byte[] payload) throws IOException {
            out.write(0x82);
            int len = payload.length;
            if (len < 126) {
                out.write(0x80 | len);
            } else if (len < 65536) {
                out.write(0x80 | 126);
                out.write((len >>> 8) & 0xFF);
                out.write(len & 0xFF);
            } else {
                out.write(0x80 | 127);
                for (int i = 7; i >= 0; i--) {
                    out.write((int) ((long) len >>> (8 * i)) & 0xFF);
                }
            }
            byte[] mask = new byte[4];
            RANDOM.nextBytes(mask);
            out.write(mask);
            byte[] masked = new byte[len];
            for (int i = 0; i < len; i++) {
                masked[i] = (byte) (payload[i] ^ mask[i & 3]);
            }
            out.write(masked);
            out.flush();
        }

        private void readFully(byte[] buf) throws IOException {
            int off = 0;
            while (off < buf.length) {
                int n = in.read(buf, off, buf.length - off);
                if (n < 0) {
                    throw new IOException("ws closed");
                }
                off += n;
            }
        }

        byte[] readMessage() throws IOException {
            ByteArrayOutputStream full = null;
            while (true) {
                int b0 = in.read();
                if (b0 < 0) {
                    return null;
                }
                int b1 = in.read();
                if (b1 < 0) {
                    return null;
                }
                boolean fin = (b0 & 0x80) != 0;
                int op = b0 & 0x0F;
                long len = b1 & 0x7F;
                if (len == 126) {
                    int hi = in.read() & 0xFF;
                    int lo = in.read() & 0xFF;
                    len = (hi << 8) | lo;
                } else if (len == 127) {
                    len = 0;
                    for (int i = 0; i < 8; i++) {
                        len = (len << 8) | (in.read() & 0xFF);
                    }
                }
                byte[] mask = null;
                if ((b1 & 0x80) != 0) {
                    mask = new byte[4];
                    readFully(mask);
                }
                byte[] data = new byte[(int) len];
                readFully(data);
                if (mask != null) {
                    for (int i = 0; i < data.length; i++) {
                        data[i] ^= mask[i & 3];
                    }
                }
                if (op == 0x9) {
                    sendControl(0x8A, data);
                    continue;
                }
                if (op == 0x8) {
                    return null;
                }
                if (op == 0xA) {
                    continue;
                }
                if (full == null) {
                    full = new ByteArrayOutputStream();
                }
                full.write(data);
                if (fin) {
                    return full.toByteArray();
                }
            }
        }

        private void sendControl(int firstByte, byte[] payload) throws IOException {
            out.write(firstByte);
            out.write(0x80 | payload.length);
            byte[] mask = new byte[4];
            RANDOM.nextBytes(mask);
            out.write(mask);
            for (int i = 0; i < payload.length; i++) {
                out.write(payload[i] ^ mask[i & 3]);
            }
            out.flush();
        }

        void close() {
            try {
                socket.close();
            } catch (Throwable ignored) {
            }
        }
    }

    /** ewan（疯狂水世界）：协议 300003 登录换 mopenid → 300026 动作上报，body 为 base64(URL编码 JSON)。 */
    private static boolean reportEwan(Meta meta, String appId, String action, String authCode) throws Exception {
        if (authCode == null || authCode.isEmpty()) {
            return false;
        }
        String ewanAppId = paramOr(appId, "appid", "26028759");
        String aid = paramOr(appId, "aid", "14021588");
        String packetId = paramOr(appId, "packetid", "70000410");
        String cid = paramOr(appId, "cid", "1711");
        String gameVersion = paramOr(appId, "gameversion", "1.0.0");
        String channel = meta.channel == null || meta.channel.isEmpty() ? "other" : meta.channel;
        String deviceCode;
        synchronized (GameVendorReporter.class) {
            if (EWAN_DEVICE_CODE == null || EWAN_DEVICE_CODE.isEmpty()) {
                EWAN_DEVICE_CODE = randomHexUpper(32);
            }
            deviceCode = EWAN_DEVICE_CODE;
        }
        String adInfo = Base64.encodeToString(nebulaEncodeUriComponent(
                new JSONObject().put("channel", channel).toString())
                .getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP);
        JSONObject safeArea = new JSONObject();
        safeArea.put("bottom", 872);
        safeArea.put("height", 828);
        safeArea.put("left", 0);
        safeArea.put("right", 392);
        safeArea.put("top", 44);
        safeArea.put("width", 392);
        JSONObject login = new JSONObject();
        login.put("pixelRatio", 2.75);
        login.put("screenWidth", 1080);
        login.put("screenHeight", 2400);
        login.put("windowWidth", 392);
        login.put("windowHeight", 872);
        login.put("language", "zh_CN");
        login.put("version", "12.12.66.8000");
        login.put("platform", "Android");
        login.put("phoneModel", Build.MODEL == null ? "" : Build.MODEL);
        login.put("safeArea", safeArea);
        login.put("screenTop", 0);
        login.put("screenType", "COMPACT");
        login.put("statusBarHeight", 44);
        login.put("SDKVersion", "2.2.19");
        login.put("model", Build.MODEL == null ? "" : Build.MODEL);
        login.put("system", Build.VERSION.RELEASE == null ? "" : Build.VERSION.RELEASE);
        login.put("isIphoneXSeries", false);
        login.put("isPC", false);
        login.put("ttvisitback", 0);
        login.put("shareposition", 0);
        login.put("shareserverid", "");
        login.put("shareroleid", "");
        login.put("traceId", adInfo);
        login.put("startupArgs", adInfo);
        login.put("appid", ewanAppId);
        login.put("aid", aid);
        login.put("packetid", packetId);
        login.put("linkid", packetId);
        login.put("cid", cid);
        login.put("channelid", cid);
        login.put("gameversion", gameVersion);
        login.put("devicecode", deviceCode);
        login.put("placingpopup", "1");
        login.put("userActiveFlagSwitch", 0);
        login.put("enableCouponPay", 0);
        login.put("isauthoriza", 0);
        login.put("openid", "");
        login.put("protocol", "300003");
        login.put("code", authCode);
        login.put("adinfo", adInfo);
        login.put("channelType", "1");
        JSONObject lr = ewanPost(login);
        if (lr == null || lr.optInt("status", -1) != 200) {
            Log.debug("游戏任务⏭️[" + meta.name + "]#ewan 登录失败，响应="
                    + (lr == null ? "null" : shorten(lr.toString())));
            return false;
        }
        String mOpenId = lr.optString("mopenid", "");
        if (mOpenId.isEmpty()) {
            return false;
        }
        JSONObject report = new JSONObject();
        report.put("protocol", "300026");
        report.put("appid", ewanAppId);
        report.put("openid", mOpenId);
        report.put("actioncode", action);
        report.put("actionfinishchannel", channel);
        report.put("giftnum", aid + "|" + mOpenId + "|" + System.currentTimeMillis());
        report.put("platform", "android");
        Objects.requireNonNull(REQUEST.get()).reporting = true;
        JSONObject rr = ewanPost(report);
        boolean ok = rr != null && rr.optInt("status", -1) == 200;
        Log.debug("游戏任务🎮厂商上报[" + meta.name + "]#" + action + " 结果=" + (ok ? "成功" : "失败")
                + (ok ? "" : "，响应=" + (rr == null ? "null" : shorten(rr.toString()))));
        return ok;
    }

    private static JSONObject ewanPost(JSONObject payload) {
        try {
            String encoded = nebulaEncodeUriComponent(payload.toString());
            String body = Base64.encodeToString(encoded.getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP);
            Map<String, String> headers = new LinkedHashMap<>();
            headers.put("Content-Type", "text/plain");
            String resp = post("https://minigame.ewan.cn/minigame", body, headers);
            if (resp == null) {
                return null;
            }
            String trimmed = resp.replaceAll("\\s+", "");
            if (trimmed.startsWith("{")) {
                return new JSONObject(trimmed);
            }
            String decoded = new String(Base64.decode(trimmed, Base64.DEFAULT), StandardCharsets.UTF_8);
            decoded = java.net.URLDecoder.decode(decoded, "UTF-8");
            return new JSONObject(decoded);
        } catch (Throwable t) {
            Log.debug("游戏任务⏭️ewan 请求异常:" + t.getMessage());
            return null;
        }
    }

    private static volatile String EWAN_DEVICE_CODE;

    /** 米数，赵云与阿斗：sys/user/login 换 authentication → sys/alipay/submit。 */
    private static boolean reportMihuangame(Meta meta, String appId, String action,
                                            String authCode) throws Exception {
        if (authCode == null || authCode.isEmpty()) {
            return false;
        }
        String channelAppId = paramOr(appId, "channelAppId", "1229");
        Map<String, String> jsonHeaders = new LinkedHashMap<>();
        jsonHeaders.put("Content-Type", "application/json");
        JSONObject login = new JSONObject();
        try {
            login.put("channelAppId", Integer.parseInt(channelAppId));
        } catch (Throwable ignored) {
            login.put("channelAppId", channelAppId);
        }
        login.put("code", authCode);
        String loginResp = post("https://api01.mihuangame.com/api/v2/sys/user/login",
                login.toString(), jsonHeaders);
        JSONObject lr = new JSONObject(loginResp);
        JSONObject ldata = lr.optJSONObject("data");
        String token = ldata == null ? "" : ldata.optString("authentication", "");
        if (lr.optInt("code", -1) != 0 || token.isEmpty()) {
            Log.debug("游戏任务⏭️[" + meta.name + "]#mihuangame 登录失败，响应=" + shorten(loginResp));
            return false;
        }
        String channel = meta.channel == null || meta.channel.isEmpty() ? "other" : meta.channel;
        JSONObject report = new JSONObject();
        report.put("action_code", action);
        report.put("action_finish_date", System.currentTimeMillis());
        report.put("action_finish_channel", channel);
        Map<String, String> reportHeaders = new LinkedHashMap<>();
        reportHeaders.put("Content-Type", "application/json");
        reportHeaders.put("authentication", token);
        Objects.requireNonNull(REQUEST.get()).reporting = true;
        String resp = post("https://api01.mihuangame.com/api/v2/sys/alipay/submit",
                report.toString(), reportHeaders);
        JSONObject rr = new JSONObject(resp);
        boolean ok = !rr.has("code") || rr.optInt("code", 0) == 0;
        Log.debug("游戏任务🎮厂商上报[" + meta.name + "]#" + action + " 结果=" + (ok ? "成功" : "失败")
                + (ok ? "" : "，响应=" + shorten(resp)));
        return ok;
    }

    /** nebulamy（下方了等新版星云 SDK）：/account/user/detail 换 open_id → behavior/report。 */
    private static boolean reportNebulaMy(Meta meta, String appId, String action, String authCode) throws Exception {
        if (authCode == null || authCode.isEmpty() || meta.appKey.isEmpty() || meta.nebulaAppId.isEmpty()) {
            return false;
        }
        String passport = paramOr(appId, "passportCode", "alipayminigame");
        String payment = paramOr(appId, "paymentCode", "alipayminigame");
        String sdkVer = paramOr(appId, "sdkVersion", "3.4.55");
        String deviceId;
        synchronized (GameVendorReporter.class) {
            if (NEBULA_DEVICE_ID == null || NEBULA_DEVICE_ID.isEmpty()) {
                NEBULA_DEVICE_ID = randomHex(32);
            }
            deviceId = NEBULA_DEVICE_ID;
        }
        long ts = System.currentTimeMillis() / 1000L;
        Map<String, Object> scope = new LinkedHashMap<>();
        scope.put("company_id", meta.companyId);
        scope.put("app_id", meta.nebulaAppId);
        scope.put("channel_id", parseNebulaChannelId(meta.channelId));
        scope.put("union_id", "");
        scope.put("open_id", "");
        scope.put("device_id", deviceId);
        scope.put("startup_id", deviceId);
        scope.put("payment_code", payment);
        scope.put("passport_code", passport);
        scope.put("os", 1);
        scope.put("network_mode", 1);
        scope.put("device_type", Build.MODEL == null ? "" : Build.MODEL);
        scope.put("os_version", Build.VERSION.RELEASE == null ? "" : Build.VERSION.RELEASE);
        scope.put("sdk_version", sdkVer);
        scope.put("timestamp", ts);
        scope.put("is_debug", 0);

        Map<String, Object> loginArgs = new LinkedHashMap<>(scope);
        loginArgs.put("game_version", meta.version == null || meta.version.isEmpty() ? "1.0.0" : meta.version);
        loginArgs.put("user_id", "0");
        loginArgs.put("code", authCode);
        loginArgs.put("passport_code", passport);
        JSONObject loginBody = nebulaMySign(loginArgs, meta.appKey);
        Map<String, String> jsonHeaders = new LinkedHashMap<>();
        jsonHeaders.put("content-type", "application/json; charset=utf-8");
        String loginResp = post("https://gate-nebula.737.com/account/user/detail",
                loginBody.toString(), jsonHeaders);
        JSONObject lr = new JSONObject(loginResp);
        JSONObject data = lr.optJSONObject("data");
        JSONObject user = data == null ? null : data.optJSONObject("user");
        String userId = user == null ? "" : user.optString("user_id", "");
        String openId = data == null ? "" : data.optString("open_id", "");
        String unionId = data == null ? "" : data.optString("union_id", "");
        if (lr.optInt("status", -1) != 0 || userId.isEmpty() || openId.isEmpty()) {
            Log.debug("游戏任务⏭️[" + meta.name + "]#nebulamy 登录失败，响应=" + shorten(loginResp));
            return false;
        }
        String channel = meta.channel == null || meta.channel.isEmpty() ? "other" : meta.channel;
        String date = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA).format(new Date());
        String baseJson = "{\"action_code\":" + JSONObject.quote(action)
                + ",\"action_finish_date\":" + JSONObject.quote(date)
                + ",\"action_finish_channel\":" + JSONObject.quote(channel)
                + ",\"open_id\":" + JSONObject.quote(openId)
                + ",\"user_id\":" + JSONObject.quote(userId) + "}";
        Map<String, Object> reportArgs = new LinkedHashMap<>(scope);
        reportArgs.put("union_id", unionId);
        reportArgs.put("open_id", openId);
        reportArgs.put("action_code", action);
        reportArgs.put("action_finish_date", date);
        reportArgs.put("action_finish_channel", channel);
        reportArgs.put("user_id", userId);
        reportArgs.put("out_biz_no", md5(baseJson));
        reportArgs.put("timestamp", System.currentTimeMillis() / 1000L);
        JSONObject reportBody = nebulaMySign(reportArgs, meta.appKey);
        Objects.requireNonNull(REQUEST.get()).reporting = true;
        String resp = post("https://api-combine.feiyu.com/v1/alipayMiniGame/behavior/report",
                reportBody.toString(), jsonHeaders);
        JSONObject rr = new JSONObject(resp);
        boolean ok = rr.optInt("status", -1) == 0;
        Log.debug("游戏任务🎮厂商上报[" + meta.name + "]#" + action + " 结果=" + (ok ? "成功" : "失败")
                + (ok ? "" : "，响应=" + shorten(resp)));
        return ok;
    }

    private static Object parseNebulaChannelId(String channelId) {
        try {
            return Long.parseLong(channelId);
        } catch (Throwable ignored) {
            return channelId == null ? "" : channelId;
        }
    }

    private static JSONObject nebulaMySign(Map<String, Object> args, String key) throws Exception {
        Map<String, Object> t = new LinkedHashMap<>(args);
        t.put("sign_type", "md5");
        t.put("sign_nonce", randomNebulaNonce());
        t.put("sign_version", "1.0");
        java.util.List<String> keys = new java.util.ArrayList<>(t.keySet());
        Collections.sort(keys);
        StringBuilder raw = new StringBuilder();
        for (String k : keys) {
            Object v = t.get(k);
            if (v == null) {
                continue;
            }
            if (raw.length() > 0) {
                raw.append('&');
            }
            raw.append(k).append('=');
            if (v instanceof JSONObject || v instanceof JSONArray) {
                raw.append(v);
            } else {
                raw.append(String.valueOf(v));
            }
        }
        String sign = md5(nebulaEncodeUriComponent(raw.toString()) + "&" + key);
        JSONObject jo = new JSONObject();
        for (String k : keys) {
            Object v = t.get(k);
            if (v != null) {
                jo.put(k, v);
            }
        }
        jo.put("sign", sign);
        return jo;
    }

    private static String nebulaEncodeUriComponent(String s) {
        StringBuilder sb = new StringBuilder();
        for (byte b : s.getBytes(StandardCharsets.UTF_8)) {
            int c = b & 0xFF;
            char ch = (char) c;
            boolean keep = (ch >= 'A' && ch <= 'Z') || (ch >= 'a' && ch <= 'z')
                    || (ch >= '0' && ch <= '9') || ch == '-' || ch == '_' || ch == '.' || ch == '~';
            if (keep) {
                sb.append(ch);
            } else {
                sb.append('%').append(String.format("%02X", c));
            }
        }
        return sb.toString();
    }

    private static String randomNebulaNonce() {
        String chars = "ABCDEFGHJKMNPQRSTWXYZabcdefhijkmnprstwxyz2345678";
        StringBuilder sb = new StringBuilder(8);
        for (int i = 0; i < 8; i++) {
            sb.append(chars.charAt(RANDOM.nextInt(chars.length())));
        }
        return sb.toString();
    }

    private static volatile String NEBULA_DEVICE_ID;

    /** cpchxapi：auth/login-ali 换 JWT → analytics/ali-report（Bearer 鉴权）。 */
    private static boolean reportCpchx(Meta meta, String appId, String action, String authCode,
                                       Map<String, String> headers) throws Exception {
        JSONObject login = new JSONObject();
        login.put("appId", appId);
        login.put("code", authCode);
        login.put("anonymousCode", JSONObject.NULL);
        login.put("channel", 3);
        login.put("inviteId", "");
        Map<String, String> jsonHeaders = new LinkedHashMap<>(headers);
        jsonHeaders.put("content-type", "application/json; charset=utf-8");
        String loginResp = post("https://cpchxapi.dianwanshidai.com/app-api/game/auth/login-ali",
                login.toString(), jsonHeaders);
        String token = findString(loginResp, "token");
        if (token.isEmpty()) {
            Log.debug("游戏任务⏭️[" + meta.name + "]#cpchx 未取到 token，响应=" + loginResp);
            return false;
        }
        JSONObject report = new JSONObject();
        report.put("eventName", action);
        report.put("channel", meta.channel);
        Map<String, String> reportHeaders = new LinkedHashMap<>(jsonHeaders);
        reportHeaders.put("authorization", "Bearer " + token);
        Objects.requireNonNull(REQUEST.get()).reporting = true;
        String resp = post("https://cpchxapi.dianwanshidai.com/app-api/game/analytics/ali-report",
                report.toString(), reportHeaders);
        // 成功格式 {"code":0,"msg":"","data":null}
        boolean ok = new JSONObject(resp).optString("code").equals("0");
        Log.debug("游戏任务🎮厂商上报[" + meta.name + "]#" + action + " 结果=" + (ok ? "成功" : "失败"));
        return ok;
    }

    /** hnycgames（我的花园世界）：Channel/login 换 yxtChannelUserId → reportaction，无签名（clientSendBI 由游戏 JS 生成，不属此链路）。 */
    private static boolean reportHnyc(Meta meta, String action, String authCode,
                                      Map<String, String> headers) throws Exception {
        // action 形如 wdhysj_game_dingdan_every_2，前缀即 yxtGame 目录名
        int index = action.indexOf("_game_");
        String game = index > 0 ? action.substring(0, index) : "wdhysj";
        String segments = "yxtGame/" + game + "/yxtChannel/myxyx/yxtSubChannel/myxyx";
        String hnycBase = "https://h5sdk.hnycgames.cn";
        Map<String, String> formHeaders = new LinkedHashMap<>(headers);
        formHeaders.put("content-type", "application/x-www-form-urlencoded");

        // 登录带 scene、authCode、yxtSdkVersion
        String loginBody = "authCode=" + URLEncoder.encode(authCode, "UTF-8")
                + "&scene=" + URLEncoder.encode(meta.channel, "UTF-8")
                + "&yxtSdkVersion=4.8.10";
        String loginResp = post(hnycBase + "/Channel/login/" + segments, loginBody, formHeaders);
        String yxtChannelUserId = findString(loginResp, "yxtChannelUserId");
        if (yxtChannelUserId.isEmpty()) {
            Log.debug("游戏任务⏭️[" + meta.name + "]#hnyc 未取到 yxtChannelUserId，响应=" + loginResp);
            return false;
        }

        String reportBody = "action_code=" + URLEncoder.encode(action, "UTF-8")
                + "&channel=" + URLEncoder.encode(meta.channel, "UTF-8")
                + "&yxtChannelUserId=" + URLEncoder.encode(yxtChannelUserId, "UTF-8");
        Objects.requireNonNull(REQUEST.get()).reporting = true;
        String resp = post(hnycBase + "/channel/index/yxtMethod/reportaction/" + segments,
                reportBody, formHeaders);
        // 成功格式 {"errorCode":0,"errorMessage":"成功"}
        boolean ok = new JSONObject(resp).optString("errorCode").equals("0");
        Log.debug("游戏任务🎮厂商上报[" + meta.name + "]#" + action + " 结果=" + (ok ? "成功" : "失败")
                + (ok ? "" : "，响应=" + resp));
        return ok;
    }

    /** tanwan（龙迹）：ali/authorized 登录换 token/openId，sign = md5("Basic_" + APPID + AUTH_KEY + time秒) */
    private static boolean reportTanwan(Meta meta, String appId, String action, String authCode,
                                        Map<String, String> headers) throws Exception {
        if (authCode == null || authCode.isEmpty()) {
            return false;
        }
        String base = "https://xyxapi.tanwan.com";
        String tanwanAppId = "18426";
        String authKey = "87cff45a979e4bece3d8cf55961cf696";
        long time = System.currentTimeMillis() / 1000L;
        String sign = md5("Basic_" + tanwanAppId + authKey + time);
        String traceId = UUID.randomUUID().toString().replace("-", "");
        String requestId = UUID.randomUUID().toString().replace("-", "");
        String form = "agent_id=605386&appid=" + tanwanAppId + "&site_id=40852549"
                + "&time=" + time + "&sign=" + sign
                + "&mini_type=ali&mtype=52302&sdk_version_code=3"
                + "&trace_id=" + traceId + "&request_id=" + requestId
                + "&query_data=" + URLEncoder.encode("{}", "UTF-8")
                + "&code=" + URLEncoder.encode(authCode, "UTF-8");
        Map<String, String> formHeaders = new LinkedHashMap<>(headers);
        formHeaders.put("content-type", "application/x-www-form-urlencoded");
        String resp = post(base + "/ali/authorized", form, formHeaders);
        JSONObject jo = new JSONObject(resp);
        JSONObject data = jo.optJSONObject("data");
        JSONObject authInfo = data == null ? null : data.optJSONObject("authInfo");
        String token = authInfo == null ? "" : authInfo.optString("access_token");
        if (token.isEmpty()) {
            Log.debug("游戏任务⏭️[" + meta.name + "]#tanwan 登录未取到 token，响应="
                    + (resp.length() > 200 ? resp.substring(0, 200) : resp));
            return false;
        }
        String openId = authInfo.optString("openId");
        String uid = authInfo.optString("uid", data == null ? "" : data.optString("uid"));
        Log.debug("游戏任务🔑[" + meta.name + "]#tanwan 登录成功 openId=" + openId);
        // 行为日志（v2022/user_game_log）：服务端不校验签名，只认参数
        long now = System.currentTimeMillis() / 1000L;
        String logBody = "additional_parameters=&agent_id=605386&app_version=12.12.66.8000"
                + "&app_version_code=0&appid=" + tanwanAppId
                + "&data_type=1&event_type=&is_internal=0&mtype=52302&os=android"
                + "&placeid=40852549&role_id=0&role_level=0&sdk_version=2.0.0"
                + "&sdk_version_code=0&server_id=0&site_id=40852549&system_version=17"
                + "&time=" + now + "&user_id=" + URLEncoder.encode(uid, "UTF-8")
                + "&user_name=" + URLEncoder.encode(uid, "UTF-8") + "&vip_level=0";
        String logResp = post("https://sdklogapi.tanwan.com/v2022/user_game_log",
                logBody, formHeaders);
        boolean ok = false;
        try {
            ok = new JSONObject(logResp).optInt("error_code", -1) == 0;
        } catch (Throwable ignored) {
        }
        Log.debug("游戏任务🎮[" + meta.name + "]#tanwan 上报 结果=" + (ok ? "成功" : "失败")
                + (ok ? "" : "，响应=" + logResp));
        return ok;
    }

    /** awsdk / 3zonegame（欢乐战三国）：power-sdk 登录换 token → data/access 上报，sign = md5(awAppId + time秒 + uuid) */
    private static boolean reportAwSdk(Meta meta, String appId, String action, String authCode,
                                       Map<String, String> headers) throws Exception {
        if (authCode == null || authCode.isEmpty()) {
            return false;
        }
        String awAppId = paramOr(appId, "awAppId", "hiis7zq603r8f60x");
        String channelId = paramOr(appId, "channelId", "sdk3000092000");
        String pkg = paramOr(appId, "packageName", "com.awsdk.hlzsg.zfb");
        String base = "https://power-sdk.jjmkj.cn/power-sdk/h5";
        String uuid = "awsdk-" + UUID.randomUUID().toString();
        long time = System.currentTimeMillis() / 1000L;
        String common = "client=h5&app_id=" + awAppId + "&channel_id=" + channelId
                + "&app_version=2.4.8&sdk_version=2.4.24&package_name=" + pkg
                + "&os=android&system=" + URLEncoder.encode(Build.VERSION.RELEASE, "UTF-8")
                + "&manufacturer=" + URLEncoder.encode(Build.MANUFACTURER, "UTF-8")
                + "&model=" + URLEncoder.encode(Build.MODEL, "UTF-8")
                + "&network_type=wifi&carrier=&uuid=" + uuid + "&time=" + time + "&scene=none";
        String launch = new JSONObject()
                .put("query", new JSONObject().put("channel", meta.channel))
                .put("path", "").put("referrerInfo", new JSONObject()).toString();
        String loginUrl = base + "/user/login?" + common
                + "&login_type=LOGIN_ALIPAY&session_id=" + URLEncoder.encode(authCode, "UTF-8")
                + "&ext=" + URLEncoder.encode(launch, "UTF-8");
        String loginResp = request("GET", loginUrl, "", headers);
        JSONObject loginJson = new JSONObject(loginResp);
        String token = findString(loginJson, "token");
        if (loginJson.optInt("code", -1) != 200 || token.isEmpty()) {
            Log.i("游戏任务⏭️[" + meta.name + "]#awsdk 登录失败，响应=" + loginResp);
            return false;
        }
        String sign = md5(awAppId + time + uuid);
        String reportUrl = base + "/data/access?" + common + "&token=" + URLEncoder.encode(token, "UTF-8")
                + "&sign=" + sign;
        Map<String, String> jsonHeaders = new LinkedHashMap<>(headers);
        jsonHeaders.put("content-type", "application/json");
        Objects.requireNonNull(REQUEST.get()).reporting = true;
        // 对齐官方真实游玩序列：先上报 alipay_biz_game_play 会话事件，业务动作的 properties 官方为空对象
        JSONObject playBody = new JSONObject();
        playBody.put("event_id", "alipay_biz_game_play");
        playBody.put("properties", new JSONObject());
        post(reportUrl, playBody.toString(), jsonHeaders);
        Thread.sleep(300L);
        JSONObject body = new JSONObject();
        body.put("event_id", action);
        body.put("properties", new JSONObject());
        String resp = post(reportUrl, body.toString(), jsonHeaders);
        boolean ok = new JSONObject(resp).optInt("code", -1) == 200;
        Log.debug("游戏任务🎮[" + meta.name + "]#awsdk[" + action + "]厂商响应=" + resp);
        Log.i("游戏任务🎮[" + meta.name + "]#awsdk 上报[" + action + "] 结果=" + (ok ? "成功" : "失败")
                + (ok ? "" : "，响应=" + resp));
        return ok;
    }

    /** huanyou7（不良人破局）：预登录拿 uniDeviceId → 换 openId → stat/event 上报 role_data；sign=md5(排序非空值#拼接+AppKey) */
    private static boolean reportHuanyou7(Meta meta, String appId, String action, String authCode,
                                          Map<String, String> headers) throws Exception {
        if (authCode == null || authCode.isEmpty()) {
            return false;
        }
        String gameId = paramOr(appId, "appId", "23");
        String channelId = paramOr(appId, "channelId", "23031");
        String appKey = paramOr(appId, "appKey", "WVJoPlne1LFJDKVIIPC2YLoPWr");
        String base = "https://gw.huanyou7.com";
        Map<String, String> formHeaders = new LinkedHashMap<>(headers);
        formHeaders.put("content-type", "application/x-www-form-urlencoded");
        formHeaders.put("X-Client-Game-Id", gameId);
        Objects.requireNonNull(REQUEST.get()).reporting = true;

        String deviceUuid = UUID.randomUUID().toString();
        JSONObject device = new JSONObject();
        device.put("deviceId", deviceUuid);
        JSONObject deviceJson = huanyou7Post(base + "/ufo/api/" + gameId + "/user/device",
                device, gameId, channelId, meta, appKey, formHeaders);
        if (deviceJson.optInt("code", -1) != 1) {
            Log.i("游戏任务⏭️[" + meta.name + "]#huanyou7 设备注册失败，" + deviceJson);
        }

        // 预登录：拿服务端下发的 uniDeviceId（统计接口的 distinctId/extraProperties 要用）
        JSONObject advert = new JSONObject();
        advert.put("preType", 1);
        advert.put("deviceId", deviceUuid);
        advert.put("preData", new JSONObject().put("code", authCode).toString());
        JSONObject advertJson = huanyou7Post(base + "/ufo/api/" + gameId + "/user/advert",
                advert, gameId, channelId, meta, appKey, formHeaders);
        JSONObject advertData = advertJson.optJSONObject("data");
        String uniDeviceId = advertData == null ? "" : advertData.optString("uniDeviceId", "");
        String advertOpenId = advertData == null ? "" : advertData.optString("openId", "");
        if (uniDeviceId.isEmpty()) {
            // 预登录无数据时回退到渠道授权码登录
            uniDeviceId = deviceUuid;
            Log.i("游戏任务⏭️[" + meta.name + "]#huanyou7 预登录无数据，回退授权码登录，" + advertJson);
        }

        JSONObject loginParams = new JSONObject();
        loginParams.put("data", new JSONObject().put("code", authCode).toString());
        JSONObject loginJson = huanyou7Post(base + "/ufo/api/" + gameId + "/user/token",
                loginParams, gameId, channelId, meta, appKey, formHeaders);
        String userId = findString(loginJson, "userId");
        if (loginJson.optInt("code", -1) != 1 || userId.isEmpty()) {
            Log.i("游戏任务⏭️[" + meta.name + "]#huanyou7 登录失败，" + loginJson);
            return false;
        }
        String openId = findString(loginJson, "channelUserId");
        if (openId.isEmpty()) {
            openId = advertOpenId;
        }
        if (openId.isEmpty()) {
            openId = userId;
        }
        Log.i("游戏任务🔑[" + meta.name + "]#huanyou7 userId=" + userId
                + "#uniDeviceId=" + uniDeviceId);

        long now = System.currentTimeMillis();
        JSONObject extra = new JSONObject();
        extra.put("sdkType", 3);
        extra.put("model", Build.MODEL);
        extra.put("timeZone", "-" + (java.util.TimeZone.getDefault().getOffset(now) / 3600000));
        extra.put("osType", 2);
        extra.put("osVersion", Build.VERSION.RELEASE);
        extra.put("uniDeviceId", uniDeviceId);
        extra.put("networkType", "wifi");
        extra.put("resolution", "1080x2400");
        extra.put("appVersion", "1.0.0");
        extra.put("openId", openId);
        extra.put("language", "zh-CN");
        extra.put("adExtra", new JSONObject().put("channel", meta.channel).toString());

        JSONObject eventData = new JSONObject();
        eventData.put("action_code", action);
        eventData.put("action_finish_date",
                new java.text.SimpleDateFormat("yyyy/MM/dd HH:mm:ss", java.util.Locale.CHINA).format(new Date(now)));
        eventData.put("action_finish_channel", meta.channel);
        eventData.put("out_biz_no", UUID.randomUUID().toString());
        eventData.put("open_id", openId);
        JSONObject eventProps = new JSONObject();
        eventProps.put("serverId", "1");
        eventProps.put("serverName", "");
        eventProps.put("roleId", userId);
        eventProps.put("roleName", "");
        eventProps.put("roleLevel", "1");
        eventProps.put("roleEventType", 1);
        eventProps.put("roleEventKey", action);
        eventProps.put("roleEventData", eventData);

        JSONObject stat = new JSONObject();
        stat.put("appId", gameId);
        stat.put("channelId", channelId);
        stat.put("ts", now);
        stat.put("distinctId", uniDeviceId);
        stat.put("eventName", "role_data");
        stat.put("eventTime", now);
        stat.put("extraProperties", extra.toString());
        stat.put("eventProperties", eventProps.toString());
        stat.put("sign", huanyou7Sign(stat, appKey));
        stat.put("userId", userId);
        JSONObject resp = new JSONObject(post(base + "/gdr/api/" + gameId + "/stat/event",
                form(stat), formHeaders));
        boolean ok = resp.optInt("code", -1) == 1;
        Log.i("游戏任务🎮[" + meta.name + "]#huanyou7 上报[" + action + "] 结果="
                + (ok ? "成功" : "失败") + (ok ? "" : "，响应=" + resp));
        return ok;
    }

    /** 补公共参数 + 签名后 POST，返回解析后的 JSON。 */
    private static JSONObject huanyou7Post(String url, JSONObject params, String gameId,
                                           String channelId, Meta meta, String appKey,
                                           Map<String, String> headers) throws Exception {
        putHuanyou7Common(params, gameId, channelId, meta);
        params.put("sign", huanyou7Sign(params, appKey));
        return new JSONObject(post(url, form(params), headers));
    }

    private static void putHuanyou7Common(JSONObject params, String gameId, String channelId,
                                         Meta meta) throws Exception {
        params.put("appId", gameId);
        params.put("channelId", channelId);
        params.put("ts", System.currentTimeMillis() / 1000L);
        params.put("version", "1.0");
        params.put("apiVersion", "1.0");
        params.put("model", Build.MODEL);
        params.put("resolution", "1080x2400");
        params.put("net", "wifi");
        params.put("os", "android");
        params.put("osv", Build.VERSION.RELEASE);
        params.put("adExtra", new JSONObject().put("channel", meta.channel).toString());
    }

    private static String huanyou7Sign(JSONObject params, String appKey) throws Exception {
        List<String> keys = new ArrayList<>();
        for (Iterator<String> it = params.keys(); it.hasNext(); ) {
            keys.add(it.next());
        }
        Collections.sort(keys);
        StringBuilder sb = new StringBuilder();
        for (String k : keys) {
            String v = params.optString(k, "");
            if (!v.isEmpty() && !"0".equals(v)) {
                if (sb.length() > 0) {
                    sb.append('#');
                }
                sb.append(v);
            }
        }
        if (sb.length() > 0) {
            sb.append('#');
        }
        sb.append(appKey);
        return md5(sb.toString());
    }

    private static String form(JSONObject params) throws Exception {
        StringBuilder sb = new StringBuilder();
        for (Iterator<String> it = params.keys(); it.hasNext(); ) {
            String k = it.next();
            if (sb.length() > 0) {
                sb.append('&');
            }
            sb.append(k).append('=').append(URLEncoder.encode(params.getString(k), "UTF-8"));
        }
        return sb.toString();
    }

    /** dianli100（农场对对碰）：farm/openid 登录 → farm/action/report，上报重新取 authCode。 */
    private static boolean reportDianli100(Meta meta, String appId, String action, String authCode,
                                           Map<String, String> headers) throws Exception {
        String base = "https://alifunc.dianli100.com/majiang/alipay/farm";
        Map<String, String> jsonHeaders = new LinkedHashMap<>(headers);
        jsonHeaders.put("content-type", "application/json; charset=utf-8");
        JSONObject login = new JSONObject();
        login.put("authCode", authCode);
        String loginResp = post(base + "/openid", login.toString(), jsonHeaders);
        String openId = findString(loginResp, "data");
        if (openId.isEmpty()) {
            Log.debug("游戏任务⏭️[" + meta.name + "]#dianli100 未取到 openid，响应=" + loginResp);
            return false;
        }
        // 每个动作上报都带一个刚生成的新 authCode，与登录时不同
        String reportCode = AuthCodeHelper.getAuthCode(appId);
        if (reportCode == null || reportCode.isEmpty()) {
            Log.debug("游戏任务⏭️[" + meta.name + "]#dianli100 上报取不到授权码");
            return false;
        }
        JSONObject report = new JSONObject();
        report.put("authCode", reportCode);
        report.put("channel", meta.channel);
        report.put("actionCode", action);
        Objects.requireNonNull(REQUEST.get()).reporting = true;
        String resp = post(base + "/action/report", report.toString(), jsonHeaders);
        // 成功格式 {"code":200,"msg":"success","data":...}
        boolean ok = new JSONObject(resp).optString("code").equals("200");
        Log.debug("游戏任务🎮厂商上报[" + meta.name + "]#" + action + " 结果=" + (ok ? "成功" : "失败")
                + " openid=" + openId);
        return ok;
    }

    /** tomato（时尚百货城）：initDevices → zfbMiniGame 登录换 channelUserId → event/push，签名见 tomatoSign */
    private static boolean reportTomato(Meta meta, String appId, String action, String authCode,
                                        Map<String, String> headers) throws Exception {
        String base = "https://ssbhc-minigame-sdk.tomatogames.com";
        String secret = param(appId, "secret");
        String gameId = param(appId, "gameId");
        String platformKey = param(appId, "platformKey");
        String sdkChannel = param(appId, "sdkChannel");
        String cid = param(appId, "cid");
        String uuid = deviceUuid();
        String gid = String.format(Locale.ROOT, "%010d-%d",
                (RANDOM.nextLong() & Long.MAX_VALUE) % 10000000000L, System.currentTimeMillis());
        // 设备/渠道基础字段（initDevices / login / push 共用）
        Map<String, String> base2 = new LinkedHashMap<>();
        base2.put("advertisingId", uuid);
        base2.put("androidId", uuid);
        base2.put("channel", sdkChannel);
        base2.put("cid", cid);
        base2.put("device_no", uuid);
        base2.put("gameId", gameId);
        base2.put("gid", gid);
        base2.put("idfa", uuid);
        base2.put("idfv", uuid);
        base2.put("imei", uuid);
        base2.put("ip", "");
        base2.put("mac", "");
        base2.put("model", Build.MODEL);
        base2.put("network_type", "4g");
        base2.put("oaid", uuid);
        base2.put("sdk_version", "1.0.0");
        base2.put("type", "0");
        base2.put("udid", alipayVersion());
        base2.put("version", "1.0.171");
        // 1) initDevices
        Map<String, String> initParams = new LinkedHashMap<>(base2);
        initParams.put("afContent", "");
        initParams.put("channelType", "1");
        initParams.put("extension", new JSONObject()
                .put("miniprogram", new JSONObject().put("zfb_uid", uuid)).toString());
        initParams.put("sign", tomatoSign(initParams, secret));
        String initResp = postForm(base + "/init/v2/sdk/initDevices", initParams, headers);
        if (!new JSONObject(initResp).optString("code").equals("1")) {
            Log.debug("游戏任务⏭️[" + meta.name + "]#tomato initDevices 失败，响应=" + initResp);
            return false;
        }
        // 2) zfbMiniGame 登录（extension 里塞 authCode）
        Map<String, String> loginParams = new LinkedHashMap<>(base2);
        loginParams.put("channelType", "1");
        loginParams.put("extSdkData", new JSONObject().put("source", new JSONObject()
                .put("platform", "my").put("ext", new JSONObject())).toString());
        loginParams.put("extension", new JSONObject().put("loginMode", "99")
                .put("extension", new JSONObject()
                        .put("miniprogram", new JSONObject().put("zfb_uid", uuid)))
                .put("code", authCode).toString());
        loginParams.put("method", "");
        loginParams.put("sign", tomatoSign(loginParams, secret));
        String loginResp = postForm(base + "/merge/v3/login/inland/zfbMiniGame", loginParams, headers);
        String channelUserId = findString(loginResp, "channelUserId");
        if (channelUserId.isEmpty()) {
            Log.debug("游戏任务⏭️[" + meta.name + "]#tomato 登录未取到 channelUserId，响应=" + loginResp);
            return false;
        }
        // 3) event/push（JSON 请求体；pushParams 是 JSON 字符串，openId=channelUserId）
        String pushParams = new JSONObject()
                .put("eventId", action)
                .put("eventFinishChannel", meta.channel)
                .put("isCustom", true)
                .put("eventFinishDate", new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA)
                        .format(new Date()))
                .put("openId", channelUserId)
                .toString();
        Map<String, String> pushSign = new LinkedHashMap<>(base2);
        pushSign.put("platformKey", platformKey);
        pushSign.put("platformType", "ali");
        pushSign.put("pushParams", pushParams);
        JSONObject push = new JSONObject();
        for (Map.Entry<String, String> entry : pushSign.entrySet()) {
            push.put(entry.getKey(), entry.getValue());
        }
        push.put("sign", tomatoSign(pushSign, secret));
        Map<String, String> jsonHeaders = new LinkedHashMap<>(headers);
        jsonHeaders.put("content-type", "application/json; charset=utf-8");
        Objects.requireNonNull(REQUEST.get()).reporting = true;
        String resp = post(base + "/init/platform/event/push", push.toString(), jsonHeaders);
        // 成功格式 {"code":"1","msg":"成功","data":null}（code 是字符串）
        boolean ok = new JSONObject(resp).optString("code").equals("1");
        Log.debug("游戏任务🎮厂商上报[" + meta.name + "]#" + action + " 结果=" + (ok ? "成功" : "失败"));
        return ok;
    }

    /** flourish（斗破苍穹）：QuickGame/login → callMethod(incrementGameAction)；sign=md5(去嵌套排序 k=v& 直拼 appKey) */
    private static boolean reportFlourish(Meta meta, String appId, String action, String authCode,
                                          Map<String, String> headers) throws Exception {
        String base = "https://sdk.flourish-fs.com/QuickGame";
        String appKey = param(appId, "appKey");
        if (appKey.isEmpty()) {
            Log.debug("游戏任务⏭️[" + meta.name + "]#flourish 缺 appKey（表 param），跳过");
            return false;
        }
        String userId = UserIdMap.getCurrentUserId();
        if (userId == null || userId.isEmpty()) {
            userId = UserIdMap.getCurrentUserId();
        }
        if (userId == null || userId.isEmpty()) {
            Log.debug("游戏任务⏭️[" + meta.name + "]#flourish 未取到支付宝 UID，跳过");
            return false;
        }
        String launchOptions = new JSONObject().put("channel", meta.channel).toString();
        Map<String, String> loginParams = new LinkedHashMap<>();
        loginParams.put("c_id", "1");
        loginParams.put("game_id", "192");
        loginParams.put("game_version", "1.0.0");
        loginParams.put("sdk_version", "1.1.2");
        loginParams.put("agent_id", "1001");
        loginParams.put("site_id", "10001");
        loginParams.put("sdk_channel", "qg_alipay");
        loginParams.put("brand", "");
        loginParams.put("model", Build.MANUFACTURER + " " + Build.MODEL);
        loginParams.put("os_type", "android");
        loginParams.put("is_quick_game", "1");
        loginParams.put("device", "qg_" + md5(userId));
        loginParams.put("timestamp", String.valueOf(System.currentTimeMillis() / 1000));
        loginParams.put("timezone", "Asia/Shanghai");
        loginParams.put("utctime", "UTC+8");
        loginParams.put("launch_options", launchOptions);
        loginParams.put("channel_params", new JSONObject().put("code", authCode).toString());
        loginParams.put("sign", flourishSign(loginParams, appKey));
        Map<String, String> jsonHeaders = new LinkedHashMap<>(headers);
        jsonHeaders.put("content-type", "application/json; charset=utf-8");
        String loginResp = post(base + "/login", flourishJson(loginParams).toString(), jsonHeaders);
        String openId = findString(loginResp, "openid");
        String accessToken = findString(loginResp, "access_token");
        String refreshToken = findString(loginResp, "refresh_token");
        String uid = findString(loginResp, "uid");
        String uname = findString(loginResp, "uname");
        if (!new JSONObject(loginResp).optString("code").equals("0") || openId.isEmpty() || accessToken.isEmpty() || uid.isEmpty()) {
            Log.debug("游戏任务⏭️[" + meta.name + "]#flourish 登录未取到 openid/token，响应=" + loginResp);
            return false;
        }

        JSONObject event = new JSONObject();
        event.put("launch_options", new JSONObject().put("channel", meta.channel));
        event.put("event", "alipay_game_action");
        event.put("action_code", action);
        // 厂商转发到支付宝时会校验角色信息，缺 role_id 直接拒绝
        event.put("role_id", userId);
        event.put("role_name", "玩家" + userId.substring(Math.max(0, userId.length() - 4)));
        event.put("role_level", 1);
        event.put("server_id", "1");
        event.put("server_name", "");
        event.put("vip", 0);
        event.put("level", 1);
        event.put("power", 0);
        event.put("combat_power", 0);

        Map<String, String> reportParams = new LinkedHashMap<>(loginParams);
        reportParams.remove("sign");
        reportParams.remove("launch_options");
        reportParams.put("timestamp", String.valueOf(System.currentTimeMillis() / 1000));
        reportParams.put("access_token", accessToken);
        reportParams.put("refresh_token", refreshToken);
        reportParams.put("openid", openId);
        reportParams.put("uid", uid);
        reportParams.put("uname", uname);
        reportParams.put("method", "incrementGameAction");
        reportParams.put("channel_params", event.toString());
        reportParams.put("sign", flourishSign(reportParams, appKey));
        Map<String, String> reportHeaders = baseHeaders(meta, appId);
        reportHeaders.put("content-type", "application/json; charset=utf-8");
        Objects.requireNonNull(REQUEST.get()).reporting = true;
        String resp = post(base + "/callMethod", flourishJson(reportParams).toString(), reportHeaders);
        boolean ok = new JSONObject(resp).optString("code").equals("0");
        Log.debug("游戏任务🎮厂商上报[" + meta.name + "]#" + action + " 结果=" + (ok ? "成功" : "失败")
                + (ok ? "" : "，响应=" + resp));
        return ok;
    }

    /** devourad：alipay/gameLogin → gameReport，MD5(appid + appSecret + 参数直拼)。 */
    private static boolean reportDevourad(Meta meta, String appId, String action, String authCode,
                                          Map<String, String> headers) throws Exception {
        String secret = param(appId, "appKey");
        if (secret.isEmpty()) {
            Log.debug("游戏任务⏭️[" + meta.name + "]#devourad 缺 appKey（表 param），跳过");
            return false;
        }
        String base = "https://api.devourad.com";
        Map<String, String> jsonHeaders = new LinkedHashMap<>(headers);
        jsonHeaders.put("content-type", "application/json; charset=utf-8");
        JSONObject login = new JSONObject();
        login.put("appid", appId);
        login.put("code", authCode);
        login.put("sign", md5(appId + secret + authCode));
        String loginResp = post(base + "/alipay/gameLogin", login.toString(), jsonHeaders);
        String openId = findString(loginResp, "open_id", "openid");
        if (openId.isEmpty() || !new JSONObject(loginResp).optString("code").equals("1")) {
            Log.debug("游戏任务⏭️[" + meta.name + "]#devourad 登录失败，响应=" + loginResp);
            return false;
        }
        String outBizNo = md5(UUID.randomUUID().toString());
        JSONObject report = new JSONObject();
        report.put("appid", appId);
        report.put("action_code", action);
        report.put("action_finish_channel", meta.channel);
        report.put("open_id", openId);
        report.put("out_biz_no", outBizNo);
        report.put("sign", md5(appId + secret + action + meta.channel + outBizNo + openId));
        Objects.requireNonNull(REQUEST.get()).reporting = true;
        String resp = post(base + "/alipay/gameReport", report.toString(), jsonHeaders);
        boolean ok = new JSONObject(resp).optString("code").equals("1");
        Log.debug("游戏任务🎮厂商上报[" + meta.name + "]#" + action + " 结果=" + (ok ? "成功" : "失败")
                + (ok ? "" : "，响应=" + resp));
        return ok;
    }

    /** microfun（浪漫餐厅）：getDeviceInfo 换 openid → uploadActionNew，无签名。 */
    private static boolean reportMicrofun(Meta meta, String appId, String action, String authCode,
                                          Map<String, String> headers) throws Exception {
        String path = param(appId, "path");
        if (path.isEmpty()) {
            Log.debug("游戏任务⏭️[" + meta.name + "]#microfun 缺 path（表 param），跳过");
            return false;
        }
        String base = "https://xyx-txeo.cliapi.microfun.cn/zhifubao";
        String loginResp = request("GET", base + "/getDeviceInfo/" + path
                + "?code=" + URLEncoder.encode(authCode, "UTF-8"), "", headers);
        String openId = findString(loginResp, "openid", "open_id");
        if (openId.isEmpty()) {
            Log.debug("游戏任务⏭️[" + meta.name + "]#microfun 登录未取到 openid，响应=" + loginResp);
            return false;
        }
        Map<String, String> report = new LinkedHashMap<>();
        report.put("action_finish_date", new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA)
                .format(new Date()));
        report.put("open_id", openId);
        report.put("action_code", action);
        report.put("action_finish_channel", meta.channel);
        Objects.requireNonNull(REQUEST.get()).reporting = true;
        String resp = postForm(base + "/uploadActionNew/" + path, report, headers);
        boolean ok = new JSONObject(resp).optString("code").equals("10000");
        Log.debug("游戏任务🎮厂商上报[" + meta.name + "]#" + action + " 结果=" + (ok ? "成功" : "失败")
                + (ok ? "" : "，响应=" + resp));
        return ok;
    }

    /** qufang（农场纸牌塔等）：account/login → increment/basic；signature = "v3_" + SHA1("qyqf-cocos" + "3" + appid + versionApp + uid + token + t + message) */
    private static boolean reportQufang(Meta meta, String appId, String action, String authCode,
                                        Map<String, String> headers) throws Exception {
        String loginHost = param(appId, "loginHost");
        if (loginHost.isEmpty()) {
            loginHost = "login-01.qufang.top";
        }
        String reportHost = param(appId, "reportHost");
        if (reportHost.isEmpty()) {
            reportHost = "game-factory-jail-001.qufang.top";
        }
        String versionApp = param(appId, "versionApp");
        if (versionApp.isEmpty()) {
            versionApp = "4.4.5";
        }
        Map<String, String> loginHeaders = new LinkedHashMap<>(headers);
        loginHeaders.put("content-type", "application/json; charset=utf-8");
        loginHeaders.put("qy-appid", appId);
        loginHeaders.put("qy-rid", UUID.randomUUID().toString());
        JSONObject systemInfo = new JSONObject();
        systemInfo.put("screenWidth", 1080);
        systemInfo.put("screenHeight", 2400);
        systemInfo.put("windowWidth", 411);
        systemInfo.put("windowHeight", 914);
        systemInfo.put("pixelRatio", 2.625);
        systemInfo.put("model", Build.MODEL);
        systemInfo.put("system", Build.VERSION.RELEASE);
        systemInfo.put("version", alipayVersion());
        systemInfo.put("language", "zh-Hans");
        systemInfo.put("isIphoneXSeries", false);
        JSONObject launchOptions = new JSONObject();
        launchOptions.put("path", "");
        launchOptions.put("query", new JSONObject().put("channel", meta.channel));
        launchOptions.put("referrerInfo", new JSONObject());
        JSONObject hostName = new JSONObject();
        hostName.put("login", loginHost);
        hostName.put("game_factory", reportHost);
        hostName.put("event", "event-jail-001.qufang.top");
        hostName.put("more_game", "moregame.qufang.top");
        hostName.put("static_resources_public", "static-resources-public.qufang.top");
        JSONObject message = new JSONObject();
        message.put("version", 3);
        message.put("versionApp", versionApp);
        message.put("type", "alipay");
        message.put("code", authCode);
        message.put("idx", 0);
        message.put("launchOptions", launchOptions);
        message.put("systemInfo", systemInfo);
        message.put("stored_part", new JSONObject().put("part", new JSONObject().put("syncVersion", 0)));
        message.put("hostName", hostName);
        message.put("res", new JSONObject().put("code", authCode));
        JSONObject login = new JSONObject();
        login.put("version", 3);
        login.put("versionApp", versionApp);
        login.put("platformType", "alipay");
        login.put("appid", appId);
        login.put("t", System.currentTimeMillis());
        login.put("message", message);
        String loginResp = post("https://" + loginHost + "/account/login", login.toString(), loginHeaders);
        String uid = findString(loginResp, "uid");
        String token = findString(loginResp, "token");
        if (!new JSONObject(loginResp).optString("ok").equals("1") || uid.isEmpty() || token.isEmpty()) {
            Log.debug("游戏任务⏭️[" + meta.name + "]#qufang 登录未取到 uid/token，响应=" + loginResp);
            return false;
        }
        long reportTs = System.currentTimeMillis();
        JSONObject actionMessage = new JSONObject();
        actionMessage.put("action_code", action);
        actionMessage.put("action_finish_channel", meta.channel);
        actionMessage.put("action_finish_time", reportTs);
        String signature = "v3_" + sha1("qyqf-cocos" + "3" + appId + versionApp
                + uid + token + reportTs + qufangMessage(actionMessage));
        JSONObject report = new JSONObject();
        report.put("version", 3);
        report.put("versionApp", versionApp);
        report.put("platformType", "alipay");
        report.put("appid", appId);
        report.put("uid", uid);
        report.put("token", token);
        report.put("t", reportTs);
        report.put("message", actionMessage);
        report.put("signature", signature);
        Map<String, String> reportHeaders = new LinkedHashMap<>(headers);
        reportHeaders.put("content-type", "application/json; charset=utf-8");
        reportHeaders.put("qy-appid", appId);
        reportHeaders.put("qy-rid", UUID.randomUUID().toString());
        reportHeaders.put("qy-uid", uid);
        Objects.requireNonNull(REQUEST.get()).reporting = true;
        String resp = post("https://" + reportHost + "/platform_service/increment/basic",
                report.toString(), reportHeaders);
        boolean ok = new JSONObject(resp).optString("ok").equals("1");
        Log.debug("游戏任务🎮厂商上报[" + meta.name + "]#" + action + " 结果=" + (ok ? "成功" : "失败")
                + (ok ? "" : "，响应=" + resp));
        return ok;
    }

    /** qufang 的 message 签名串：key 字典序、过滤空值、值 URL 编码后用 & 连接。 */
    private static String qufangMessage(JSONObject message) throws Exception {
        JSONArray names = message.names();
        List<String> keys = new ArrayList<>();
        if (names != null) {
            for (int i = 0; i < names.length(); i++) {
                keys.add(names.optString(i));
            }
        }
        Collections.sort(keys);
        StringBuilder sb = new StringBuilder();
        for (String key : keys) {
            String value = message.optString(key);
            if (value.isEmpty()) {
                continue;
            }
            if (sb.length() > 0) {
                sb.append('&');
            }
            sb.append(key).append('=')
                    .append(URLEncoder.encode(value, "UTF-8").replace("+", "%20"));
        }
        return sb.toString();
    }

    /** qmhd87（四季物语）：openid → login → report（表单 eData = Base64(DES-ECB("cTawb7/c", PKCS#7(Base64(gzip(JSON)))))) */
    private static boolean reportQmhd87(Meta meta, String appId, String action, String authCode,
                                        Map<String, String> headers) throws Exception {
        String host = param(appId, "reportHost");
        if (host.isEmpty()) {
            host = "game2-sjwy.qmhd87.com";
        }
        String channelCode = param(appId, "channelCode");
        if (channelCode.isEmpty()) {
            channelCode = "PA0306";
        }
        String packageName = param(appId, "packageName");
        if (packageName.isEmpty()) {
            packageName = "projectA";
        }
        String sdkVersion = param(appId, "sdkVersion");
        if (sdkVersion.isEmpty()) {
            sdkVersion = "6.9.7";
        }
        String base = "https://" + host;
        long installId = System.currentTimeMillis();
        String did = "rc" + installId;
        String noise = String.valueOf(100000000 + RANDOM.nextInt(900000000));
        Map<String, String> openidHeaders = qmhdHeaders(headers, did, installId, noise,
                channelCode, packageName, sdkVersion);
        JSONObject openidBody = new JSONObject();
        openidBody.put("eData", qmhdEncrypt(new JSONObject().put("code", authCode).toString()));
        String openidResp = post(base + "/api/v1/ap/openid/", openidBody.toString(), openidHeaders);
        JSONObject openidJson = qmhdJson(openidResp);
        String openId = openidJson == null ? "" : findString(openidJson, "openid", "open_id");
        String token = openidJson == null ? ""
                : findString(openidJson, "token", "authorization", "accessToken", "access_token");
        if (openId.isEmpty()) {
            Log.debug("游戏任务⏭️[" + meta.name + "]#qmhd87 未取到 openid，响应=" + openidResp);
            return false;
        }
        Map<String, String> loginHeaders = qmhdHeaders(headers, openId, installId, noise,
                channelCode, packageName, sdkVersion);
        if (!token.isEmpty()) {
            loginHeaders.put("authorization", "Bearer " + token);
        }
        JSONObject loginPlain = new JSONObject();
        loginPlain.put("type", 6);
        loginPlain.put("account", openId);
        loginPlain.put("extData", new JSONObject());
        JSONObject loginBody = new JSONObject();
        loginBody.put("eData", qmhdEncrypt(loginPlain.toString()));
        String loginResp = post(base + "/api/v1/login/", loginBody.toString(), loginHeaders);
        JSONObject loginJson = qmhdJson(loginResp);
        String loginToken = loginJson == null ? ""
                : findString(loginJson, "token", "authorization", "accessToken", "access_token");
        Map<String, String> reportHeaders = qmhdHeaders(headers, openId, installId, noise,
                channelCode, packageName, sdkVersion);
        String bearer = loginToken.isEmpty() ? token : loginToken;
        if (!bearer.isEmpty()) {
            reportHeaders.put("authorization", "Bearer " + bearer);
        }
        JSONObject reportPlain = new JSONObject();
        reportPlain.put("actionCode", action);
        reportPlain.put("actionFinishAt", System.currentTimeMillis() / 1000);
        reportPlain.put("actionFinishChannel", meta.channel);
        JSONObject reportBody = new JSONObject();
        reportBody.put("eData", qmhdEncrypt(reportPlain.toString()));
        Objects.requireNonNull(REQUEST.get()).reporting = true;
        String resp = post(base + "/api/v1/ap/report/", reportBody.toString(), reportHeaders);
        JSONObject json = qmhdJson(resp);
        boolean ok = json != null && json.optInt("code", -1) == 0;
        Log.debug("游戏任务🎮厂商上报[" + meta.name + "]#" + action + " 结果=" + (ok ? "成功" : "失败")
                + (ok ? "" : "，响应=" + resp));
        return ok;
    }

    private static Map<String, String> qmhdHeaders(Map<String, String> base, String did, long installId,
                                                   String noise, String channelCode, String packageName,
                                                   String sdkVersion) throws Exception {
        long timestamp = System.currentTimeMillis() / 1000;
        Map<String, String> headers = new LinkedHashMap<>(base);
        headers.put("content-type", "application/json; charset=utf-8");
        headers.put("channel", channelCode);
        headers.put("did", did);
        headers.put("install-id", String.valueOf(installId));
        headers.put("noise", noise);
        headers.put("package-name", packageName);
        headers.put("run-id", String.valueOf(installId));
        headers.put("timestamp", String.valueOf(timestamp));
        headers.put("version", sdkVersion);
        headers.put("sign", md5(channelCode + did + installId + noise + packageName
                + installId + timestamp + sdkVersion + "6KscZatA"));
        return headers;
    }

    /** qmhd87 响应解析：可能是明文 JSON，也可能是 {@code eData} 密文。 */
    private static JSONObject qmhdJson(String response) {
        if (response == null || response.isEmpty()) {
            return null;
        }
        try {
            JSONObject jo = new JSONObject(response);
            String encrypted = jo.optString("eData");
            return encrypted.isEmpty() ? jo : new JSONObject(qmhdDecrypt(encrypted));
        } catch (Exception ignored) {
        }
        try {
            return new JSONObject(qmhdDecrypt(response));
        } catch (Exception ignored) {
            return null;
        }
    }

    private static final byte[] QMHD_DES_KEY = "cTawb7/c".getBytes(StandardCharsets.UTF_8);

    private static String qmhdEncrypt(String plain) throws Exception {
        String gzipBase64 = Base64.encodeToString(gzip(plain.getBytes(StandardCharsets.UTF_8)),
                Base64.NO_WRAP);
        Cipher cipher = Cipher.getInstance("DES/ECB/PKCS5Padding");
        cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(QMHD_DES_KEY, "DES"));
        return Base64.encodeToString(cipher.doFinal(gzipBase64.getBytes(StandardCharsets.UTF_8)),
                Base64.NO_WRAP);
    }

    private static String qmhdDecrypt(String data) throws Exception {
        Cipher cipher = Cipher.getInstance("DES/ECB/PKCS5Padding");
        cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(QMHD_DES_KEY, "DES"));
        byte[] inner = cipher.doFinal(Base64.decode(data, Base64.DEFAULT));
        String gzipBase64 = new String(inner, StandardCharsets.UTF_8).trim();
        return gunzip(Base64.decode(gzipBase64, Base64.DEFAULT));
    }

    /** lumosfun/gusspro（弓箭手对决）：MiniGameServer 登录 → mini-alipay event/submit。 */
    private static boolean reportLumosfun(Meta meta, String appId, String action, String authCode,
                                          Map<String, String> headers) throws Exception {
        String loginHost = param(appId, "loginHost");
        if (loginHost.isEmpty()) {
            loginHost = "azory.lumosfun.com:8525";
        }
        String reportHost = param(appId, "reportHost");
        if (reportHost.isEmpty()) {
            reportHost = "gjdz-zfb-def.gusspro.com:15087";
        }
        String loginUrl = "https://" + loginHost + "/MiniGameServer/minigame/login.do?userType=31&appId="
                + URLEncoder.encode(appId, "UTF-8") + "&code=" + URLEncoder.encode(authCode, "UTF-8");
        String loginResp = request("GET", loginUrl, "", headers);
        String openId = findString(loginResp, "openId", "openid", "open_id");
        if (!new JSONObject(loginResp).optString("code").equals("0") || openId.isEmpty()) {
            Log.debug("游戏任务⏭️[" + meta.name + "]#lumosfun 登录未取到 openId，响应=" + loginResp);
            return false;
        }
        JSONObject report = new JSONObject();
        report.put("openId", openId);
        report.put("eventId", action);
        report.put("EventFinishChannel", meta.channel);
        report.put("AlipayUserId", "");
        report.put("EventFinishDate", new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.CHINA)
                .format(new Date()));
        report.put("OutBizNo", "SB_" + (System.currentTimeMillis() / 1000));
        Map<String, String> jsonHeaders = new LinkedHashMap<>(headers);
        jsonHeaders.put("content-type", "application/json; charset=utf-8");
        String resp = post("https://" + reportHost + "/mini-alipay/event/submit",
                report.toString(), jsonHeaders);
        boolean ok = new JSONObject(resp).optString("code").equals("0");
        Log.debug("游戏任务🎮厂商上报[" + meta.name + "]#" + action + " 结果=" + (ok ? "成功" : "失败")
                + (ok ? "" : "，响应=" + resp));
        return ok;
    }

    private static byte[] gzip(byte[] data) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (GZIPOutputStream gzip = new GZIPOutputStream(out)) {
            gzip.write(data);
        }
        return out.toByteArray();
    }

    private static String gunzip(byte[] data) throws Exception {
        try (GZIPInputStream in = new GZIPInputStream(new ByteArrayInputStream(data))) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[1024];
            int len;
            while ((len = in.read(buffer)) > 0) {
                out.write(buffer, 0, len);
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    private static String sha1(String text) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-1");
        return hex(digest.digest(text.getBytes(StandardCharsets.UTF_8)));
    }

    /** flourish 请求体：数字字段保持 JSON number，其余保持字符串。 */
    private static JSONObject flourishJson(Map<String, String> params) throws Exception {
        JSONObject json = new JSONObject();
        for (Map.Entry<String, String> entry : params.entrySet()) {
            String key = entry.getKey();
            String value = entry.getValue();
            if ("c_id".equals(key) || "game_id".equals(key) || "agent_id".equals(key)
                    || "site_id".equals(key) || "is_quick_game".equals(key)) {
                json.put(key, Integer.parseInt(value));
            } else if ("timestamp".equals(key) || "uid".equals(key)) {
                json.put(key, Long.parseLong(value));
            } else {
                json.put(key, value);
            }
        }
        return json;
    }

    /** flourish 变体 A：嵌套 JSON 字符串整体不参与签名，空值字段仍保留。 */
    private static String flourishSign(Map<String, String> params, String appKey) throws Exception {
        List<String> keys = new ArrayList<>(params.keySet());
        Collections.sort(keys);
        StringBuilder sb = new StringBuilder();
        for (String key : keys) {
            if ("sign".equals(key) || "channel_params".equals(key) || "launch_options".equals(key)
                    || "role_name".equals(key) || "server_name".equals(key) || "goods_name".equals(key)
                    || "extension".equals(key) || "event_params".equals(key)) {
                continue;
            }
            if (sb.length() > 0) {
                sb.append('&');
            }
            sb.append(key).append('=').append(params.get(key));
        }
        sb.append(appKey);
        return md5(sb.toString());
    }

    /** raiyantway（占城大师）：login.do 换 openId → reportGameAction（ENCODE_DATA 表单），域名与 userType 走表 param。 */
    private static boolean reportRaiyantway(Meta meta, String appId, String action, String authCode,
                                            Map<String, String> headers) throws Exception {
        String host = param(appId, "loginHost");
        if (host.isEmpty()) {
            Log.debug("游戏任务⏭️[" + meta.name + "]#raiyantway 缺 loginHost（表 param），跳过");
            return false;
        }
        String userType = param(appId, "userType");
        if (userType.isEmpty()) {
            userType = "31";
        }
        String base = "https://" + host + "/MiniGameServer";
        // 实际为 GET + JSON body（HttpURLConnection 不支持 GET 带 body），按同 content-type 的 POST 发送
        JSONObject login = new JSONObject();
        login.put("userType", userType);
        login.put("appId", appId);
        login.put("code", authCode);
        Map<String, String> jsonHeaders = new LinkedHashMap<>(headers);
        jsonHeaders.put("content-type", "application/json; charset=utf-8");
        String loginResp = post(base + "/minigame/login.do", login.toString(), jsonHeaders);
        String openId = findString(loginResp, "openId");
        if (!new JSONObject(loginResp).optString("code").equals("0") || openId.isEmpty()) {
            Log.debug("游戏任务⏭️[" + meta.name + "]#raiyantway 登录未取到 openId，响应=" + loginResp);
            return false;
        }
        JSONObject plain = new JSONObject();
        plain.put("appId", appId);
        plain.put("openId", openId);
        plain.put("actionCode", action);
        plain.put("actionFinishChannel", meta.channel);
        plain.put("outBizNo", UUID.randomUUID().toString());
        plain.put("actionFinishDate", System.currentTimeMillis());
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("ENCODE_DATA", raiyantwayEncode(plain.toString()));
        String resp = postForm(base + "/alipay/reportGameAction", fields, headers);
        // 成功格式 {"code":"0","msg":"success","data":null}（code 是字符串）
        boolean ok = new JSONObject(resp).optString("code").equals("0");
        Log.debug("游戏任务🎮厂商上报[" + meta.name + "]#" + action + " 结果=" + (ok ? "成功" : "失败")
                + (ok ? "" : "\n明文: " + plain + "\n响应: " + resp));
        return ok;
    }

    /** ENCODE_DATA 算法：UTF-8 补零至 4 倍数 → 逐字节 XOR 随机 4 字节 key → 密文尾部拼 key → base64 */
    private static String raiyantwayEncode(String plainJson) {
        byte[] data = plainJson.getBytes(StandardCharsets.UTF_8);
        int pad = (4 - data.length % 4) % 4;
        byte[] key = new byte[4];
        RANDOM.nextBytes(key);
        byte[] out = new byte[data.length + pad + 4];
        for (int i = 0; i < data.length + pad; i++) {
            // 补零段 0 ^ key = key，与显式补零后统一 XOR 等价
            byte b = i < data.length ? data[i] : 0;
            out[i] = (byte) (b ^ key[i % 4]);
        }
        System.arraycopy(key, 0, out, data.length + pad, 4);
        return Base64.encodeToString(out, Base64.NO_WRAP);
    }

    /** tomato 设备标识：androidId/idfa/oaid 等字段同值，进程内生成一次复用。 */
    private static String deviceUuid() {
        if (DEVICE_UUID == null) {
            DEVICE_UUID = java.util.UUID.randomUUID().toString();
        }
        return DEVICE_UUID;
    }

    private static volatile String DEVICE_UUID;

    private static String alipayVersion() {
        try {
            return ApplicationHook.getAlipayVersionString();
        } catch (Exception t) {
            return "";
        }
    }

    /** tomato 签名：全部字段（除 sign）按 key 排序 k=v 用 & 连接（含空值），末尾追加密钥。 */
    private static String tomatoSign(Map<String, String> params, String secret) throws Exception {
        List<String> keys = new ArrayList<>(params.keySet());
        Collections.sort(keys);
        StringBuilder sb = new StringBuilder();
        for (String key : keys) {
            if ("sign".equals(key)) {
                continue;
            }
            if (sb.length() > 0) {
                sb.append('&');
            }
            sb.append(key).append('=').append(params.get(key));
        }
        sb.append(secret);
        return md5(sb.toString());
    }

    /** 以 application/x-www-form-urlencoded 提交表单字段（值逐个 urlencode）。 */
    private static String postForm(String url, Map<String, String> params,
                                   Map<String, String> headers) throws Exception {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> entry : params.entrySet()) {
            if (sb.length() > 0) {
                sb.append('&');
            }
            sb.append(URLEncoder.encode(entry.getKey(), "UTF-8")).append('=')
                    .append(URLEncoder.encode(entry.getValue() == null ? "" : entry.getValue(), "UTF-8"));
        }
        Map<String, String> formHeaders = new LinkedHashMap<>(headers);
        formHeaders.put("content-type", "application/x-www-form-urlencoded");
        return post(url, sb.toString(), formHeaders);
    }

    /** 按 key 排序后逐个 urlencode(key)=urlencode(value) 用 & 连接（nebula737 的签名串）。 */
    private static String encodedSorted(Map<String, String> params) throws Exception {
        List<String> keys = new ArrayList<>(params.keySet());
        Collections.sort(keys);
        StringBuilder sb = new StringBuilder();
        for (String key : keys) {
            if (sb.length() > 0) {
                sb.append('&');
            }
            sb.append(URLEncoder.encode(key, "UTF-8").replace("+", "%20"))
                    .append('=')
                    .append(URLEncoder.encode(params.get(key), "UTF-8").replace("+", "%20"));
        }
        return sb.toString();
    }

    private static String md5(String text) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("MD5");
        return hex(digest.digest(text.getBytes(StandardCharsets.UTF_8)));
    }

    private static String hex(byte[] bytes) {
        StringBuilder sb = new StringBuilder();
        for (byte b : bytes) {
            sb.append(String.format("%02x", b));
        }
        return sb.toString();
    }

    private static String randomHex(int length) {
        String hex = "0123456789abcdef";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < length; i++) {
            sb.append(hex.charAt(RANDOM.nextInt(hex.length())));
        }
        return sb.toString();
    }

    private static String randomHexUpper(int length) {
        return randomHex(length).toUpperCase(Locale.ROOT);
    }

    /** 在 JSON 里递归找第一个命中 key 的非空字符串（兼容 data/result 包装）。 */
    private static String findString(String json, String... keys) {
        if (json == null || json.isEmpty()) {
            return "";
        }
        try {
            return findString(new JSONObject(json), keys);
        } catch (Exception ignored) {
            return "";
        }
    }

    private static String findString(Object node, String... keys) {
        if (node instanceof JSONObject) {
            JSONObject jo = (JSONObject) node;
            for (String key : keys) {
                Object scalar = jo.opt(key);
                String value = scalar instanceof String || scalar instanceof Number ? scalar.toString() : "";
                if (!value.isEmpty()) {
                    return value;
                }
            }
            JSONArray names = jo.names();
            if (names != null) {
                for (int i = 0; i < names.length(); i++) {
                    String found = findString(jo.opt(names.optString(i)), keys);
                    if (!found.isEmpty()) {
                        return found;
                    }
                }
            }
        } else if (node instanceof JSONArray) {
            JSONArray array = (JSONArray) node;
            for (int i = 0; i < array.length(); i++) {
                String found = findString(array.opt(i), keys);
                if (!found.isEmpty()) {
                    return found;
                }
            }
        }
        return "";
    }

    private static String post(String url, String body, Map<String, String> headers) throws Exception {
        return request("POST", url, body, headers);
    }

    private static String request(String method, String url, String body,
                                  Map<String, String> headers) throws Exception {
        RequestState state = Objects.requireNonNull(REQUEST.get());
        state.requireCurrent();
        state.httpStatus = 0;
        state.response = "";
        HttpURLConnection connection = (HttpURLConnection) new URL(url).openConnection();

        try {
            connection.setRequestMethod(method);
            connection.setConnectTimeout(10000);
            connection.setReadTimeout(15000);
            connection.setInstanceFollowRedirects(false);
            connection.setDoOutput(!body.isEmpty());
            for (Map.Entry<String, String> entry : headers.entrySet()) {
                if (entry.getValue() != null && !entry.getValue().isEmpty())
                    connection.setRequestProperty(entry.getKey(), entry.getValue());
            }

            state.requireCurrent();
            if (state.reporting) state.writeStarted = true;
            if (!body.isEmpty()) {
                try (OutputStreamWriter writer = new OutputStreamWriter(connection.getOutputStream(), StandardCharsets.UTF_8)) {
                    writer.write(body);
                }
            }
            state.httpStatus = connection.getResponseCode();
            InputStream stream = state.httpStatus >= 200 && state.httpStatus < 300
                    ? connection.getInputStream() : connection.getErrorStream();
            StringBuilder response = new StringBuilder();
            if (stream != null) {
                try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = reader.readLine()) != null) response.append(line);
                }
            }
            state.response = response.toString();

            state.requireCurrent();
            if (state.httpStatus < 200 || state.httpStatus >= 300)
                throw new IOException("厂商请求失败：HTTP=" + state.httpStatus + " url=" + url);
            return state.response;
        } catch (Exception e) {

            throw e;
        } finally {
            connection.disconnect();
        }
    }
}
