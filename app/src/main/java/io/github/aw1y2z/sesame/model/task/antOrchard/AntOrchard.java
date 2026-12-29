package io.github.aw1y2z.sesame.model.task.antOrchard;

import io.github.aw1y2z.sesame.data.ConfigV2;
import io.github.aw1y2z.sesame.entity.AlipayAntOrchardTaskList;
import io.github.aw1y2z.sesame.entity.AlipayOrchardChouChouLeTaskList;
import io.github.aw1y2z.sesame.entity.AlipayPlantScene;
import io.github.aw1y2z.sesame.entity.AlipayUser;
import io.github.aw1y2z.sesame.data.ModelFields;
import io.github.aw1y2z.sesame.data.ModelGroup;
import io.github.aw1y2z.sesame.data.task.ModelTask;
import io.github.aw1y2z.sesame.data.task.TaskAttemptPolicy;
import io.github.aw1y2z.sesame.data.task.TaskAttemptPolicy.Outcome;
import io.github.aw1y2z.sesame.data.task.TaskAward;
import io.github.aw1y2z.sesame.hook.Toast;
import io.github.aw1y2z.sesame.model.base.TaskCommon;
import io.github.aw1y2z.sesame.model.base.TaskAlternative;
import io.github.aw1y2z.sesame.data.modelFieldExt.BooleanModelField;
import io.github.aw1y2z.sesame.data.modelFieldExt.ChoiceModelField;
import io.github.aw1y2z.sesame.data.modelFieldExt.IntegerModelField;
import io.github.aw1y2z.sesame.data.modelFieldExt.SelectModelField;
import io.github.aw1y2z.sesame.model.task.antGame.GameTask;
import io.github.aw1y2z.sesame.util.Log;
import io.github.aw1y2z.sesame.util.MessageUtil;
import io.github.aw1y2z.sesame.util.Status;
import io.github.aw1y2z.sesame.util.TimeUtil;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Set;

import io.github.aw1y2z.sesame.util.*;
import io.github.aw1y2z.sesame.util.idMap.AntOrchardTaskListMap;
import io.github.aw1y2z.sesame.util.idMap.OrchardChouChouLeTaskListMap;
import io.github.aw1y2z.sesame.util.idMap.PlantSceneIdMap;
import io.github.aw1y2z.sesame.util.idMap.UserIdMap;

import java.util.*;


public class AntOrchard extends ModelTask {
    private static final String TAG = "AntOrchard";
    private static final String NAME = "农场";
    private static final ModelGroup GROUP = ModelGroup.ORCHARD;
    private String[] wuaList;
    private String userId;

    // 模型字段定义
    private IntegerModelField executeInterval;
    private BooleanModelField orchardListTask;
    private BooleanModelField AutoAntOrchardTaskList;
    private SelectModelField AntOrchardTaskList;
    private BooleanModelField orchardSpreadManure;
    private BooleanModelField useBatchSpread;
    private SelectModelField orchardSpreadManureSceneList;
    private IntegerModelField orchardSpreadManureCount;

    private BooleanModelField orchardPlantNew;
    private BooleanModelField drawGameCenterAward;
    private BooleanModelField receiveOrchardGameStay;
    private ChoiceModelField driveAnimalType;
    private SelectModelField driveAnimalList;
    private BooleanModelField batchHireAnimal;
    private SelectModelField doNotHireList;
    private SelectModelField doNotWeedingList;
    private BooleanModelField assistFriend;
    private SelectModelField assistFriendList;
    private BooleanModelField orchardChouChouLe;
    // 助农刮刮卡功能暂时下线，保留实现供后续复用
    // private BooleanModelField supportAgriScratch;
    private BooleanModelField AutoOrchardChouChouLeTaskList;
    private SelectModelField OrchardChouChouLeTaskList;
    private static int fertilizerProgress = 0;

    /** 本次施肥是否用一键5次批量（由 canSpreadManure 判定，doSpreadManure 消费） */
    private static boolean spreadUseBatchThisTime = false;

    /** 本轮是否已记过「已达次数上限」：主场景额度用完后每轮还会再查一次，只留一行 */
    private static boolean spreadLimitLoggedThisRun = false;

    /** 主账号肥料余额与单次消耗（本轮缓存）：两个场景同池，yeb 复用即可，不再多查一次 */
    private static int spreadHappyPoint = -1;
    private static int spreadWateringCost = -1;

    /** 本轮是否已记过「肥料不足」：同池的另一个场景不再重复播报同一事实 */
    private static boolean spreadShortageLoggedThisRun = false;
    private static final ArrayList<String> enableSceneList = new ArrayList<>();

    @Override
    public String getName() {
        return NAME;
    }

    @Override
    public ModelGroup getGroup() {
        return GROUP;
    }

    @Override
    public ModelFields getFields() {
        ModelFields modelFields = new ModelFields();
        modelFields.addField(executeInterval = new IntegerModelField("executeInterval", "执行间隔(毫秒)", 500, 500, null));
        modelFields.addField(orchardListTask = new BooleanModelField("orchardListTask", "农场任务", false));
        modelFields.addField(AutoAntOrchardTaskList = new BooleanModelField("AutoAntOrchardTaskList", "农场任务 | 自动黑名单", true).setDependsOn("orchardListTask"));
        modelFields.addField(AntOrchardTaskList = new SelectModelField("AntOrchardTaskList", "农场任务 | 黑名单列表", new LinkedHashSet<>(), AlipayAntOrchardTaskList::getList).setDependsOn("AutoAntOrchardTaskList"));
        modelFields.addField(orchardSpreadManure = new BooleanModelField("orchardSpreadManure", "农场施肥 | 开启", false));
        modelFields.addField(useBatchSpread = new BooleanModelField("useBatchSpread", "一键施肥5次(边界突破)", false)
                .setDependsOn("orchardSpreadManure")
                .setDescription("开启后全程一键5次：先单次补足到5的整数倍，之后批量推进，总次数精确等于每日次数；每日次数设为200时额外命中199+5漏洞突破到204（肥料不足5倍时退回单次）"));
        modelFields.addField(orchardSpreadManureSceneList = new SelectModelField("orchardSpreadManureSceneList", "农场施肥 | 场景列表", new LinkedHashSet<>(), AlipayPlantScene::getList)
                .setDependsOn("orchardSpreadManure")
                .setDescription("只对勾选且服务端已下发的场景施肥"));
        modelFields.addField(orchardSpreadManureCount = new IntegerModelField("orchardSpreadManureCount", "农场施肥 | 每日次数", 3, 1, 200)
                .setDependsOn("orchardSpreadManure")
                .setDescription("按轮计：开一键施肥5次时精确施肥到该值，设为200则突破到204；未开启时全程单次施肥到该值"));
        modelFields.addField(drawGameCenterAward = new BooleanModelField("drawGameCenterAward", "农场乐园 | 游戏宝箱", true));
        modelFields.addField(receiveOrchardGameStay = new BooleanModelField("receiveOrchardGameStay", "游戏时长任务 | 开启", false));
        //modelFields.addField(driveAnimalType = new ChoiceModelField("driveAnimalType", "驱赶小鸡 | 动作", DriveAnimalType.NONE, DriveAnimalType.nickNames));
        //modelFields.addField(driveAnimalList = new SelectModelField("driveAnimalList", "驱赶小鸡 | 好友列表", new LinkedHashSet<>(), AlipayUser::getList));
        //modelFields.addField(batchHireAnimal = new BooleanModelField("batchHireAnimal", "捉鸡除草 | 开启", false));
        //modelFields.addField(doNotHireList = new SelectModelField("doNotHireList", "捉鸡除草 | 不捉鸡列表", new LinkedHashSet<>(), AlipayUser::getList));
        //modelFields.addField(doNotWeedingList = new SelectModelField("doNotWeedingList", "捉鸡除草 | 不除草列表", new LinkedHashSet<>(), AlipayUser::getList));
        modelFields.addField(assistFriend = new BooleanModelField("assistFriend", "分享助力 | 开启", false));
        modelFields.addField(assistFriendList = new SelectModelField("assistFriendList", "分享助力 | 好友列表", new LinkedHashSet<>(), AlipayUser::getList).setDependsOn("assistFriend"));
        modelFields.addField(orchardChouChouLe = new BooleanModelField("orchardChouChouLe", "抽抽乐(阿肥寻宝记)", false));
        modelFields.addField(AutoOrchardChouChouLeTaskList = new BooleanModelField("AutoOrchardChouChouLeTaskList", "抽抽乐任务 | 自动黑名单", true).setDependsOn("orchardChouChouLe"));
        modelFields.addField(OrchardChouChouLeTaskList = new SelectModelField("OrchardChouChouLeTaskList", "抽抽乐任务 | 黑名单列表", new LinkedHashSet<>(), AlipayOrchardChouChouLeTaskList::getList).setDependsOn("AutoOrchardChouChouLeTaskList"));
        // 助农刮刮卡功能暂时下线，保留实现供后续复用
        // modelFields.addField(supportAgriScratch = new BooleanModelField("supportAgriScratch", "助农刮刮卡 | 自动刮卡与领奖", false));
        return modelFields;
    }

    @Override
    public Boolean check() {
        // 假设TaskCommon.IS_ENERGY_TIME存在
        // 如果没有这个字段，可以注释掉或创建
        if (TaskCommon.IS_ENERGY_TIME) {
            Log.i("任务暂停⏸️芭芭农场:当前为只收能量时间");
            return false;
        }
        return true;
    }

    @Override
    public void run() {
        try {
            userId = UserIdMap.getCurrentUid();
            if (!checkOrchardOpen()) {
                return;
            }

            //初始任务列表
            if (!Status.hasFlagToday("BlackList::initAntOrchard")) {
                initAntOrchardTaskListMap(AutoAntOrchardTaskList.getValue(), orchardListTask.getValue(), orchardChouChouLe.getValue(), AutoOrchardChouChouLeTaskList.getValue());
                Status.flagToday("BlackList::initAntOrchard");
            }
            // 额外信息获取（每日肥料包）
            extraInfoGet();

            // 执行农场任务
            if (orchardListTask.getValue()) {
                orchardListTask();
            }


            // 执行施肥逻辑
            if (orchardSpreadManure.getValue()) {
                orchardSpreadManure();
            }

            // 好友助力
            if (assistFriend.getValue()) {
                orchardAssistFriend();
            }

            // 农场抽抽乐
            if (orchardChouChouLe.getValue()) {
                orchardChouChouLe();
            }

            // 助农刮刮卡（独立开关）
            // 功能暂时下线，保留实现供后续复用
            // if (supportAgriScratch.getValue()) {
            //     handleSupportAgriScratch();
            // }

            // 完成游戏时长任务: 极速模拟游玩悬浮球游戏领肥料
            if (receiveOrchardGameStay.getValue()) {
                AntOrchardGameStayTask.execute();
            }

        } catch (Throwable t) {
            Log.err(TAG, "start.run err:", t);
        }
    }

    /**
     * 农场抽抽乐（阿肥寻宝记 / 农场抽抽乐普通版）
     * 流程：进入活动 → 遍历场景领取已完成任务奖励 → 同步次数 → 循环抽奖至次数为 0
     */
    private void orchardChouChouLe() {
        try {
            String res = AntOrchardRpcCall.enterDrawActivityantorchard("", "ANTORCHARD_DRAW_TIMES", "antorchard");
            JSONObject resData = new JSONObject(res);
            // 该接口只回 code=100000000 + desc=处理成功，没有 success 字段，checkSuccess 会误判失败
            if (!"100000000".equals(resData.optString("code")) && !MessageUtil.checkSuccess(TAG, resData)) {
                return;
            }
            // 当前响应把 drawActivity 直接放在顶层（对象，非数组）；旧结构才是 drawSceneGroups/drawScene
            JSONObject drawActivity = resData.optJSONObject("drawActivity");
            if (drawActivity != null) {
                orchardChouChouLeScene(drawActivity.optString("activityId"),
                        drawActivity.optString("name"), drawActivity.optString("sceneCode"));
                return;
            }
            JSONArray drawSceneGroups = resData.optJSONArray("drawSceneGroups");
            if (drawSceneGroups == null) {
                JSONObject drawScene = resData.optJSONObject("drawScene");
                if (drawScene != null) {
                    drawSceneGroups = new JSONArray();
                    drawSceneGroups.put(drawScene);
                }
            }
            if (drawSceneGroups == null) {
                return;
            }
            for (int i = 0; i < drawSceneGroups.length(); i++) {
                JSONObject drawScene = drawSceneGroups.optJSONObject(i);
                if (drawScene == null) {
                    continue;
                }
                JSONObject inner = drawScene.optJSONObject("drawActivity");
                if (inner == null) {
                    continue;
                }
                orchardChouChouLeScene(inner.optString("activityId"),
                        inner.optString("name"), inner.optString("sceneCode"));
            }
        } catch (Throwable t) {
            Log.err(TAG, "orchardChouChouLe err:", t);
        }
    }

    /** 列表状态探针：重拉农场抽抽乐任务列表，按 sceneCode+taskType 匹配该任务当前状态。 */
    private static TaskAttemptPolicy.ProbeResult probeOrchardChouChouLeStatus(String activitySceneCode,
                                                                             String taskSceneCode, String taskType) {
        // 状态在 taskBaseInfo 子对象内
        return TaskAttemptPolicy.probeByList(TAG,
                () -> AntOrchardRpcCall.listTaskantorchard(activitySceneCode + "_TASK", "antorchard"),
                "taskInfoList",
                jo -> MessageUtil.checkSuccess(TAG, jo),
                taskInfo -> {
                    JSONObject taskBaseInfo = taskInfo.optJSONObject("taskBaseInfo");
                    if (taskBaseInfo == null
                            || !taskSceneCode.equals(taskBaseInfo.optString("sceneCode"))
                            || !taskType.equals(taskBaseInfo.optString("taskType"))) {
                        return null;
                    }
                    return taskBaseInfo.optString("taskStatus");
                });
    }

