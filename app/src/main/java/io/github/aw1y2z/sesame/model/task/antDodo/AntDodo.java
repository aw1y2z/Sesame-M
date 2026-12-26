package io.github.aw1y2z.sesame.model.task.antDodo;

import org.json.JSONArray;
import org.json.JSONObject;

import io.github.aw1y2z.sesame.data.ConfigV2;
import io.github.aw1y2z.sesame.data.ModelFields;
import io.github.aw1y2z.sesame.data.ModelGroup;
import io.github.aw1y2z.sesame.data.modelFieldExt.BooleanModelField;
import io.github.aw1y2z.sesame.data.modelFieldExt.ChoiceModelField;
import io.github.aw1y2z.sesame.data.modelFieldExt.SelectModelField;
import io.github.aw1y2z.sesame.data.task.ModelTask;
import io.github.aw1y2z.sesame.data.task.TaskAttemptPolicy;
import io.github.aw1y2z.sesame.data.task.TaskAward;
import io.github.aw1y2z.sesame.data.task.TaskAttemptPolicy.Outcome;
import io.github.aw1y2z.sesame.entity.AlipayAntDodoTaskList;
import io.github.aw1y2z.sesame.entity.AlipayAntDodoTaskList;
import io.github.aw1y2z.sesame.entity.AlipayUser;
import io.github.aw1y2z.sesame.entity.CustomOption;
import io.github.aw1y2z.sesame.model.base.TaskCommon;
import io.github.aw1y2z.sesame.model.base.TaskAlternative;
import io.github.aw1y2z.sesame.model.task.antFarm.AntFarm.TaskStatus;
import io.github.aw1y2z.sesame.model.task.antGame.GameTask;
import io.github.aw1y2z.sesame.model.task.antForest.AntForestV2;
import io.github.aw1y2z.sesame.util.Log;
import io.github.aw1y2z.sesame.util.MessageUtil;
import io.github.aw1y2z.sesame.util.Status;
import io.github.aw1y2z.sesame.util.TimeUtil;
import io.github.aw1y2z.sesame.util.idMap.AntDodoTaskListMap;
import io.github.aw1y2z.sesame.util.idMap.UserIdMap;

import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.TimeUnit;

public class AntDodo extends ModelTask {
    private static final String TAG = AntDodo.class.getSimpleName();

    @Override
    public String getName() {
        return "物种";
    }

    @Override
    public ModelGroup getGroup() {
        return ModelGroup.SPECIES;
    }

    private BooleanModelField dodoTaskList;
    private BooleanModelField AutoAntDodoTaskList;
    private SelectModelField AntDodoTaskList;
    private BooleanModelField useProp;
    private BooleanModelField useUniversalCardBookCollectedhasCollected;
    private SelectModelField usePropList;
    private ChoiceModelField useCollectTimingType;
    private ChoiceModelField useUniversalCardBookStatusType;
    private ChoiceModelField useUniversalCardBookCollectedStatusType;
    private ChoiceModelField useUniversalCardMedalGenerationStatusType;
    private ChoiceModelField useUniversalCardFantasticLevelType;
    private BooleanModelField scratchCard;
    private BooleanModelField bookMedal;
    private SelectModelField bookMedalOptions;
    private ChoiceModelField collectToFriendType;
    private SelectModelField collectToFriendList;
    private BooleanModelField giftToFriend;
    private ChoiceModelField giftToFriendBookStatusType;
    private ChoiceModelField giftToFriendBookCollectedStatusType;
    private ChoiceModelField giftToFriendMedalGenerationStatusType;
    private ChoiceModelField giftToFriendFantasticLevelType;
    private SelectModelField giftToFriendList;
    private BooleanModelField comboRevealEnergy;

