package io.github.aw1y2z.sesame.model.task.antGame;

import io.github.aw1y2z.sesame.hook.ApplicationHook;
import io.github.aw1y2z.sesame.hook.AlipayMiniMarkHelper;
import io.github.aw1y2z.sesame.hook.AuthCodeHelper;
import io.github.aw1y2z.sesame.util.GameEventReporter;
import io.github.aw1y2z.sesame.util.GameVendorReporter;
import io.github.aw1y2z.sesame.util.HanziToPinyin;
import io.github.aw1y2z.sesame.util.Log;
import io.github.aw1y2z.sesame.util.MessageUtil;
import io.github.aw1y2z.sesame.util.Status;
import io.github.aw1y2z.sesame.util.idMap.UserIdMap;

import org.json.JSONObject;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Random;
import java.util.function.BooleanSupplier;

/** 游戏任务上报工具类 */
public final class GameTask {

    /** 高频内置：不依赖 games.json，配置异常时仍保留核心游戏上报能力 */
    public static final GameTask Orchard_ncscc = new GameTask("农场乐园:农场上车车", "2060170000356601",
            "zfb_ncscc", "ncscc_game_kaiche_every_10", "nongchangleyuan", "1.0.2", 2, "aslk2018", map(), null);
    public static final GameTask Farm_ddply = new GameTask("庄园乐园:对对碰乐园", "2021004149679303",
            "zfb_ddply", "ddply_game_xiaochu_every_5", "zhuangyuan", "1.0.14", 4, "aslk2018", map(), null);
    public static final GameTask Forest_slxcc = new GameTask("森林乐园:森林小车车", "2060170000363691",
            "zfb_slxcc", "slxcc_game_kaiche_every_10", "lianyun_senlin_leyuan", "1.0.1", 3, "aslk2018", map(), null);
    public static final GameTask Forest_sljyd = new GameTask("森林乐园:森林救援队(能量雨)", "2021005113684028",
            "zfb_sljydx", "sljyd_game_xiaochu_every_10", "lianyun_senlin_leyuan", "1.0.1", 3, "aslk2018", map(), null);
    public static final GameTask Forest_hlzsg = new GameTask("森林寻宝:欢乐战三国", "2060170000401223",
            "", "hlzsg_game_zhanyi_every_1", "lianyun_senlin_leyuan", "", 1, "awsdk",
            map("awAppId", "hiis7zq603r8f60x", "channelId", "sdk3000092000",
                    "packageName", "com.awsdk.hlzsg.zfb"),
            java.util.List.of("hlzsg_game_zhanyi_every_1"));
    public static final GameTask Forest_blrpj = new GameTask("森林寻宝:不良人破局", "2021006102645225",
            "", "blrpj_game_zhaomu_every_10", "lianyun_senlin_leyuan", "", 1, "huanyou7",
            map("appId", "23", "channelId", "23031", "appKey", "WVJoPlne1LFJDKVIIPC2YLoPWr"),
            java.util.List.of("blrpj_game_zhaomu_every_10"));
    public static final GameTask Forest_huayuan = new GameTask("森林乐园:我的花园世界", "2021004163668677",
            "", "wdhysj_game_dingdan_every_2", "lianyun_senlin_leyuan", "", 1, "hnycgames",
            map(), java.util.List.of("wdhysj_game_dingdan_every_2", "wdhysj_game_dingdan_every_10",
                    "wdhysj_game_dingdan_every_12", "wdhysj_game_gukedan_every_5",
                    "wdhysj_game_richang_every_1", "wdhysj_game_zhuxian_every_1"));

    private static final String TAG = "GameTask";
    /** 已核实无客户端动作代报通道、由游戏服务端按真实游玩计数的游戏（招募/战斗/订单类） */
    private static final java.util.Set<String> SERVER_COUNTED_APPS = java.util.Set.of(
            "2021006156610062", "2021005155672857", "2021006190692125",
            "2021004173661702", "2060170000401223");

    /** 游戏任务自动拉黑目标：调用点须传本模块黑名单字段名与该列表实际匹配的任务键 */
    public static final class BlacklistTarget {
        public final String listField;
        public final String blackKey;

        public BlacklistTarget(String listField, String blackKey) {
            this.listField = listField;
            this.blackKey = blackKey;
        }
    }

    /** 会员/乐园任务标题里的游戏名提取：玩X通过/通关... */
    private static final java.util.regex.Pattern GAME_NAME_PATTERN =
            java.util.regex.Pattern.compile("玩([^，。]{2,10}?)(?:通过|通关|完成|击杀|消灭|升级|招募|闯|主线|即可|得)");

    /** 预置映射资源路径（src/main/resources/game/ 打进 APK，Xposed 下模块 ClassLoader 可读） */
    private static final String RES_GAMES = "game/games.json";
    private static final String RES_GAME_IDS = "game/game_ids.json";
    /** appId → 任务；优先级：内置静态 > 打包预置 game/games.json > 运行时 game_cache.json */
    private static final java.util.Map<String, GameTask> BY_APP_ID = new java.util.concurrent.ConcurrentHashMap<>();
    private static volatile boolean loaded;

    static {
        for (GameTask t : new GameTask[]{Orchard_ncscc, Farm_ddply, Forest_slxcc, Forest_sljyd, Forest_hlzsg, Forest_blrpj, Forest_huayuan}) {
            BY_APP_ID.put(t.appId, t);
        }
    }

    /** 载入顺序：内置 → 打包预置 → 运行时缓存（先载优先不覆盖）；预置是核实动作，不能被运行期猜错的缓存盖住 */
    public static synchronized void load() {
        if (loaded) {
            return;
        }
        loaded = true;
        loadBundled();
        loadCache();
        loadGameIndex();
        Log.record("游戏映射📚已载入[" + BY_APP_ID.size() + "]");
    }

    /** 载入程序自己写出的缓存（files/game_cache.json） */
    private static void loadCache() {
        try {
            java.io.File f = cacheFile();
            if (f == null || !f.exists()) {
                return;
            }
            String text = new String(java.nio.file.Files.readAllBytes(f.toPath()),
                    StandardCharsets.UTF_8);
            applyArray(new JSONObject(text).optJSONArray("games"));
        } catch (Throwable t) {
            Log.record("游戏映射⚠️缓存载入失败:" + t.getMessage());
        }
    }

    /** 载入模块自带的预置映射（game/games.json，可选） */
    private static void loadBundled() {
        try {
            String text = readResource(RES_GAMES);
            if (text != null) {
                applyArray(new JSONObject(text).optJSONArray("games"));
            }
        } catch (Throwable t) {
            Log.record("游戏映射📚预置载入失败:" + t.getMessage());
        }
    }