    private void orchardChouChouLeScene(String activityId, String drawScenename, String sceneCode) {
        try {
            boolean doublecheck;
            int loopCount = 0;
            final int MAX_LOOP = 7;
            do {
                doublecheck = false;
                String listRes = AntOrchardRpcCall.listTaskantorchard(sceneCode + "_TASK", "antorchard");
                JSONObject listTask = new JSONObject(listRes);
                if (!MessageUtil.checkSuccess(TAG, listTask)) {
                    break;
                }
                JSONArray taskList = listTask.optJSONArray("taskInfoList");
                if (taskList == null) {
                    break;
                }
                for (int i = 0; i < taskList.length(); i++) {
                    JSONObject taskInfo = taskList.optJSONObject(i);
                    if (taskInfo == null) {
                        continue;
                    }
                    JSONObject taskBaseInfo = taskInfo.optJSONObject("taskBaseInfo");
                    if (taskBaseInfo == null) {
                        continue;
                    }
                    JSONObject bizInfo = new JSONObject(taskBaseInfo.optString("bizInfo", "{}"));
                    String taskName = bizInfo.optString("title");
                        // 黑名单只挡待完成申报，已达成 FINISHED 照常领奖
                        if (OrchardChouChouLeTaskList.getValue().contains(taskName)
                                && !"FINISHED".equals(taskBaseInfo.optString("taskStatus"))) {
                            continue;
                        }
                    String taskStatus = taskBaseInfo.optString("taskStatus");
                    String taskType = taskBaseInfo.optString("taskType");
                    String taskSceneCode = taskBaseInfo.optString("sceneCode");
                    JSONObject taskRights = taskInfo.optJSONObject("taskRights");
                    int rightsTimes = taskRights != null ? taskRights.optInt("rightsTimes") : 0;
                    int rightsTimesLimit = taskRights != null ? taskRights.optInt("rightsTimesLimit") : 0;

                    // 已完成任务领取奖励（如每日签到）
                    if ("FINISHED".equals(taskStatus)) {
                        TimeUtil.sleep(2000);
                        String awardRes = AntOrchardRpcCall.receiveDrawTaskAwardantorchard(taskSceneCode, taskType);
                        JSONObject sginRes = new JSONObject(awardRes);
                        if (MessageUtil.checkSuccess(TAG, sginRes)) {
                            int incAwardCount = sginRes.optInt("incAwardCount", 0);
                            Log.farm("农场抽抽乐🎖️[" + taskName + "]获得抽奖*" + incAwardCount);
                            if (rightsTimesLimit - rightsTimes > 0) {
                                doublecheck = true;
                            }
                        } else {
                            // 领奖响应失败：先按列表复核"已领到"；未确认也不拉黑——
                            // 这是已获得的奖励（任务已完成），临时失败下轮重试即可，拉黑会让它 3 天不再领
                            boolean received = TaskAward.confirmReceivedOrBlackList("农场抽抽乐🎖️",
                                    k -> probeOrchardChouChouLeStatus(sceneCode, taskSceneCode, taskType), taskName,
                                    taskName, null, msg -> Log.farm(msg));
                            if (!received) {
                                Log.farm("农场抽抽乐🎖️[" + taskName + "]#领奖失败，下轮重试");
                            }
                        }
                    } else if ("TODO".equals(taskStatus)) {
                        // 周期/存量型任务（如攒金豆达额）由真实积累自然达成，不伪申报；达标后走上方 FINISHED 领奖
                        if (TaskAttemptPolicy.isCyclicTask(taskBaseInfo)) {
                            continue;
                        }
                        // 悬浮球时长任务（如「浏览30s」）极速结项；其余游戏类任务先走统一游戏上报入口
                        java.util.function.BooleanSupplier verifyDone =
                                () -> TaskAttemptPolicy.isDone(probeOrchardChouChouLeStatus(sceneCode, taskSceneCode, taskType));
                        GameTask.GameReportOutcome gameOutcome = GameTask.isFloatBallDurationTask(taskBaseInfo)
                                ? GameTask.finishDurationTaskFast(
                                        "orchardCcl::" + taskSceneCode + "/" + taskType + "#" + rightsTimes,
                                        verifyDone,
                                        () -> AntOrchardRpcCall.finishTaskantorchardV2(taskType, taskSceneCode,
                                                io.github.aw1y2z.sesame.util.idMap.UserIdMap.getCurrentUid()))
                                : GameTask.handleTargetUrlTask(
                                        bizInfo.optString("targetUrl", ""), "nongchangleyuan",
                                        taskType + "#" + rightsTimes, taskName, verifyDone,
                                        new GameTask.BlacklistTarget("OrchardChouChouLeTaskList", taskName));
                        if (gameOutcome != GameTask.GameReportOutcome.NOT_GAME) {
                            if (gameOutcome == GameTask.GameReportOutcome.COMPLETED) {
                                Log.farm("农场抽抽乐✅[" + taskName + "]已上报");
                                doublecheck = true;
                            }
                            continue;
                        }
                        // 一次补齐：同一轮内按剩余次数连做，打满即止（与庄园抽抽乐同一形态）
                        int remain = rightsTimesLimit > 0 ? rightsTimesLimit - rightsTimes : 1;
                        if (remain <= 0) {
                            continue;
                        }
                        for (int cnt = 0; cnt < remain; cnt++) {
                            TaskAttemptPolicy.Site chouChouLeSite = new TaskAttemptPolicy.Site(
                                    "OrchardChouChouLeTaskList", "农场抽抽乐",
                                    taskType, taskSceneCode,
                                    (k) -> probeOrchardChouChouLeStatus(sceneCode, taskSceneCode, taskType))
                                    // 本家值：ORCHARD + ANTFARM_ORCHARD
                                    .withScene("ORCHARD").withSource("ANTFARM_ORCHARD");
                            if (cnt < remain - 1) {
                                // 多档里程碑的中间档：列表要打满才变完成，列表复核会误判"未完成"、挡住下一档
                                chouChouLeSite = chouChouLeSite.withTrustResponse();
                            }
                            Outcome outcome = TaskAttemptPolicy.handle(
                                    "orchard::chouchoule::" + taskSceneCode + "/" + taskType
                                            + "#" + (rightsTimes + cnt) + "@" + loopCount,
                                    taskName, null,
                                    () -> attemptChouChouLeFinish(taskSceneCode, taskType, taskName), Log::farm,
                                    chouChouLeSite);
                            if (outcome == Outcome.DONE || outcome == Outcome.TRIGGERED
                                    || outcome == Outcome.AWARDED) {
                                doublecheck = true;
                            }
                            // 做不了就收手，不再空转剩余次数
                            if (outcome == Outcome.UNABLE || outcome == Outcome.TRIED_TODAY
                                    || outcome == Outcome.SKIPPED) {
                                break;
                            }
                            TimeUtil.sleep(1000);
                        }
                    }
                }
            } while (doublecheck && ++loopCount < MAX_LOOP);

            // 同步抽奖次数
            AntOrchardRpcCall.drawSyncantorchard(activityId, "taskaward");

            // 抽奖
            final int MAX_DRAW_LOOP = 30;
            JSONObject jo = new JSONObject(AntOrchardRpcCall.enterDrawActivityantorchard(activityId, sceneCode, "antorchard"));
            if (!MessageUtil.checkSuccess(TAG, jo)) {
                return;
            }
            JSONObject drawAsset = jo.optJSONObject("drawAsset");
            if (drawAsset == null) {
                return;
            }
            int blance = drawAsset.optInt("blance", 0);
            int drawLoop = 0;
            while (blance > 0 && ++drawLoop <= MAX_DRAW_LOOP) {
                jo = new JSONObject(AntOrchardRpcCall.drawantorchard(activityId, sceneCode, "antorchard", userId));
                if (MessageUtil.checkSuccess(TAG, jo)) {
                    drawAsset = jo.optJSONObject("drawAsset");
                    if (drawAsset == null) {
                        break;
                    }
                    blance = drawAsset.optInt("blance", 0);
                    JSONObject prizeVO = jo.optJSONObject("prizeVO");
                    String prizeName = prizeVO != null ? prizeVO.optString("prizeName", "未知") : "未知";
                    Log.farm("农场抽抽乐🎰️[" + drawScenename + "]抽奖:" + prizeName);
                    TimeUtil.sleep(2000);
                } else {
                    break;
                }
            }
        } catch (Throwable t) {
            Log.err(TAG, "orchardChouChouLeScene err:", t);
        }
    }

    /**
     * 检查农场是否已开启
     */
    private boolean checkOrchardOpen() {
        try {
            JSONObject jo = new JSONObject(AntOrchardRpcCall.orchardIndex());
            if (!MessageUtil.checkResultCode(TAG, jo)) {
                return false;
            }

            if (!jo.optBoolean("userOpenOrchard")) {
                getEnableField().setValue(false);
                Log.record("请先开启芭芭农场！");
                return false;
            }

            // 处理七日礼包
            if (jo.has("lotteryPlusInfo")) {
                drawLotteryPlus(jo.getJSONObject("lotteryPlusInfo"));
            }

            //获取场景列表
            initPlantScene(jo);

            // 处理可用场景列表
            handleEnableScenes(jo);

            // 处理淘宝数据（果树状态）
            handleTaobaoData(jo.getString("taobaoData"));

            // 处理金蛋
            if (drawGameCenterAward.getValue()) {
                JSONObject goldenEggInfo = jo.optJSONObject("goldenEggInfo");
                if (goldenEggInfo != null) {
                    int unsmashedGoldenEggs = goldenEggInfo.optInt("unsmashedGoldenEggs");
                    int limit = goldenEggInfo.optInt("goldenEggLimit");
                    int smashed = goldenEggInfo.optInt("smashedGoldenEggs");

                    if (unsmashedGoldenEggs > 0) {
                        // 现成的蛋先砸了
                        smashedGoldenEgg(unsmashedGoldenEggs);
                    } else {
                        int remain = limit - smashed;
                        if (remain > 0) {
                            GameTask.Orchard_ncscc.report("农场", remain);
                        }
                    }
                }
                queryOptionalPlay();
            }
            // 处理回访/浏览奖励：官方每次进农场都会调一次；
            // 不再加"每日一次"标记——首调可能在奖励还没产生时就把当天标记掉，反而漏领
            receiveOrchardVisitAward();

            return true;
        } catch (Throwable t) {
            Log.err(TAG, "orchardIndex err:", t);
            return false;
        }
    }

    //乐园限定活动
    private void queryOptionalPlay() {
        try {
            // 每个任务的每个阶段（taskType#rightsTimes）每轮最多动作一次：
            // 同一阶段重复动作会白跑，但阶段推进（领取后 rightsTimes 递增）要允许再做，故去重键带序号与轮次
            Set<String> attempted = new HashSet<>();
            int round = 0;
            while (round++ < MAX_OPTIONAL_PLAY_ROUNDS) {
                JSONObject jo = new JSONObject(AntOrchardRpcCall.queryOptionalPlay());
                if (!MessageUtil.checkSuccess(TAG, jo)) {
                    return;
                }
                if (!jo.has("taskTriggerPlayInfo")) {
                    return;
                }
                JSONObject taskTriggerPlayInfo = jo.optJSONObject("taskTriggerPlayInfo");
                if (taskTriggerPlayInfo == null || !taskTriggerPlayInfo.has("taskList")) {
                    return;
                }
                JSONArray taskList = taskTriggerPlayInfo.getJSONArray("taskList");
                // 本轮是否还有新的动作，没有就收工
                boolean progressed = false;

                for (int j = 0; j < taskList.length(); j++) {
                    JSONObject task = taskList.getJSONObject(j);
                    String taskType = task.optString("taskType");
                    String taskStatus = task.optString("taskStatus");
                    String sceneCode = task.optString("sceneCode");
                    String groupId = task.optString("groupId");
                    int alreadyReceiveAwardCount = task.optInt("alreadyReceiveAwardCount");
                    int awardCount = task.optInt("awardCount");
                    int awardCountForReceive = awardCount - alreadyReceiveAwardCount;
                    int rightsTimesLimit = task.optInt("rightsTimesLimit");
                    int rightsTimes = task.optInt("rightsTimes");
                    JSONObject bizInfo = task.optJSONObject("bizInfo");
                    if (bizInfo == null) {
                        continue;
                    }
                    String title = bizInfo.optString("title");
                    // 去重键带轮次与阶段序号：同一轮内同阶段只动作一次（防重复请求），
                    // 但下一轮可再试——服务端状态推进有延迟，跨轮仍可能落到新阶段
                    String attemptKey = taskType + "#" + rightsTimes + "@" + round;

                    // 已完成待领：领奖。已领满（awardCountForReceive<=0）不再重复请求。
                    // 领奖必须放在黑名单检查之前：黑名单只表示"不再尝试完成"，不应阻止领取已完成任务的奖励。
                    // 原顺序（黑名单在前）会让"每日砸金蛋10次"这类已完成(FINISHED)但被拉黑的任务永远领不到奖。
                    if (TaskStatus.FINISHED.name().equals(taskStatus)) {
                        if (awardCountForReceive > 0 && attempted.add(attemptKey + "-award")) {
                            progressed = true;
                            JSONObject joReceived = new JSONObject(AntOrchardRpcCall.receiveTaskAwardantorchard(
                                    awardCountForReceive, sceneCode, taskType));
                            if (MessageUtil.checkSuccess(TAG, joReceived)) {
                                int incAwardCount = joReceived.optInt("incAwardCount");
                                JSONObject taskConfigResultVO = joReceived.optJSONObject("taskConfigResultVO");
                                String awardType = taskConfigResultVO == null
                                        ? "能量" : taskConfigResultVO.optString("awardType", "能量");
                                Log.farm("农场乐园🎖️领取[" + title + "]奖励[" + awardType + "*" + incAwardCount + "]");
                            } else {
                                // 领奖收口：先按任务列表复核"已领到"，未确认才交自动拉黑
                                TaskAward.confirmReceivedOrBlackList("农场乐园🎖️",
                                        k -> probeOrchardOptionalPlayStatus(sceneCode, taskType), taskType, title,
                                        () -> MessageUtil.checkResultCodeAndMarkTaskBlackList(
                                                "AntOrchardTaskList", title, joReceived),
                                        msg -> Log.farm(msg));
                            }
                        }
                        continue;
                    }

                    // 黑名单任务跳过（只拦截待完成任务的申报；领奖已在上面处理，不受黑名单影响）
                    if (AntOrchardTaskList.getValue().contains(title)) {
                        continue;
                    }
                    // 底线：交易/支付/充值类一律不申报、一次即永久拉黑，绝不伪造
                    if (TaskAlternative.isTransactionTask(taskType)
                            || TaskAlternative.isTransactionTask(groupId)
                            || TaskAlternative.isTransactionTask(sceneCode)) {
                        MessageUtil.MarkTaskBlackListPermanent("AntOrchard", "AntOrchardTaskList",
                                "农场乐园限定任务", title);
                        Log.farm("农场乐园⏭️交易/履约类[" + title + "]#不申报，已永久拉黑");
                        continue;
                    }

                    // 待完成 / 多阶段未满：上报完成
                    if (TaskStatus.TODO.name().equals(taskStatus) || rightsTimes < rightsTimesLimit) {
                        if (!attempted.add(attemptKey)) {
                            continue;
                        }
                        String label = rightsTimesLimit > 1
                                ? title + "(" + (rightsTimes + 1) + "/" + rightsTimesLimit + ")" : title;
                        // 倒计时游戏任务（COUNT_DOWN，时长任意秒数）极速结项；其余游戏任务走统一游戏上报入口
                        java.util.function.BooleanSupplier verifyDone =
                                () -> TaskAttemptPolicy.isDone(probeOrchardOptionalPlayStatus(sceneCode, taskType));
                        GameTask.GameReportOutcome gameOutcome = GameTask.isCountDownGameTask(bizInfo)
                                ? GameTask.finishDurationTaskFast(
                                        "orchardOpt::" + sceneCode + "/" + taskType + "#" + rightsTimes,
                                        verifyDone,
                                        () -> AntOrchardRpcCall.finishTaskantorchard(taskType, sceneCode))
                                : GameTask.handleTargetUrlTask(
                                        bizInfo.optString("targetUrl", ""), "nongchangleyuan",
                                        taskType + "#" + rightsTimes, label, verifyDone,
                                        new GameTask.BlacklistTarget("AntOrchardTaskList", title));
                        if (gameOutcome != GameTask.GameReportOutcome.NOT_GAME) {
                            if (gameOutcome == GameTask.GameReportOutcome.COMPLETED) {
                                Log.farm("农场乐园✅[" + label + "]已上报");
                                progressed = true;
                            }
                            continue;
                        }
                        // key 必须带档位：多次任务每推进一档都是新的尝试，不带档位会让第一档落下的
                        // 当日标记把后续档位全挡下、任务停在第一档。单次任务保持原 key，语义不变。
                        String policyKey = "orchard::optionalplay::" + sceneCode + "/" + taskType
                                + (rightsTimesLimit > 1 ? "#" + rightsTimes : "");
                        // 走统一策略：400000040 时由 TaskAttemptPolicy 代为 doFarmTask 伪申报，
                        // 裸调 finishTask 会把 UNSUPPORTED 吞成 false，兜底永不触发
                        TaskAttemptPolicy.Site playSite = new TaskAttemptPolicy.Site(
                                "AntOrchardTaskList", "农场乐园限定任务",
                                taskType, sceneCode, TaskAlternative.DEFAULT_VERSION, null,
                                (k) -> probeOrchardOptionalPlayStatus(sceneCode, taskType),
                                (k) -> probeOrchardOptionalPlayExhausted(sceneCode, taskType))
                                .withScene("ORCHARD").withSource("ANTFARM_ORCHARD");
                        if (rightsTimesLimit > 1 && rightsTimes + 1 < rightsTimesLimit) {
                            // 多档里程碑的中间档（这次做完还有余量）：列表要打满才变完成，
                            // 列表复核会把它误判"未完成"，进而挡住后续档位
                            playSite = playSite.withTrustResponse();
                        }
                        Outcome outcome = TaskAttemptPolicy.handle(
                                policyKey, label, null,
                                () -> attemptFinishOptionalPlayTask(sceneCode, taskType, label), Log::farm,
                                playSite);
                        // 被当日标记挡下（已试过）不算推进，否则每轮都白转一遍
                        if (outcome != Outcome.TRIED_TODAY && outcome != Outcome.SKIPPED) {
                            progressed = true;
                        }
                    }
                }

                // 一整轮里既无可领也无可做：可重复任务已打满次数，收工
                if (!progressed) {
                    break;
                }
                // 服务端状态推进有延迟，留出落态时间再重拉
                TimeUtil.sleep(1500);
            }
        } catch (Throwable th) {
            Log.err(TAG, "queryOptionalPlay err:", th);
        }
    }