    @Override
    public ModelFields getFields() {
        ModelFields modelFields = new ModelFields();
        modelFields.addField(dodoTaskList = new BooleanModelField("dodoTaskList", "物种任务", false));
        modelFields.addField(AutoAntDodoTaskList = new BooleanModelField("AutoAntDodoTaskList", "物种任务 | 自动黑名单", true).setDependsOn("dodoTaskList"));
        modelFields.addField(AntDodoTaskList = new SelectModelField("AntDodoTaskList", "物种任务 | 黑名单列表", new LinkedHashSet<>(), AlipayAntDodoTaskList::getList).setDependsOn("AutoAntDodoTaskList"));
        modelFields.addField(useProp = new BooleanModelField("useProp", "使用道具 | 开启", false));
        modelFields.addField(usePropList = new SelectModelField("usePropList", "使用道具 | 道具列表", new LinkedHashSet<>(), CustomOption::getAntDodoPropList).setDependsOn("useProp"));
        modelFields.addField(useCollectTimingType = new ChoiceModelField("useCollectTimingType", "抽卡道具 | 使用时机", TimingType.EVERY_DAY, TimingType.nickNames).setDependsOn("useProp"));
        modelFields.addField(useUniversalCardBookStatusType = new ChoiceModelField("useUniversalCardBookStatusType", "万能卡片 | 图鉴状态类型", BookStatusType.END, BookStatusType.nickNames).setDependsOn("useProp"));
        modelFields.addField(useUniversalCardBookCollectedStatusType = new ChoiceModelField("useUniversalCardBookCollectedStatusType", "万能卡片 | 图鉴收集状态", BookCollectedStatusType.ALL, BookCollectedStatusType.nickNames).setDependsOn("useProp"));
        modelFields.addField(useUniversalCardBookCollectedhasCollected = new BooleanModelField("useUniversalCardBookCollectedhasCollected", "万能卡片 | 优先兑换未获得状态卡片", false).setDependsOn("useProp"));
        modelFields.addField(useUniversalCardMedalGenerationStatusType = new ChoiceModelField("useUniversalCardMedalGenerationStatusType", "万能卡片 | 勋章合成状态", MedalGenerationStatusType.ALL, MedalGenerationStatusType.nickNames).setDependsOn("useProp"));
        modelFields.addField(useUniversalCardFantasticLevelType = new ChoiceModelField("useUniversalCardFantasticLevelType", "万能卡片 | 最低等级", FantasticLevelType.MAGIC, FantasticLevelType.nickNames).setDependsOn("useProp"));
        modelFields.addField(scratchCard = new BooleanModelField("scratchCard", "自动刮卡 | 开启", false));
        modelFields.addField(bookMedal = new BooleanModelField("bookMedal", "图鉴勋章 | 开启", false));
        modelFields.addField(bookMedalOptions = new SelectModelField("bookMedalOptions", "图鉴勋章 | 选项", new LinkedHashSet<>(), CustomOption::getAntDodoBookMedalOptions).setDependsOn("bookMedal"));
        modelFields.addField(collectToFriendType = new ChoiceModelField("collectToFriendType", "帮抽卡片 | 动作", CollectToFriendType.NONE, CollectToFriendType.nickNames));
        modelFields.addField(collectToFriendList = new SelectModelField("collectToFriendList", "帮抽卡片 | 好友列表", new LinkedHashSet<>(), AlipayUser::getList).setDependsOn("collectToFriendType"));
        modelFields.addField(giftToFriend = new BooleanModelField("giftToFriend", "赠送卡片 | 开启", false));
        modelFields.addField(giftToFriendBookStatusType = new ChoiceModelField("giftToFriendBookStatusType", "赠送卡片 | " + "图鉴状态类型", BookStatusType.ALL, BookStatusType.nickNames).setDependsOn("giftToFriend"));
        modelFields.addField(giftToFriendBookCollectedStatusType = new ChoiceModelField("giftToFriendBookCollectedStatusType", "赠送卡片 | 图鉴收集状态", BookCollectedStatusType.ALL, BookCollectedStatusType.nickNames).setDependsOn("giftToFriend"));
        modelFields.addField(giftToFriendMedalGenerationStatusType = new ChoiceModelField("giftToFriendMedalGenerationStatusType", "赠送卡片 | 勋章合成状态", MedalGenerationStatusType.ALL, MedalGenerationStatusType.nickNames).setDependsOn("giftToFriend"));
        modelFields.addField(giftToFriendFantasticLevelType = new ChoiceModelField("giftToFriendFantasticLevelType", "赠送卡片 | 最低等级", FantasticLevelType.COMMON, FantasticLevelType.nickNames).setDependsOn("giftToFriend"));
        modelFields.addField(giftToFriendList = new SelectModelField("giftToFriendList", "赠送卡片 | 好友列表", new LinkedHashSet<>(), AlipayUser::getList, "会赠送所有满足条件的卡片给已选择的好友").setDependsOn("giftToFriend"));
        modelFields.addField(comboRevealEnergy = new BooleanModelField("comboRevealEnergy", "开奖能量 | 开启", false));
        return modelFields;
    }

    @Override
    public Boolean check() {
        if (TaskCommon.IS_ENERGY_TIME) {
            Log.i("任务暂停⏸️神奇物种:当前为仅收能量时间");
            return false;
        }
        return true;
    }

    @Override
    public void run() {
        try {
            //初始任务列表
            if (!Status.hasFlagToday("BlackList::initAntDodo")) {
                initAntDodoTaskListMap(AutoAntDodoTaskList.getValue(), dodoTaskList.getValue());
                Status.flagToday("BlackList::initAntDodo");
            }

            collect();
            if (dodoTaskList.getValue()) {
                taskList();
            }
            if (useProp.getValue()) {
                propList();
            }
            if (collectToFriendType.getValue() != CollectToFriendType.NONE) {
                collectToFriend();
            }
            if (bookMedal.getValue()) {
                generateBookMedal();
            }
            if (giftToFriend.getValue()) {
                giftToFriend();
            }
            if (scratchCard.getValue()) {
                scratchAnimalCard();
            }
            if (comboRevealEnergy.getValue()) {
                claimComboRevealEnergy();
            }
        } catch (Throwable t) {
            Log.err(TAG, "AntoDodo.start.run err:", t);
        }
    }

    public void initAntDodoTaskListMap(boolean AutoAntDodoTaskList, boolean dodoTaskList) {
        try {
            //初始化AntDodoTaskListMap
            AntDodoTaskListMap.load();
            // 1. 定义黑名单（需要添加的任务）和白名单（需要移除的任务）
            // 预置黑名单登记在 MessageUtil（单一真相，配置页据此标注"默认"）
            Set<String> blackList = MessageUtil.presetBlackList("AntDodo", "AntDodoTaskList");
            // 可继续添加更多黑名单任务

            Set<String> whiteList = new HashSet<>();// 从黑名单中移除该任务
            //whiteList.add("逛一芝麻树");
            // 可继续添加更多白名单任务
            for (String task : blackList) {
                AntDodoTaskListMap.add(task, task);
            }

            if (dodoTaskList) {
                JSONObject jo = new JSONObject(AntDodoRpcCall.taskList());
                if (MessageUtil.checkResultCode(TAG, jo)) {
                    jo = jo.getJSONObject("data");
                    JSONArray taskGroupInfoList = jo.optJSONArray("taskGroupInfoList");
                    if (taskGroupInfoList != null) {
                        for (int i = 0; i < taskGroupInfoList.length(); i++) {
                            JSONObject antDodoTask = taskGroupInfoList.getJSONObject(i);
                            JSONArray taskInfoList = antDodoTask.getJSONArray("taskInfoList");
                            for (int j = 0; j < taskInfoList.length(); j++) {
                                JSONObject taskInfo = taskInfoList.getJSONObject(j);
                                JSONObject taskBaseInfo = taskInfo.getJSONObject("taskBaseInfo");
                                JSONObject bizInfo = new JSONObject(taskBaseInfo.getString("bizInfo"));
                                String taskTitle = bizInfo.getString("taskTitle");
                                AntDodoTaskListMap.add(taskTitle, taskTitle);
                            }
                        }
                    }
                }

                //保存任务到配置文件
                AntDodoTaskListMap.save();
                Log.record("同步任务🉑神奇物种任务列表");

                //自动按模块初始化设定调整黑名单和白名单
                if (AutoAntDodoTaskList) {
                    // 初始化黑白名单（使用集合统一操作）
                    ConfigV2 config = ConfigV2.INSTANCE;
                    ModelFields AntDodo = config.getModelFieldsMap().get("AntDodo");
                    SelectModelField AntDodoTaskList = (SelectModelField) AntDodo.get("AntDodoTaskList");
                    if (AntDodoTaskList == null) {
                        return;
                    }

                    // 2~4. 批量写回黑/白名单并保存
                    MessageUtil.syncTaskBlackList("神奇物种任务", "AntDodoTaskList", blackList, whiteList, AntDodoTaskList);
                }
            }
        } catch (Throwable t) {
            Log.err(TAG, "initAntDodoTaskListMap err:", t);
        }
    }