    /** 读打包资源为 UTF-8 文本；不存在或异常返回 null */
    private static String readResource(String path) {
        try (java.io.InputStream in = GameTask.class.getClassLoader().getResourceAsStream(path)) {
            if (in == null) {
                return null;
            }
            java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) {
                bos.write(buf, 0, n);
            }
            return new String(bos.toByteArray(), StandardCharsets.UTF_8);
        } catch (Throwable t) {
            return null;
        }
    }

    /** 把 JSON 数组里的条目并入映射（已存在的 appId 不覆盖，先载者优先） */
    private static void applyArray(org.json.JSONArray arr) {
        for (int i = 0; arr != null && i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) {
                continue;
            }
            String appId = o.optString("appId");
            if (appId.isEmpty() || BY_APP_ID.containsKey(appId)) {
                continue;
            }
            java.util.Map<String, String> params = new java.util.LinkedHashMap<>();
            JSONObject pj = o.optJSONObject("params");
            if (pj != null) {
                java.util.Iterator<String> it = pj.keys();
                while (it.hasNext()) {
                    String k = it.next();
                    params.put(k, pj.optString(k));
                }
            }
            java.util.List<String> acts = new java.util.ArrayList<>();
            org.json.JSONArray aj = o.optJSONArray("actions");
            for (int k = 0; aj != null && k < aj.length(); k++) {
                acts.add(aj.optString(k));
            }
            BY_APP_ID.put(appId, new GameTask(o.optString("title"), appId, o.optString("gid"),
                    o.optString("action"), o.optString("channel"), o.optString("version"),
                    Math.max(1, o.optInt("perEgg", 1)), o.optString("sdk"), params, acts));
        }
    }

    /** 游戏中心索引：appId → 游戏名，用于「任务标题不含游戏名」时反查 */
    private static final java.util.Map<String, String> INDEX =
            new java.util.concurrent.ConcurrentHashMap<>();
    /** 游戏中心 appId → gameId：gid = "zfb_" + gameId 的唯一可靠来源（首页 gameList 下发），不用拼音猜 */
    private static final java.util.Map<String, String> GAME_ID_INDEX =
            new java.util.concurrent.ConcurrentHashMap<>();
    /** appId → 变现类型（IAA 广告 / IAP 内购）：IAP 多为重游戏 */
    private static final java.util.Map<String, String> REVENUE_INDEX =
            new java.util.concurrent.ConcurrentHashMap<>();
    private static volatile boolean indexLoaded;

    /** 载入游戏中心索引（appId → gameId/名称/变现类型）；当日未刷新过时后台拉首页与信息流更新 */
    public static synchronized void loadGameIndex() {
        if (indexLoaded) {
            return;
        }
        indexLoaded = true;
        loadHomeIndex();
        // 用运行时 game_ids.json 缓存文件的日期判断今天是否已刷新（不走 Status：启动时 UserIdMap 未就绪）
        java.io.File cachedFile = gameIdsCacheFile();
        if (cachedFile != null && cachedFile.exists()) {
            java.util.Calendar fileDay = java.util.Calendar.getInstance();
            fileDay.setTimeInMillis(cachedFile.lastModified());
            java.util.Calendar today = java.util.Calendar.getInstance();
            if (fileDay.get(java.util.Calendar.DAY_OF_YEAR) == today.get(java.util.Calendar.DAY_OF_YEAR)
                    && fileDay.get(java.util.Calendar.YEAR) == today.get(java.util.Calendar.YEAR)) {
                return;
            }
        }
        new Thread(() -> {
            // RPC bridge 在启动阶段还没就绪，需等任务执行环境起来后再拉，失败就重试
            for (int attempt = 0; attempt < 6; attempt++) {
                try {
                    Thread.sleep(attempt == 0 ? 20_000L : 30_000L);
                } catch (InterruptedException e) {
                    return;
                }
                try {
                    refreshHomeIndex();
                    return;
                } catch (Throwable t) {
                    if (attempt == 5) {
                        Log.record("游戏索引⚠️多次刷新失败:" + t.getMessage());
                    }
                }
            }
        }, "game-index").start();
    }

    /** 拉游戏中心首页与信息流采集 gameId/变现类型并落盘缓存 */
    private static void refreshHomeIndex() throws Exception {
        int before = GAME_ID_INDEX.size();
        // 1. 首页
        String data = "[{\"__git\":\"9e159d58cce04c13a\",\"deviceLevel\":\"high\","
                + "\"source\":\"ch_alipaysearch__chsub_normal\",\"sourceTab\":\"index\","
                + "\"unityDeviceLevel\":\"high\"}]";
        String resp = io.github.aw1y2z.sesame.hook.ApplicationHook
                .requestString("com.alipay.gamecenterhome.biz.rpc.queryHomePage", data);
        if (resp != null && !resp.isEmpty()) {
            collectGameIds(new JSONObject(resp), 0);
        }
        Log.record("游戏中心🎮首页后[" + GAME_ID_INDEX.size() + "]");
        // 2. 信息流翻页：游戏中心真正全量在这里（首页只有 40 多个）
        for (int page = 1; page <= 15; page++) {
            org.json.JSONArray showed = new org.json.JSONArray();
            for (String gid : GAME_ID_INDEX.values()) {
                showed.put(gid);
            }
            String feed = "[{\"__git\":\"9e159d58cce04c13a\",\"deviceLevel\":\"high\","
                    + "\"lastCardId\":\"\",\"pageNum\":" + page + ",\"pageSize\":10,"
                    + "\"showedCardIds\":[],\"showedGameIds\":" + showed.toString() + "}]";
            int beforePage = GAME_ID_INDEX.size();
            try {
                String feedResp = io.github.aw1y2z.sesame.hook.ApplicationHook
                        .requestString("com.alipay.gamecenterhome.biz.rpc.gameFeedsQuery", feed);
                if (feedResp != null && !feedResp.isEmpty()) {
                    collectGameIds(new JSONObject(feedResp), 0);
                }
            } catch (Throwable t) {
                Log.record("游戏中心⚠️信息流第" + page + "页失败:" + t.getMessage());
                break;
            }
            if (GAME_ID_INDEX.size() <= beforePage) {
                break;
            }
        }
        int added = GAME_ID_INDEX.size() - before;
        Log.record("游戏中心🎮gameId[" + GAME_ID_INDEX.size() + "]#新增[" + added + "]");
        if (added <= 0) {
            return;
        }
        JSONObject games = new JSONObject();
        for (java.util.Map.Entry<String, String> e : GAME_ID_INDEX.entrySet()) {
            JSONObject item = new JSONObject();
            item.put("gameId", e.getValue());
            String name = INDEX.get(e.getKey());
            if (name != null) {
                item.put("name", name);
            }
            String revenue = REVENUE_INDEX.get(e.getKey());
            if (revenue != null) {
                item.put("revenueType", revenue);
            }
            games.put(e.getKey(), item);
        }
        // 格式必须与 mergeHomeIndex 读取和打包预置一致（{"games":{appId:{...}}}）
        java.io.File target = gameIdsCacheFile();
        if (target != null) {
            try (java.io.FileOutputStream fos = new java.io.FileOutputStream(target)) {
                fos.write(new JSONObject().put("games", games).toString()
                        .getBytes(StandardCharsets.UTF_8));
            }
        }
    }

    /** 递归找带 appId + gameId 的对象（gameList 藏得比较深） */
    private static void collectGameIds(JSONObject obj, int depth) {
        if (obj == null || depth > 8) {
            return;
        }
        String appId = obj.optString("appId");
        String gameId = obj.optString("gameId");
        if (!appId.isEmpty() && !gameId.isEmpty() && !gameId.contains(appId)) {
            GAME_ID_INDEX.put(appId, gameId);
            String revenue = obj.optString("revenueType");
            if (!revenue.isEmpty()) {
                REVENUE_INDEX.put(appId, revenue);
            }
            // 游戏中心同时给名字，这样不必再拉 ANTFARM/GOLDENBEAN 两个场景
            String name = obj.optString("name");
            if (!name.isEmpty() && !INDEX.containsKey(appId)) {
                INDEX.put(appId, name);
            }
        }
        java.util.Iterator<String> keys = obj.keys();
        while (keys.hasNext()) {
            Object v = obj.opt(keys.next());
            if (v instanceof JSONObject) {
                collectGameIds((JSONObject) v, depth + 1);
            } else if (v instanceof org.json.JSONArray) {
                org.json.JSONArray arr = (org.json.JSONArray) v;
                for (int i = 0; i < arr.length() && i < 300; i++) {
                    collectGameIds(arr.optJSONObject(i), depth + 1);
                }
            }
        }
    }

    /** 载入 gameId 索引：先读打包预置基线，再并入运行时落盘的缓存 */
    private static void loadHomeIndex() {
        try {
            String bundled = readResource(RES_GAME_IDS);
            if (bundled != null) {
                mergeHomeIndex(new JSONObject(bundled));
            }
        } catch (Throwable t) {
            Log.record("游戏中心⚠️预置索引载入失败:" + t.getMessage());
        }
        try {
            java.io.File f = gameIdsCacheFile();
            if (f != null && f.exists()) {
                JSONObject obj = new JSONObject(new String(
                        java.nio.file.Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
                mergeHomeIndex(obj);
            }
        } catch (Throwable t) {
            Log.record("游戏中心⚠️本地索引缓存读取失败:" + t.getMessage());
        }
        Log.record("游戏中心🎮gameId缓存[" + GAME_ID_INDEX.size() + "]");
    }

    private static java.io.File gameIdsCacheFile() {
        java.io.File dir = cacheDir();
        return dir == null ? null : new java.io.File(dir, "game_ids.json");
    }

    /** 并入 {@code {"games":{appId:{gameId,name,revenueType}}}} 结构的索引 */
    private static void mergeHomeIndex(JSONObject root) {
        JSONObject games = root.optJSONObject("games");
        if (games == null) {
            return;
        }
        java.util.Iterator<String> it = games.keys();
        while (it.hasNext()) {
            String appId = it.next();
            JSONObject item = games.optJSONObject(appId);
            if (item == null) {
                continue;
            }
            String gameId = item.optString("gameId");
            if (!gameId.isEmpty() && !gameId.contains(appId)) {
                GAME_ID_INDEX.put(appId, gameId);
            }
            String revenue = item.optString("revenueType");
            if (!revenue.isEmpty()) {
                REVENUE_INDEX.put(appId, revenue);
            }
            String name = item.optString("name");
            if (!name.isEmpty()) {
                INDEX.putIfAbsent(appId, name);
            }
        }
    }

    /** 可写缓存目录 */
    private static java.io.File cacheDir() {
        try {
            android.content.Context ctx = io.github.aw1y2z.sesame.hook.ApplicationHook.getContext();
            java.io.File dir = ctx != null
                    ? new java.io.File(ctx.getFilesDir(), "sesame-M")
                    : new java.io.File("/data/data/" + io.github.aw1y2z.sesame.util.ClassUtil.PACKAGE_NAME
                            + "/files/sesame-M");
            if (!dir.exists() && !dir.mkdirs()) {
                return null;
            }
            return dir;
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** 可写缓存文件：程序识别成功的映射落在这里，下次启动直接复用 */
    private static java.io.File cacheFile() {
        java.io.File dir = cacheDir();
        return dir == null ? null : new java.io.File(dir, "game_cache.json");
    }

    /** 以新的动作码复制一份映射（动作候选试成功后修正缓存用） */
    public static GameTask withAction(GameTask base, String action) {
        return new GameTask(base.title, base.appId, base.gid, action, base.channel,
                base.version, base.requestsPerEgg, base.sdk, base.protocolParameters,
                java.util.List.of(action));
    }

    /** 单次厂商动作码上报（不循环、不自动换候选）：供需要按服务端进度回读控速的场景逐次调用 */
    public static boolean reportSingleAction(GameTask game, String channel, String action) {
        if (game == null || action == null || action.isEmpty()) {
            return false;
        }
        String ch = channel != null && !channel.isEmpty() ? channel : game.getChannel();
        try {
            if ("aslk2018".equals(game.getSdk())) {
                for (int attempt = 0; attempt < 2; attempt++) {
                    game.cachedToken = game.ensureToken();
                    if (game.cachedToken == null || game.cachedToken.isEmpty()) {
                        return false;
                    }
                    if (game.executeSingleReport(game.getTitle(), 1, 1, ch, action, true)) {
                        game.triggerAslkOnline();
                        return true;
                    }
                    // 仅鉴权失败时 executeSingleReport 会清空 token，非鉴权失败不重登
                    if (game.cachedToken != null) {
                        return false;
                    }
                }
                return false;
            }
            GameVendorReporter.Result r = GameVendorReporter.reportOnce(game, ch, action, () -> true);
            return r != null && r.success;
        } catch (Throwable t) {
            Log.err(TAG, "reportSingleAction err:", t);
            return false;
        }
    }

    /** 运行时登记一个游戏，并写入可写缓存（自动识别成功后调用，下次启动直接命中） */
    public static void register(GameTask task) {
        if (task == null || task.appId == null || task.appId.isEmpty()) {
            return;
        }
        BY_APP_ID.put(task.appId, task);
        persist(task);
    }

    private static synchronized void persist(GameTask task) {
        try {
            java.io.File f = cacheFile();
            if (f == null) {
                return;
            }
            JSONObject root = f.exists()
                    ? new JSONObject(new String(java.nio.file.Files.readAllBytes(f.toPath()),
                    java.nio.charset.StandardCharsets.UTF_8))
                    : new JSONObject();
            org.json.JSONArray old = root.optJSONArray("games");
            org.json.JSONArray next = new org.json.JSONArray();
            for (int i = 0; old != null && i < old.length(); i++) {
                JSONObject o = old.optJSONObject(i);
                if (o != null && !task.appId.equals(o.optString("appId"))) {
                    next.put(o);
                }
            }
            next.put(toJson(task));
            root.put("games", next);
            try (java.io.FileOutputStream fos = new java.io.FileOutputStream(f)) {
                fos.write(root.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
            }
            Log.record("游戏映射💾已保存[" + task.getTitle() + "]#厂商=" + task.getSdk());
        } catch (Throwable t) {
            Log.record("游戏映射⚠️保存失败:" + t.getMessage());
        }
    }

    /** GameTask → JSON（与预置结构一致，便于互通） */
    private static JSONObject toJson(GameTask task) {
        JSONObject o = new JSONObject();
        try {
            o.put("title", task.title);
            o.put("appId", task.appId);
            o.put("gid", task.gid);
            o.put("action", task.action);
            o.put("channel", task.channel);
            o.put("version", task.version);
            o.put("perEgg", task.requestsPerEgg);
            o.put("sdk", task.sdk);
            if (!task.protocolParameters.isEmpty()) {
                o.put("params", new JSONObject(task.protocolParameters));
            }
            if (!task.actions.isEmpty()) {
                o.put("actions", new org.json.JSONArray(task.actions));
            }
        } catch (Throwable ignored) {
        }
        return o;
    }

    /** 统一动作上报入口：按候选动作依次上报，确认完成后把正确动作写回缓存 */
    public static boolean autoReport(GameTask game, String channel, String title) {
        return autoReport(game, channel, title, null);
    }

    /** 厂商接口返回成功不等于计入任务（只对语义匹配动作计数），必须用 verify 复查列表，未完成换下一候选 */
    public static boolean autoReport(GameTask game, String channel, String title,
                                     java.util.function.BooleanSupplier verify) {
        return autoReport(game, channel, title, verify, null, 0);
    }

    public static boolean autoReport(GameTask game, String channel, String title,
                                     java.util.function.BooleanSupplier verify,
                                     String preferredAction, int preferredCount) {
        if (game == null) {
            return false;
        }
        // 已知动作排前，候选最多 3 个，避免盲猜动作过多导致对无法代报的任务长时间空等刷请求
        java.util.List<String> candidates = new java.util.ArrayList<>(guessActions(game, title));
        if (preferredAction != null && !preferredAction.isEmpty()) {
            candidates.remove(preferredAction);
            candidates.add(0, preferredAction);
        }
        if (candidates.size() > 3) {
            candidates = new java.util.ArrayList<>(candidates.subList(0, 3));
        }
        // aslk2018 走游戏自身的 taskReport 专用接口（不在 GameVendorReporter 里）
        if ("aslk2018".equals(game.sdk)) {
            return reportAslkCandidates(game, channel, title, candidates, verify,
                    preferredAction, preferredCount);
        }
        int ci = 0;
        for (String action : candidates) {
            GameVendorReporter.Result result = GameVendorReporter.reportOnce(game, channel, action, () -> true);
            if (result != null && result.success) {
                // 次数按标题目标数与动作步长推算；服务端给定 preferredCount 时优先用于首个候选，避免不匹配候选被重复刷
                boolean usePreferredCount = preferredCount > 0
                        && (action.equals(preferredAction) || (preferredAction == null && ci == 0));
                ci++;
                int times = usePreferredCount
                        ? Math.min(Math.max(preferredCount, 1), 60) : repeatTimes(title, action);
                int done = 1;
                for (int i = 1; i < times; i++) {
                    try {
                        Thread.sleep(1200);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                    GameVendorReporter.Result again =
                            GameVendorReporter.reportOnce(game, channel, action, () -> true);
                    if (again == null || !again.success) {
                        break;
                    }
                    done++;
                }
                // 厂商 S2S 回传有延迟（实测可到 40s+），发完轮询等落账（命中即停），超时再换下一候选
                if (verify != null) {
                    boolean finished = false;
                    int polls = ci == 1 ? 10 : 4;
                    try {
                        for (int p = 0; p < polls && !finished; p++) {
                            Thread.sleep(5_000L);
                            finished = verify.getAsBoolean();
                        }
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        finished = false;
                    } catch (Throwable ignored) {
                        finished = false;
                    }
                    Log.record("游戏任务🔎[" + title + "]#动作[" + action + "]#次数[" + done
                            + "/" + times + "]#复查=" + (finished ? "已完成" : "未完成"));
                    if (!finished) {
                        continue;
                    }
                }
                if (!action.equals(game.action)) {
                    register(withAction(game, action));
                }
                Log.record("游戏任务🎮[" + title + "]已上报#动作[" + action + "]#次数[" + done
                        + "/" + times + "]");
                return true;
            }
            if (result != null && !result.message.isEmpty()) {
                Log.i("游戏任务⏭️[" + title + "#" + action + "]上报未成功：" + result.message);
            }
        }
        Log.record("游戏任务⚠️[" + title + "]动作候选全部失败");
        return false;
    }

    /** aslk2018 按候选动作走 taskReport 上报；token 复用，失败时清缓存重新登录取一次。 */
    private static boolean reportAslkCandidates(GameTask game, String channel, String title,
                                                java.util.List<String> candidates,
                                                BooleanSupplier verify,
                                                String preferredAction, int preferredCount) {
        int tried = 0;
        for (String action : candidates) {
            if (tried++ >= 6) {
                break;
            }
            game.cachedToken = game.ensureToken();
            if (game.cachedToken == null || game.cachedToken.isEmpty()) {
                Log.i("游戏任务⚠️[" + title + "]aslk 未取到 token");
                return false;
            }
            // 服务端给定目标次数时优先用于首个候选（与厂商分支一致），避免标题数字认不出时少报
            boolean usePreferredCount = preferredCount > 0
                    && (action.equals(preferredAction) || (preferredAction == null && tried == 1));
            int times = usePreferredCount
                    ? Math.min(Math.max(preferredCount, 1), 30)
                    : Math.min(repeatTimes(title, action), 30);
            int done = 0;
            boolean finished = false;
            for (int i = 1; i <= times; i++) {
                if (!game.executeSingleReport(title, i, times, channel, action, true)) {
                    break;
                }
                done++;
                if (verify != null) {
                    try {
                        // S2S 回传有延迟：间隔后再复查，且每 3 次查一次避免刷列表接口
                        Thread.sleep(i % 3 == 0 || i == times ? 1800 : 800);
                        if (i % 3 == 0 || i == times) {
                            finished = Boolean.TRUE.equals(verify.getAsBoolean());
                            if (finished) {
                                break;
                            }
                        }
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        return false;
                    } catch (Throwable ignored) {
                    }
                }
            }
            if (done == 0) {
                continue;
            }
            if (!finished) {
                game.triggerAslkOnline();
            }
            if (!finished && verify != null) {
                try {
                    for (int p = 0; p < 4 && !finished; p++) {
                        Thread.sleep(3_000L);
                        finished = Boolean.TRUE.equals(verify.getAsBoolean());
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return false;
                } catch (Throwable ignored) {
                }
            } else if (verify == null) {
                finished = done > 0;
            }
            if (finished) {
                if (!action.equals(game.action)) {
                    register(withAction(game, action));
                }
                Log.record("游戏任务🎮[" + title + "]已上报#动作[" + action + "]#次数[" + done + "]");
                return true;
            }
            Log.record("游戏任务🔎[" + title + "]#aslk动作[" + action + "]#次数[" + done + "/" + times + "]#复查=未完成");
        }
        Log.record("游戏任务⚠️[" + title + "]aslk动作未确认完成");
        return false;
    }

    /** 游戏任务统一处理结果：非游戏任务 / 列表已确认完成 / 已尝试上报但未确认完成。 */
    public enum GameReportOutcome {
        NOT_GAME,
        COMPLETED,
        ATTEMPTED
    }

    private static final java.util.regex.Pattern URL_APPID_PATTERN =
            java.util.regex.Pattern.compile("appId=(\\d+)");
    private static final java.util.regex.Pattern URL_CHANNEL_PATTERN =
            java.util.regex.Pattern.compile("(?:channel%3D|channel=)([A-Za-z0-9_]+)");
    private static final java.util.regex.Pattern URL_CHINFO_PATTERN =
            java.util.regex.Pattern.compile("(?:chInfo%3D|chInfo=)([A-Za-z0-9_]+)");

    /** 是否游戏类任务：排除交易/履约关键词标题与泛称游戏合集入口 */
    public static boolean isGameTaskTitle(String title) {
        if (title == null || title.isEmpty()) {
            return false;
        }
        if (title.matches(".*(充值|支付|付款|下单|订酒店|租赁|借款|贷款|消费|缴费|回收|快递|购票).*")) {
            return false;
        }
        String t = title.replaceFirst("^(【[^】]*】)+", "").trim();
        if (isGenericGameHubTitle(t)) {
            return false;
        }
        if (t.startsWith("去玩") || t.startsWith("玩一玩") || (t.startsWith("玩") && t.length() >= 3)) {
            return true;
        }
        return t.matches(".*(闯关\\d*|通关|通过\\d+关|通\\d+关|招募\\d+|击杀\\d+|击败\\d+|合成\\d+次|居民订单|砍树\\d*|完成\\d+个订单|过\\d+关).*");
    }

    /** 「去玩小游戏」等泛称合集入口：不是单一游戏任务，不做厂商盲试与游戏行为兜底。 */
    public static boolean isGenericGameHubTitle(String text) {
        return text == null || text.matches("(去玩)?(小)?游戏(一玩)?") || text.equals("去玩")
                || text.equals("去玩一玩") || text.equals("玩小游戏");
    }

    /** 纯浏览/签到/领取类跳转任务（不含游戏内动作计数），不进游戏上报入口。 */
    private static boolean isBrowseOnlyTitle(String title) {
        if (title == null || title.isEmpty()) {
            return false;
        }
        String t = title.replaceFirst("^(【[^】]*】|[^A-Za-z0-9\\u4e00-\\u9fa5]+)*", "");
        return t.contains("逛一逛") || t.contains("逛逛") || t.contains("浏览")
                || t.contains("看一看") || t.contains("看一眼") || t.startsWith("去逛")
                || t.startsWith("查看") || t.startsWith("去签到") || t.contains("签到领");
    }

    private static boolean hasGameActionRequirement(String text) {
        return text != null && text.matches(".*(通关|通过[0-9]+关|通[0-9]+关|过[0-9]+关|闯[0-9]+关|关主线|[0-9]+个(?:居民)?订单|完成[0-9]+个?(?:订单|任务)|合成[0-9]+次|招募[0-9]*次?|[0-9]+次招募|击杀[0-9]+|击败[0-9]+|[0-9]+只怪|升级[0-9]+级|[0-9]+级主角|通关[0-9]+次|过关[0-9]+次|胜利[0-9]+次).*");
    }

    private static boolean hasTransactionOrDonationText(String text) {
        return text != null && text.matches(".*(充值|支付|付款|下单|订酒店|租赁|借款|贷款|消费|缴费|回收|捐赠|捐蛋|月卡|攒笔钱).*");
    }

    /**
     * 纯浏览/访问即得任务：不含游戏内动作计数与交易履约，应交调用方本家普通申报，
     * 不发厂商动作码与 reportPlayBehavior（对浏览游戏页/非游戏 appId 发游玩上报无效，还会打 GameHandle 把普通申报短路掉）。
     */
    public static boolean isPureBrowseTask(String title, String hint) {
        if (title == null || title.trim().isEmpty()) {
            return false;
        }
        String t = title.replaceFirst("^(【[^】]*】)+", "").trim();
        String h = (hint == null || hint.trim().isEmpty()) ? t : hint;
        if (hasTransactionOrDonationText(t + " " + h) || hasGameActionRequirement(h)) {
            return false;
        }
        if (isBrowseOnlyTitle(t)) {
            return true;
        }
        return h.contains("访问即得") || h.contains("打开即得") || h.contains("点击立得")
                || h.contains("完成浏览即可") || (h.contains("浏览") && h.contains("即可获得"))
                || h.matches(".*去.*会场逛逛.*");
    }

    /** taskId/bizKey 含 llrw（浏览任务）标识：庄园 llrw 任务即便跳转目标带游戏 appId，本家 doFarmTask 也可完成。 */
    public static boolean isLlrwBrowseKey(String... keys) {
        for (String k : keys) {
            if (k != null && k.contains("llrw")) {
                return true;
            }
        }
        return false;
    }

    /** 拼接游戏任务提示文案：优先把标题与各描述字段（玩法要求常藏在副标题/描述里）合并。 */
    public static String buildTaskHint(String title, JSONObject... sources) {
        StringBuilder sb = new StringBuilder(title == null ? "" : title.trim());
        String[] keys = {"taskDesc", "subTitle", "desc", "taskContent", "content", "description",
                "subDesc", "subTitleText", "ruleDesc", "taskSubTitle", "subTitleDesc"};
        if (sources != null) {
            for (JSONObject src : sources) {
                if (src == null) {
                    continue;
                }
                appendHintFields(sb, src, keys);
                JSONObject disp = src.optJSONObject("taskDisplayConfig");
                if (disp != null) {
                    appendHintFields(sb, disp, keys);
                }
            }
        }
        String h = sb.toString().trim();
        return h.length() > 200 ? h.substring(0, 200) : h;
    }

    private static void appendHintFields(StringBuilder sb, JSONObject obj, String[] keys) {
        for (String k : keys) {
            String v = obj.optString(k, "").trim();
            if (!v.isEmpty() && !v.startsWith("http") && sb.indexOf(v) < 0) {
                sb.append(' ').append(v);
            }
        }
    }

    /** 从跳转链接提取游戏 appId（无则返回 null）。 */
    public static String extractGameAppId(String targetUrl) {
        if (targetUrl == null || targetUrl.isEmpty()) {
            return null;
        }
        // 部分跳转链接会把 query 整体编码（appId%3D2021...），先还原再匹配
        String decoded = targetUrl.replace("%3D", "=").replace("%3d", "=");
        java.util.regex.Matcher m = URL_APPID_PATTERN.matcher(decoded);
        return m.find() ? m.group(1) : null;
    }

    /** iep 悬浮球时长任务（如「浏览30s」）：服务端标记 taskProdPlayType=VISIT_FLOAT_BALL，区别于按关卡/次数推进的动作游戏。 */
    /** iep 悬浮球时长任务（如「浏览30s」）：区别于按关卡/次数推进的动作游戏；部分场景把 COUNT_DOWN 放在 bizInfo.taskMode 里。 */
    public static boolean isFloatBallDurationTask(JSONObject taskBaseInfo) {
        if (taskBaseInfo == null) {
            return false;
        }
        if ("VISIT_FLOAT_BALL".equals(taskBaseInfo.optString("taskProdPlayType"))) {
            return true;
        }
        Object raw = taskBaseInfo.opt("bizInfo");
        JSONObject biz = raw instanceof JSONObject ? (JSONObject) raw : null;
        if (biz == null && raw instanceof String && !((String) raw).isEmpty()) {
            try {
                biz = new JSONObject((String) raw);
            } catch (Throwable ignored) {
            }
        }
        return biz != null && ("VISIT_FLOAT_BALL".equals(biz.optString("taskProdPlayType"))
                || "COUNT_DOWN".equals(biz.optString("taskMode")));
    }

    /** 乐园倒计时游戏任务：bizInfo.actionType=COUNT_DOWN；时长在 bizInfo.timeCount（秒数不固定，勿写死 60）。 */
    public static boolean isCountDownGameTask(JSONObject bizInfo) {
        return bizInfo != null && "COUNT_DOWN".equals(bizInfo.optString("actionType"));
    }

    /**
     * 时长类游戏极速结项：不真等 timeCount 秒、不刷厂商动作码，提交本场景 finishTask 后以任务列表回读为准。
     * <p>stableKey 须跨轮稳定（多档任务带档位、勿带轮询轮次）；确认完成返回 COMPLETED，由调用方走本模块领奖分支并记分类结果日志。
     */
    public static GameReportOutcome finishDurationTaskFast(String stableKey, BooleanSupplier verify,
                                                           java.util.function.Supplier<String> finishRpc) {
        String flagKey = "DurationTaskFast::" + (stableKey == null || stableKey.isEmpty() ? "unknown" : stableKey);
        if (Boolean.TRUE.equals(Status.hasFlagToday(flagKey))) {
            return GameReportOutcome.ATTEMPTED;
        }
        try {
            String resp = finishRpc.get();
            JSONObject jo = resp == null || resp.trim().isEmpty() ? new JSONObject() : new JSONObject(resp);
            boolean respOk = jo.optBoolean("success", false) || "100000000".equals(jo.optString("code", ""));
            Log.i(TAG, "时长游戏⏱️极速结项请求已提交");
            io.github.aw1y2z.sesame.util.TimeUtil.sleep(1200L);
            boolean confirmed = verify != null ? Boolean.TRUE.equals(verify.getAsBoolean()) : respOk;
            Status.flagToday(flagKey);
            return confirmed ? GameReportOutcome.COMPLETED : GameReportOutcome.ATTEMPTED;
        } catch (Throwable t) {
            Status.flagToday(flagKey);
            Log.i(TAG, "时长游戏⏱️极速结项请求异常:" + t.getMessage());
            return GameReportOutcome.ATTEMPTED;
        }
    }

    /** 在任务列表数组中按指定字段值找 JSONObject，找不到返回 null。 */
    public static JSONObject findInArray(org.json.JSONArray arr, String field, String value) {
        for (int i = 0; arr != null && i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o != null && value != null && value.equals(o.optString(field))) {
                return o;
            }
        }
        return null;
    }

    /** 多档任务循环结果（全部取自结束时重查的列表字段，不信接口响应里的 taskStatus） */
    public static final class MultiStageResult {
        public final boolean finishedAll;
        public final int rightsTimes;
        public final int rightsLimit;
        public final boolean claimFailed;

        MultiStageResult(boolean finishedAll, int rightsTimes, int rightsLimit, boolean claimFailed) {
            this.finishedAll = finishedAll;
            this.rightsTimes = rightsTimes;
            this.rightsLimit = rightsLimit;
            this.claimFailed = claimFailed;
        }
    }

    /**
     * 多档浮球任务循环推档：TODO 调 finish 推一档 → 列表变 FINISHED 调 claim 领档 → 列表回 TODO/RECEIVED 再下一档。
     * <p>每次动作后重查列表定状态（领奖响应里的 taskStatus 常显示 RECEIVED 但实际还有下一档）；领档被拒立即停防重刷；推档连续无进展立即停。
     * itemSupplier 返回列表中该任务当前项（含 taskStatus/rightsTimes/rightsTimesLimit），为 null 表示列表已无此项。
     */
    public static MultiStageResult runMultiStageTask(java.util.function.Supplier<JSONObject> itemSupplier,
                                                     java.util.function.Supplier<String> finishRpc,
                                                     java.util.function.Supplier<Boolean> claimRpc) {
        int rights = 0, limit = 1, stagnant = 0, lastRights = -1;
        boolean claimFailed = false, lastWasClaim = false;
        try {
            for (int step = 0; step < 120; step++) {
                JSONObject item = itemSupplier.get();
                if (item == null) {
                    return new MultiStageResult(lastWasClaim || rights >= limit, rights, limit, false);
                }
                String status = item.optString("taskStatus", "");
                rights = item.optInt("rightsTimes", 0);
                limit = Math.max(item.optInt("rightsTimesLimit", 1), 1);
                if ("RECEIVED".equals(status) || (rights >= limit && !"FINISHED".equals(status))) {
                    return new MultiStageResult(true, rights, limit, false);
                }
                if ("FINISHED".equals(status)) {
                    if (!Boolean.TRUE.equals(claimRpc.get())) {
                        claimFailed = true;
                        Log.i(TAG, "多档浮球#领取当前档奖励未成功#本轮暂停剩余档位");
                        break;
                    }
                    lastWasClaim = true;
                    stagnant = 0;
                    io.github.aw1y2z.sesame.util.TimeUtil.sleep(1600L);
                    continue;
                }
                if ("TODO".equals(status) && rights < limit) {
                    if (rights == lastRights) {
                        stagnant++;
                    } else {
                        stagnant = 0;
                        lastRights = rights;
                    }
                    if (stagnant >= 2) {
                        Log.i(TAG, "多档浮球#连续推档未推进#本轮停止");
                        break;
                    }
                    lastWasClaim = false;
                    finishRpc.get();
                    io.github.aw1y2z.sesame.util.TimeUtil.sleep(2000L);
                    continue;
                }
                break;
            }
        } catch (Throwable t) {
            Log.i(TAG, "多档浮球#循环异常:" + t.getMessage());
        }
        return new MultiStageResult(false, rights, limit, claimFailed);
    }

    /**
     * 统一游戏任务上报（厂商动作 → 游戏行为兜底）：仅处理带 appId 的小游戏任务，浏览类由调用方先行处理；
     * 同一 attemptKey 当天只试一轮，防重并避免回落 doFarmTask 触发 1009 风控。
     */
    public static GameReportOutcome handleTargetUrlTask(String targetUrl, String defaultChannel,
                                                        String attemptKey, String title,
                                                        BooleanSupplier verify) {
        return handleTargetUrlTask(targetUrl, defaultChannel, attemptKey, title, title, verify);
    }

    /** taskHint 传 title + 副标题/描述（标题为通用文案时玩法要求藏在描述里） */
    public static GameReportOutcome handleTargetUrlTask(String targetUrl, String defaultChannel,
                                                        String attemptKey, String title,
                                                        String taskHint, BooleanSupplier verify) {
        return handleTargetUrlTask(targetUrl, defaultChannel, attemptKey, title, taskHint, verify, 0);
    }

    /** taskRequire 为服务端目标次数（>0 时用于首个候选，避免标题正则提不出数字时少报） */
    public static GameReportOutcome handleTargetUrlTask(String targetUrl, String defaultChannel,
                                                        String attemptKey, String title,
                                                        String taskHint, BooleanSupplier verify,
                                                        int taskRequire) {
        return handleTargetUrlTask(targetUrl, defaultChannel, attemptKey, title, taskHint, verify,
                taskRequire, null);
    }

    /** 无 taskHint/taskRequire 且带自动拉黑目标的简写形态 */
    public static GameReportOutcome handleTargetUrlTask(String targetUrl, String defaultChannel,
                                                        String attemptKey, String title,
                                                        BooleanSupplier verify, BlacklistTarget blacklistTarget) {
        return handleTargetUrlTask(targetUrl, defaultChannel, attemptKey, title, title, verify,
                0, blacklistTarget);
    }

    /** blacklistTarget 非空时，服务端计数类游戏后台推不动且列表复核仍未完成，交该模块自动拉黑 */
    public static GameReportOutcome handleTargetUrlTask(String targetUrl, String defaultChannel,
                                                        String attemptKey, String title,
                                                        String taskHint, BooleanSupplier verify,
                                                        int taskRequire, BlacklistTarget blacklistTarget) {
        String appId = extractGameAppId(targetUrl);
        String cleanTitle = title == null ? "" : title.replaceFirst("^(【[^】]*】)+", "").trim();
        String hint = taskHint == null || taskHint.isEmpty() ? title : taskHint;
        if (isPureBrowseTask(cleanTitle, hint)) {
            return GameReportOutcome.NOT_GAME;
        }
        if (appId == null || appId.length() < 12 || isGenericGameHubTitle(cleanTitle)) {
            return GameReportOutcome.NOT_GAME;
        }
        boolean browseOnly = isBrowseOnlyTitle(title);
        if (browseOnly) {
            // 浏览文案不含明确游戏玩法要求时，即便目标带游戏 appId 也交本家普通流程
            if (!hasGameActionRequirement(hint) && !isGameTaskTitle(cleanTitle)) {
                return GameReportOutcome.NOT_GAME;
            }
        } else if (matchAppId(appId) == null && !isGameTaskTitle(cleanTitle) && !hasGameActionRequirement(hint)) {
            // 非游戏库 appId 且标题与玩法均非游戏（活动页/会场页）：不猜厂商 gid、不报游玩行为，交本家普通申报
            return GameReportOutcome.NOT_GAME;
        }
        String dayFlag = "GameHandle::" + (attemptKey == null || attemptKey.isEmpty() ? appId : attemptKey);
        boolean triedToday = Boolean.TRUE.equals(Status.hasFlagToday(dayFlag));
        String channel = defaultChannel == null ? "" : defaultChannel;
        java.util.regex.Matcher cm = URL_CHANNEL_PATTERN.matcher(targetUrl);
        if (cm.find() && !cm.group(1).isEmpty()) {
            channel = cm.group(1);
        }
        String chInfo = "";
        java.util.regex.Matcher chm = URL_CHINFO_PATTERN.matcher(targetUrl);
        if (chm.find()) {
            chInfo = chm.group(1);
        }
        // 已核实服务端按真实游玩计数的游戏：跳过盲试登录与动作码矩阵，行为兜底每天一次，列表仍未完成即交自动拉黑
        if (!browseOnly && SERVER_COUNTED_APPS.contains(appId) && !isDurationHint(title, hint)) {
            boolean confirmed = false;
            if (verify != null) {
                try {
                    if (!triedToday) {
                        GameEventReporter.reportPlayBehavior(appId, channel, chInfo);
                        Thread.sleep(3_000);
                    }
                    confirmed = Boolean.TRUE.equals(verify.getAsBoolean());
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } catch (Throwable ignored) {
                }
            } else if (!triedToday) {
                GameEventReporter.reportPlayBehavior(appId, channel, chInfo);
            }
            Status.flagToday(dayFlag);
            if (confirmed) {
                Log.i("游戏任务📣游戏行为兜底后列表已确认完成[" + title + "]");
                return GameReportOutcome.COMPLETED;
            }
            if (blacklistTarget != null && verify != null) {
                MessageUtil.autoBlackListGameTask(blacklistTarget.listField, blacklistTarget.blackKey);
            }
            return GameReportOutcome.ATTEMPTED;
        }
        if (triedToday) {
            return GameReportOutcome.ATTEMPTED;
        }
        if (!browseOnly) {
            String[] outerSpec = extractOuterTaskSpec(targetUrl, appId);
            String preferredAction = outerSpec != null ? outerSpec[0] : null;
            int preferredCount = outerSpec != null ? Integer.parseInt(outerSpec[1])
                    : (taskRequire > 0 ? Math.min(taskRequire, 60) : 0);
            GameTask game = resolveAny(appId, channel, preferredAction, hint);
            // 厂商上报渠道取启动 query.channel（即 channel 变量）
            if (game != null && autoReport(game, channel, hint, verify, preferredAction, preferredCount)) {
                Status.flagToday(dayFlag);
                return GameReportOutcome.COMPLETED;
            }
        }
        // 厂商无动作接口或上报未推进时：走通用游戏行为上报兜底（场景标识用调用方传入的本家场景，非跳转渠道码）
        // 游戏中心 CPS 的 SCENE_ID 取启动 query.channel（即 channel 变量），CH_INFO/时长来源取 chInfo
        GameEventReporter.reportPlayBehavior(appId, channel, chInfo);
        if (verify != null) {
            try {
                Thread.sleep(3_000);
                if (Boolean.TRUE.equals(verify.getAsBoolean())) {
                    Status.flagToday(dayFlag);
                    Log.i("游戏任务📣游戏行为兜底后列表已确认完成[" + title + "]");
                    return GameReportOutcome.COMPLETED;
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (Throwable ignored) {
            }
        }
        // 每天最多试一轮：未确认也打当日标记防止后续轮次重复慢刷；跨天自动失效再试
        Status.flagToday(dayFlag);
        return GameReportOutcome.ATTEMPTED;
    }

    /** 仅识别明确的时长/浮球玩法文案，避免时长任务误入服务端计数分支 */
    private static boolean isDurationHint(String title, String hint) {
        String text = (title == null ? "" : title) + " " + (hint == null ? "" : hint);
        return text.contains("COUNT_DOWN") || text.contains("isStrollTask") || text.contains("FLOATBALL")
                || java.util.regex.Pattern.compile("玩\\s*\\d+\\s*秒").matcher(text).find();
    }

    /** outer_multi_type_task 链接 originalMap.taskId 格式为 <appId>__<动作码>__<目标次数>，给出精确动作与次数 */
    private static String[] extractOuterTaskSpec(String targetUrl, String appId) {
        if (targetUrl == null || appId == null || appId.isEmpty() || !targetUrl.contains("outer_multi_type_task")) {
            return null;
        }
        String text = targetUrl;
        for (int i = 0; i < 3; i++) {
            try {
                text = java.net.URLDecoder.decode(text, "UTF-8");
            } catch (Throwable ignored) {
                break;
            }
        }
        try {
            java.util.regex.Matcher m = java.util.regex.Pattern
                    .compile(java.util.regex.Pattern.quote(appId) + "__([A-Za-z0-9_]+)__(\\d+)")
                    .matcher(text);
            if (m.find()) {
                int cnt = Integer.parseInt(m.group(2));
                if (cnt > 0) {
                    return new String[]{m.group(1), String.valueOf(Math.min(cnt, 60))};
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    /** 上报次数 = 标题目标数 ÷ 动作 _every_N 步长（上限 60，防无关大数字刷请求） */
    private static int repeatTimes(String title, String action) {
        try {
            int target = 1;
            String text = title == null ? "" : title
                    .replaceAll("\\d+\\s*(?:克|g|G|元|次机会|分钟|秒)", " ");
            java.util.regex.Matcher tm = java.util.regex.Pattern
                    .compile("(\\d+)\\s*(?:个居民订单|居民订单|个订单|订单|个|只|关|次|单|笔|级|条|辆)(?!机会)").matcher(text);
            if (tm.find()) {
                target = Integer.parseInt(tm.group(1));
            }
            int step = 1;
            java.util.regex.Matcher sm = java.util.regex.Pattern
                    .compile("_every_(\\d+)").matcher(action == null ? "" : action);
            if (sm.find()) {
                step = Math.max(1, Integer.parseInt(sm.group(1)));
            }
            int times = (target + step - 1) / step;
            return Math.min(Math.max(times, 1), 60);
        } catch (Throwable ignored) {
            return 1;
        }
    }

    /** 统一识别入口：内置/预置缓存 → 标题推 gid → 动作推 gid → 盲试厂商；未识别返回 null */
    public static GameTask resolveAny(String appId, String channel, String action, String title) {
        // 支付宝自有功能的 appId 很短（20000067 故宫日历 / 66666674 蚂蚁庄园 / 68687599 芭芭农场），
        // 它们不是厂商游戏，按游戏协议识别必然失败，直接跳过（否则会刷一堆无效请求）
        if (appId == null || appId.length() < 12) {
            return null;
        }
        GameTask known = matchAppId(appId);
        if (known != null) {
            return known;
        }
        GameTask byTitle = resolveFromTitle(appId, channel, title);
        if (byTitle != null) {
            return byTitle;
        }
        if (action != null && !action.isEmpty()) {
            GameTask byAction = tryDeriveGid(appId, channel, action, title,
                    AuthCodeHelper.getAuthCode(appId));
            if (byAction != null) {
                return byAction;
            }
        }
        return resolveOrDiscover(appId, channel, action, title, null);
    }

    /** aslk2018 的 gid 通常为 "zfb_" + 游戏名拼音首字母（少数多一个尾字母），推导候选逐个试登录，无需动作码与 per-game 参数 */
    public static GameTask resolveFromTitle(String appId, String channel, String title) {
        if (appId == null || appId.isEmpty() || title == null || title.isEmpty()) {
            return null;
        }
        GameTask known = matchAppId(appId);
        if (known != null) {
            return known;
        }
        // 缩写来源优先级：游戏中心 gameId（最准，gid 就是 zfb_+gameId）
        //   → 官方游戏名拼音 → 标题剥前缀拼音
        String abbr;
        String gameId = GAME_ID_INDEX.get(appId);
        if (gameId != null && !gameId.isEmpty()) {
            abbr = gameId.toLowerCase();
        } else {
            String indexed = INDEX.get(appId);
            String name = indexed != null && !indexed.isEmpty()
                    ? indexed
                    : extractGameNameFromTitle(title);
            abbr = HanziToPinyin.initials(name);
        }
        if (abbr.isEmpty()) {
            return null;
        }
        // 授权码未取回时不能发探测，也不能落「缺参数」当日标记，否则当日不再重试
        String authCode = AuthCodeHelper.getAuthCode(appId);
        if (authCode == null) {
            Log.record("游戏任务⏳[" + title + "]等待授权码");
            return null;
        }
        String flag = "GameTitle::" + appId;
        if (Boolean.TRUE.equals(Status.hasFlagToday(flag))) {
            return null;
        }
        java.util.List<String> gids = new java.util.ArrayList<>();
        gids.add("zfb_" + abbr);
        gids.add("zfb_" + abbr + abbr.charAt(abbr.length() - 1));
        for (String gid : gids) {
            String openId = GameVendorReporter.probeAslkLogin(appId, authCode, gid);
            if (openId == null) {
                continue;
            }
            String action = guessAction(abbr, title);
            GameTask task = new GameTask(title, appId, gid, action,
                    channel == null ? "" : channel, "", 1, "aslk2018", null,
                    guessActions(abbr, title));
            register(task);
            Log.record("游戏任务🧬标题推导[" + title + "]#gid=" + gid + "#openid=" + openId);
            return task;
        }
        // aslk2018 不匹配（4005）：继续试其余「登录不需要 per-game 参数」的厂商。
        // gameId 只能推出 aslk2018 风格的 gid，推不出厂商归属，所以必须逐家试。
        String revenue = REVENUE_INDEX.get(appId);
        for (String vendor : new String[]{"hnycgames", "cpchxapi", "dianli100", "dianwanshidai", "tanwan"}) {
            if (!probeBlindVendor(vendor, appId, channel, abbr, authCode)) {
                continue;
            }
            String action = guessAction(abbr, title);
            GameTask task = new GameTask(title, appId, "", action,
                    channel == null ? "" : channel, "", 1, vendor, null,
                    guessActions(abbr, title));
            register(task);
            Log.record("游戏任务🧬厂商识别[" + title + "]#厂商=" + vendor + "#abbr=" + abbr
                    + (revenue == null ? "" : "#变现=" + revenue));
            return task;
        }
        // 5 家可盲试的都不匹配：记进「缺参数清单」，人工补一次即可永久复用
        recordMissing(appId, title, revenue, abbr);
        Status.flagToday(flag);
        return null;
    }

    /** 从任务标题提取游戏名：优先「玩X通过/通关...」中的 X，否则去掉前缀与关卡/任务描述。 */
    private static String extractGameNameFromTitle(String title) {
        if (title == null || title.isEmpty()) {
            return "";
        }
        String t = title.trim();
        java.util.regex.Matcher m = GAME_NAME_PATTERN.matcher(t);
        if (m.find()) {
            return m.group(1).trim();
        }
        String s = t.replaceAll("^去?玩", "")
                .replaceAll("(?:通过|通关|完成|击杀|消灭|升级|招募|闯|主线|即可|得).*$", "").trim();
        return s.isEmpty() ? t : s;
    }

    /** 记录未识别游戏供人工补 per-game 参数（reportHost/path/bgid 等只在游戏加密请求内，模块现有通道取不到） */
    private static synchronized void recordMissing(String appId, String title,
                                                   String revenue, String abbr) {
        try {
            java.io.File dir = cacheDir();
            if (dir == null) {
                return;
            }
            java.io.File f = new java.io.File(dir, "missing_params.json");
            JSONObject root = f.exists()
                    ? new JSONObject(new String(java.nio.file.Files.readAllBytes(f.toPath()),
                    StandardCharsets.UTF_8))
                    : new JSONObject();
            if (root.has(appId)) {
                return;
            }
            JSONObject item = new JSONObject();
            item.put("appId", appId);
            item.put("title", title == null ? "" : title);
            item.put("abbr", abbr == null ? "" : abbr);
            if (revenue != null) {
                item.put("revenueType", revenue);
            }
            item.put("ts", System.currentTimeMillis());
            root.put(appId, item);
            try (java.io.FileOutputStream fos = new java.io.FileOutputStream(f)) {
                fos.write(root.toString().getBytes(StandardCharsets.UTF_8));
            }
            Log.record("缺参数清单📝[" + title + "]#appId=" + appId
                    + (revenue == null ? "" : "#变现=" + revenue) + "#待人工补 sdk/params");
        } catch (Throwable t) {
            Log.record("缺参数清单⚠️记录失败:" + t.getMessage());
        }
    }

    /** 金豆 taskId 尾段带游戏缩写（如 LMCT→lmct），用它推 gid 试登录；动作码按标题关键词拼 */
    public static GameTask resolveFromAbbr(String appId, String channel, String abbr, String title) {
        if (appId == null || appId.isEmpty() || abbr == null || abbr.isEmpty()) {
            return null;
        }
        GameTask known = matchAppId(appId);
        if (known != null) {
            return known;
        }
        // 授权码要等容器进程取回：没有就不落标记，下轮继续
        String authCode = AuthCodeHelper.getAuthCode(appId);
        if (authCode == null) {
            Log.record("游戏任务⏳[" + (title == null ? appId : title) + "]等待授权码");
            return null;
        }
        String flag = "GameAbbr::" + appId;
        if (Boolean.TRUE.equals(Status.hasFlagToday(flag))) {
            return null;
        }
        // 注意：标记只在「所有厂商都试过且都不匹配」时才落（见方法末尾），
        // 否则当天第一次猜错动作后就再也不会重试。
        // 炼金类 taskId 尾段是拼音全拼（dageluosi），需要转成首字母（dgls）；
        // 农场类本身就是缩写（LMCT），含数字的（SC33T）也直接用
        String lower = abbr.toLowerCase();
        if (lower.length() > 6 && lower.chars().allMatch(c -> c >= 'a' && c <= 'z')) {
            lower = toPinyinInitials(lower);
        }
        java.util.List<String> candidates = new java.util.ArrayList<>();
        candidates.add("zfb_" + lower);
        char last = lower.charAt(lower.length() - 1);
        candidates.add("zfb_" + lower + last);
        for (String gid : candidates) {
            String openId = GameVendorReporter.probeAslkLogin(appId, authCode, gid);
            if (openId == null) {
                continue;
            }
            String action = guessAction(lower, title);
            GameTask task = new GameTask(title == null || title.isEmpty() ? appId : title,
                    appId, gid, action, channel == null ? "" : channel, "", 1,
                    "aslk2018", null, guessActions(lower, title));
            register(task);
            Log.record("游戏任务🧬厂商识别[" + (title == null ? appId : title) + "]#gid=" + gid
                    + "#openid=" + openId + "#action=" + action);
            return task;
        }
        // 登录不需要 per-game 参数的厂商逐个盲试；命中即登记复用
        String displayTitle = title == null || title.isEmpty() ? appId : title;
        for (String vendor : new String[]{"hnycgames", "cpchxapi", "dianli100", "dianwanshidai", "tanwan"}) {
            if (!probeBlindVendor(vendor, appId, channel, lower, authCode)) {
                continue;
            }
            String action = guessAction(lower, title);
            GameTask task = new GameTask(displayTitle, appId, "", action,
                    channel == null ? "" : channel, "", 1, vendor, null, guessActions(lower, title));
            register(task);
            Log.record("游戏任务🧬厂商识别[" + displayTitle + "]#厂商=" + vendor + "#abbr=" + lower);
            return task;
        }
        // 所有可盲试厂商都不匹配：落当日标记，避免同一天反复请求
        Status.flagToday(flag);
        return null;
    }

    /** 拼音全拼转首字母（如 dageluosi → dgls）：按声母表匹配后吃掉对应韵母 */
    private static String toPinyinInitials(String pinyin) {
        String lower = pinyin.toLowerCase();
        // 长声母/长韵母都排在前面，保证最长匹配
        String[] initials = {"zh", "ch", "sh", "b", "p", "m", "f", "d", "t", "n", "l",
                "g", "k", "h", "j", "q", "x", "r", "z", "c", "s", "y", "w"};
        String[] finals = {"iang", "iong", "uang", "ueng", "ang", "eng", "ing", "ong",
                "ian", "iao", "uai", "uan", "ai", "ei", "ui", "ao", "ou", "iu", "ie", "ve",
                "er", "an", "en", "in", "un", "vn", "ia", "ua", "uo", "a", "o", "e", "i",
                "u", "v"};
        StringBuilder sb = new StringBuilder();
        int i = 0;
        while (i < lower.length()) {
            char c = lower.charAt(i);
            if (c < 'a' || c > 'z') {
                i++;
                continue;
            }
            String matched = null;
            for (String ini : initials) {
                if (lower.startsWith(ini, i)) {
                    matched = ini;
                    break;
                }
            }
            if (matched != null) {
                sb.append(matched.charAt(0));
                i += matched.length();
            } else {
                // 零声母音节（a/o/e 开头），首字母即自身
                sb.append(c);
                i++;
            }
            // 吃掉韵母：必须整体匹配，否则 an/ang 里的 n/ng 会被误当成声母
            for (String fin : finals) {
                if (lower.startsWith(fin, i)) {
                    i += fin.length();
                    break;
                }
            }
        }
        return sb.toString();
    }

    /** 动作码候选：按标题关键词组合优先，再补常见动作词组合 */
    public static java.util.List<String> guessActions(String abbr, String title) {
        java.util.List<String> list = new java.util.ArrayList<>();
        String name = title == null ? "" : title;
        String[][] rules = {
                // 订单类对应 gukedan（顾客单），不是 order，两个都试
                {"订单", "gukedan"}, {"订单", "order"}, {"合成", "hecheng"}, {"消除", "xiaochu"},
                {"招募", "recruit"}, {"击杀", "kill"}, {"消灭", "kill"}, {"开车", "kaiche"},
                {"种植", "plant"}, {"日常", "richang"}, {"居民", "richang"}, {"闯", "level"},
                {"通过", "level"}, {"关", "level"}, {"登录", "login"}, {"宝箱", "baoxiang"},
                {"签到", "qiandao"}, {"杀", "kill"}, {"招募", "zhaomu"}, {"订单", "dingdan"},
        };
        for (String[] rule : rules) {
            if (!name.contains(rule[0])) {
                continue;
            }
            for (String tail : new String[]{"_every_1", "_every_5", "_every_10"}) {
                String action = abbr + "_game_" + rule[1] + tail;
                if (!list.contains(action)) {
                    list.add(action);
                }
            }
        }
        // 兜底：按常见动作词补充候选
        for (String base : new String[]{"pass", "xiaochu", "hecheng", "kaiche", "merge",
                "win", "match", "level", "richang", "jineng", "gukedan", "dingdan"}) {
            for (String tail : new String[]{"_every_1", "_every_5", "_every_10"}) {
                String action = abbr + "_game_" + base + tail;
                if (!list.contains(action)) {
                    list.add(action);
                }
            }
        }
        return list;
    }

    /** 标题对应的首选动作码：取候选列表首项（关键词优先、兜底 pass）。 */
    private static String guessAction(String abbr, String title) {
        java.util.List<String> candidates = guessActions(abbr, title);
        return candidates.isEmpty() ? abbr + "_game_pass_every_1" : candidates.get(0);
    }

    /** 已知 actions 按标题关键词排前，候选过少时补猜动作组合 */
    public static java.util.List<String> guessActions(GameTask game, String title) {
        java.util.List<String> all = game.getActions() != null
                ? game.getActions() : java.util.Collections.<String>emptyList();
        if (all.isEmpty()) {
            java.util.List<String> ordered = new java.util.ArrayList<>();
            String single = game.getAction();
            if (single != null && !single.isEmpty()) {
                ordered.add(single);
            }
            String abbr = guessAbbr(game, title);
            if (!abbr.isEmpty()) {
                for (String extra : guessActions(abbr, title)) {
                    if (!ordered.contains(extra)) {
                        ordered.add(extra);
                    }
                }
            }
            return ordered;
        }
        java.util.List<String> ordered = new java.util.ArrayList<>();
        String name = title == null ? "" : title;
        String[][] rules = {{"订单", "order", "dingdan"}, {"合成", "hecheng", "merge"},
                {"消除", "xiaochu"}, {"招募", "recruit", "zhaomu"}, {"击杀", "kill", "jisha"},
                {"开车", "kaiche"}, {"闯", "level", "pass", "guoguan"},
                {"通过", "level", "pass", "guoguan"}, {"日常", "richang"}};
        for (String[] rule : rules) {
            if (!name.contains(rule[0])) {
                continue;
            }
            for (String action : all) {
                for (int r = 1; r < rule.length; r++) {
                    if (action.contains(rule[r]) && !ordered.contains(action)) {
                        ordered.add(action);
                    }
                }
            }
        }
        for (String action : all) {
            if (!ordered.contains(action)) {
                ordered.add(action);
            }
        }
        // 已核实默认动作优先于关键词排序，避免「居民订单」之类被副关键词拐去日常/合成动作
        String mainAction = game.getAction();
        if (mainAction != null && !mainAction.isEmpty() && ordered.remove(mainAction)) {
            ordered.add(0, mainAction);
        }
        if (ordered.size() < 3) {
            String abbr = guessAbbr(game, title);
            if (!abbr.isEmpty()) {
                for (String extra : guessActions(abbr, title)) {
                    if (!ordered.contains(extra)) {
                        ordered.add(extra);
                    }
                }
            }
        }
        return ordered;
    }

    private static String guessAbbr(GameTask game, String title) {
        String base = game.getAction();
        if ((base == null || base.isEmpty()) && game.getActions() != null && !game.getActions().isEmpty()) {
            base = game.getActions().get(0);
        }
        int cut = base == null ? -1 : base.indexOf("_game_");
        if (cut > 0) {
            return base.substring(0, cut);
        }
        if (game.getGid() != null && game.getGid().startsWith("zfb_") && game.getGid().length() > 4) {
            return game.getGid().substring(4);
        }
        String indexed = GAME_ID_INDEX.get(game.getAppId());
        if (indexed != null && !indexed.isEmpty() && !indexed.contains(game.getAppId())) {
            return indexed.toLowerCase();
        }
        String src = title == null || title.isEmpty() ? game.getTitle() : title;
        java.util.regex.Matcher gm = java.util.regex.Pattern
                .compile("玩([^，。]{2,10}?)(?:通过|通关|完成|击杀|消灭|升级|招募|闯|主线|即可|得)")
                .matcher(src);
        if (gm.find()) {
            return HanziToPinyin.initials(gm.group(1));
        }
        String clean = game.getTitle() == null ? "" : game.getTitle()
                .replaceFirst("^(【[^】]*】)*", "").replaceFirst("^去?玩", "").replaceAll("[^\\u4e00-\\u9fa5]", "");
        return clean.isEmpty() ? "" : HanziToPinyin.initials(clean);
    }

    private static boolean probeBlindVendor(String vendor, String appId, String channel,
                                            String abbr, String authCode) {
        switch (vendor) {
            case "hnycgames":
                return GameVendorReporter.probeHnycLogin(appId, authCode,
                        channel == null ? "" : channel, abbr) != null;
            case "cpchxapi":
                return GameVendorReporter.probeCpchxLogin(appId, authCode);
            case "dianli100":
                return GameVendorReporter.probeDianli100Login(appId, authCode);
            case "tanwan":
                return GameVendorReporter.probeTanwanLogin(appId, authCode) != null;
            case "dianwanshidai":
                return GameVendorReporter.probeDianwanshidaiLogin(appId, authCode);
            default:
                return false;
        }
    }

    /** 按 action 首段推 gid（zfb_+前缀，少数带尾字母）并试登录 */
    private static GameTask tryDeriveGid(String appId, String channel, String action,
                                         String title, String authCode) {
        try {
            if (authCode == null || authCode.isEmpty()) {
                return null;
            }
            String first = action.split("_")[0];
            if (first.isEmpty()) {
                return null;
            }
            java.util.List<String> candidates = new java.util.ArrayList<>();
            candidates.add("zfb_" + first);
            char last = first.charAt(first.length() - 1);
            candidates.add("zfb_" + first + last);
            for (String gid : candidates) {
                String openId = GameVendorReporter.probeAslkLogin(appId, authCode, gid);
                if (openId != null) {
                    GameTask task = new GameTask(title == null || title.isEmpty() ? appId : title,
                            appId, gid, action, channel == null ? "" : channel, "", 1,
                            "aslk2018", null, guessActions(first, title));
                    register(task);
                    Log.record("游戏任务🧬gid推导[" + (title == null ? appId : title)
                            + "]#gid=" + gid + "#openid=" + openId);
                    return task;
                }
            }
        } catch (Throwable t) {
            Log.err(TAG, "tryDeriveGid err:", t);
        }
        return null;
    }

    /** 已收录直接返回；未收录且已知动作码时按首段推 gid 尝试，未识别同一 appId 每天只记一次 */
    public static GameTask resolveOrDiscover(String appId, String channel, String action,
                                             String title, String version) {
        GameTask known = matchAppId(appId);
        if (known != null) {
            return known;
        }
        if (appId == null || appId.isEmpty()) {
            return null;
        }
        try {
            // 有动作码时，先试「从 action 推导 gid」直接登录（aslk2018 类，zfb_lgc 可成功）
            if (action != null && !action.isEmpty()) {
                String authCode = AuthCodeHelper.getAuthCode(appId);
                if (authCode == null) {
                    // 授权码要等容器进程取回，本轮先跳过、不落标记，下轮继续
                    Log.record("游戏任务⏳[" + (title == null ? appId : title) + "]等待授权码");
                    return null;
                }
                GameTask derived = tryDeriveGid(appId, channel, action, title, authCode);
                if (derived != null) {
                    return derived;
                }
            }
            // 厂商未识别且动作码推导登录未命中，记为未识别（每天一条，避免刷屏）
            String flag = "GameDiscover::" + appId;
            if (Boolean.TRUE.equals(Status.hasFlagToday(flag))) {
                return null;
            }
            Status.flagToday(flag);
            Log.record("游戏任务🔍未识别厂商[" + (title == null ? appId : title) + "]#appId=" + appId
                    + (action == null || action.isEmpty() ? "#链接未带动作码" : "#动作码推导登录未命中:" + action));
            return null;
        } catch (Throwable t) {
            Log.err(TAG, "resolveOrDiscover err:", t);
            return null;
        }
    }


    private final String title;
    private final String appId;
    private final String gid;
    private final String action;
    private final String channel;
    private final String version;
    private final int requestsPerEgg; // 完成1个🥚要多少次 为了防止网络崩溃 多加1次
    /** 厂商上报协议标识，见 {@link GameVendorReporter}；默认 aslk2018 */
    private final String sdk;
    /** 厂商协议参数（appKey/gameId/reportHost 等），按厂家不同 */
    private final java.util.Map<String, String> protocolParameters;
    /** 可上报的动作码列表；为空时用 {@link #action} */
    private final java.util.List<String> actions;
    private volatile String cachedToken; // 缓存登录Token
    /** Token 所属账号：切号后缓存失效，避免第二个账号复用第一个账号的 Token */
    private volatile String cachedTokenUid;
    /** 上次登录成功的时刻：窗口内复用 Token，避免同一游戏每轮/每次上报都重新登录 */
    private volatile long cachedTokenAt;

    /** 外网游戏服超时：读超时略长于连接超时以容忍弱网首包，避免卡死主任务线程 */
    private static final int CONNECT_TIMEOUT_MS = 5_000;
    private static final int READ_TIMEOUT_MS = 8_000;
    /** Token 复用窗口（5 分钟）：窗口内免重复登录，缩短窗口以便 Token 真失效时经上报失败清缓存快速自愈 */
    private static final long TOKEN_REUSE_MS = 5 * 60 * 1000L;

    /**
     * 根据小程序 appId 匹配游戏任务（金豆乐园游戏权益上报使用）
     */
    public static GameTask matchAppId(String appId) {
        if (appId == null || appId.isEmpty()) {
            return null;
        }
        return BY_APP_ID.get(appId);
    }

    /** 游戏中心索引中是否已有该 appId 的名称或 gameId（有才值得按标题/盲试厂商识别） */
    public static boolean hasIndexedGame(String appId) {
        if (appId == null || appId.isEmpty()) {
            return false;
        }
        return INDEX.containsKey(appId) || GAME_ID_INDEX.containsKey(appId);
    }

    /** 游戏中心索引里的游戏名，缺失返回空串 */
    public static String indexedName(String appId) {
        String name = appId == null ? null : INDEX.get(appId);
        return name == null ? "" : name;
    }

    /** 按任务标题匹配已收录游戏（取标题中出现的最长游戏名，避免短名误配）。 */
    public static GameTask matchByTitle(String title) {        if (title == null || title.isEmpty()) {
            return null;
        }
        GameTask best = null;
        int bestLen = 0;
        for (GameTask g : BY_APP_ID.values()) {
            String name = g.title;
            if (name == null || name.isEmpty() || !title.contains(name)) {
                continue;
            }
            if (name.length() > bestLen) {
                best = g;
                bestLen = name.length();
            }
        }
        return best;
    }

    public String getAppId() {
        return appId;
    }

    public String getTitle() {
        return title;
    }

    /**
     * 枚举构造方法
     */
    private GameTask(String title, String appId, String gid, String action, String channel, String version, int requestsPerEgg) {
        this(title, appId, gid, action, channel, version, requestsPerEgg, "aslk2018", null, null);
    }

    /** 厂商协议构造方法（sdk 空时默认 aslk2018） */
    private GameTask(String title, String appId, String gid, String action, String channel, String version,
                     int requestsPerEgg, String sdk, java.util.Map<String, String> protocolParameters,
                     java.util.List<String> actions) {
        this.title = title;
        this.appId = appId;
        this.gid = gid;
        this.action = action;
        this.channel = channel;
        this.version = version;
        this.requestsPerEgg = requestsPerEgg;
        this.sdk = sdk == null || sdk.isEmpty() ? "aslk2018" : sdk;
        this.protocolParameters = protocolParameters == null
                ? java.util.Collections.emptyMap() : protocolParameters;
        this.actions = actions == null ? java.util.Collections.emptyList() : actions;
    }

    /** 构建不可变参数表，供枚举常量声明使用 */
    static java.util.Map<String, String> map(String... kv) {
        java.util.Map<String, String> m = new java.util.LinkedHashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) {
            m.put(kv[i], kv[i + 1]);
        }
        return java.util.Collections.unmodifiableMap(m);
    }

    public String getSdk() {
        return sdk;
    }

    public java.util.Map<String, String> getProtocolParameters() {
        return protocolParameters;
    }

    public java.util.List<String> getActions() {
        return actions;
    }

    public String getVersion() {
        return version;
    }

    public String getGid() {
        return gid;
    }

    public String getAction() {
        return action;
    }

    public String getChannel() {
        return channel;
    }

    /** 按 appId 反查（厂商上报器解析参数用） */
    public static GameTask fromAppId(String appId) {
        return matchAppId(appId);
    }

    /**
     * 第一步：登录获取 Token 并缓存
     */
    private String login() {
        String authCode = AuthCodeHelper.getAuthCode(appId);
        String token = postAslkLogin(authCode);
        if (token != null && !token.isEmpty()) {
            this.cachedToken = token;
            this.cachedTokenUid = UserIdMap.getCurrentUid();
            this.cachedTokenAt = System.currentTimeMillis();
            // 登录是过程信息（每个游戏各自登录一次），进运行日志，不占「其他记录」
            Log.record("登录成功✅Token已获取[" + title + "]");
            return token;
        }
        return null;
    }

    /** aslk2018 登录请求：除换 token 外，玩家上线也会让厂商把已记账动作回传支付宝 */
    private String postAslkLogin(String authCode) {
        try {
            String mark = AlipayMiniMarkHelper.getAlipayMiniMark(appId, version);
            String reqId = System.currentTimeMillis() + "_" + new Random().nextInt(350) + 1;

            JSONObject bodyJson = new JSONObject();
            bodyJson.put("v", version);
            // 登录凭据是下方 header 的 alipayMiniMark，游戏服不校验 body 内 code
            bodyJson.put("code", authCode == null ? "" : authCode);
            bodyJson.put("pf", "zfb");
            bodyJson.put("reqId", reqId);
            bodyJson.put("gid", gid);
            bodyJson.put("version", version);
            String body = bodyJson.toString();


            // 建立HTTP连接
            URL url = new URL("https://gamesapi2.aslk2018.com/v2/game/login");
            HttpURLConnection conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("POST");
            // 防止外部游戏服连接挂起导致当前线程无限阻塞（主任务线程会因此冻结，只能重启恢复）
            conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
            conn.setReadTimeout(READ_TIMEOUT_MS);
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/json");
            conn.setRequestProperty("alipayMiniMark", mark);
            conn.setRequestProperty("User-Agent", getDynamicUA());
            conn.setRequestProperty("x-release-type", "ONLINE");

            // 写入请求体
            try (OutputStreamWriter writer = new OutputStreamWriter(conn.getOutputStream(), StandardCharsets.UTF_8)) {
                writer.write(body);
            }

            // 处理响应（包含错误流）
            int respCode = conn.getResponseCode();
            StringBuilder responseText = new StringBuilder();
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                    respCode >= 200 && respCode <= 299 ? conn.getInputStream() : conn.getErrorStream(),
                    StandardCharsets.UTF_8
            ))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    responseText.append(line);
                }
            } finally {
                // HttpURLConnection 没有 close()，异常路径也必须 disconnect 才能释放连接
                conn.disconnect();
            }


            // 解析响应JSON
            JSONObject resJson = new JSONObject(responseText.toString());
            if (resJson.optInt("code") == 1) {
                JSONObject data = resJson.optJSONObject("data");
                if (data != null) {
                    return data.optString("token");
                }
            } else {
                Log.error("登录接口⚠️报错(Code" + respCode + "):" + responseText);
            }
        } catch (Exception e) {
            Log.error("登录过程🚨抛出异常:" + e.getMessage());
        }
        return null;
    }

    /** 动作上报后补发一次上线请求，触发厂商同步已记账的动作进度到支付宝 */
    private void triggerAslkOnline() {
        try {
            String token = postAslkLogin(AuthCodeHelper.getAuthCode(appId));
            if (token != null && !token.isEmpty()) {
                Log.i("游戏上线🔄[" + title + "]");
            }
        } catch (Throwable ignored) {
        }
    }

    /** 窗口内复用 Token，避免同一轮多次上报反复登录；Token 只对登录时的账号有效 */
    private String ensureToken() {
        String uid = UserIdMap.getCurrentUid();
        if (cachedToken != null && !cachedToken.isEmpty()
                && uid != null && !uid.isEmpty() && uid.equals(cachedTokenUid)
                && System.currentTimeMillis() - cachedTokenAt < TOKEN_REUSE_MS) {
            return cachedToken;
        }
        cachedToken = login();
        cachedTokenAt = System.currentTimeMillis();
        if (cachedToken == null || cachedToken.isEmpty()) {
            cachedTokenUid = null;
        }
        return cachedToken;
    }

    /** 外部调用：后台异步执行上报任务 */
    public void report(String gameType,int eggCount) {
        int totalNeeded = eggCount * (this.requestsPerEgg + 1); // 多1次确保网络请求不会错误
        final String reportUid = UserIdMap.getCurrentUid();
        new Thread(() -> {
            if (!java.util.Objects.equals(reportUid, UserIdMap.getCurrentUid())) {
                Log.record("任务流程⚠️账号已切换，停止上报");
                return;
            }
            this.cachedToken = ensureToken();
            if (this.cachedToken == null || this.cachedToken.isEmpty()) {
                 Log.error("无法获取⚠️有效的Token，放弃上报任务");
                return;
            }

            Log.record("开始执行🚀"+gameType+"游戏任务:目标" + eggCount + "个蛋，需请求" + totalNeeded + "次");
            for (int i = 1; i <= totalNeeded; i++) {
                if (!java.util.Objects.equals(reportUid, UserIdMap.getCurrentUid())) {
                    Log.record("任务流程⚠️账号已切换，停止上报");
                    break;
                }
                if (!executeSingleReport(gameType,i, totalNeeded)) {
                    // 具体的错误原因已在 executeSingleReport 中详细输出
                    break;
                }
                if (i < totalNeeded) {
                    try {
                        Thread.sleep(new Random().nextInt(2001) + 1000); // 1000-3000ms随机休眠
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                }
            }
            Log.record("任务流程🏁运行结束");
        }).start();
    }

    /** 同步执行上报任务，返回成功次数（失败返回已成功次数） */
    public int reportSync(String gameType, int eggCount) {
        return reportSync(gameType, eggCount, null);
    }

    /** 同步上报可覆盖渠道：金豆乐园必须传 "goldenbean"，否则游戏服受理但权益不推进 */
    public int reportSync(String gameType, int eggCount, String channelOverride) {
        return reportSync(gameType, eggCount, channelOverride, null);
    }

    /**
     * 同步执行上报任务，每成功一次就询问 {@code reached} 是否已达目标。
     *
     * <p>服务端达成所需次数由接口内部决定、协议未给出，故不能把固定次数当准绳：
     * 以真实状态推进为准，{@link #requestsPerEgg} 仅作上限兜底。已达目标即停发，
     * 可免掉多余的外网直连（这类请求绕过支付宝网关，是风控最敏感的部分）。
     *
     * @param channelOverride 非空时覆盖 action_finish_channel；为空用枚举默认渠道
     * @param reached         每次上报成功后回调，返回 {@code true} 表示目标已达成、不再续发；为 null 则发满次
     * @return 成功上报的次数
     */
    public int reportSync(String gameType, int eggCount, String channelOverride, BooleanSupplier reached) {
        if (eggCount <= 0) {
            return 0;
        }
        if (!"aslk2018".equals(this.sdk)) {
            return reportViaVendor(gameType, eggCount, channelOverride, reached);
        }
        int maxReports = eggCount * this.requestsPerEgg;
        this.cachedToken = ensureToken();
        if (this.cachedToken == null || this.cachedToken.isEmpty()) {
            Log.error("无法获取⚠️有效的Token，放弃上报任务");
            return 0;
        }

        int successfulReports = 0;
        for (int i = 1; i <= maxReports; i++) {
            if (!executeSingleReport(gameType, i, maxReports, channelOverride)) {
                break;
            }
            successfulReports++;
            // 已达成就不必再发：真实状态比固定的 requestsPerEgg 可靠
            if (reached != null && reached.getAsBoolean()) {
                break;
            }
            if (i < maxReports) {
                try {
                    Thread.sleep(new Random().nextInt(2001) + 1000);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        }
        if (successfulReports > 0) {
            triggerAslkOnline();
        }
        return successfulReports;
    }

    /** 非 aslk2018 厂商经 GameVendorReporter 按 sdk 上报，单次失败即停 */
    private int reportViaVendor(String gameType, int eggCount, String channelOverride, BooleanSupplier reached) {
        int maxReports = Math.max(1, eggCount * this.requestsPerEgg);
        String act = action != null && !action.isEmpty() ? action
                : (actions.isEmpty() ? "" : actions.get(0));
        if (act == null || act.isEmpty()) {
            Log.error("游戏进度⚠️[" + gameType + "][" + title + "]缺少动作码，跳过");
            return 0;
        }
        String useChannel = channelOverride != null && !channelOverride.isEmpty() ? channelOverride : channel;
        int ok = 0;
        for (int i = 1; i <= maxReports; i++) {
            GameVendorReporter.Result result = GameVendorReporter.reportOnce(this, useChannel, act, () -> true);
            if (result == null || !result.success) {
                Log.error("游戏进度⚠️[" + gameType + "][" + title + "]上报失败"
                        + (result == null || result.message.isEmpty() ? "" : "：" + result.message));
                break;
            }
            ok++;
            if (i % this.requestsPerEgg == 0) {
                Log.i("游戏进度📈" + gameType + "[" + i + "/" + maxReports + "](达成"
                        + (i / this.requestsPerEgg) + "个)");
            }
            if (reached != null && reached.getAsBoolean()) {
                break;
            }
            if (i < maxReports) {
                try {
                    Thread.sleep(new Random().nextInt(2001) + 1000);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        }
        return ok;
    }

    /** 执行单次上报请求，返回是否上报成功 */
    private boolean executeSingleReport(String gameType, int current, int total) {
        return executeSingleReport(gameType, current, total, null);
    }

    private boolean executeSingleReport(String gameType, int current, int total, String channelOverride) {
        return executeSingleReport(gameType, current, total, channelOverride, null);
    }

    private boolean executeSingleReport(String gameType, int current, int total, String channelOverride,
                                        String actionOverride) {
        return executeSingleReport(gameType, current, total, channelOverride, actionOverride, false);
    }

    private boolean executeSingleReport(String gameType, int current, int total, String channelOverride,
                                        String actionOverride, boolean quietLog) {
        try {
            String mark = AlipayMiniMarkHelper.getAlipayMiniMark(appId, version);
            String reqId = System.currentTimeMillis() + "_" + (new Random().nextInt(90) + 10); // 10-99随机数

            // 构建请求体
            JSONObject bodyJson = new JSONObject();
            bodyJson.put("v", version);
            bodyJson.put("version", version);
            bodyJson.put("reqId", reqId);
            bodyJson.put("gid", gid);
            bodyJson.put("action_code",
                    actionOverride != null && !actionOverride.isEmpty() ? actionOverride : action);
            bodyJson.put("action_finish_channel",
                    channelOverride != null && !channelOverride.isEmpty() ? channelOverride : channel);
            String body = bodyJson.toString();

            // 建立HTTP连接
            URL url = new URL("https://gamesapi2.aslk2018.com/v2/zfb/taskReport");
            HttpURLConnection conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("POST");
            // 防止外部游戏服连接挂起导致当前线程无限阻塞（reportSync 在主任务线程同步执行）
            conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
            conn.setReadTimeout(READ_TIMEOUT_MS);
            conn.setDoOutput(true);
            conn.setRequestProperty("authorization", this.cachedToken);
            conn.setRequestProperty("alipayMiniMark", mark);
            conn.setRequestProperty("Content-Type", "application/json");
            conn.setRequestProperty("User-Agent", getDynamicUA());
            conn.setRequestProperty("x-release-type", "ONLINE");
            conn.setRequestProperty("referer", "https://" + appId + ".hybrid.alipay-eco.com/" + appId + "/" + version + "/index.html");

            // 写入请求体
            try (OutputStreamWriter writer = new OutputStreamWriter(conn.getOutputStream(), StandardCharsets.UTF_8)) {
                writer.write(body);
            }

            // 处理响应
            int respCode = conn.getResponseCode();
            StringBuilder responseText = new StringBuilder();
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                    respCode >= 200 && respCode <= 299 ? conn.getInputStream() : conn.getErrorStream(),
                    StandardCharsets.UTF_8
            ))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    responseText.append(line);
                }
            } finally {
                // HttpURLConnection 没有 close()，异常路径也必须 disconnect 才能释放连接
                conn.disconnect();
            }

            // 解析响应
            JSONObject resJson = new JSONObject(responseText.toString());
            if (resJson.optInt("code") == 1) {
                if (!quietLog && current % this.requestsPerEgg == 0) {
                    Log.i("游戏进度📈"+ gameType +"[" + current + "/" + total + "](达成" + (current/this.requestsPerEgg) + "个)");
                }
                return true;
            } else {
                String msg = resJson.optString("msg", "") + resJson.optString("message", "");
            // 只有鉴权类失败才清 token 重登；动作白名单等业务参数错误不触发重复登录
            if (respCode == 401 || respCode == 403 || msg.toLowerCase().contains("token")
                    || msg.contains("登录") || msg.contains("授权")) {
                cachedToken = null;
            }
            String r = responseText.toString();
            Log.debug("游戏上报⏭️[" + gameType + "]#动作未受理#HTTP=" + respCode + "#"
                    + (r.length() > 120 ? r.substring(0, 120) : r));
                return false;
            }
        } catch (IOException e) {
            Log.error("🚨 第 " + current + " 次请求发生网络崩溃:"+ e);
            return false;
        } catch (Exception e) {
            Log.error("🚨 第 " + current + " 次请求发生异常:"+ e);
            return false;
        }
    }

    /** 获取动态 User-Agent */
    private String getDynamicUA() {
        String systemUa = System.getProperty("http.agent");
        if (systemUa == null || systemUa.isEmpty()) {
            systemUa = "Mozilla/5.0 (Linux; Android 11)";
        }
        String alipayVer = String.valueOf(ApplicationHook.getAlipayVersion());
        return systemUa + " NebulaSDK/1.8.100112 Nebula AliApp(AP/" + alipayVer + ") AlipayClient/" + alipayVer;
    }
}