    /**
     * 乐园限定任务单轮最大重拉次数：正常由「本轮无任何可执行/可领取动作」提前收工，
     * 此上限只防服务端恒回 TODO 时死循环。
     */
    private static final int MAX_OPTIONAL_PLAY_ROUNDS = 12;

    /** 乐园限定任务完成上报：{@code com.alipay.antieptask.finishTaskantorchard}。 */
    private Outcome attemptFinishOptionalPlayTask(String sceneCode, String taskType, String label) {
        try {
            JSONObject jo = new JSONObject(AntOrchardRpcCall.finishTaskantorchard(taskType, sceneCode));
            MessageUtil.checkResultCodeAndMarkTaskBlackList("AntOrchardTaskList", label, jo);
            TimeUtil.sleep(500);
            if (MessageUtil.checkSuccess(TAG, jo)) {
                Log.farm("农场乐园🧾️完成[" + label + "]");
                return Outcome.DONE;
            }
            if (MessageUtil.isRetryable(jo) || MessageUtil.isServerBusy(jo)) {
                return Outcome.RETRY;
            }
            // 400000040 不支持 rpc 调用 → 交回统一策略代为伪申报
            if (TaskAlternative.hit(jo, sceneCode)) {
                return Outcome.UNSUPPORTED;
            }
            return Outcome.UNABLE;
        } catch (Throwable t) {
            Log.err(TAG, "attemptFinishOptionalPlayTask err:", t);
        }
        return Outcome.RETRY;
    }

    /** 丰收礼包探针：重拉 {@code orchardIndex}，读 {@code spreadManureActivity.spreadManureStage.status}。 */
    private TaskAttemptPolicy.ProbeResult probeSpreadManureStageStatus() {
        try {
            JSONObject jo = new JSONObject(AntOrchardRpcCall.orchardIndex());
            if (!MessageUtil.checkResultCode(TAG, jo)) {
                return TaskAttemptPolicy.ProbeResult.UNKNOWN;
            }
            JSONObject activity = jo.optJSONObject("spreadManureActivity");
            JSONObject stage = activity == null ? null : activity.optJSONObject("spreadManureStage");
            if (stage == null) {
                return TaskAttemptPolicy.ProbeResult.GONE;
            }
            // 仍为 FINISHED = 未领到；离开 FINISHED = 已领
            return "FINISHED".equals(stage.optString("status"))
                    ? TaskAttemptPolicy.ProbeResult.FINISHED : TaskAttemptPolicy.ProbeResult.RECEIVED;
        } catch (Throwable t) {
            Log.err(TAG, "probeSpreadManureStageStatus err:", t);
            return TaskAttemptPolicy.ProbeResult.UNKNOWN;
        }
    }

    /** 肥料任务领奖探针：重拉 {@code orchardListTask}，按 taskId 找该任务状态。 */
    private TaskAttemptPolicy.ProbeResult probeOrchardTaskAwardStatus(String taskId) {
        return TaskAttemptPolicy.probeByList(TAG, AntOrchardRpcCall::orchardListTask, "taskList",
                jo -> MessageUtil.checkResultCode(TAG, jo),
                task -> taskId.equals(task.optString("taskId")) ? task.optString("taskStatus") : null);
    }

    /** 限时挑战广告子任务完成上报：{@code com.alipay.antiep.finishTask}。 */
    private Outcome attemptLimitedTimeVisit(String sceneCode, String childTaskId) {
        try {
            JSONObject jo = new JSONObject(AntOrchardRpcCall.finishTask(sceneCode, childTaskId));
            if (MessageUtil.checkSuccess(TAG, jo)) {
                Log.farm("农场限时挑战🧾[完成广告任务]");
                return Outcome.DONE;
            }
            if (MessageUtil.isRetryable(jo) || MessageUtil.isServerBusy(jo)) {
                return Outcome.RETRY;
            }
            // 400000040 不支持 rpc 调用 → 交回统一策略代为伪申报
            if (TaskAlternative.hit(jo, sceneCode)) {
                return Outcome.UNSUPPORTED;
            }
            return Outcome.UNABLE;
        } catch (Throwable t) {
            Log.err(TAG, "attemptLimitedTimeVisit err:", t);
        }
        return Outcome.RETRY;
    }

    /** 限时挑战子任务探针：重拉 {@code orchardSyncIndex}，按 taskId 找该子任务状态。 */
    private TaskAttemptPolicy.ProbeResult probeLimitedTimeChildStatus(String childTaskId) {
        try {
            JSONObject root = new JSONObject(AntOrchardRpcCall.orchardSyncIndex());
            if (!MessageUtil.checkResultCode(TAG, root)) {
                return TaskAttemptPolicy.ProbeResult.UNKNOWN;
            }
            JSONObject challenge = root.optJSONObject("limitedTimeChallenge");
            JSONArray taskArray = challenge == null ? null : challenge.optJSONArray("limitedTimeChallengeTasks");
            if (taskArray == null) {
                return TaskAttemptPolicy.ProbeResult.UNKNOWN;
            }
            for (int i = 0; i < taskArray.length(); i++) {
                JSONObject roundTask = taskArray.optJSONObject(i);
                JSONArray childTasks = roundTask == null ? null : roundTask.optJSONArray("childTaskList");
                for (int j = 0; childTasks != null && j < childTasks.length(); j++) {
                    JSONObject child = childTasks.optJSONObject(j);
                    if (child == null || !childTaskId.equals(child.optString("taskId"))) {
                        continue;
                    }
                    String status = child.optString("taskStatus");
                    if ("FINISHED".equals(status)) {
                        return TaskAttemptPolicy.ProbeResult.FINISHED;
                    }
                    if ("RECEIVED".equals(status)) {
                        return TaskAttemptPolicy.ProbeResult.RECEIVED;
                    }
                    return TaskAttemptPolicy.ProbeResult.TODO;
                }
            }
            return TaskAttemptPolicy.ProbeResult.GONE;
        } catch (Throwable t) {
            Log.err(TAG, "probeLimitedTimeChildStatus err:", t);
            return TaskAttemptPolicy.ProbeResult.UNKNOWN;
        }
    }

    /** 农场抽抽乐完成上报：两条腿互备（{@code finishTaskantorchard} → {@code finishTaskantorchardV2}）。 */
    private Outcome attemptChouChouLeFinish(String taskSceneCode, String taskType, String taskName) {
        try {
            JSONObject jo = new JSONObject(AntOrchardRpcCall.finishTaskantorchard(taskType, taskSceneCode));
            if (MessageUtil.checkSuccess(TAG, jo)) {
                Log.farm("农场抽抽乐🧾完成[" + taskName + "]");
                return Outcome.DONE;
            }
            // 互备腿：首选接口对本场景常回 400000040，换另一种调用格式再试
            JSONObject alt = new JSONObject(AntOrchardRpcCall.finishTaskantorchardV2(
                    taskType, taskSceneCode, UserIdMap.getCurrentUid()));
            if (MessageUtil.checkSuccess(TAG, alt)) {
                Log.farm("农场抽抽乐🧾完成[" + taskName + "]");
                return Outcome.DONE;
            }
            MessageUtil.checkResultCodeAndMarkTaskBlackList("OrchardChouChouLeTaskList", taskName, alt);
            if (MessageUtil.isRetryable(alt) || MessageUtil.isServerBusy(alt)) {
                return Outcome.RETRY;
            }
            // 400000040 不支持 rpc 调用 → 交回统一策略代为伪申报
            if (TaskAlternative.hit(alt, taskSceneCode)) {
                return Outcome.UNSUPPORTED;
            }
            return Outcome.UNABLE;
        } catch (Throwable t) {
            Log.err(TAG, "attemptChouChouLeFinish err:", t);
        }
        return Outcome.RETRY;
    }

    /** 打满判据：重拉乐园限定任务列表，读该任务的已做次数是否达上限。 */
    private boolean probeOrchardOptionalPlayExhausted(String sceneCode, String taskType) {
        try {
            JSONObject jo = new JSONObject(AntOrchardRpcCall.queryOptionalPlay());
            if (!MessageUtil.checkSuccess(TAG, jo) || !jo.has("taskTriggerPlayInfo")) {
                return false;
            }
            JSONObject playInfo = jo.optJSONObject("taskTriggerPlayInfo");
            JSONArray taskList = playInfo == null ? null : playInfo.optJSONArray("taskList");
            for (int i = 0; taskList != null && i < taskList.length(); i++) {
                JSONObject task = taskList.optJSONObject(i);
                if (task == null || !taskType.equals(task.optString("taskType"))
                        || !sceneCode.equals(task.optString("sceneCode"))) {
                    continue;
                }
                int limit = task.optInt("rightsTimesLimit", 0);
                return limit > 0 && task.optInt("rightsTimes", 0) >= limit;
            }
        } catch (Throwable t) {
            Log.err(TAG, "probeOrchardOptionalPlayExhausted err:", t);
        }
        return false;
    }

    /** 列表状态探针：重拉乐园限定任务列表，按 sceneCode+taskType 匹配该任务当前状态。 */
    private TaskAttemptPolicy.ProbeResult probeOrchardOptionalPlayStatus(String sceneCode, String taskType) {
        // 任务数组嵌在 taskTriggerPlayInfo 内层
        return TaskAttemptPolicy.probeByNestedList(TAG, AntOrchardRpcCall::queryOptionalPlay,
                jo -> MessageUtil.checkSuccess(TAG, jo),
                jo -> {
                    JSONObject playInfo = jo.optJSONObject("taskTriggerPlayInfo");
                    return playInfo == null ? null : playInfo.optJSONArray("taskList");
                },
                task -> taskType.equals(task.optString("taskType")) && sceneCode.equals(task.optString("sceneCode"))
                        ? task.optString("taskStatus") : null);
    }