    /*
     * 神奇物种
     */
    private long getEndDateTime() {
        try {
            JSONObject jo = new JSONObject(AntDodoRpcCall.homePage());
            if (!MessageUtil.checkResultCode(TAG, jo)) {
                return 0;
            }
            jo = jo.getJSONObject("data");
            jo = jo.getJSONObject("animalBook");
            String endDate = jo.getString("endDate") + " 23:59:59";
            return Log.timeToStamp(endDate);
        } catch (Throwable t) {
            Log.err(TAG, "getEndDateTime err:", t);
        }
        return 0;
    }

    private boolean isLastDay() {
        return getEndDateTime() - TimeUnit.DAYS.toMillis(1) < System.currentTimeMillis();
    }

    private void collect() {
        if (Status.hasFlagToday("dodo::collect")) {
            return;
        }
        try {
            JSONObject jo = new JSONObject(AntDodoRpcCall.queryAnimalStatus());
            if (MessageUtil.checkResultCode(TAG, jo)) {
                JSONObject data = jo.getJSONObject("data");
                if (data.getBoolean("collect")) {
                    Log.forest("神奇物种卡片今日收集完成！");
                } else {
                    collectAnimalCard();
                }
                Status.flagToday("dodo::collect");
            }
        } catch (Throwable t) {
            Log.err(TAG, "collect err:", t);
        }
    }

    private void collectAnimalCard() {
        try {
            JSONObject jo = new JSONObject(AntDodoRpcCall.homePage());
            if (MessageUtil.checkResultCode(TAG, jo)) {
                JSONObject data = jo.optJSONObject("data");
                JSONArray ja = data == null ? null : data.optJSONArray("limit");
                int index = -1;
                if (ja != null) {
                    for (int i = 0; i < ja.length(); i++) {
                        jo = ja.optJSONObject(i);
                        if (jo == null) {
                            continue;
                        }
                        if ("DAILY_COLLECT".equals(jo.optString("actionCode", ""))) {
                            index = i;
                            break;
                        }
                    }
                }
                if (index >= 0 && jo != null) {
                    int leftFreeQuota = jo.optInt("leftFreeQuota", 0);
                    for (int j = 0; j < leftFreeQuota; j++) {
                        jo = new JSONObject(AntDodoRpcCall.collect());
                        if (MessageUtil.checkResultCode(TAG, jo)) {
                            data = jo.getJSONObject("data");
                            JSONObject animal = data.getJSONObject("animal");
                            Log.forest("神奇物种🦕[每日抽卡]" + getAnimalInfo(animal));
                            checkAnimalAndGiftToFriend(animal);
                        }
                    }
                }
            }
        } catch (Throwable t) {
            Log.err(TAG, "collectAnimalCard err:", t);
        }
    }

    private void taskList() {
        try {
            JSONObject jo = new JSONObject(AntDodoRpcCall.taskList());
            if (!MessageUtil.checkResultCode(TAG, jo)) {
                return;
            }
            jo = jo.getJSONObject("data");
            JSONArray taskGroupInfoList = jo.optJSONArray("taskGroupInfoList");
            if (taskGroupInfoList == null) {
                return;
            }
            for (int i = 0; i < taskGroupInfoList.length(); i++) {
                JSONObject antDodoTask = taskGroupInfoList.getJSONObject(i);
                String taskGroupName = antDodoTask.getString("taskGroupName");
                JSONArray taskInfoList = antDodoTask.getJSONArray("taskInfoList");
                for (int j = 0; j < taskInfoList.length(); j++) {
                    JSONObject taskInfo = taskInfoList.getJSONObject(j);
                    JSONObject taskBaseInfo = taskInfo.getJSONObject("taskBaseInfo");
                    String taskStatus = taskBaseInfo.getString("taskStatus");
                    if (TaskStatus.RECEIVED.name().equals(taskStatus)) {
                        continue;
                    }
                    String sceneCode = taskBaseInfo.getString("sceneCode");
                    String taskType = taskBaseInfo.getString("taskType");
                    JSONObject bizInfo = new JSONObject(taskBaseInfo.getString("bizInfo"));
                    String taskTitle = bizInfo.getString("taskTitle");
                    if (TaskStatus.FINISHED.name().equals(taskStatus)) {
                        receiveTaskAward(sceneCode, taskType, taskTitle);
                        continue;
                    }
                    if (TaskStatus.TODO.name().equals(taskStatus)) {
                        // 周期/持续型任务：由真实行为推进、常驻列表且无 RPC 可完成，跳过（不尝试、不拉黑）
                        // 常驻列表、每轮结果相同；静默跳过
                        if (TaskAttemptPolicy.isCyclicTask(taskBaseInfo)) {
                            continue;
                        }
                        String jumpUrl = bizInfo.optString("taskJumpUrl",
                                bizInfo.optString("targetUrl", ""));
                        String hint = GameTask.buildTaskHint(taskTitle, bizInfo);
                        java.util.function.BooleanSupplier verifyDone =
                                () -> TaskAttemptPolicy.isDone(probeDodoStatus(sceneCode, taskType));
                        GameTask.GameReportOutcome gameOutcome = GameTask.isFloatBallDurationTask(taskBaseInfo)
                                ? GameTask.finishDurationTaskFast(
                                        "dodo::" + sceneCode + "/" + taskType, verifyDone,
                                        () -> AntDodoRpcCall.finishTask(sceneCode, taskType))
                                : GameTask.handleTargetUrlTask(
                                        jumpUrl, "af-biodiversity", taskType, taskTitle, hint, verifyDone,
                                        0, new GameTask.BlacklistTarget("AntDodoTaskList", taskTitle));
                        if (gameOutcome != GameTask.GameReportOutcome.NOT_GAME) {
                            if (gameOutcome == GameTask.GameReportOutcome.COMPLETED) {
                                receiveTaskAward(sceneCode, taskType, taskTitle);
                            }
                            continue;
                        }
                        if (finishTask(sceneCode, taskType, taskTitle)) {
                            receiveTaskAward(sceneCode, taskType, taskTitle);
                        }
                    }
                }
            }
        } catch (Throwable t) {
            Log.err(TAG, "taskList err:", t);
        }
    }

    private Boolean finishTask(String sceneCode, String taskType, String taskTitle) {
        //黑名单任务跳过
        if (AntDodoTaskList.getValue().contains(taskTitle)) {
            return false;
        }
        // 做不了的当天只试一次、临时故障留待下一轮（见 TaskAttemptPolicy）
        Outcome outcome = TaskAttemptPolicy.handle("dodo::" + sceneCode + "/" + taskType, taskTitle, null,
                () -> attemptFinishTask(sceneCode, taskType, taskTitle), Log::forest,
                new TaskAttemptPolicy.Site("AntDodoTaskList", "神奇物种", taskType, sceneCode,
                        (k) -> probeDodoStatus(sceneCode, taskType))
                        // 本家值：任务场景 + af-biodiversity
                        .withScene(sceneCode).withSource("af-biodiversity"));
        return outcome == Outcome.DONE || outcome == Outcome.TRIGGERED;
    }

    /** 完成上报：做不了只记一行、不拉黑；物种暂无游戏类任务，TaskAlternative 属同型兜底 */
    private Outcome attemptFinishTask(String sceneCode, String taskType, String taskTitle) {
        try {
            JSONObject jo = new JSONObject(AntDodoRpcCall.finishTask(sceneCode, taskType));
            //检查并标记黑名单任务
            MessageUtil.checkResultCodeAndMarkTaskBlackList("AntDodoTaskList", taskTitle, jo);
            if (MessageUtil.checkSuccess(TAG, jo)) {
                Log.forest("神奇物种🦕完成[" + taskTitle + "]");
                return Outcome.DONE;
            }
            if (MessageUtil.isRetryable(jo) || MessageUtil.isServerBusy(jo)) {
                return Outcome.RETRY;
            }
            // 不支持rpc调用（400000040）→ 由 TaskAttemptPolicy 代为伪申报
            if (TaskAlternative.hit(jo, sceneCode)) {
                return Outcome.UNSUPPORTED;
            }
            return Outcome.UNABLE;
        } catch (Throwable t) {
            Log.err(TAG, "finishTask err:", t);
        }
        return Outcome.RETRY;
    }

    /** 列表状态探针：重拉神奇物种任务列表，按 sceneCode+taskType 匹配该任务当前状态。 */
    private TaskAttemptPolicy.ProbeResult probeDodoStatus(String sceneCode, String taskType) {
        // 结构为 data.taskGroupInfoList[].taskInfoList[].taskBaseInfo：
        // 用分组数组作为"列表"，statusOf 里再向下找匹配的 taskBaseInfo
        return TaskAttemptPolicy.probeByNestedList(TAG, AntDodoRpcCall::taskList,
                jo -> MessageUtil.checkResultCode(TAG, jo),
                jo -> {
                    JSONObject data = jo.optJSONObject("data");
                    return data == null ? null : data.optJSONArray("taskGroupInfoList");
                },
                group -> {
                    JSONArray taskInfoList = group.optJSONArray("taskInfoList");
                    if (taskInfoList == null) {
                        return null;
                    }
                    for (int j = 0; j < taskInfoList.length(); j++) {
                        JSONObject taskInfo = taskInfoList.optJSONObject(j);
                        JSONObject taskBaseInfo = taskInfo == null ? null : taskInfo.optJSONObject("taskBaseInfo");
                        if (taskBaseInfo == null
                                || !sceneCode.equals(taskBaseInfo.optString("sceneCode"))
                                || !taskType.equals(taskBaseInfo.optString("taskType"))) {
                            continue;
                        }
                        return taskBaseInfo.optString("taskStatus");
                    }
                    return null;
                });
    }

    private void receiveTaskAward(String sceneCode, String taskType, String taskTitle) {
        try {
            JSONObject jo = new JSONObject(AntDodoRpcCall.receiveTaskAward(sceneCode, taskType));
            if (MessageUtil.checkSuccess(TAG, jo)) {
                Log.forest("神奇物种🦕领取[" + taskTitle + "]奖励");
                return;
            }
            // 领奖收口：先按任务列表复核"已领到"，未确认才交自动拉黑（顺序由 TaskAward 固定）
            TimeUtil.sleep(800);
            TaskAward.confirmReceivedOrBlackList("神奇物种🦕领取",
                    k -> probeDodoStatus(sceneCode, taskType), taskTitle, taskTitle,
                    () -> MessageUtil.checkResultCodeAndMarkTaskBlackList("AntDodoTaskList", taskTitle, jo),
                    msg -> Log.forest(msg));
        } catch (Throwable t) {
            Log.err(TAG, "receiveTaskAward err:", t);
        }
    }

    private void propList() {
        try {
            th:
            do {
                JSONObject jo = new JSONObject(AntDodoRpcCall.propList());
                if (!MessageUtil.checkResultCode(TAG, jo)) {
                    break;
                }
                jo = jo.getJSONObject("data");
                JSONArray propList = jo.getJSONArray("propList");
                for (int i = 0; i < propList.length(); i++) {
                    JSONObject prop = propList.getJSONObject(i);
                    String propType = prop.getString("propType");
                    String propGroup = prop.getJSONObject("propConfig").getString("propGroup");
                    JSONArray propIdList = prop.getJSONArray("propIdList");
                    String propId = propIdList.getString(0);
                    long recentExpireTime = prop.getLong("recentExpireTime");
                    boolean willExpireSoon = recentExpireTime - TimeUnit.DAYS.toMillis(1) < System.currentTimeMillis();
                    boolean isUseProp = usePropList.getValue().contains(propType);
                    if (!isUseProp && !willExpireSoon) {
                        continue;
                    }
                    if (PropGroup.UNIVERSAL_CARD.name().equals(propGroup)) {
                        if (!usePropUniversalCard(propId, propType)) {
                            continue;
                        }
                    } else {
                        if (PropGroup.COLLECT_ANIMAL.name().equals(propGroup) && !willExpireSoon && useCollectTimingType.getValue() == TimingType.LAST_DAY && !isLastDay()) {
                            continue;
                        }
                        if (!consumeProp(propId, propType)) {
                            continue;
                        }
                    }
                    if (prop.optInt("holdsNum", 1) > 1) {
                        continue th;
                    }
                }
                break;
            } while (true);
        } catch (Throwable th) {
            Log.err(TAG, "propList err:", th);
        }
    }