    public static void initAntOrchardTaskListMap(boolean AutoAntOrchardTaskList, boolean orchardListTask, boolean orchardChouChouLe, boolean AutoOrchardChouChouLeTaskList) {
        try {
            //初始化AntOrchardTaskListMap
            AntOrchardTaskListMap.load();
            // 1. 定义黑名单（需要添加的任务）和白名单（需要移除的任务）
            // 注：浏览/外跳类、下载APP类不再预置拉黑，交由自动拉黑机制判定；
            // 需真实完成或存在风险的（旧衣回收、数码回收）保留
            // 预置黑名单登记在 MessageUtil（单一真相，配置页据此标注"默认"）
            Set<String> blackList = MessageUtil.presetBlackList("AntOrchard", "AntOrchardTaskList");
            // 可继续添加更多黑名单任务

            Set<String> whiteList = new HashSet<>();// 从黑名单中移除该任务
            //whiteList.add("逛一芝麻树");
            // 可继续添加更多白名单任务
            for (String task : blackList) {
                AntOrchardTaskListMap.add(task, task);
            }

            if (orchardListTask) {
                String result = AntOrchardRpcCall.orchardListTask();
                JSONObject jo = new JSONObject(result);
                if (MessageUtil.checkResultCode(TAG, jo)) {
                    JSONArray taskArray = jo.optJSONArray("taskList");
                    if (taskArray != null) {
                        for (int i = 0; i < taskArray.length(); i++) {
                            jo = taskArray.optJSONObject(i);
                            if (jo == null) {
                                continue;
                            }
                            JSONObject displayConfig = jo.optJSONObject("taskDisplayConfig");
                            if (displayConfig != null && displayConfig.has("title")) {
                                String title = displayConfig.optString("title", "");
                                if (!title.isEmpty()) {
                                    AntOrchardTaskListMap.add(title, title);
                                }
                            }
                        }
                    }
                }
                //保存任务到配置文件
                AntOrchardTaskListMap.save();
                Log.record("同步任务🉑农芭芭场肥料任务列表");

                //自动按模块初始化设定调整黑名单和白名单
                if (AutoAntOrchardTaskList) {
                    // 初始化黑白名单（使用集合统一操作）
                    ConfigV2 config = ConfigV2.INSTANCE;
                    ModelFields AntOrchard = config.getModelFieldsMap().get("AntOrchard");
                    SelectModelField AntOrchardTaskList = (SelectModelField) AntOrchard.get("AntOrchardTaskList");
                    if (AntOrchardTaskList == null) {
                        return;
                    }

                    // 2~4. 批量写回黑/白名单并保存
                    MessageUtil.syncTaskBlackList("芭芭农场肥料任务", "AntOrchardTaskList", blackList, whiteList, AntOrchardTaskList);
                }
            }

            // ============ 农场抽抽乐任务黑名单初始化 ============
            OrchardChouChouLeTaskListMap.load();
            // 预置黑名单登记在 MessageUtil（单一真相，配置页据此标注"默认"）
            Set<String> chouChouLeBlackList = MessageUtil.presetBlackList("AntOrchard", "OrchardChouChouLeTaskList");
            Set<String> chouChouLeWhiteList = new HashSet<>();
            if (orchardChouChouLe) {
                String res = AntOrchardRpcCall.enterDrawActivityantorchard("", "ANTORCHARD_DRAW_TIMES", "antorchard");
                JSONObject resData = new JSONObject(res);
                if (MessageUtil.checkSuccess(TAG, resData)) {
                    JSONArray drawSceneGroups = resData.optJSONArray("drawSceneGroups");
                    if (drawSceneGroups == null) {
                        JSONObject drawScene = resData.optJSONObject("drawScene");
                        if (drawScene != null) {
                            drawSceneGroups = new JSONArray();
                            drawSceneGroups.put(drawScene);
                        }
                    }
                    if (drawSceneGroups != null) {
                        for (int i = 0; i < drawSceneGroups.length(); i++) {
                            JSONObject drawScene = drawSceneGroups.optJSONObject(i);
                            if (drawScene == null) {
                                continue;
                            }
                            JSONObject drawActivity = drawScene.optJSONObject("drawActivity");
                            if (drawActivity == null) {
                                continue;
                            }
                            String sceneCode = drawActivity.optString("sceneCode");
                            String listRes = AntOrchardRpcCall.listTaskantorchard(sceneCode + "_TASK", "antorchard");
                            JSONObject listTask = new JSONObject(listRes);
                            if (MessageUtil.checkSuccess(TAG, listTask)) {
                                JSONArray taskList = listTask.optJSONArray("taskInfoList");
                                if (taskList != null) {
                                    for (int j = 0; j < taskList.length(); j++) {
                                        JSONObject taskInfo = taskList.optJSONObject(j);
                                        if (taskInfo == null) {
                                            continue;
                                        }
                                        JSONObject taskBaseInfo = taskInfo.optJSONObject("taskBaseInfo");
                                        if (taskBaseInfo == null) {
                                            continue;
                                        }
                                        JSONObject bizInfo = new JSONObject(taskBaseInfo.optString("bizInfo", "{}"));
                                        String taskName = bizInfo.optString("title");
                                        if (!taskName.isEmpty()) {
                                            OrchardChouChouLeTaskListMap.add(taskName, taskName);
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                OrchardChouChouLeTaskListMap.save();
                Log.record("同步任务🉑农场抽抽乐任务列表");
                if (AutoOrchardChouChouLeTaskList) {
                    ConfigV2 config = ConfigV2.INSTANCE;
                    ModelFields AntOrchardFields = config.getModelFieldsMap().get("AntOrchard");
                    SelectModelField OrchardChouChouLeTaskListField = (SelectModelField) AntOrchardFields.get("OrchardChouChouLeTaskList");
                    if (OrchardChouChouLeTaskListField == null) {
                        return;
                    }
                    MessageUtil.syncTaskBlackList("农场抽抽乐任务", "OrchardChouChouLeTaskList", chouChouLeBlackList, chouChouLeWhiteList, OrchardChouChouLeTaskListField);
                }
            }
        } catch (Throwable t) {
            Log.err(TAG, "initAntOrchardTaskListMap err:", t);
        }
    }

    /**
     * 处理可用场景列表
     */

    public static void initPlantScene(JSONObject jo) {
        try {
            JSONArray sceneArray = jo.getJSONArray("enableSwitchSceneList");
            if (sceneArray == null) {
                return;
            }
            PlantSceneIdMap.load();
            for (int i = 0; i < sceneArray.length(); i++) {
                String scene = sceneArray.getString(i);
                PlantSceneIdMap.add(scene, getSceneDisplayName(scene));
            }
            PlantSceneIdMap.save();
        } catch (Throwable t) {
            Log.err(TAG, "initPlantScene err:", t);
        }
    }

    private static String getSceneDisplayName(String scene) {
        switch (scene) {
            case "main": return "果树";
            case "yeb": return "金钱树";
            default: return scene;
        }
    }

    private void handleEnableScenes(JSONObject jo) {
        try {

            JSONArray sceneArray = jo.getJSONArray("enableSwitchSceneList");
            enableSceneList.clear();
            for (int i = 0; i < sceneArray.length(); i++) {
                String scene = sceneArray.getString(i);
                enableSceneList.add(scene);

                // 主场景处理
                if ("main".equals(scene)) {
                    if (jo.getString("currentPlantScene").equals(scene) || switchPlantScene(PlantScene.main)) {
                        // 处理限时挑战活动
                    }
                }

                // 余额宝场景处理
                if ("yeb".equals(scene)) {
                    JSONObject yebInfo = jo.getJSONObject("yebSceneActivityInfo");
                    if ("NOT_PLANTED".equals(yebInfo.getString("yebSceneStatus"))) {
                        enableSceneList.remove(scene);
                    } else if (yebInfo.optBoolean("revenueNotReceived")) {
                        queryYebRevenueDetail();
                    }
                }
            }
        } catch (Throwable t) {
            Log.err(TAG, "handleEnableScenes err:", t);
        }
    }

    /**
     * 处理淘宝数据（果树生长状态）
     */
    private void handleTaobaoData(String taobaoData) {
        try {
            JSONObject jo = new JSONObject(taobaoData);
            JSONObject plantInfo = jo.getJSONObject("gameInfo").getJSONObject("plantInfo");
            JSONObject seedStage = plantInfo.getJSONObject("seedStage");

            // 检查是否可兑换
            if (plantInfo.getBoolean("canExchange")) {
                Log.i("农场果树似乎可以兑换了！");
                Toast.show("芭芭农场果树似乎可以兑换了！");
            }
            // 更新施肥进度
            if (seedStage.has("totalValue")) {
                fertilizerProgress = seedStage.getInt("totalValue");
            }
        } catch (Throwable t) {
            Log.err(TAG, "handleTaoBaoData err:", t);
        }
    }

    /**
     * 助农刮刮卡：活动内每施肥5次自动送1张刮刮卡（每日获取上限服务端控制），活动结束未刮清零。
     * 独立开关控制：先领已达标的累计施肥成就，再按官方每批最多5张的批量接口刮掉存量卡；
     * 卡券/实物权益只进账户或邮箱，绝不在模块内自动下单购买。
     */
    private void handleSupportAgriScratch() {
        try {
            JSONObject lazyJo = parseJsonQuiet(AntOrchardRpcCall.orchardLazyIndex());
            String lazyPeriod = "";
            if (lazyJo != null && MessageUtil.checkSuccess(TAG, lazyJo)) {
                JSONObject lazySa = lazyJo.optJSONObject("supportAgriInfo");
                JSONObject lazyAct = lazySa != null ? lazySa.optJSONObject("activity") : null;
                if (lazyAct != null) {
                    lazyPeriod = lazyAct.optString("periodId", "");
                }
            }
            JSONObject detail = querySupportAgriDetail(lazyPeriod);
            if (detail == null) {
                return;
            }
            JSONObject activity = detail.optJSONObject("activity");
            if (activity == null) {
                return;
            }
            String periodId = activity.optString("periodId", "");
            String drawActivityId = activity.optString("drawActivityId", "");
            String drawScene = activity.optString("drawScene", "");
            long claimEnd = activity.optLong("claimEndTime", 0L);
            if (claimEnd > 0 && System.currentTimeMillis() > claimEnd) {
                Log.i(TAG, "助农刮刮卡本期已过领取截止时间，跳过");
                return;
            }
            if (periodId.isEmpty()) {
                return;
            }

            // 1. 累计施肥成就：仅领服务端标记 claimable 的阶段，并以回读状态确认
            JSONObject personal = detail.optJSONObject("personal");
            JSONArray stages = personal != null ? personal.optJSONArray("stages") : null;
            for (int i = 0; stages != null && i < stages.length(); i++) {
                JSONObject st = stages.optJSONObject(i);
                if (st == null || !st.optBoolean("claimable", false)) {
                    continue;
                }
                String stageId = st.optString("stageId", "");
                if (stageId.isEmpty()) {
                    continue;
                }
                JSONObject badge = st.optJSONObject("badge");
                JSONObject bdInfo = badge != null ? badge.optJSONObject("badgeDisplayInfo") : null;
                String stageName = bdInfo != null ? bdInfo.optString("medalName", "") : "";
                if (stageName.isEmpty()) {
                    stageName = "助农成就";
                }
                StringBuilder rw = new StringBuilder();
                JSONArray prizes = st.optJSONArray("prizes");
                for (int k = 0; prizes != null && k < prizes.length(); k++) {
                    JSONObject pz = prizes.optJSONObject(k);
                    if (pz == null) {
                        continue;
                    }
                    JSONObject pdi = pz.optJSONObject("prizeDisplayInfo");
                    String pn = pdi != null ? pdi.optString("name", "") : "";
                    if (pn.isEmpty() && pz.optInt("amount", 0) > 0) {
                        pn = pz.optInt("amount", 0) + "g肥料";
                    }
                    if (!pn.isEmpty()) {
                        if (rw.length() > 0) {
                            rw.append("、");
                        }
                        rw.append(pn);
                    }
                }
                String rewardText = rw.toString();
                JSONObject claimJo = parseJsonQuiet(AntOrchardRpcCall.claimSupportAgriReward(periodId, stageId));
                TimeUtil.sleep(900);

                JSONObject afterDetail = querySupportAgriDetail(periodId);
                boolean confirmed = false;
                if (afterDetail != null) {
                    detail = afterDetail;
                    JSONObject ap = afterDetail.optJSONObject("personal");
                    JSONArray as = ap != null ? ap.optJSONArray("stages") : null;
                    for (int j = 0; as != null && j < as.length(); j++) {
                        JSONObject s2 = as.optJSONObject(j);
                        if (s2 != null && stageId.equals(s2.optString("stageId")) && !s2.optBoolean("claimable", false)) {
                            confirmed = true;
                            break;
                        }
                    }
                } else {
                    confirmed = claimJo != null && MessageUtil.checkSuccess(TAG, claimJo);
                }
                if (confirmed) {
                    Log.farm("助农刮刮卡🎖️领取[" + stageName + "]"
                            + (rewardText.isEmpty() ? "获得奖励" : "获得[" + rewardText + "]"));
                } else {
                    Log.farm("助农刮刮卡⚠️未完成领取[" + stageName + "]，本次未确认到账");
                }
            }

            // 2. 刮刮卡：先同步抽奖资产再批量刮（每批最多5张与官方一键连刮一致），以回读剩余张数核对实刮数量
            String status = activity.optString("status", "");
            personal = detail.optJSONObject("personal");
            int remain = personal != null ? personal.optInt("availableDrawTimes", 0) : 0;
            boolean canDrawPhase = "COUNTING".equals(status) || "ENDING".equals(status);
            if (!canDrawPhase || remain <= 0 || drawActivityId.isEmpty() || drawScene.isEmpty()) {
                if (remain > 0) {
                    Log.i(TAG, "助农刮刮卡当前阶段[" + status + "]不可刮，剩[" + remain + "]张留待后续");
                }
                return;
            }
            JSONObject enterJo = parseJsonQuiet(AntOrchardRpcCall.enterSupportAgriDraw(drawActivityId, drawScene));
            if (enterJo != null && enterJo.has("drawAsset")) {
                JSONObject asset = enterJo.optJSONObject("drawAsset");
                if (asset != null && asset.optInt("blance", -1) >= 0) {
                    remain = asset.optInt("blance", remain);
                }
            }
            final int startRemain = remain;
            long totalManure = 0;
            int otherPrizeCount = 0;
            int failStreak = 0;
            int guard = 0;
            final int maxBatch = Math.min(120, startRemain / 5 + 20);
            while (remain > 0 && guard++ < maxBatch) {
                if (Thread.currentThread().isInterrupted()) {
                    break;
                }
                int times = Math.min(remain, 5);
                JSONObject bJo = parseJsonQuiet(AntOrchardRpcCall.batchDrawSupportAgri(drawActivityId, drawScene, times));
                if (bJo != null && MessageUtil.checkSuccess(TAG, bJo)) {
                    JSONArray list = bJo.optJSONArray("drawResultList");
                    for (int k = 0; list != null && k < list.length(); k++) {
                        JSONObject item = list.optJSONObject(k);
                        JSONObject pv = item != null ? item.optJSONObject("prizeVO") : null;
                        if (pv == null) {
                            continue;
                        }
                        String pName = pv.optString("prizeName", pv.optString("prizePopDesc", ""));
                        String pId = pv.optString("prizeId", "").toLowerCase(Locale.ROOT);
                        long cnt = 0;
                        try {
                            cnt = Long.parseLong(pv.optString("decideAwardCount", "0").trim());
                        } catch (Throwable ignored) {
                        }
                        // 直接肥料按克累计（名称含肥或标识为肥料且非券类）；券与购买权益只计数不写克数
                        boolean isManure = !pName.contains("券") && !pName.contains("折")
                                && (pName.contains("肥") || pId.contains("feiliao") || pId.contains("manure"));
                        if (isManure && cnt > 0) {
                            totalManure += cnt;
                        } else {
                            otherPrizeCount++;
                        }
                    }
                    JSONObject asset = bJo.optJSONObject("drawAsset");
                    if (asset != null && asset.optInt("blance", -1) >= 0) {
                        remain = asset.optInt("blance", remain - times);
                    } else {
                        remain = Math.max(0, remain - times);
                    }
                    failStreak = 0;
                } else {
                    failStreak++;
                    if (failStreak >= 2) {
                        Log.i(TAG, "助农刮刮卡连续批次未成功，提前结束本轮剩余刮卡");
                        break;
                    }
                    TimeUtil.sleep(2000);
                    continue;
                }
                TimeUtil.sleep(900);
            }
            if (Thread.currentThread().isInterrupted()) {
                return;
            }
            JSONObject endDetail = querySupportAgriDetail(periodId);
            if (endDetail != null && endDetail.optJSONObject("personal") != null) {
                remain = Math.max(0, endDetail.optJSONObject("personal").optInt("availableDrawTimes", remain));
            }
            int used = Math.max(0, startRemain - remain);
            if (used > 0) {
                StringBuilder sb = new StringBuilder("助农刮刮卡🎰刮开[" + used + "张]");
                if (totalManure > 0) {
                    sb.append("#获得[").append(totalManure).append("g肥料]");
                }
                if (otherPrizeCount > 0) {
                    sb.append("#另得[卡券/权益*").append(otherPrizeCount).append("]");
                }
                if (remain > 0) {
                    sb.append("#剩余待刮[").append(remain).append("张]");
                }
                Log.farm(sb.toString());
            } else if (startRemain > 0) {
                Log.farm("助农刮刮卡⚠️未完成刮奖[" + startRemain + "张本次未能刮出]");
            }
        } catch (Throwable t) {
            Log.err(TAG, "handleSupportAgriScratch err:", t);
        }
    }

    private JSONObject querySupportAgriDetail(String periodId) {
        JSONObject jo = parseJsonQuiet(AntOrchardRpcCall.querySupportAgriActivity(periodId));
        return jo != null && MessageUtil.checkSuccess(TAG, jo) ? jo : null;
    }

    private static JSONObject parseJsonQuiet(String s) {
        try {
            return s == null || s.trim().isEmpty() ? null : new JSONObject(s);
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * 农场施肥逻辑
     */
    private void orchardSpreadManure() {
        try {
            spreadLimitLoggedThisRun = false;
            spreadShortageLoggedThisRun = false;
            spreadHappyPoint = -1;
            spreadWateringCost = -1;
            // 轮次上限兜底：每轮最多施肥一次，按「上限/批量步长 + 余量」估算并留足两场景的量
            final int MAX_SPREAD_ROUND = (MAIN_SPREAD_DAILY_LIMIT / BATCH_SPREAD_SIZE + 10) * 8;
            int round = 0;
            for (; round < MAX_SPREAD_ROUND; round++) {
                boolean hasSpread = false;
                boolean anySceneQualified = false;
                // 遍历可用场景进行施肥
                for (PlantScene scene : PlantScene.getEntries()) {
                    if (enableSceneList.contains(scene.name()) && orchardSpreadManureSceneList.contains(scene.name()) && targetSpreadTimes() > 0) {
                        anySceneQualified = true;
                        // 切换场景
                        if (!switchPlantScene(scene)) {
                            Log.record("农场施肥⏭️切换场景失败[" + scene.name() + "]");
                            continue;
                        }
                        // 检查是否可施肥
                        if (!canSpreadManure(scene)) {
                            continue;
                        }
                        // 执行施肥
                        if (doSpreadManure(scene)) {
                            hasSpread = true;
                            break;
                        }
                    }
                }

                // 场景没对上（服务端未下发该场景/配置里没勾）时静默跳过，留一行便于定位
                if (!anySceneQualified) {
                    Log.record("农场施肥⏭️场景未启用#可用" + enableSceneList + "#配置" + orchardSpreadManureSceneList);
                }

                // 查询施肥活动奖励
                querySpreadManureActivity();

                // 等待间隔时间
                int interval = executeInterval.getValue() != null ? executeInterval.getValue() : 500;
                TimeUtil.sleep(interval);

                if (!hasSpread) {
                    break;
                }
            }
            if (round >= MAX_SPREAD_ROUND) {
                Log.record("农场施肥⏭️已达单轮循环上限[" + MAX_SPREAD_ROUND + "]，本轮停止");
            }
        } catch (Throwable t) {
            Log.err(TAG, "orchardSpreadManure err:", t);
        }
    }

    /**
     * 执行施肥操作
     */
    private boolean doSpreadManure(PlantScene scene) {
        try {
            String sceneName = scene.name();
            String wua = getWua();
            String result = AntOrchardRpcCall.orchardSpreadManure(sceneName, spreadUseBatchThisTime, wua);
            JSONObject jo = new JSONObject(result);

            // 场景侧的业务拒绝（P03 场景未就绪 / P14 摇钱树已达持仓金额上限）再请求也不会变，
            // 打当日标记后当天不再重放批量请求，也避免被当成 error 打印
            String resultCode = jo.optString("resultCode", "");
            if ("P03".equals(resultCode) || "P14".equals(resultCode)) {
                Status.flagToday("spreadManureLimit:" + sceneName, userId);
                Log.record("农场施肥⏭️[" + sceneName + "]被拒：" + jo.optString("memo", resultCode));
                return false;
            }

            if (!MessageUtil.checkResultCode(TAG, jo)) {
                return false;
            }

            JSONObject taobaoData = new JSONObject(jo.getString("taobaoData"));
            int cost = taobaoData.getInt("currentCost");
            boolean batch = spreadUseBatchThisTime;
            Log.farm("芭芭农场🌳" + scene.nickname() + "施肥#消耗[" + cost + "g肥料]"
                    + (batch ? "#一键5次" : "") + "#目标[" + targetSpreadTimes() + "次]");

            // 检查施肥进度：单次只加 0.01%(1) 或 一键5次只加 0.05%(5) 即被限制施肥，当天不再施肥。
            // 这是**风控信号**：服务端受理了请求却只让进度挪最小一格，继续施只会白耗肥料，故当日停。
            if (taobaoData.has("currentStage")) {
                JSONObject stage = taobaoData.getJSONObject("currentStage");
                int newProgress = stage.optInt("totalValue", fertilizerProgress);
                int delta = newProgress - fertilizerProgress;
                int spreadTimes = batch ? BATCH_SPREAD_SIZE : 1;
                // delta 为负＝跨场景或基线过期，不作判据（判了会把没被限制的场景也停掉）
                if (delta >= 0 && delta <= spreadTimes) {
                    Log.record("施肥" + (batch ? "一键5次只加0.05%" : "1次只加0.01%") + "进度今日停止施肥！");
                    Status.flagToday("spreadManureLimit:" + sceneName, userId);
                }
                fertilizerProgress = newProgress;
            }
            return true;
        } catch (Throwable t) {
            Log.err(TAG, "doSpreadManure err:", t);
            return false;
        }
    }


    public String getWua() {
        if (wuaList == null) {
            try {
                String content = FileUtil.readFromFile(FileUtil.getWuaFile());
                if (content != null && !content.trim().isEmpty()) {
                    wuaList = content.split("\n");
                } else {
                    wuaList = new String[0];
                }
            } catch (Throwable ignored) {
                wuaList = new String[0];
            }
        }
        if (wuaList.length > 0) {
            // 修复：修正数组索引边界
            int index = RandomUtil.nextInt(0, wuaList.length);
            return wuaList[index];
        }
        return ""; // 返回空字符串而不是null
    }

    /** 服务端每日施肥次数名义上限（单次计，`wateringLeftTimes` 是剩余次数） */
    private static final int MAIN_SPREAD_DAILY_LIMIT = 200;

    /** 一键施肥一次顶 5 次（服务端按单次累加已施肥次数） */
    private static final int BATCH_SPREAD_SIZE = 5;

    /**
     * 利用边界漏洞可达的实际日上限：已施肥达 {@code MAIN_SPREAD_DAILY_LIMIT - 1}（199）次后，
     * 再用一次「一键5次」批量，服务端允许该批量 5 次全部生效，总次数 = 199 + 5 = 204。
     * 主场景与余额宝(yeb)场景通用。
     */
    private static final int MAIN_SPREAD_BURST_LIMIT = MAIN_SPREAD_DAILY_LIMIT - 1 + BATCH_SPREAD_SIZE; // 199 + 5 = 204

    /**
     * 「每日次数」折算成服务端的单次施肥次数目标，封顶漏洞可达上限 204。
     * <p>开启一键5次时由 {@link #shouldBatchSpread} 决定批量时机，恰好推进到该目标；
     * 未开启则全程单次推进。
     */
    private int targetSpreadTimes() {
        Integer limit = orchardSpreadManureCount.getValue();
        int times = limit == null ? 0 : Math.max(limit, 0);
        return Math.min(times, MAIN_SPREAD_BURST_LIMIT);
    }

    /**
     * 批量对齐目标：配到名义上限 200 时取漏洞上限 204，其余取配置值本身。
     */
    private static int batchAlignTarget(int limit) {
        return limit >= MAIN_SPREAD_DAILY_LIMIT ? MAIN_SPREAD_BURST_LIMIT : limit;
    }

    /**
     * 本次是否走一键5次：对齐目标的剩余次数恰为 5 的整数倍时才发批量，
     * 余数先由单次补足，因此总数精确落在对齐目标上且不会越过（服务端已有非整倍数计数也能自适应）。
     */
    private static boolean shouldBatchSpread(int limit, int usedTimes) {
        int remain = batchAlignTarget(limit) - usedTimes;
        return remain > 0 && remain % BATCH_SPREAD_SIZE == 0;
    }

    /** 肥料不足只播报一次：两个场景同池，另一个场景不再重复同一事实 */
    private static void logSpreadShortage(int happyPoint, int needCost) {
        if (spreadShortageLoggedThisRun) {
            return;
        }
        spreadShortageLoggedThisRun = true;
        Log.record("农场施肥⏭️肥料不足[" + happyPoint + "/" + needCost + "g]");
    }

    /**
     * 检查是否可以施肥
     */
    private boolean canSpreadManure(PlantScene scene) {
        // 检查是否达到今日限制
        if (Status.hasFlagToday("spreadManureLimit:" + scene.name())) {
            return false;
        }

        int limit = targetSpreadTimes();
        if (limit <= 0) {
            return false;
        }

        try {
            switch (scene) {
                case main:
                    // 主场景施肥检查
                    JSONObject mainAccount = new JSONObject(AntOrchardRpcCall.orchardSyncIndex());
                    if (!MessageUtil.checkResultCode(TAG, mainAccount)) {
                        return false;
                    }
                    JSONObject accountInfo = mainAccount.getJSONObject("farmMainAccountInfo");
                    int happyPoint = Integer.parseInt(accountInfo.getString("happyPoint"));
                    int wateringCost = accountInfo.getInt("wateringCost");
                    spreadHappyPoint = happyPoint;
                    spreadWateringCost = wateringCost;
                    int leftTimes = accountInfo.getInt("wateringLeftTimes");
                    int usedTimes = MAIN_SPREAD_DAILY_LIMIT - leftTimes;

                    // 剩余次数为 5 的整数倍时才批量，余数先单次补足，总数精确且不会越过；
                    // 配到 200 时对齐目标取漏洞上限 204，计数序列 4,9,…,199,204 恰在 199 处 +5 突破
                    boolean batch = Boolean.TRUE.equals(useBatchSpread.getValue())
                            && shouldBatchSpread(limit, usedTimes);
                    // 一键5次时服务端一次要消耗 5 倍肥料，余额判据必须按批量算，否则会发出注定失败的请求
                    int needCost = batch ? wateringCost * BATCH_SPREAD_SIZE : wateringCost;
                    if (happyPoint < needCost) {
                        if (batch) {
                            // 肥料不足 5 倍：退回单次（若还能施单次）
                            batch = false;
                            needCost = wateringCost;
                            if (happyPoint < needCost) {
                                logSpreadShortage(happyPoint, needCost);
                                return false;
                            }
                        } else {
                            logSpreadShortage(happyPoint, needCost);
                            return false;
                        }
                    }
                    if (usedTimes >= limit) {
                        if (!spreadLimitLoggedThisRun) {
                            spreadLimitLoggedThisRun = true;
                            Log.record("农场施肥⏭️已达次数上限[" + usedTimes + "/" + limit + "]");
                        }
                        return false;
                    }
                    spreadUseBatchThisTime = batch;
                    return true;

                case yeb:
                    // 余额宝场景施肥检查
                    JSONObject yebProgress = new JSONObject(AntOrchardRpcCall.orchardIndex());
                    if (!MessageUtil.checkResultCode(TAG, yebProgress) || !yebProgress.has("yebScenePlantInfo")) {
                        return false;
                    }
                    JSONObject progressInfo = yebProgress.getJSONObject("yebScenePlantInfo").getJSONObject("plantProgressInfo");
                    int currentProgress = progressInfo.getInt("spreadProgress");

                    // 与主场景同一套对齐规则；余额宝同样适用 199+5 漏洞
                    boolean batchY = Boolean.TRUE.equals(useBatchSpread.getValue())
                            && shouldBatchSpread(limit, currentProgress);
                    // 只有批量需要 5 倍余额，才额外查一次主账号；单次直接用 main 场景已缓存的余额
                    if (batchY) {
                        JSONObject yebMain = new JSONObject(AntOrchardRpcCall.orchardSyncIndex());
                        if (!MessageUtil.checkResultCode(TAG, yebMain)) {
                            // 同步校验失败拿不到余额：保守退回单次，避免发出注定失败的 5 倍批量
                            batchY = false;
                        } else {
                            JSONObject yai = yebMain.getJSONObject("farmMainAccountInfo");
                            spreadHappyPoint = Integer.parseInt(yai.getString("happyPoint"));
                            spreadWateringCost = yai.getInt("wateringCost");
                            if (spreadHappyPoint < spreadWateringCost * BATCH_SPREAD_SIZE) {
                                // 肥料不足 5 倍：退回单次
                                batchY = false;
                            }
                        }
                    }
                    // 肥料与主账号同池：单次也用同一余额判据，否则会发出注定被拒的请求（余额未知时不拦）
                    if (spreadHappyPoint >= 0 && spreadWateringCost >= 0) {
                        int needCostY = batchY ? spreadWateringCost * BATCH_SPREAD_SIZE : spreadWateringCost;
                        if (spreadHappyPoint < needCostY) {
                            logSpreadShortage(spreadHappyPoint, needCostY);
                            return false;
                        }
                    }
                    // 修正原 `limit < dailyLimit`：允许推进到漏洞上限 204（dailyLimit 名义 200），避免 yeb 完全不施肥
                    if (currentProgress >= limit) {
                        return false;
                    }
                    spreadUseBatchThisTime = batchY;
                    return true;

                default:
                    return false;
            }
        } catch (Throwable t) {
            Log.err(TAG, "canSpreadManure err:", t);
            return false;
        }
    }

    /**
     * 切换种植场景
     */
    private boolean switchPlantScene(PlantScene scene) {
        try {
            String sceneName = scene.name();
            String result = AntOrchardRpcCall.switchPlantScene(sceneName);
            return MessageUtil.checkResultCode(TAG, new JSONObject(result));
        } catch (Throwable t) {
            Log.err(TAG, "switchPlantScene err:", t);
            return false;
        }
    }

    /**
     * 查询施肥活动奖励
     */
    private void querySpreadManureActivity() {
        try {
            JSONObject jo = new JSONObject(AntOrchardRpcCall.orchardIndex());
            if (MessageUtil.checkResultCode(TAG, jo) && jo.has("spreadManureActivity")) {
                JSONObject activity = jo.getJSONObject("spreadManureActivity");
                JSONObject stage = activity.getJSONObject("spreadManureStage");
                if ("FINISHED".equals(stage.getString("status"))) {
                    String sceneCode = stage.getString("sceneCode");
                    String taskType = stage.getString("taskType");
                    String result = AntOrchardRpcCall.receiveTaskAward(sceneCode, taskType);
                    JSONObject awardJo = new JSONObject(result);
                    if (MessageUtil.checkResultCode(TAG, awardJo)) {
                        int awardCount = awardJo.getInt("incAwardCount");
                        Log.farm("芭芭农场🎁丰收礼包#获得[" + awardCount + "g肥料]");
                    } else {
                        // 领奖收口：先按列表复核"已领到"，未确认才交自动拉黑
                        TaskAward.confirmReceivedOrBlackList("芭芭农场🎁丰收礼包",
                                k -> probeSpreadManureStageStatus(), taskType, "丰收礼包",
                                () -> MessageUtil.checkResultCodeAndMarkTaskBlackList(
                                        "AntOrchardTaskList", "丰收礼包", awardJo),
                                msg -> Log.farm(msg));
                    }
                }
            }
        } catch (Throwable t) {
            Log.err(TAG, "querySpreadManureActivity err:", t);
        }
    }

    /** 收肥料厂已产出的肥料锅：canCollect 为 true 表示有达门槛锅；G03「太少」跳过该锅，其它失败本轮停止不重刷。 */
    private void collectOrchardManurePots(JSONObject listJo) {
        try {
            JSONObject mf = listJo.optJSONObject("manureFactory");
            if (mf == null || !mf.optBoolean("canCollect", false)) {
                return;
            }
            JSONObject manure = mf.optJSONObject("manure");
            JSONArray pots = manure == null ? null : manure.optJSONArray("manurePotList");
            if (pots == null || pots.length() == 0) {
                return;
            }
            int potCount = 0;
            long totalNum = 0L;
            for (int i = 0; i < pots.length(); i++) {
                JSONObject pot = pots.optJSONObject(i);
                if (pot == null || pot.optLong("manurePotNum", 0L) <= 0L) {
                    continue;
                }
                String potNo = pot.optString("manurePotNO", "");
                if (potNo.isEmpty()) {
                    continue;
                }
                JSONObject res = new JSONObject(AntOrchardRpcCall.collectManurePot(potNo));
                if (res.optBoolean("success", false) && "100".equals(res.optString("resultCode", ""))) {
                    potCount++;
                    totalNum += (long) res.optDouble("collectManurePotNum", 0d);
                } else if ("G03".equals(res.optString("resultCode", ""))) {
                    TimeUtil.sleep(500);
                    continue;
                } else {
                    Log.i(TAG, "肥料厂收肥本轮暂停#稍后轮次再试");
                    break;
                }
                TimeUtil.sleep(800);
            }
            if (potCount > 0) {
                Log.farm("肥料厂收肥🧹收取[" + potCount + "个]肥料锅#获得肥料[" + totalNum + "]");
            }
        } catch (Throwable t) {
            Log.err(TAG, "collectOrchardManurePots err:", t);
        }
    }

    /**
     * 农场任务列表处理
     */
    private void orchardListTask() {
        try {
            String result = AntOrchardRpcCall.orchardListTask();
            JSONObject jo = new JSONObject(result);
            if (!MessageUtil.checkResultCode(TAG, jo)) {
                return;
            }
            collectOrchardManurePots(jo);

            boolean inTeam = jo.optBoolean("inTeam", false);
            Log.record(inTeam ? "当前为芭芭农场 team 模式（合种/帮帮种已开启）" : "当前为普通单人农场模式");

            // 处理签到任务
            if (jo.has("signTaskInfo")) {
                handleSignTask(jo.getJSONObject("signTaskInfo"));
            }

            // 处理任务列表
            JSONArray taskArray = jo.getJSONArray("taskList");
            handleTaskList(taskArray);

            // 触发已完成任务的奖励
            triggerTbTask();
        } catch (Throwable t) {
            Log.err(TAG, "orchardListTask err:", t);
        }
    }

    /**
     * 处理签到任务
     */
    private void handleSignTask(JSONObject signInfo) {
        if (Status.hasFlagToday("orchardSign")) {
            return;
        }

        try {
            JSONObject currentSign = signInfo.getJSONObject("currentSignItem");
            if (currentSign.getBoolean("signed")) {
                Log.record("农场今日已签到");
                Status.flagToday("orchardSign", userId);
                return;
            }

            // 执行签到
            String result = AntOrchardRpcCall.orchardSign();
            JSONObject signJo = new JSONObject(result);
            if (MessageUtil.checkResultCode(TAG, signJo)) {
                JSONObject newSignInfo = signJo.getJSONObject("signTaskInfo").getJSONObject("currentSignItem");
                int continuousDays = newSignInfo.getInt("currentContinuousCount");
                int award = newSignInfo.getInt("awardCount");
                Log.farm("农场任务📅七天签到[第" + continuousDays + "天]#获得[" + award + "g肥料]");
                Status.flagToday("orchardSign", userId);
            }
        } catch (Throwable t) {
            Log.err(TAG, "handleSignTask err:", t);
        }
    }

    /**
     * 处理任务列表
     */
    private void handleTaskList(JSONArray taskArray) {
        try {
            for (int i = 0; i < taskArray.length(); i++) {
                JSONObject jo = taskArray.getJSONObject(i);
                String taskStatus = jo.getString("taskStatus");
                if (TaskStatus.RECEIVED.name().equals(taskStatus)) {
                    continue;
                }

                // 跳过黑名单任务
                String groupId = jo.optString("groupId", "");
                JSONObject displayConfig = jo.optJSONObject("taskDisplayConfig");
                String title = displayConfig != null ? displayConfig.optString("title", "未知任务") : "未知任务";
                if (AntOrchardTaskList.getValue().contains(title)) {
                    continue;
                }

                if (TaskStatus.TODO.name().equals(taskStatus)) {
                    // 底线：交易/支付类任务一律不申报、一次即**永久**拉黑。
                    // taskId 与 groupId 都查（服务端两处键名不统一：ORCHARD_NORMAL_CHONGZHI9 /
                    // ORCHARD_NCLY_CHARGE1_XDDQ 这类"充值"任务正是靠这两个键识别的）。
                    if (TaskAlternative.isTransactionTask(jo.optString("taskId"))
                            || TaskAlternative.isTransactionTask(groupId)) {
                        MessageUtil.MarkTaskBlackListPermanent("AntOrchard", "AntOrchardTaskList",
                                "农场肥料任务", title);
                        Log.farm("肥料任务⏭️交易/履约类[" + title + "]#不申报，已永久拉黑");
                        continue;
                    }
                    // 本日已按列表核对通过：不再重复上报（省一轮全量重做）。
                    // 但**多次任务**（rightsTimes < rightsTimesLimit）还有剩余次数时不能跳过——
                    // 否则当天只做成第一次就卡住，永远推不满。
                    int rightsTimes = jo.optInt("rightsTimes", 0);
                    int rightsTimesLimit = jo.optInt("rightsTimesLimit", 0);
                    boolean exhausted = rightsTimesLimit > 0 && rightsTimes >= rightsTimesLimit;
                    if (exhausted && TaskAlternative.verifiedToday(jo.optString("taskId"))) {
                        continue;
                    }
                    if (!finishOrchardTask(jo)) {
                        continue;
                    }
                    TimeUtil.sleep(500);
                }

                // 处理已完成的任务奖励（已在triggerTbTask中统一处理）
            }
            // 本日已完成的不再重复上报：静默（每轮恒定的状态，模块汇总行已交代本轮跑过）。
            // 首轮做成时的「肥料任务🧾完成[…]第N次」由 finishTaskTwice 打，那才是结果，照常保留。
            // 核对本轮 doFarmTask 的结果（响应不可信，以任务列表为准）
            verifyPendingTasksByList();
        } catch (Throwable t) {
            Log.err(TAG, "handleTaskList err:", t);
        }
    }

    /**
     * 多档浮球浏览任务（如「玩一玩xx」多档访问即得）：按「TODO 推一档 → FINISHED 领档 → 回 TODO 下一档」循环推满。
     * <p>每次 finish 后列表先变 FINISHED，领档走 triggerTbTask 后才结算并回 TODO；只发一次循环不够，必须逐档领。
     */
    private boolean runOrchardMultiStageFloat(JSONObject task, String title, String sceneCode, String taskId) {
        try {
            String plantType = task.optString("taskPlantType", "ANTIEP");
            int gotBefore = task.optInt("alreadyReceiveAwardCount", 0);
            int rightsBefore = task.optInt("rightsTimes", 0);
            final JSONObject[] lastItem = new JSONObject[1];
            GameTask.MultiStageResult ms = GameTask.runMultiStageTask(
                    () -> {
                        try {
                            JSONObject jo = new JSONObject(AntOrchardRpcCall.orchardListTask());
                            JSONObject found = GameTask.findInArray(jo.optJSONArray("taskList"), "taskId", taskId);
                            lastItem[0] = found;
                            return found;
                        } catch (Throwable t) {
                            return null;
                        }
                    },
                    () -> AntOrchardRpcCall.finishTask(sceneCode, taskId),
                    () -> {
                        try {
                            JSONObject jo = new JSONObject(AntOrchardRpcCall.triggerTbTask(taskId, plantType));
                            return MessageUtil.checkResultCode(TAG, jo);
                        } catch (Throwable t) {
                            return false;
                        }
                    });
            int afterGot = lastItem[0] != null
                    ? lastItem[0].optInt("alreadyReceiveAwardCount", gotBefore) : gotBefore;
            int gained = Math.max(0, afterGot - gotBefore);
            if (gained > 0) {
                Log.farm("肥料领取🎖️任务[" + title + "]奖励#获得[" + gained + "g]");
            }
            if (ms.finishedAll) {
                Status.flagToday("orchard::tbAward::" + taskId, userId);
                Log.farm("肥料任务🧾️完成[" + title + "]");
                return true;
            }
            return ms.rightsTimes > rightsBefore || gained > 0;
        } catch (Throwable t) {
            Log.err(TAG, "runOrchardMultiStageFloat err:", t);
            return false;
        }
    }

    /**
     * 完成农场任务
     */
    private boolean finishOrchardTask(JSONObject task) {
        try {
            if (!task.has("taskDisplayConfig")) {
                return false;
            }
            if (!task.getJSONObject("taskDisplayConfig").has("title")) {
                return false;
            }
            String title = task.getJSONObject("taskDisplayConfig").getString("title");
            String actionType = task.getString("actionType");
            String sceneCode = task.optString("sceneCode");
            String taskId = task.optString("taskId");

            // 多档浮球浏览任务（MULTI_STAGE / _FLOATBALL）：一档一结并领档，不走动作码也不被游戏上报分支短路
            if ("MULTI_STAGE".equals(actionType) || taskId.contains("FLOATBALL")) {
                return runOrchardMultiStageFloat(task, title, sceneCode, taskId);
            }

            // 游戏类任务统一走游戏上报入口（农场的游戏订单类常被标成 VISIT，所以不能按 actionType 排除；
            // 浏览类由入口内的标题判据排除后仍走下方原流程）
            {
                final String taskKey = taskId;
                GameTask.GameReportOutcome gameOutcome = GameTask.handleTargetUrlTask(
                        task.getJSONObject("taskDisplayConfig").optString("targetUrl", ""),
                        "nongchangleyuan", taskKey, title,
                        GameTask.buildTaskHint(title, task.getJSONObject("taskDisplayConfig")),
                        () -> TaskAttemptPolicy.isDone(probeOrchardTaskAwardStatus(taskKey)),
                        0, new GameTask.BlacklistTarget("AntOrchardTaskList", title));
                if (gameOutcome != GameTask.GameReportOutcome.NOT_GAME) {
                    if (gameOutcome == GameTask.GameReportOutcome.COMPLETED) {
                        Log.farm("肥料任务🧾️完成[" + title + "]");
                    }
                    return true;
                }
            }

            // 处理广告任务（VISIT、XLIGHT类型）
            if ("VISIT".equals(actionType) || "XLIGHT".equals(actionType)) {
                int rightsTimes = task.optInt("rightsTimes", 0);
                int rightsTimesLimit = task.optInt("rightsTimesLimit", 0);

                // 从extend字段获取限制次数
                JSONObject extend = task.optJSONObject("extend");
                if (extend != null && rightsTimesLimit <= 0) {
                    String limitStr = extend.optString("rightsTimesLimit", "");
                    if (!limitStr.isEmpty()) {
                        try {
                            rightsTimesLimit = Integer.parseInt(limitStr);
                        } catch (Exception ignored) {
                            // 坏值等于没给：这条任务会被当单档跑，必须留痕
                            Log.i(TAG, "rightsTimesLimit 非法，按单档处理: " + limitStr);
                        }
                    }
                }

                int timesToDo = (rightsTimesLimit > 0) ? (rightsTimesLimit - rightsTimes) : 1;
                if (timesToDo <= 0) {
                    return true;
                }

                for (int cnt = 0; cnt < timesToDo; cnt++) {
                    // taskId 当作 taskType 传给 finishTask（该 RPC 的参数名就叫 taskType）
                    String via = finishTaskTwice(sceneCode, title, taskId);
                    if (via != null) {
                        // 响应成功 ≠ 服务端已推进：部分任务回成功但任务仍 0/N（如"逛一逛快手/逛一逛淘宝拍照"）
                        // 故不再按响应打「完成」，交 verifyPendingTasksByList 用任务列表定论
                        // （做成→打当日标记；没做成→交自动拉黑），避免假完成与每轮重刷。
                        Log.farm("肥料任务🕓已触发[" + title + "]第" + (rightsTimes + cnt + 1) + "次#" + via
                                + "，结果以任务列表为准");
                        pendingVerifyTasks.put(taskId, title);
                    } else {
                        break;
                    }
                    TimeUtil.sleep(500);
                }
                return true;
            }

            // 游戏内行为类任务（非 VISIT/XLIGHT 浏览打开类）：统一游戏上报（厂商动作码 + 游戏行为兜底），
            // 处理触发型任务
            if ("TRIGGER".equals(actionType) || "ADD_HOME".equals(actionType) || "PUSH_SUBSCRIBE".equals(actionType)) {
                // taskId 当作 taskType 传递。同 VISIT：响应成功 ≠ 服务端已推进
                // （"试玩农场爆款游戏"回成功但任务仍 0/1），故不按响应打「完成」，
                // 交 verifyPendingTasksByList 用任务列表定论。
                String via = finishTaskTwice(sceneCode, title, taskId);
                if (via != null) {
                    Log.farm("肥料任务🕓已触发[" + title + "]#" + via + "，结果以任务列表为准");
                    pendingVerifyTasks.put(taskId, title);
                }
                return true;
            }

            // 兜底：actionType 未知（SYSTEM_SWITCH / ANTFARM_COLLECT_MANURE / ANTFOREST_DEFOLIATION /
            // JUMP / P2P_NEW / GAME_CENTER 等）。这类任务多为"外跳打开淘宝/Tmall 页"或需真人操作，
            // finishTask/doFarmTask 的**响应会撒谎**——回成功但任务仍 0/N（如"去淘宝农场得肥料"
            // 需真打开淘宝页，Alipay 侧根本没有完成 RPC）。
            // 故不再按响应打「完成」：触发后统一交 verifyPendingTasksByList 用任务列表定论
            // （做成→打当日标记；没做成→交自动拉黑），并打当日标记避免同一天每轮重发、刷屏。
            // 多阶段任务（如玩一玩小游戏，访问即得、最多 3500 肥）按 rightsTimesLimit - rightsTimes 循环推满；
            // 单阶段任务循环 1 次，行为不变。上限 100：当 rightsTimesLimit 以肥料额编码时避免循环爆量。
            if (Status.hasFlagToday("orchard::fallback::" + taskId)) {
                return true;
            }
            Status.flagToday("orchard::fallback::" + taskId);
            int fbRights = task.optInt("rightsTimes", 0);
            int fbLimit = task.optInt("rightsTimesLimit", 0);
            JSONObject fbExtend = task.optJSONObject("extend");
            if (fbExtend != null && fbLimit <= 0) {
                String fbLimitStr = fbExtend.optString("rightsTimesLimit", "");
                if (!fbLimitStr.isEmpty()) {
                    try {
                        fbLimit = Integer.parseInt(fbLimitStr);
                    } catch (Exception ignored) {
                        Log.i(TAG, "rightsTimesLimit 非法，按单档处理: " + fbLimitStr);
                    }
                }
            }
            int fbTimes = (fbLimit > 0) ? Math.min(100, Math.max(1, fbLimit - fbRights)) : 1;
            for (int cnt = 0; cnt < fbTimes; cnt++) {
                String via = finishTaskTwice(sceneCode, title, taskId);
                if (via != null) {
                    Log.farm("肥料任务🕓已触发[" + title + "]第" + (fbRights + cnt + 1) + "次#" + via + "，结果以任务列表为准");
                    pendingVerifyTasks.put(taskId, title);
                } else {
                    break;
                }
                TimeUtil.sleep(500);
            }
            return true;
        } catch (Throwable t) {
            Log.err(TAG, "finishOrchardTask err:", t);
            return false;
        }
    }

    /**
     * `doFarmTask` 已发出、但响应不足以判定成败的任务：{@code taskId -> 标题}。
     * <p>由 {@link #verifyPendingTasksByList()} 在列表处理完后用任务列表状态核对。
     */
    private static final LinkedHashMap<String, String> pendingVerifyTasks = new LinkedHashMap<>();

    /** 同轮核对配置（见 TaskAlternative.verify） */
    private static final TaskAlternative.VerifyConfig VERIFY_CFG = new TaskAlternative.VerifyConfig(
            "AntOrchard", "AntOrchardTaskList", "农场肥料任务", "肥料任务", true, msg -> Log.farm(msg));

    /**
     * 完成任务（两条腿）：先 {@code finishTask}，不成功再用 {@code taskId} 当 bizKey 走 doFarmTask
     * （响应不可信，见 {@link TaskAlternative}）。
     *
     * @return 生效的接口名（finishTask / doFarmTask）；两条都失败或异常返回 null
     */
    private static String finishTaskTwice(String sceneCode, String taskTitle, String taskId) {
        try {
            JSONObject finishResponse = new JSONObject(AntOrchardRpcCall.finishTask(sceneCode, taskId));
            // 首选接口对多数任务必然回错（400000040 不支持调用、400000001 任务未配置），属预期：
            // 静默判定，交给 doFarmTask 与列表核对；其它错误仍照常记录
            String finishCode = finishResponse.optString("code", "").trim();
            boolean expectedFail = MessageUtil.isUnsupportedRpc(finishResponse) || "400000001".equals(finishCode);
            if (!expectedFail && MessageUtil.checkSuccess(TAG, finishResponse)) {
                // 首选直接成功：打当日标记，后续轮次不再重复上报（本轮连发在循环内照常进行）
                TaskAlternative.markVerifiedToday(taskId);
                return "finishTask";
            }
            JSONObject doFarmResponse = new JSONObject(AntOrchardRpcCall.doFarmTask(taskId, sceneCode));
            if (MessageUtil.checkSuccess(TAG, doFarmResponse)) {
                // 兜底直接成功：同样打当日标记
                TaskAlternative.markVerifiedToday(taskId);
                return "doFarmTask";
            }
            // 400000040 可能已被另一种实现方案做成，不拉黑、记 pending 交给列表核对；其它错误码=真做不了，照常拉黑
            if (!MessageUtil.isUnsupportedRpc(finishResponse)) {
                MessageUtil.checkResultCodeAndMarkTaskBlackList("AntOrchardTaskList", taskTitle, finishResponse);
            } else {
                // doFarmTask 的响应对这类任务**不可信**：回 102「服务器正在开小差」但任务其实被做成了
                // （rightsTimes 0→1、状态转 RECEIVED）；也有同样回 102 而真没做成的。
                // 所以既不能据响应判失败（会把做成的任务拉黑），也不能判成功（真做不了的会每轮白试）：
                // 记下来，由 handleTaskList 在列表处理完后**按任务列表状态核对**
                pendingVerifyTasks.put(taskId, taskTitle);
            }
            Log.i("肥料任务🕓已触发[" + taskTitle + "]#首选=" + finishResponse.optString("code")
                    + "#兜底=" + TaskAlternative.describe(doFarmResponse) + "，结果以任务列表为准");
        } catch (Throwable t) {
            Log.err(TAG, "finishTaskTwice err:", t);
        }
        return null;
    }

    /**
     * 核对「已触发但响应不可信」的任务：等几秒后重拉任务列表，**仍未完成**的才计入自动拉黑。
     * <p>为什么以任务列表为准：见 {@link #finishTaskTwice} 的注释——响应会撒谎（回 102 但已做成），
     * 服务端是异步推进状态的，只有任务列表的 {@code taskStatus} 才是最终判据。
     */
    private static void verifyPendingTasksByList() {
        TaskAlternative.verify(pendingVerifyTasks, VERIFY_CFG, () -> {
            JSONObject jo = new JSONObject(AntOrchardRpcCall.orchardListTask());
            if (!MessageUtil.checkResultCode(TAG, jo)) {
                return null;
            }
            JSONArray taskArray = jo.optJSONArray("taskList");
            if (taskArray == null) {
                return null;
            }
            Set<String> stillTodo = new HashSet<>();
            for (int i = 0; i < taskArray.length(); i++) {
                JSONObject task = taskArray.optJSONObject(i);
                if (task == null || !TaskStatus.TODO.name().equals(task.optString("taskStatus"))) {
                    continue;
                }
                String taskId = task.optString("taskId", "");
                if (!taskId.isEmpty()) {
                    stillTodo.add(taskId);
                }
            }
            return stillTodo;
        });
    }

    /**
     * 触发淘宝任务奖励（领取所有已完成任务的奖励）
     */
    private void triggerTbTask() {
        try {
            String response = AntOrchardRpcCall.orchardListTask();
            JSONObject jo = new JSONObject(response);

            if (MessageUtil.checkResultCode(TAG, jo)) {
                JSONArray taskList = jo.optJSONArray("taskList");
                if (taskList == null) {
                    return;
                }
                for (int i = 0; i < taskList.length(); i++) {
                    JSONObject task = taskList.optJSONObject(i);
                    if (task == null) {
                        continue;
                    }
                    if (!"FINISHED".equals(task.optString("taskStatus", ""))) {
                        continue;
                    }

                    String title = task.getJSONObject("taskDisplayConfig").getString("title");
                    int awardCount = task.optInt("awardCount", 0);
                    String taskId = task.getString("taskId");
                    String taskPlantType = task.getString("taskPlantType");

                    // 跳过淘宝类型的任务（需要手动操作）
                    //if ("TAOBAO".equals(taskPlantType)) {
                    //    continue;
                    //}

                    String triggerResponse = AntOrchardRpcCall.triggerTbTask(taskId, taskPlantType);
                    JSONObject triggerJo = new JSONObject(triggerResponse);
                    //检查并标记黑名单任务
                    MessageUtil.checkResultCodeAndMarkTaskBlackList("AntOrchardTaskList", title, triggerJo);
                    if (MessageUtil.checkResultCode(TAG, triggerJo)) {
                        Log.farm("肥料领取🎖️任务[" + title + "]奖励#获得[" + awardCount + "g]");
                        // 已领到：打当日标记，后续轮次不再逐个核对
                        Status.flagToday("orchard::tbAward::" + taskId, userId);
                    } else {
                        // 领奖收口：先按列表复核"已领到"，未确认才交自动拉黑
                        TaskAward.confirmReceivedOrBlackList("肥料领取🎖️",
                                k -> probeOrchardTaskAwardStatus(taskId), taskId, title, null,
                                msg -> Log.farm(msg));
                    }
                }
            } else {
                Log.record("获取任务列表失败: " + jo.getString("resultDesc"));
            }
        } catch (Throwable t) {
            Log.err(TAG, "triggerTbTask err:", t);
        }
    }

    /**
     * 领取七日礼包
     */
    private void drawLotteryPlus(JSONObject lotteryInfo) {
        if (Status.hasFlagToday("orchardLotteryPlus")) {
            return;
        }

        try {
            if (!lotteryInfo.has("userSevenDaysGiftsItem")) {
                return;
            }

            JSONObject giftItem = lotteryInfo.getJSONObject("userSevenDaysGiftsItem");
            JSONArray dailyGifts = giftItem.getJSONArray("userEverydayGiftItems");
            String itemId = lotteryInfo.getString("itemId");

            // 检查今日是否已领取
            for (int i = 0; i < dailyGifts.length(); i++) {
                JSONObject daily = dailyGifts.getJSONObject(i);
                if (daily.getString("itemId").equals(itemId) && daily.getBoolean("received")) {
                    Log.record("芭芭农场七日礼包当日奖励已领取");
                    Status.flagToday("orchardLotteryPlus", userId);
                    return;
                }
            }

            // 领取礼包
            String result = AntOrchardRpcCall.drawLottery();
            JSONObject drawJo = new JSONObject(result);
            if (MessageUtil.checkResultCode(TAG, drawJo)) {
                JSONObject lotteryPlusInfo = drawJo.optJSONObject("lotteryPlusInfo");
                JSONObject sevenDaysGiftsItem = lotteryPlusInfo == null
                        ? null : lotteryPlusInfo.optJSONObject("userSevenDaysGiftsItem");
                JSONArray awardArray = sevenDaysGiftsItem == null
                        ? null : sevenDaysGiftsItem.optJSONArray("userEverydayGiftItems");

                if (awardArray != null) {
                    for (int i = 0; i < awardArray.length(); i++) {
                        JSONObject award = awardArray.optJSONObject(i);
                        if (award == null) {
                            continue;
                        }
                        if (award.optString("itemId", "").equals(itemId)) {
                            int count = award.optInt("awardCount", 1);
                            Log.farm("芭芭农场🎁七日礼包#获得[" + count + "g肥料]");
                            Status.flagToday("orchardLotteryPlus", userId);
                            return;
                        }
                    }
                }
            }
        } catch (Throwable t) {
            Log.err(TAG, "drawLotteryPlus err:", t);
        }
    }

    /**
     * 获取额外信息（每日肥料包）
     */
    private void extraInfoGet() {
        if (Status.hasFlagToday("orchard::fertilizerPacket")) {
            return;
        }
        try {
            String result = AntOrchardRpcCall.extraInfoGet();
            JSONObject jo = new JSONObject(result);
            if (MessageUtil.checkResultCode(TAG, jo)) {
                JSONObject fertilizerPacket = jo.getJSONObject("data").getJSONObject("extraData").getJSONObject("fertilizerPacket");
                String status = fertilizerPacket.getString("status");
                if ("todayFertilizerFinish".equals(status)) {
                    // 服务端回读：今日这个包已是「已领完」态（响应同时带 tomorrowFertilizerNum）→ 落当日标记
                    Status.flagToday("orchard::fertilizerPacket", userId);
                    return;
                }

                if ("todayFertilizerWaitTake".equals(status)) {
                    int fertilizerNum = fertilizerPacket.getInt("todayFertilizerNum");
                    String takeResult = AntOrchardRpcCall.extraInfoSet();
                    if (MessageUtil.checkResultCode(TAG, new JSONObject(takeResult))) {
                        Log.farm("每日肥料💩[" + fertilizerNum + "g]");
                        // 回读确认服务端已离开「待领取」态才落当日标记；状态未知时宁可不打，下轮再查
                        JSONObject verify = new JSONObject(AntOrchardRpcCall.extraInfoGet());
                        if (MessageUtil.checkResultCode(TAG, verify)
                                && !"todayFertilizerWaitTake".equals(verify.getJSONObject("data")
                                .getJSONObject("extraData").getJSONObject("fertilizerPacket")
                                .optString("status"))) {
                            Status.flagToday("orchard::fertilizerPacket", userId);
                        }
                    }
                }
            }
        } catch (Throwable t) {
            Log.err(TAG, "extraInfoGet err:", t);
        }
    }

    /**
     * 好友助力
     */
    private void orchardAssistFriend() {
        if (Status.hasFlagToday("orchardAssistLimit")) {
            return;
        }

        Set<String> friendList = assistFriendList.getValue();
        if (friendList == null || friendList.isEmpty()) {
            return;
        }

        try {
            for (String friendId : friendList) {
                if (Status.hasFlagToday("orchardAssist:" + friendId)) {
                    continue;
                }

                String result = AntOrchardRpcCall.achieveBeShareP2P(friendId);
                JSONObject jo = new JSONObject(result);
                if (MessageUtil.checkResultCode(TAG, jo)) {
                    Log.farm("芭芭农场🌳助力好友[" + UserIdMap.getShowName(friendId) + "]");
                } else if ("600000027".equals(jo.optString("code"))) {
                    Status.flagToday("orchardAssistLimit", userId);
                    return;
                }

                Status.flagToday("orchardAssist:" + friendId, userId);
                TimeUtil.sleep(5000);
            }
        } catch (Throwable t) {
            Log.err(TAG, "orchardAssistFriend err:", t);
        }
    }

    /**
     * 查询子场景活动（许愿、营地接管等）
     */
    private void querySubplotsActivity(String activityType) {
        try {
            String result = AntOrchardRpcCall.querySubplotsActivity(activityType);
            JSONObject jo = new JSONObject(result);
            if (!MessageUtil.checkResultCode(TAG, jo)) {
                return;
            }

            JSONArray activityList = jo.getJSONArray("subplotsActivityList");
            for (int i = 0; i < activityList.length(); i++) {
                JSONObject activity = activityList.getJSONObject(i);
                if (!activityType.equals(activity.getString("activityType"))) {
                    continue;
                }

                if ("WISH".equals(activityType)) {
                    handleWishActivity(activity);
                } else if ("CAMP_TAKEOVER".equals(activityType)) {
                    handleCampTakeoverActivity(activity);
                }
            }
        } catch (Throwable t) {
            Log.err(TAG, "querySubplotsActivity err:", t);
        }
    }

    /**
     * 处理许愿活动
     */
    private void handleWishActivity(JSONObject activity) {
        try {
            String activityId = activity.getString("activityId");
            String status = activity.getString("status");

            // 已完成则领取奖励
            if ("FINISHED".equals(status)) {
                String result = AntOrchardRpcCall.receiveOrchardRights(activityId, "WISH");
                JSONObject jo = new JSONObject(result);
                if (MessageUtil.checkResultCode(TAG, jo)) {
                    int amount = jo.getInt("amount");
                    Log.farm("农场许愿✨完成承诺#获得[" + amount + "g肥料]");
                    querySubplotsActivity("WISH"); // 重新查询状态
                }
                return;
            }

            // 未开始则许下承诺
            if ("NOT_STARTED".equals(status)) {
                Integer mainCount = orchardSpreadManureCount.getValue();
                int targetCount = mainCount != null && mainCount >= 10 ? 10 : (mainCount != null && mainCount >= 3 ? 3 : 0);

                if (targetCount > 0) {
                    String extendStr = activity.optString("extend", "");
                    if (extendStr.isEmpty()) {
                        return;
                    }
                    JSONObject extend = new JSONObject(extendStr);
                    JSONArray options = extend.optJSONArray("wishActivityOptionList");
                    if (options == null) {
                        return;
                    }

                    for (int i = 0; i < options.length(); i++) {
                        JSONObject option = options.optJSONObject(i);
                        if (option == null) {
                            continue;
                        }
                        if (option.optInt("taskRequire", -1) == targetCount) {
                            String result = AntOrchardRpcCall.triggerSubplotsActivity(activityId, "WISH", option.getString("optionKey"));
                            if (MessageUtil.checkResultCode(TAG, new JSONObject(result))) {
                                Log.farm("农场许愿✨许下承诺[每日施肥" + targetCount + "次]");
                            }
                            break;
                        }
                    }
                }
            }
        } catch (Throwable t) {
            Log.err(TAG, "handleWishActivity err:", t);
        }
    }

    /**
     * 处理营地接管活动
     */
    private void handleCampTakeoverActivity(JSONObject activity) {
        try {
            JSONObject extend = new JSONObject(activity.getString("extend"));
            JSONObject currentInfo = extend.getJSONObject("currentActivityInfo");
            String status = currentInfo.getString("activityStatus");

            // 待选择奖励
            if ("TO_CHOOSE_PRIZE".equals(status)) {
                JSONArray prizes = currentInfo.getJSONArray("recommendPrizeList");
                for (int i = 0; i < prizes.length(); i++) {
                    JSONObject prize = prizes.getJSONObject(i);
                    if ("FEILIAO".equals(prize.getString("prizeType"))) {
                        String result = AntOrchardRpcCall.choosePrize(prize.getString("sendOrderId"));
                        JSONObject jo = new JSONObject(result);
                        if (MessageUtil.checkResultCode(TAG, jo)) {
                            String prizeName = jo.getJSONObject("currentActivityInfo").getJSONObject("currentPrize").getString("prizeName");
                            Log.farm("速成奖励✨接受挑战#选择[" + prizeName + "]");
                        }
                        break;
                    }
                }
            }

            // 待完成任务
            if ("TO_DO_TASK".equals(status)) {
                JSONArray tasks = currentInfo.getJSONArray("taskList");
                handleTaskList(tasks);
                querySubplotsActivity("CAMP_TAKEOVER"); // 重新查询状态
            }
        } catch (Throwable t) {
            Log.err(TAG, "handleCampTakeoverActivity err:", t);
        }
    }

    /**
     * 查询余额宝收益
     */
    private void queryYebRevenueDetail() {
        try {
            String result = AntOrchardRpcCall.yebPlantSceneRevenuePage();
            JSONObject jo = new JSONObject(result);
            if (!MessageUtil.checkResultCode(TAG, jo)) {
                // 服务端常回 error 3000「系统出错，正在排查」⇒ 详情列表拿不到。
                // 但调用点的判据 yebSceneActivityInfo.revenueNotReceived=true 本身就是"有未领收益"的证据，
                // 故不再直接放弃，改为直接触发摇钱树（没收益时服务端会拒绝，不会误领）。
                Log.record("摇钱树收益详情未获取，改走直接触发：" + (result.length() > 200 ? result.substring(0, 200) : result));
                triggerYebMoneyTreeOnce();
                return;
            }

            JSONArray revenueList = jo.optJSONArray("yebRevenueDetailList");
            if (revenueList == null) {
                Log.record("摇钱树收益详情结构异常：" + (result.length() > 200 ? result.substring(0, 200) : result));
                triggerYebMoneyTreeOnce();
                return;
            }
            for (int i = 0; i < revenueList.length(); i++) {
                JSONObject revenue = revenueList.getJSONObject(i);
                if ("I".equals(revenue.optString("orderStatus"))) {
                    triggerYebMoneyTreeOnce();
                }
            }
        } catch (Throwable t) {
            Log.err(TAG, "queryYebRevenueDetail err:", t);
        }
    }

    /**
     * 触发摇钱树领奖：无论成败都留痕（原实现失败时静默，导致"到底是没收益还是接口不通"无法判断）。
     */
    private void triggerYebMoneyTreeOnce() {
        try {
            String triggerResult = AntOrchardRpcCall.triggerYebMoneyTree();
            JSONObject triggerJo = new JSONObject(triggerResult);
            // 该接口响应内容在 result 对象里（外层无 resultCode/success），checkResultCode 会误判失败，
            // 故优先看 result 是否存在；无 result 时才退回通用判定
            JSONObject result = triggerJo.optJSONObject("result");
            boolean ok = result != null || MessageUtil.checkResultCode(TAG, triggerJo);
            if (!ok) {
                Log.record("摇钱树触发未成功：" + (triggerResult.length() > 200 ? triggerResult.substring(0, 200) : triggerResult));
                return;
            }
            // 只记"已受理"：金额是触发响应当次返回的值，不作为"已到账收益"上报
            JSONObject awardInfo = result != null ? result.optJSONObject("awardInfo") : null;
            String amount = awardInfo != null ? awardInfo.optString("totalAmount", "") : "";
            Log.farm("💰领取奖励[摇钱树]");
        } catch (Throwable t) {
            Log.err(TAG, "triggerYebMoneyTree err:", t);
        }
    }

    /**
     * 砸金蛋
     */
    private void smashedGoldenEgg(int unsmashedGoldenEggs) {
        try {
            // 循环砸蛋，因为你的RPC方法不支持批量
            for (int i = 0; i < unsmashedGoldenEggs; i++) {
                String response = AntOrchardRpcCall.smashedGoldenEgg();
                JSONObject jo = new JSONObject(response);

                if (MessageUtil.checkResultCode(TAG, jo)) {

                    JSONObject goldenEggInfoVO = jo.optJSONObject("goldenEggInfoVO");
                    int unsmashedGoldenEggsNow = goldenEggInfoVO != null ? goldenEggInfoVO.optInt("unsmashedGoldenEggs") : 0;
                    JSONArray batchSmashedList = jo.optJSONArray("batchSmashedList");
                    if (batchSmashedList != null && batchSmashedList.length() > 0) {
                        for (int j = 0; j < batchSmashedList.length(); j++) {
                            JSONObject smashedItem = batchSmashedList.optJSONObject(j);
                            if (smashedItem != null) {
                                int manureCount = smashedItem.optInt("manureCount", 0);
                                boolean jackpot = smashedItem.optBoolean("jackpot", false);
                                String unsmashedGoldenEggsString = "";
                                if (unsmashedGoldenEggsNow >= 0) {
                                    unsmashedGoldenEggsString = "[剩蛋" + unsmashedGoldenEggsNow + "个]";
                                }

                                String jackpotMessage = jackpot ? "（触发大奖）" : "";
                                Log.farm("砸出肥料🎖️" + manureCount + "g" + unsmashedGoldenEggsString + jackpotMessage + "");
                            }
                        }
                    }

                } else {
                    Log.farm("砸金蛋失败: " + jo.optString("resultDesc", "未知错误"));
                }

                // 每次砸蛋后等待一下
                TimeUtil.sleep(500);
            }
        } catch (Throwable t) {
            Log.err(TAG, "smashedGoldenEgg err:", t);
        }
    }

    /**
     * 领取小组件回访/浏览奖励。
     * <p>官方每次进入农场都会调，服务端返回
     * {@code {"canCollect":false,"manureCount":0,"needManualReceive":false,"success":true}}——
     * **没有 `orchardVisitAwardList` 结构**。原先按该字段解析，永远走"无奖励"分支并打误导性日志，
     * 调用点也因此被注释掉，导致这块奖励一直没领过。现按真实字段解析。
     */
    private void receiveOrchardVisitAward() {
        try {
            String response = AntOrchardRpcCall.receiveOrchardVisitAward();
            JSONObject jo = new JSONObject(response);
            if (!MessageUtil.checkSuccess(TAG, jo)) {
                Log.farm("领取回访奖励失败: " + response);
                return;
            }
            int manureCount = jo.optInt("manureCount", 0);
            boolean canCollect = jo.optBoolean("canCollect", false);
            boolean needManualReceive = jo.optBoolean("needManualReceive", false);
            if (manureCount > 0) {
                Log.farm("回访奖励🎖️[领取肥料*" + manureCount + "]");
            } else if (canCollect || needManualReceive) {
                Log.i("回访奖励🎖️有待领奖励[canCollect=" + canCollect + "#需手动领取=" + needManualReceive + "]");
            }
            // 无奖励时不打日志：官方每次进农场都会调一次，属正常空返回
        } catch (Throwable t) {
            Log.err(TAG, "receiveOrchardVisitAward err:", t);
        }
    }

    /**
     * 限时挑战活动
     */
    private void limitedTimeChallenge() {
        try {
            // 使用无参版本，因为你的RPC方法不支持参数
            String response = AntOrchardRpcCall.orchardSyncIndex();
            JSONObject root = new JSONObject(response);

            if (!MessageUtil.checkResultCode(TAG, root)) {
                Log.record("orchardSyncIndex 查询失败: " + response);
                return;
            }

            JSONObject challenge = root.optJSONObject("limitedTimeChallenge");
            if (challenge == null) {
                Log.record("limitedTimeChallenge 字段不存在或为 null");
                return;
            }

            int currentRound = challenge.optInt("currentRound", 0);
            if (currentRound <= 0) {
                Log.record("currentRound 无效：" + currentRound);
                return;
            }

            JSONArray taskArray = challenge.optJSONArray("limitedTimeChallengeTasks");
            if (taskArray == null) {
                Log.record("limitedTimeChallengeTasks 字段不存在或不是数组");
                return;
            }

            int targetIdx = currentRound - 1;
            if (targetIdx < 0 || targetIdx >= taskArray.length()) {
                Log.record("当前轮数 " + currentRound + " 对应下标 " + targetIdx + " 超出数组长度: " + taskArray.length());
                return;
            }

            JSONObject roundTask = taskArray.optJSONObject(targetIdx);
            if (roundTask == null) {
                Log.record("第 " + currentRound + " 轮任务不存在");
                return;
            }

            boolean ongoing = roundTask.optBoolean("ongoing", false);
            String MtaskStatus = roundTask.optString("taskStatus");
            String MtaskId = roundTask.optString("taskId");
            int MawardCount = roundTask.optInt("awardCount", 0);

            if ("FINISHED".equals(MtaskStatus) && ongoing) {
                Log.record("第 " + currentRound + " 轮 奖励未领取，尝试领取");
                String awardResp = AntOrchardRpcCall.receiveTaskAward("ORCHARD_LIMITED_TIME_CHALLENGE", MtaskId);
                JSONObject joo = new JSONObject(awardResp);
                if (MessageUtil.checkResultCode(TAG, joo)) {
                    Log.farm("第 " + currentRound + " 轮 限时任务🎁[肥料 * " + MawardCount + "]");
                } else {
                    String desc = joo.optString("desc", "未知错误");
                    Log.record("芭芭农场 限时任务 错误：" + desc);
                }
                return;
            }

            if (!"TODO".equals(roundTask.optString("taskStatus"))) {
                Log.record("警告：第 " + currentRound + " 轮任务非 TODO，状态=" + roundTask.optString("taskStatus"));
                return;
            }

            JSONArray childTasks = roundTask.optJSONArray("childTaskList");
            if (childTasks == null) {
                Log.record("警告：第 " + currentRound + " 轮无子任务列表");
                return;
            }

            Log.record("开始处理第 " + currentRound + " 轮的 " + childTasks.length() + " 个子任务");

            for (int i = 0; i < childTasks.length(); i++) {
                JSONObject child = childTasks.optJSONObject(i);
                if (child == null || !"TODO".equals(child.optString("taskStatus"))) {
                    continue;
                }

                String childTaskId = child.optString("taskId", "未知ID");
                String actionType = child.optString("actionType");
                String groupId = child.optString("groupId");
                String sceneCode = child.optString("sceneCode");

                if ("GROUP_1_STEP_3_GAME_WZZT_30s".equals(groupId)) {
                    continue;
                }

                Log.record("------ 开始处理子任务 " + i + " | ID=" + childTaskId + " ------");

                switch (actionType) {
                    case "SPREAD_MANURE":
                        int taskRequire = child.optInt("taskRequire", 0);
                        int taskProgress = child.optInt("taskProgress", 0);
                        int need = taskRequire - taskProgress;
                        if (need > 0) {
                            Log.record("施肥任务需补充 " + need + " 次");
                            for (int j = 0; j < need; j++) {
                                // 修复：传递正确的wua参数
                                String wua = getWua();
                                String spreadResultStr = AntOrchardRpcCall.orchardSpreadManure("main", false, wua);
                                Log.record("施肥第 " + (j + 1) + " 次结果：" + spreadResultStr);
                                JSONObject resultJson = new JSONObject(spreadResultStr);
                                if (!MessageUtil.checkResultCode(TAG, resultJson)) {
                                    Log.record("芭芭农场 orchardSpreadManure 错误：" + resultJson.optString("resultDesc"));
                                    return;
                                }
                            }
                            Log.farm("施肥任务🧾[完成]#" + need + "次");
                        }
                        break;

                    case "GAME_CENTER":
                        String r = AntOrchardRpcCall.noticeGame("2021004165643274");
                        JSONObject jr = new JSONObject(r);
                        if (MessageUtil.checkResultCode(TAG, jr)) {
                            Log.farm("游戏任务🧾[触发]#成功，子任务应当自动完成");
                        } else {
                            Log.farm("游戏任务⚠️[触发]#失败:" + r);
                        }
                        break;

                    case "VISIT":
                        // 广告任务处理（简化为直接完成）
                        JSONObject displayCfg = child.optJSONObject("taskDisplayConfig");
                        if (displayCfg == null || displayCfg.optString("targetUrl", "").isEmpty()) {
                            Log.record("任务没有 taskDisplayConfig，无法继续");
                            continue;
                        }

                        // 走统一策略：完成后按列表核对；400000040 时由策略代为伪申报
                        // 注意：这里 childTaskId 作为 taskType 参数传递
                        TaskAttemptPolicy.handle(
                                "orchard::limitedtime::" + sceneCode + "/" + childTaskId,
                                "农场限时挑战广告任务", null,
                                () -> attemptLimitedTimeVisit(sceneCode, childTaskId), Log::farm,
                                new TaskAttemptPolicy.Site("AntOrchardTaskList", "农场限时挑战",
                                        childTaskId, sceneCode,
                                        (k) -> probeLimitedTimeChildStatus(childTaskId))
                                        .withScene("ORCHARD").withSource("ANTFARM_ORCHARD"));
                        break;

                    default:
                        Log.record("无法处理的任务类型：" + childTaskId + " | actionType=" + actionType);
                        break;
                }
            }
        } catch (Throwable t) {
            Log.err(TAG, "limitedTimeChallenge err:", t);
        }
    }

    // 内部枚举定义
    public enum PlantScene {
        main("主场景"), yeb("余额宝场景");

        private final String nickname;

        PlantScene(String nickname) {
            this.nickname = nickname;
        }

        public String nickname() {
            return nickname;
        }

        public static PlantScene[] getEntries() {
            return values();
        }

        // 用于获取选项列表的静态方法
        public static List<String> getList() {
            List<String> list = new ArrayList<>();
            for (PlantScene scene : values()) {
                list.add(scene.name());
            }
            return list;
        }
    }

    public interface DriveAnimalType {
        int NONE = 0;
        int ALL = 1;
        String[] nickNames = {"不操作", "驱赶所有"};
    }

    public enum TaskStatus {
        TODO, FINISHED, RECEIVED
    }
}