    // 使用万能卡
    private Boolean usePropUniversalCard(String propId, String propType) {
        try {
            boolean hasMore;
            int pageStart = 0;
            JSONObject animal = null;
            do {
                JSONObject jo = new JSONObject(AntDodoRpcCall.queryBookList(9, pageStart));
                if (!MessageUtil.checkResultCode(TAG, jo)) {
                    break;
                }
                jo = jo.getJSONObject("data");
                hasMore = jo.getBoolean("hasMore");
                pageStart += 9;
                JSONArray bookForUserList = jo.getJSONArray("bookForUserList");
                for (int i = 0; i < bookForUserList.length(); i++) {
                    jo = bookForUserList.getJSONObject(i);
                    if (isQueryBookInfo(jo, 0)) {
                        JSONObject animalBookResult = jo.getJSONObject("animalBookResult");
                        String bookId = animalBookResult.getString("bookId");
                        animal = queryUniversalAnimal(bookId, animal);
                    }
                }
            } while (hasMore);
            if (animal != null && consumeProp(propId, propType, animal.getString("animalId"))) {
                return true;
            }
        } catch (Throwable t) {
            Log.err(TAG, "usePropUniversalCard err:", t);
        }
        return false;
    }

    private Boolean isQueryBookInfo(JSONObject bookForUser, int type) {
        int statusType = type == 0 ? useUniversalCardBookStatusType.getValue() : giftToFriendBookStatusType.getValue();
        String bookStatus = bookForUser.optString("bookStatus");
        if (!BookStatus.valueOf(bookStatus).match(BookStatusType.types[statusType])) {
            return false;
        }

        int bookCollectedStatusType = type == 0 ? useUniversalCardBookCollectedStatusType.getValue() : giftToFriendBookCollectedStatusType.getValue();
        String bookCollectedStatus = bookForUser.optString("bookCollectedStatus");
        if (!BookCollectedStatus.valueOf(bookCollectedStatus).match(BookCollectedStatusType.types[bookCollectedStatusType])) {
            return false;
        }

        int medalGenerationStatusType = type == 0 ? useUniversalCardMedalGenerationStatusType.getValue() : giftToFriendMedalGenerationStatusType.getValue();
        String medalGenerationStatus = bookForUser.optString("medalGenerationStatus");
        return MedalGenerationStatus.valueOf(medalGenerationStatus).match(MedalGenerationStatusType.types[medalGenerationStatusType]);
    }

    private JSONObject queryUniversalAnimal(String bookId, JSONObject animal) {
        try {
            JSONObject jo = new JSONObject(AntDodoRpcCall.queryBookInfo(bookId));
            if (!MessageUtil.checkResultCode(TAG, jo)) {
                return animal;
            }
            // data: animalBookResult{}
            // data: animalForUserList[]
            JSONArray animalForUserList = jo.getJSONObject("data").getJSONArray("animalForUserList");
            for (int i = 0; i < animalForUserList.length(); i++) {
                jo = animalForUserList.getJSONObject(i);
                int star = jo.getInt("star");
                if (star < FantasticLevelType.stars[useUniversalCardFantasticLevelType.getValue()]) {
                    break;
                }
                JSONObject collectDetail = jo.getJSONObject("collectDetail");
                int count = collectDetail.optInt("count", 1 << 30);
                boolean hasCollected = collectDetail.optBoolean("hasCollected", false);
                //hasCollected=true(曾经获取);hasCollected=false(未获取)
                boolean isbetteranimal = false;
                //animal为空直接选该animal
                if (animal == null) {
                    isbetteranimal = true;
                }
                //开启优先搜集“未获取”
                else if (useUniversalCardBookCollectedhasCollected.getValue()) {
                    // 规则1: 如果之前的最优是“已收集”，而当前是“未收集”，则当前更好
                    if (animal.optBoolean("hasCollected", true) && !hasCollected) {
                        isbetteranimal = true;
                    }
                    // 规则2: 如果两者状态相同（都已收集或都未收集），则比较数量和星级
                    if (animal.optBoolean("hasCollected", true) == hasCollected) {
                        if (count < animal.getInt("count") || (count == animal.getInt("count") && star > animal.getInt("star"))) {
                            isbetteranimal = true;
                        }
                    }
                }
                //对比搜集数量和星级，优先选数量少的，数量相同选星级高的
                else {
                    if (count < animal.getInt("count") || (count == animal.getInt("count") && star > animal.getInt("star"))) {
                        isbetteranimal = true;
                    }
                }
                if (isbetteranimal) {
                    animal = jo.getJSONObject("animal");
                    animal.put("star", star);
                    animal.put("count", count);
                    animal.put("hasCollected", hasCollected);
                }
            }
        } catch (Throwable t) {
            Log.err(TAG, "queryUniversalAnimal err:", t);
        }
        return animal;
    }

    private Boolean consumeProp(String propId, String propType) {
        try {
            JSONObject jo = new JSONObject(AntDodoRpcCall.consumeProp(propId, propType));
            if (!MessageUtil.checkResultCode(TAG, jo)) {
                return false;
            }

            jo = jo.getJSONObject("data");
            String propName = jo.getJSONObject("propConfig").getString("propName");

            JSONObject animal = jo.getJSONObject("useResult").optJSONObject("animal");
            Log.forest("使用道具🎭[" + propName + "]" + getAnimalInfo(animal));
            checkAnimalAndGiftToFriend(animal);
            return true;
        } catch (Throwable t) {
            Log.err(TAG, "consumeProp err:", t);
        }
        return false;
    }

    private Boolean consumeProp(String propId, String propType, String animalId) {
        try {
            JSONObject jo = new JSONObject(AntDodoRpcCall.consumeProp(propId, propType, animalId));
            if (!MessageUtil.checkResultCode(TAG, jo)) {
                return false;
            }
            jo = jo.getJSONObject("data");
            String propName = jo.getJSONObject("propConfig").getString("propName");
            JSONObject animal = jo.getJSONObject("useResult").optJSONObject("animal");
            Log.forest("使用道具🎭[" + propName + "]" + getAnimalInfo(animal));
            checkAnimalAndGiftToFriend(animal);
            return true;
        } catch (Throwable th) {
            Log.err(TAG, "consumeProp err:", th);
        }
        return false;
    }

    private void collectToFriend() {
        try {
            JSONObject jo = new JSONObject(AntDodoRpcCall.queryFriend());
            if (MessageUtil.checkResultCode(TAG, jo)) {
                int count = 0;
                JSONObject dodoData = jo.optJSONObject("data");
                JSONObject extend = dodoData == null ? null : dodoData.optJSONObject("extend");
                JSONArray limitList = extend == null ? null : extend.optJSONArray("limit");
                if (limitList != null) {
                    for (int i = 0; i < limitList.length(); i++) {
                        JSONObject limit = limitList.optJSONObject(i);
                        if (limit == null) {
                            continue;
                        }
                        if ("COLLECT_TO_FRIEND".equals(limit.optString("actionCode", ""))) {
                            if (limit.optLong("startTime", 0L) > System.currentTimeMillis()) {
                                return;
                            }
                            count = limit.optInt("leftLimit", 0);
                            break;
                        }

                    }
                }
                JSONArray friendList = dodoData == null ? null : dodoData.optJSONArray("friends");
                if (friendList == null) {
                    return;
                }
                for (int i = 0; i < friendList.length() && count > 0; i++) {
                    JSONObject friend = friendList.optJSONObject(i);
                    if (friend == null) {
                        continue;
                    }
                    if (friend.optBoolean("dailyCollect", false)) {
                        continue;
                    }
                    String useId = friend.optString("userId", "");
                    if (useId.isEmpty()) {
                        continue;
                    }
                    boolean isCollectToFriend = collectToFriendList.getValue().contains(useId);
                    if (collectToFriendType.getValue() != CollectToFriendType.COLLECT) {
                        isCollectToFriend = !isCollectToFriend;
                    }
                    if (!isCollectToFriend) {
                        continue;
                    }
                    jo = new JSONObject(AntDodoRpcCall.collect(useId));
                    if (MessageUtil.checkResultCode(TAG, jo)) {
                        String userName = UserIdMap.getMaskName(useId);
                        JSONObject animal = jo.getJSONObject("data").optJSONObject("animal");
                        Log.forest("帮抽卡片🦕[" + userName + "]" + getAnimalInfo(animal));
                        count--;
                    }
                }

            }
        } catch (Throwable t) {
            Log.err(TAG, "collectHelpFriend err:", t);
        }
    }

    private void generateBookMedal() {
        // 图鉴合成状态 合成 可以合成 不能合成
        // medalGenerationStatus: GENERATED CAN_GENERATE CAN_NOT_GENERATE

        // 卡片收集情况 完成 未完成
        // bookCollectedStatus: COMPLETED NOT_COMPLETED

        // 卡片收集进度
        // collectProgress 10/10 2/10
        try {
            boolean hasMore;
            int pageStart = 0;
            do {
                JSONObject jo = new JSONObject(AntDodoRpcCall.queryBookList(9, pageStart));
                if (!MessageUtil.checkResultCode(TAG, jo)) {
                    break;
                }
                jo = jo.getJSONObject("data");
                hasMore = jo.getBoolean("hasMore");
                pageStart += 9;
                JSONArray bookForUserList = jo.getJSONArray("bookForUserList");
                for (int i = 0; i < bookForUserList.length(); i++) {
                    jo = bookForUserList.getJSONObject(i);
                    MedalGenerationStatus medalGenerationStatus = MedalGenerationStatus.valueOf(jo.optString("medalGenerationStatus"));
                    if (medalGenerationStatus == MedalGenerationStatus.CAN_GENERATE) {
                        if (bookMedalOptions.getValue().contains("generateBookMedal")) {
                            JSONObject animalBookResult = jo.getJSONObject("animalBookResult");
                            String bookId = animalBookResult.getString("bookId");
                            String ecosystem = animalBookResult.getString("ecosystem");
                            jo = new JSONObject(AntDodoRpcCall.generateBookMedal(bookId));
                            if (!MessageUtil.checkResultCode(TAG, jo)) {
                                break;
                            }
                            Log.forest("神奇物种🦕合成勋章[" + ecosystem + "]");
                        }
                    } else if (medalGenerationStatus == MedalGenerationStatus.CAN_NOT_GENERATE) {
                        if (bookMedalOptions.getValue().contains("collectHistoryAnimal") && Objects.equals("END", jo.optString("bookStatus")) && usePropList.getValue().contains("COLLECT_HISTORY_ANIMAL_7_DAYS") && useProp.getValue()) {
                            //if (Status.canVitalityExchangeBenefitToday("SK20230518000062", 1)) {
                            //AntForestV2.exchangeBenefit("SP20230518000022", "SK20230518000062", "神奇物种抽历史卡机会");
                            //}
                        }
                    }
                }
            } while (hasMore);
        } catch (Throwable t) {
            Log.err(TAG, "generateBookMedal err:", t);
        }
    }

    /**
     * 刮开待刮卡：先取首页确认 showSpeciesV2（未推送该功能的账号直接跳过），再遍历 curCollection 逐个处理。
     */
    private void scratchAnimalCard() {
        try {
            JSONObject jo = new JSONObject(AntDodoRpcCall.homePage());
            if (!MessageUtil.checkResultCode(TAG, jo)) {
                return;
            }
            JSONObject data = jo.optJSONObject("data");
            //showSpeciesV2=false表示账号未推送刮卡功能, 直接跳过兼容旧版
            if (data == null || !data.optBoolean("showSpeciesV2", false)) {
                Log.i(TAG, "scratchAnimalCard skip: showSpeciesV2=false, feature not pushed");
                return;
            }
            JSONArray curCollection = data.optJSONArray("curCollection");
            if (curCollection == null) {
                return;
            }
            for (int i = 0; i < curCollection.length(); i++) {
                JSONObject collection = curCollection.optJSONObject(i);
                if (collection == null) {
                    continue;
                }
                scratchNewCard(collection);
            }
        } catch (Throwable t) {
            Log.i(TAG, "scratchAnimalCard err:");
            Log.printStackTrace(TAG, t);
        }
    }

    /**
     * 领取物种开奖能量（comboRevealEnergy）：首页 combination.revealStatus 为 CLAIMABLE 时调用 provideEnergy。
     * 能量入口在「物种」，到账记录显示在森林。
     */
    private void claimComboRevealEnergy() {
        if (Status.hasFlagToday("dodo::comboRevealEnergy")) {
            return;
        }
        try {
            JSONObject jo = new JSONObject(AntDodoRpcCall.homePage());
            if (!MessageUtil.checkResultCode(TAG, jo)) {
                return;
            }
            JSONObject data = jo.optJSONObject("data");
            JSONObject combination = data == null ? null : data.optJSONObject("combination");
            if (combination == null || !"CLAIMABLE".equals(combination.optString("revealStatus"))) {
                return;
            }
            String userId = UserIdMap.getCurrentUid();
            if (userId == null || userId.isEmpty()) {
                return;
            }
            jo = new JSONObject(AntDodoRpcCall.provideEnergy(userId));
            if (MessageUtil.checkResultCode(TAG, jo)) {
                JSONObject result = jo.optJSONObject("data");
                int energyValue = result == null ? 0 : result.optInt("energyValue", 0);
                if (energyValue > 0) {
                    Log.forest("神奇物种🦕开奖能量获得" + energyValue + "g能量");
                }
                Status.flagToday("dodo::comboRevealEnergy");
            } else if (MessageUtil.isAlreadyDone(jo)) {
                Status.flagToday("dodo::comboRevealEnergy");
            }
        } catch (Throwable t) {
            Log.err(TAG, "claimComboRevealEnergy err:", t);
        }
    }

    /**
     * 刮开单次获卡响应中待刮的新卡（每日抽卡 collect / 道具 consumeProp / 帮抽交换 exchange 返回体同构）：
     * 节点内含 animal 与 collectDetail.cardList[]，仅刮 scratchable=true 且 scratched=false 的卡。
     * 旧版账号响应无 scratchable 字段，optBoolean 默认 false，不会发起任何刮卡调用。
     */
    private void scratchNewCard(JSONObject cardData) {
        try {
            if (cardData == null) {
                return;
            }
            JSONObject animal = cardData.optJSONObject("animal");
            JSONObject collectDetail = cardData.optJSONObject("collectDetail");
            JSONArray cardList = collectDetail == null ? null : collectDetail.optJSONArray("cardList");
            if (animal == null || cardList == null) {
                return;
            }
            String animalId = animal.optString("animalId");
            String bookId = animal.optString("bookId");
            for (int i = 0; i < cardList.length(); i++) {
                JSONObject card = cardList.optJSONObject(i);
                if (card == null || !card.optBoolean("scratchable", false) || card.optBoolean("scratched", false)) {
                    continue;
                }
                String cardInstanceId = card.optString("cardInstanceId");
                if (cardInstanceId.isEmpty()) {
                    continue;
                }
                JSONObject res = new JSONObject(AntDodoRpcCall.scratchCard(animalId, bookId, cardInstanceId));
                if (MessageUtil.checkResultCode(TAG, res)) {
                    JSONObject resData = res.optJSONObject("data");
                    int energyGram = resData == null ? 0 : resData.optInt("energyGram");
                    Log.forest("神奇物种🦕刮刮卡" + getAnimalInfo(animal) + "获得" + energyGram + "g能量");
                    TimeUtil.sleep(500L);
                }
            }
        } catch (Throwable t) {
            Log.i(TAG, "scratchNewCard err:");
            Log.printStackTrace(TAG, t);
        }
    }

    private static String getAnimalInfo(JSONObject animal) {
        if (animal == null) {
            return "";
        }
        String ecosystem = animal.optString("ecosystem", "未知专辑");
        String name = animal.optString("name", "未知动物");
        String fantasticLevel = animal.optString("fantasticLevel", "Unknown");
        return "#[" + ecosystem + "]" + name + "[" + FantasticLevel.valueOf(fantasticLevel).nickName() + "]";
    }

    private void checkAnimalAndGiftToFriend(JSONObject animal) {
        if (animal == null || !giftToFriend.getValue() || useCollectTimingType.getValue() != TimingType.LAST_DAY) {
            return;
        }
        String targetUserId = getGiftToFriendTargetUserId();
        if (targetUserId == null) {
            return;
        }
        try {
            if (!FantasticLevel.MAGIC.name().equals(animal.getString("fantasticLevel"))) {
                return;
            }
            String bookId = animal.getString("bookId");
            JSONObject jo = new JSONObject(AntDodoRpcCall.homePage());
            if (!MessageUtil.checkResultCode(TAG, jo)) {
                return;
            }
            jo = jo.getJSONObject("data").getJSONObject("animalBook");
            if (!bookId.equals(jo.getString("bookId"))) {
                return;
            }
            giftToFriend(animal, targetUserId);
        } catch (Throwable t) {
            Log.err(TAG, "checkAnimalAndGiftToFriend err:", t);
        }
    }

    private String getGiftToFriendTargetUserId() {
        Set<String> set = giftToFriendList.getValue();
        if (set.isEmpty()) {
            return null;
        }
        for (String userId : set) {
            if (UserIdMap.getCurrentUid() == null || Objects.equals(UserIdMap.getCurrentUid(), userId)) {
                continue;
            }
            return userId;
        }
        return null;
    }

    private void giftToFriend() {
        String targetUserId = getGiftToFriendTargetUserId();
        if (targetUserId == null) {
            return;
        }
        giftToFriend(targetUserId);
    }

    private void giftToFriend(String targetUserId) {
        try {
            boolean hasMore;
            int pageStart = 0;
            do {
                JSONObject jo = new JSONObject(AntDodoRpcCall.queryBookList(9, pageStart));
                if (!MessageUtil.checkResultCode(TAG, jo)) {
                    break;
                }
                jo = jo.getJSONObject("data");
                hasMore = jo.getBoolean("hasMore");
                pageStart += 9;
                JSONArray bookForUserList = jo.getJSONArray("bookForUserList");
                for (int i = 0; i < bookForUserList.length(); i++) {
                    jo = bookForUserList.getJSONObject(i);
                    String collectProgress = jo.getString("collectProgress");
                    if (collectProgress.startsWith("0/") || !isQueryBookInfo(jo, 1)) {
                        continue;
                    }
                    String bookId = jo.getJSONObject("animalBookResult").getString("bookId");
                    giftToFriend(bookId, targetUserId);
                }
            } while (hasMore);
        } catch (Throwable t) {
            Log.err(TAG, "giftToFriend err:", t);
        }
    }

    private void giftToFriend(String bookId, String targetUserId) {
        try {
            JSONObject jo = new JSONObject(AntDodoRpcCall.queryBookInfo(bookId));
            if (!MessageUtil.checkResultCode(TAG, jo)) {
                return;
            }
            JSONArray animalForUserList = jo.getJSONObject("data").optJSONArray("animalForUserList");
            if (animalForUserList == null) {
                return;
            }
            int star = FantasticLevelType.stars[giftToFriendFantasticLevelType.getValue()];
            for (int i = 0; i < animalForUserList.length(); i++) {
                JSONObject animalForUser = animalForUserList.getJSONObject(i);
                if (animalForUser.optInt("star") < star) {
                    continue;
                }
                int count = animalForUser.getJSONObject("collectDetail").optInt("count");
                if (count <= 0) {
                    continue;
                }
                JSONObject animal = animalForUser.getJSONObject("animal");
                for (int j = 0; j < count; j++) {
                    if (!giftToFriend(animal, targetUserId)) {
                        return;
                    }
                    TimeUtil.sleep(500L);
                }
            }
        } catch (Throwable th) {
            Log.err(TAG, "giftToFriend err:", th);
        }
    }

    private Boolean giftToFriend(JSONObject animal, String targetUserId) {
        try {
            String animalId = animal.getString("animalId");
            if (targetUserId.equals(UserIdMap.getCurrentUid())) {
                return false;
            }
            ;
            JSONObject jo = new JSONObject(AntDodoRpcCall.social(animalId, targetUserId));
            if (MessageUtil.checkResultCode(TAG, jo)) {
                Log.forest("赠送卡片🦕[" + UserIdMap.getMaskName(targetUserId) + "]" + getAnimalInfo(animal));
                return true;
            }
        } catch (Throwable th) {
            Log.err(TAG, "giftToFriend err:", th);
        }
        return false;
    }

    public enum PropGroup {
        COLLECT_ANIMAL, COLLECT_HISTORY_ANIMAL, ADD_COLLECT_TO_FRIEND_LIMIT, UNIVERSAL_CARD;

        public final String[] nickNames = {"抽卡道具", "历史图鉴随机卡道具", "抽好友卡道具", "万能卡道具"};

        public String nickName() {
            return nickNames[ordinal()];
        }
    }

    public enum BookStatus {
        NOT_START, DOING, END;

        public final String[] nickNames = {"未开启", "进行中", "已结束"};

        public String nickName() {
            return nickNames[ordinal()];
        }

        public Boolean match(String status) {
            if (name().equals(NOT_START.name())) {
                return false;
            }
            return name().equals(status) || "ALL".equals(status);
        }
    }

    public enum BookCollectedStatus {
        NOT_COMPLETED, COMPLETED;

        public Boolean match(String status) {
            return name().equals(status) || "ALL".equals(status);
        }
    }

    public enum MedalGenerationStatus {
        CAN_NOT_GENERATE, CAN_GENERATE, GENERATED;

        public final String[] nickNames = {"收集中", "已集齐", "已合成"};

        public String nickName() {
            return nickNames[ordinal()];
        }

        public Boolean match(String status) {
            return name().equals(status) || "ALL".equals(status);
        }
    }

    public enum FantasticLevel {
        COMMON, RARE, MAGIC;

        public final String[] nickNames = {"普通", "稀有", "神奇"};

        public String nickName() {
            return nickNames[ordinal()];
        }
    }

    public interface TimingType {
        int EVERY_DAY = 0;
        int LAST_DAY = 1;

        String[] nickNames = {"每天使用", "专辑最后一天"};
    }

    public interface CollectToFriendType {

        int NONE = 0;
        int COLLECT = 1;
        int NOT_COLLECT = 2;

        String[] nickNames = {"不帮抽", "帮抽已选好友", "帮抽未选好友"};

    }

    public interface BookStatusType {
        int ALL = 0;
        int END = 1;
        int DOING = 2;

        String[] nickNames = {"全部图鉴", "往期图鉴", "本期图鉴"};
        String[] types = {"ALL", "END", "DOING"};
    }

    public interface BookCollectedStatusType {
        int ALL = 0;
        int NOT_COMPLETED = 1;
        int COMPLETED = 2;

        String[] nickNames = {"全部状态", "未完成收集", "已完成收集"};
        String[] types = {"ALL", "NOT_COMPLETED", "COMPLETED"};
    }

    public interface MedalGenerationStatusType {
        int ALL = 0;
        int CAN_NOT_GENERATE = 1;
        int CAN_GENERATE = 2;
        int GENERATED = 3;

        String[] nickNames = {"全部类型", "未能合成", "可以合成", "已经合成"};
        String[] types = {"ALL", "CAN_NOT_GENERATE", "CAN_GENERATE", "GENERATED"};
    }

    public interface FantasticLevelType {
        int COMMON = 0;
        int RARE = 1;
        int MAGIC = 2;

        String[] nickNames = {"普通", "稀有", "神奇"};
        int[] stars = {1, 2, 3};
    }
}
