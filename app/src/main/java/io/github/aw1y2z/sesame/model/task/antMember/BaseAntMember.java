package io.github.aw1y2z.sesame.model.task.antMember;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import io.github.aw1y2z.sesame.data.task.ModelTask;
import io.github.aw1y2z.sesame.model.base.TaskCommon;
import io.github.aw1y2z.sesame.model.extensions.ExtensionsHandle;
import io.github.aw1y2z.sesame.util.Log;
import io.github.aw1y2z.sesame.util.MessageUtil;
import io.github.aw1y2z.sesame.util.Status;
import io.github.aw1y2z.sesame.util.StringUtil;
import io.github.aw1y2z.sesame.util.TaskCancelledException;
import io.github.aw1y2z.sesame.util.TimeUtil;
import io.github.aw1y2z.sesame.util.idMap.UserIdMap;

/**
 * 蚂蚁会员的公共基类：会员任务与会员广告任务共用一次列表取数，但各自独立分流、黑名单与限流状态。
 */
public abstract class BaseAntMember extends ModelTask {

    protected final String TAG = getClass().getSimpleName();

    private static final String AUX_TAG = "BaseAntMember";

    /** 列表结果进程内缓存：两类任务共享同一次取数，不重复请求 */
    private static final long CACHE_TTL_MS = 60_000L;
    /** 空列表后的短冷却：避免每轮空刷，但不整天锁死 */
    private static final long EMPTY_COOLDOWN_SEC = 600L;
    /** 单任务失败或待确认后的冷却 */
    private static final long TASK_COOLDOWN_SEC = 1800L;
    private static final int MAX_TASKS_PER_ROUND = 4;
    private static final int MAX_AD_TASKS_PER_ROUND = 3;
    private static final int MAX_TIMES_PER_TASK = 3;
    private static final int MAX_FETCH_FAILURES = 3;
    private static final int FETCH_COOLDOWN_SEC = 600;

    private static final String FLAG_LIST_RISK = "MemberTaskV2::listRiskBlocked";
    private static final String FLAG_LIST_FAILED = "MemberTaskV2::listFetchFailed";
    private static final String INT_FETCH_FAIL = "MemberTaskV2::listFetchFailCount";
    private static final String INT_FETCH_COOLDOWN = "MemberTaskV2::listCooldownUntilSec";
    private static final String INT_EMPTY_COOLDOWN = "MemberTaskV2::emptyCooldownUntilSec";
    private static final String KEY_TASK_COOLDOWN = "MemberTaskV2::taskCd::";
    private static final String KEY_AD_DONE = "MemberTaskV2::adDone::";

    private static String cacheUid = "";
    private static long cacheAtMs = 0L;
    private static ListResult cachedResult;

    /** 解析后的任务条目（兼容 taskConfigInfo 与 simpleTaskConfig 两套结构） */
    static final class TaskItem {
        String name = "";
        String configId = "";
        String awardPoint = "";
        String targetBusiness = "";
        String status = "";
        String pageMark = "";
        boolean adTask;
        int currentCount;
        int targetCount;
        int browseSeconds = 15;
        JSONObject lightsAdExtMap;

        int remainingTimes() {
            if (targetCount > 0) {
                return Math.max(0, targetCount - currentCount);
            }
            return 1;
        }

        boolean isCountReached() {
            return targetCount > 0 && currentCount >= targetCount;
        }

        static TaskItem from(JSONObject t, boolean forceAd) {
            TaskItem it = new TaskItem();
            JSONObject cfg = taskConfig(t);
            String n = cfg == null ? "" : cfg.optString("name", "");
            if (n.isEmpty() && cfg != null) {
                n = cfg.optString("title", "");
            }
            if (n.isEmpty()) {
                n = t.optString("name", "");
            }
            if (n.isEmpty()) {
                n = t.optString("title", "");
            }
            it.name = n == null ? "" : n.trim();
            String cid = cfg == null ? "" : cfg.optString("id", "");
            if (cid.isEmpty() && cfg != null) {
                cid = cfg.optString("configId", "");
            }
            if (cid.isEmpty()) {
                cid = t.optString("configId", "");
            }
            it.configId = cid == null ? "" : cid.trim();
            it.awardPoint = awardPointOf(cfg);
            it.adTask = forceAd || isAdTask(t);
            it.currentCount = parseIntValue(t.opt("currentCount"));
            it.targetCount = parseIntValue(t.opt("targetCount"));
            if (it.targetCount <= 0 && cfg != null) {
                it.targetCount = parseIntValue(cfg.opt("targetCount"));
                if (it.targetCount <= 0) {
                    JSONArray stages = cfg.optJSONArray("stageVOList");
                    if (stages != null && stages.length() > 0) {
                        JSONObject s0 = stages.optJSONObject(0);
                        if (s0 != null) {
                            it.targetCount = parseIntValue(s0.opt("stageTargetCount"));
                        }
                    }
                }
            }
            it.browseSeconds = cfg == null ? 15 : cfg.optInt("browseSeconds", 15);
            it.targetBusiness = targetBusinessOf(t, cfg);
            String st = t.optString("status", "");
            if (st.isEmpty()) {
                st = t.optString("taskStatus", "");
            }
            it.status = st == null ? "" : st.trim().toUpperCase();
            it.lightsAdExtMap = t.optJSONObject("lightsAdExtMap");
            JSONObject ext = t.optJSONObject("extInfo");
            it.pageMark = ext == null ? "" : ext.optString("pageMark", "");
            return it;
        }
    }

    static final class ListResult {
        boolean ok;
        boolean risk;
        boolean failedAllDay;
        final List<TaskItem> tasks = new ArrayList<>();
        final Set<String> seenKeys = new LinkedHashSet<>();
        final List<JSONObject> nonBrowseCategories = new ArrayList<>();
        final Set<String> historyDoneIds = new LinkedHashSet<>();
        final Set<String> historyDoneNames = new LinkedHashSet<>();

        void addTask(TaskItem item) {
            if (item == null || (item.name.isEmpty() && item.configId.isEmpty())) {
                return;
            }
            String key = (item.adTask ? "ad|" : "n|") + (item.configId.isEmpty() ? item.name : item.configId);
            if (!seenKeys.add(key)) {
                return;
            }
            tasks.add(item);
        }

        TaskItem findTask(String configId, String name) {
            for (TaskItem t : tasks) {
                if (!configId.isEmpty() && configId.equals(t.configId)) {
                    return t;
                }
            }
            if (!name.isEmpty()) {
                for (TaskItem t : tasks) {
                    if (name.equals(t.name)) {
                        return t;
                    }
                }
            }
            return null;
        }

        boolean isHistoryDoneToday(String configId, String name) {
            return (!configId.isEmpty() && historyDoneIds.contains(configId))
                    || (!name.isEmpty() && historyDoneNames.contains(name));
        }
    }

    private static String labelFor(boolean adOnly) {
        return adOnly ? "会员广告任务" : "会员任务";
    }

    static JSONObject taskConfig(JSONObject task) {
        if (task == null) {
            return null;
        }
        JSONObject cfg = task.optJSONObject("taskConfigInfo");
        if (cfg == null) {
            cfg = task.optJSONObject("simpleTaskConfig");
        }
        return cfg;
    }

    /** 广告任务判定：adTask=true 且无 targetBusiness。 */
    static boolean isAdTask(JSONObject task) {
        if (task == null || !task.optBoolean("adTask")) {
            return false;
        }
        JSONObject cfg = taskConfig(task);
        JSONArray tb = cfg == null ? null : cfg.optJSONArray("targetBusiness");
        if (tb == null || tb.length() == 0) {
            tb = task.optJSONArray("targetBusiness");
        }
        if (tb != null && tb.length() > 0) {
            return false;
        }
        return task.optString("targetBusiness", "").isEmpty();
    }

    @Override
    public Boolean check() {
        if (TaskCommon.IS_ENERGY_TIME) {
            Log.i(TAG, "任务暂停⏸️" + getName() + ":当前为仅收能量时间");
            return false;
        }
        return true;
    }

    /** 会员任务/会员广告任务统一入口：两类共用列表取数，只处理各自类型的任务。 */
    protected void runMemberTaskList(boolean adOnly, Set<String> blacklist) {
        String label = labelFor(adOnly);
        ListResult res = fetchTaskList(false);
        if (res.risk) {
            logOnceResult("memberv2::risk::" + label, label + "⏭️任务列表被平台限流，今日暂停");
            return;
        }
        if (res.failedAllDay) {
            logOnceResult("memberv2::failall::" + label, label + "⏭️任务列表连续获取失败，今日暂停");
            return;
        }
        if (!res.ok) {
            return;
        }
        try {
            processTasks(res, adOnly, blacklist, label);
        } catch (TaskCancelledException e) {
            throw e;
        } catch (Throwable t) {
            Log.err(TAG, "runMemberTaskList err:", t);
        }
    }

    private void processTasks(ListResult res, boolean adOnly, Set<String> blacklist, String label) {
        if (!adOnly) {
            for (JSONObject category : res.nonBrowseCategories) {
                try {
                    ExtensionsHandle.handleAlphaRequest("antMember", "doMoreTask", category);
                } catch (TaskCancelledException e) {
                    throw e;
                } catch (Throwable t) {
                    Log.err(TAG, "member doMoreTask err:", t);
                }
            }
        }
        long nowSec = System.currentTimeMillis() / 1000L;
        List<TaskItem> todo = new ArrayList<>();
        for (TaskItem it : res.tasks) {
            if (it.adTask != adOnly || it.name.isEmpty()) {
                continue;
            }
            if (blacklist != null && blacklist.contains(it.name)) {
                logSkipOnce("memberv2::black::" + it.name, label + "⏭️跳过[" + it.name + "]#在黑名单");
                continue;
            }
            if (isDoneStatus(it.status) || it.isCountReached()) {
                continue;
            }
            if (adOnly && Status.hasFlagToday(KEY_AD_DONE + it.name)) {
                continue;
            }
            if (!adOnly && !isBrowseBusiness(it.targetBusiness)) {
                logSkipOnce("memberv2::biz::" + it.name, label + "⏭️跳过[" + it.name + "]#非浏览类任务");
                continue;
            }
            if (Status.getIntFlagToday(KEY_TASK_COOLDOWN + it.name) > nowSec) {
                continue;
            }
            todo.add(it);
        }
        int limit = adOnly ? MAX_AD_TASKS_PER_ROUND : MAX_TASKS_PER_ROUND;
        if (todo.size() > limit) {
            todo = new ArrayList<>(todo.subList(0, limit));
        }
        if (adOnly) {
            for (TaskItem it : todo) {
                if (Thread.currentThread().isInterrupted()) {
                    return;
                }
                doAdTask(it, label);
            }
            return;
        }
        if (todo.isEmpty()) {
            return;
        }
        if (!batchApply(todo, label)) {
            return;
        }
        Map<TaskItem, Integer> submitted = new LinkedHashMap<>();
        for (TaskItem it : todo) {
            if (Status.hasFlagToday(FLAG_LIST_RISK)) {
                break;
            }
            int remaining = it.remainingTimes();
            if (remaining <= 0) {
                continue;
            }
            int times = Math.min(remaining, MAX_TIMES_PER_TASK);
            int done = 0;
            boolean aborted = false;
            for (int i = 0; i < times; i++) {
                if (Thread.currentThread().isInterrupted()) {
                    aborted = true;
                    break;
                }
                String[] spec = splitBrowseBusiness(it.targetBusiness);
                if (spec == null) {
                    Log.i(TAG, label + "⏭️跳过[" + it.name + "]#浏览参数无效");
                    break;
                }
                JSONObject jo;
                try {
                    jo = new JSONObject(AntMemberRpcCall.executeTask(spec[0], spec[1]));
                } catch (Throwable t) {
                    Log.err(TAG, "executeTask err:", t);
                    break;
                }
                if (isSuccess(jo)) {
                    done++;
                    Log.i(TAG, label + "浏览上报已提交[" + it.name + "](" + (i + 1) + "/" + times + ")");
                    TimeUtil.sleep(500L);
                    continue;
                }
                if (isRiskControl(jo)) {
                    markRisk();
                    logOnceResult("memberv2::risk::" + label, label + "⏭️任务上报被平台限流，今日暂停");
                    aborted = true;
                    break;
                }
                if (MessageUtil.isRetryable(jo) || MessageUtil.isServerBusy(jo)) {
                    Log.i(TAG, label + "⏭️上报暂不可用[" + it.name + "]");
                    setTaskCooldown(it.name, nowSec);
                    break;
                }
                Log.i(TAG, label + "⏭️上报未成功[" + it.name + "]#" + StringUtil.truncate(jo.toString(), 160));
                MessageUtil.checkResultCodeAndMarkTaskBlackList("AntMemberTaskList", it.name, jo);
                setTaskCooldown(it.name, nowSec);
                break;
            }
            if (done > 0) {
                submitted.put(it, done);
            }
            if (aborted) {
                break;
            }
        }
        if (!submitted.isEmpty()) {
            verifySubmitted(submitted, label);
        }
    }

    private boolean batchApply(List<TaskItem> todo, String label) {
        JSONArray ids = new JSONArray();
        String pageMark = "";
        for (TaskItem it : todo) {
            if (it.configId.isEmpty()) {
                continue;
            }
            ids.put(it.configId);
            if (pageMark.isEmpty() && !it.pageMark.isEmpty()) {
                pageMark = it.pageMark;
            }
        }
        if (ids.length() == 0) {
            todo.clear();
            return false;
        }
        try {
            JSONObject jo = new JSONObject(AntMemberRpcCall.batchApplyTask(pageMark, ids));
            if (isSuccess(jo)) {
                JSONObject resultMap = resultMapOf(jo);
                List<TaskItem> kept = new ArrayList<>();
                long nowSec = System.currentTimeMillis() / 1000L;
                for (TaskItem it : todo) {
                    if (it.configId.isEmpty()) {
                        continue;
                    }
                    String r = resultMap == null ? "SUCCESS" : resultMap.optString(it.configId, "");
                    if (resultMap == null || "SUCCESS".equalsIgnoreCase(r)) {
                        kept.add(it);
                    } else {
                        Log.i(TAG, label + "⏭️申请未成功[" + it.name + "]");
                        setTaskCooldown(it.name, nowSec);
                    }
                }
                todo.clear();
                todo.addAll(kept);
                if (!todo.isEmpty()) {
                    TimeUtil.sleep(300L);
                }
                return true;
            }
            if (isRiskControl(jo)) {
                markRisk();
                logOnceResult("memberv2::risk::" + label, label + "⏭️申请任务被平台限流，今日暂停");
                todo.clear();
                return false;
            }
        } catch (Throwable t) {
            Log.err(TAG, "batchApplyTask err:", t);
        }
        return applyOneByOne(todo, label);
    }

    private boolean applyOneByOne(List<TaskItem> todo, String label) {
        List<TaskItem> kept = new ArrayList<>();
        long nowSec = System.currentTimeMillis() / 1000L;
        for (TaskItem it : todo) {
            if (Thread.currentThread().isInterrupted()) {
                return false;
            }
            long cfgId;
            try {
                cfgId = Long.parseLong(it.configId);
            } catch (Throwable ignored) {
                Log.i(TAG, label + "⏭️跳过[" + it.name + "]#缺少任务编号");
                continue;
            }
            try {
                JSONObject jo = new JSONObject(AntMemberRpcCall.applyTask(it.name, cfgId));
                if (isSuccess(jo)) {
                    kept.add(it);
                    TimeUtil.sleep(300L);
                    continue;
                }
                if (isRiskControl(jo)) {
                    markRisk();
                    logOnceResult("memberv2::risk::" + label, label + "⏭️申请任务被平台限流，今日暂停");
                    todo.clear();
                    return false;
                }
                if (MessageUtil.isRetryable(jo) || MessageUtil.isServerBusy(jo)) {
                    Log.i(TAG, label + "⏭️申请暂不可用[" + it.name + "]");
                    setTaskCooldown(it.name, nowSec);
                } else {
                    Log.i(TAG, label + "⏭️申请失败[" + it.name + "]#" + StringUtil.truncate(jo.toString(), 160));
                    MessageUtil.checkResultCodeAndMarkTaskBlackList("AntMemberTaskList", it.name, jo);
                    setTaskCooldown(it.name, nowSec);
                }
            } catch (Throwable t) {
                Log.err(TAG, "applyTask err:", t);
                setTaskCooldown(it.name, nowSec);
            }
        }
        todo.clear();
        todo.addAll(kept);
        return true;
    }

    private void verifySubmitted(Map<TaskItem, Integer> submitted, String label) {
        long nowSec = System.currentTimeMillis() / 1000L;
        if (Status.hasFlagToday(FLAG_LIST_RISK) || Status.hasFlagToday(FLAG_LIST_FAILED)) {
            Log.i(TAG, label + "列表暂不可用，本轮上报结果留待下轮确认");
            for (TaskItem it : submitted.keySet()) {
                setTaskCooldown(it.name, nowSec);
            }
            return;
        }
        ListResult res = fetchTaskList(true);
        if (!res.ok) {
            Log.i(TAG, label + "回读列表失败，本轮上报结果留待下轮确认");
            for (TaskItem it : submitted.keySet()) {
                setTaskCooldown(it.name, nowSec);
            }
            return;
        }
        for (Map.Entry<TaskItem, Integer> e : submitted.entrySet()) {
            TaskItem it = e.getKey();
            int times = e.getValue();
            boolean allTimes = times >= it.remainingTimes();
            TaskItem now = res.findTask(it.configId, it.name);
            boolean confirmed;
            if (now != null) {
                confirmed = now.isCountReached() || isDoneStatus(now.status);
            } else if (allTimes) {
                // 任务消失：需有今日已完成历史，或回读列表非空（排除接口空结果误判完成）
                confirmed = res.isHistoryDoneToday(it.configId, it.name) || !res.tasks.isEmpty();
            } else {
                confirmed = false;
            }
            if (confirmed) {
                Log.other(label + "🎖️完成[" + it.name + "]#获得[" + multiplyAward(it.awardPoint, times) + "积分]");
            } else {
                Log.i(TAG, label + "上报待服务端确认[" + it.name + "]");
                if (now != null || allTimes) {
                    setTaskCooldown(it.name, nowSec);
                }
            }
        }
    }

    private void doAdTask(TaskItem it, String label) {
        try {
            JSONObject extMap = it.lightsAdExtMap;
            if (extMap == null) {
                Log.i(TAG, label + "⏭️跳过[" + it.name + "]#广告任务缺少扩展参数");
                MessageUtil.MarkTaskBlackListConfirm("AntMember", "AntMemberAdTaskList", "会员广告任务", it.name);
                return;
            }
            String bizId = extMap.optString("bizId", "");
            String adId = extMap.optString("adId", "");
            if (bizId.isEmpty() || adId.isEmpty()) {
                Log.i(TAG, label + "⏭️跳过[" + it.name + "]#广告任务缺少必要参数");
                MessageUtil.MarkTaskBlackListConfirm("AntMember", "AntMemberAdTaskList", "会员广告任务", it.name);
                return;
            }
            int awardNum = parseIntSafe(it.awardPoint);
            JSONObject applyJo = new JSONObject(AntMemberRpcCall.applyAdTask(bizId, adId, awardNum, extMap));
            if (!isSuccess(applyJo)) {
                if (isRiskControl(applyJo)) {
                    markRisk();
                    logOnceResult("memberv2::risk::" + label, label + "⏭️广告任务被平台限流，今日暂停");
                    return;
                }
                if (MessageUtil.isRetryable(applyJo) || MessageUtil.isServerBusy(applyJo)) {
                    Log.i(TAG, label + "⏭️广告任务申请暂不可用[" + it.name + "]");
                    setTaskCooldown(it.name, System.currentTimeMillis() / 1000L);
                    return;
                }
                Log.i(TAG, label + "⏭️广告任务申请失败[" + it.name + "]#" + StringUtil.truncate(applyJo.toString(), 160));
                MessageUtil.checkResultCodeAndMarkTaskBlackList("AntMemberAdTaskList", it.name, applyJo);
                setTaskCooldown(it.name, System.currentTimeMillis() / 1000L);
                return;
            }
            int waitSec = Math.max(it.browseSeconds > 0 ? it.browseSeconds : 15, 15);
            Log.i(TAG, label + "广告任务等待浏览[" + it.name + "]时长" + waitSec + "秒");
            for (int s = 0; s < waitSec; s++) {
                if (Thread.currentThread().isInterrupted()) {
                    Log.i(TAG, label + "广告任务等待已中断[" + it.name + "]");
                    return;
                }
                TimeUtil.sleep(1000L);
            }
            JSONObject finishJo = new JSONObject(AntMemberRpcCall.finishAdTask(bizId));
            if (!isSuccess(finishJo)) {
                if (isRiskControl(finishJo)) {
                    markRisk();
                    logOnceResult("memberv2::risk::" + label, label + "⏭️广告任务被平台限流，今日暂停");
                    return;
                }
                Log.i(TAG, label + "⏭️广告任务完成失败[" + it.name + "]#" + StringUtil.truncate(finishJo.toString(), 160));
                MessageUtil.checkResultCodeAndMarkTaskBlackList("AntMemberAdTaskList", it.name, finishJo);
                setTaskCooldown(it.name, System.currentTimeMillis() / 1000L);
                return;
            }
            Status.flagToday(KEY_AD_DONE + it.name);
            Log.other(label + "🎖️完成[" + it.name + "]#获得[" + awardNum + "积分]");
        } catch (TaskCancelledException e) {
            throw e;
        } catch (Throwable t) {
            Log.err(TAG, "doAdTask err:", t);
        }
    }

    private ListResult fetchTaskList(boolean force) {
        String uid = UserIdMap.getCurrentUid();
        long now = System.currentTimeMillis();
        synchronized (BaseAntMember.class) {
            if (!force && cachedResult != null && Objects.equals(cacheUid, uid)
                    && now - cacheAtMs < CACHE_TTL_MS) {
                return cachedResult;
            }
            if (Status.hasFlagToday(FLAG_LIST_RISK)) {
                ListResult r = new ListResult();
                r.risk = true;
                return r;
            }
            if (Status.hasFlagToday(FLAG_LIST_FAILED)) {
                ListResult r = new ListResult();
                r.failedAllDay = true;
                return r;
            }
            if (!force) {
                long cdUntil = Status.getIntFlagToday(INT_FETCH_COOLDOWN);
                if (cdUntil > 0 && now / 1000L < cdUntil) {
                    Log.i(TAG, "任务列表冷却中，本轮跳过");
                    return new ListResult();
                }
                long emptyUntil = Status.getIntFlagToday(INT_EMPTY_COOLDOWN);
                if (cachedResult != null && Objects.equals(cacheUid, uid) && cachedResult.ok
                        && cachedResult.tasks.isEmpty() && now / 1000L < emptyUntil) {
                    return cachedResult;
                }
            }
            JSONObject jo;
            try {
                jo = new JSONObject(AntMemberRpcCall.queryAllStatusTaskListV2());
            } catch (Throwable t) {
                Log.err(TAG, "queryAllStatusTaskListV2 err:", t);
                return force ? new ListResult() : handleFetchFailure("请求异常");
            }
            TimeUtil.sleep(500L);
            if (isRiskControl(jo)) {
                markRisk();
                ListResult r = new ListResult();
                r.risk = true;
                return r;
            }
            if (!isSuccess(jo)) {
                return force ? new ListResult() : handleFetchFailure("接口返回失败");
            }
            if (Status.getIntFlagToday(INT_FETCH_FAIL) > 0) {
                Status.setIntFlagToday(INT_FETCH_FAIL, 0);
            }
            ListResult res = parseResult(jo);
            cacheUid = uid;
            cacheAtMs = now;
            cachedResult = res;
            if (res.ok && res.tasks.isEmpty()) {
                Status.setIntFlagToday(INT_EMPTY_COOLDOWN, (int) (now / 1000L + EMPTY_COOLDOWN_SEC));
            }
            return res;
        }
    }

    private ListResult handleFetchFailure(String reason) {
        int failures = Status.getIntFlagToday(INT_FETCH_FAIL) + 1;
        Status.setIntFlagToday(INT_FETCH_FAIL, failures);
        Status.setIntFlagToday(INT_FETCH_COOLDOWN,
                (int) (System.currentTimeMillis() / 1000L + FETCH_COOLDOWN_SEC));
        ListResult r = new ListResult();
        if (failures >= MAX_FETCH_FAILURES) {
            Status.flagToday(FLAG_LIST_FAILED);
            r.failedAllDay = true;
        } else {
            Log.i(TAG, "任务列表获取失败(" + reason + ")，第" + failures + "/" + MAX_FETCH_FAILURES + "次，稍后重试");
        }
        return r;
    }

    private ListResult parseResult(JSONObject jo) {
        ListResult res = new ListResult();
        res.ok = true;
        try {
            JSONObject data = jo.optJSONObject("resultData");
            JSONObject root = data == null ? jo : data;
            for (JSONArray cats : new JSONArray[]{
                    root.optJSONArray("categoryTaskVOList"), root.optJSONArray("categoryTaskList"),
                    jo.optJSONArray("categoryTaskVOList"), jo.optJSONArray("categoryTaskList")}) {
                collectCategories(cats, res);
            }
            collectTaskArray(root.optJSONArray("taskProcessVOList"), res, false);
            collectTaskArray(root.optJSONArray("availableTaskList"), res, false);
            collectTaskArray(jo.optJSONArray("availableTaskList"), res, false);
            collectTaskArray(root.optJSONArray("adTaskList"), res, true);
            collectTaskArray(jo.optJSONArray("adTaskList"), res, true);
            String today = todayPrefix();
            long dayStart = todayStartMillis(today);
            collectHistoryDone(root.optJSONArray("taskHistoryVOList"), res, today, dayStart);
            collectHistoryDone(jo.optJSONArray("taskHistoryList"), res, today, dayStart);
        } catch (Throwable t) {
            Log.err(TAG, "parseResult err:", t);
            res.ok = false;
        }
        return res;
    }

    private static String todayPrefix() {
        return new java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.CHINA)
                .format(new java.util.Date());
    }

    private static long todayStartMillis(String today) {
        try {
            return new java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.CHINA)
                    .parse(today).getTime();
        } catch (Throwable ignored) {
            return System.currentTimeMillis() - 86_400_000L;
        }
    }

    private static void collectHistoryDone(JSONArray arr, ListResult res, String today, long dayStart) {
        if (arr == null) {
            return;
        }
        long dayEnd = dayStart + 86_400_000L;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject t = arr.optJSONObject(i);
            if (t == null) {
                continue;
            }
            String st = t.optString("status", "");
            if (st.isEmpty()) {
                st = t.optString("taskStatus", "");
            }
            if ("EXPIRED".equalsIgnoreCase(st == null ? "" : st.trim())) {
                continue;
            }
            boolean todayDone = false;
            JSONObject ext = t.optJSONObject("extInfo");
            String awardTime = ext == null ? "" : ext.optString("awardSuccessTime", "");
            if (!awardTime.isEmpty() && awardTime.startsWith(today)) {
                todayDone = true;
            } else if (isMillisInRange(t.opt("awardSuccessTime"), dayStart, dayEnd)
                    || isMillisInRange(t.opt("gmtFinish"), dayStart, dayEnd)) {
                todayDone = true;
            }
            if (!todayDone) {
                continue;
            }
            JSONObject cfg = taskConfig(t);
            String cid = cfg == null ? "" : cfg.optString("id", "");
            if (cid.isEmpty() && cfg != null) {
                cid = cfg.optString("configId", "");
            }
            if (cid.isEmpty()) {
                cid = t.optString("configId", "");
            }
            cid = cid == null ? "" : cid.trim();
            if (!cid.isEmpty()) {
                res.historyDoneIds.add(cid);
            }
            String n = cfg == null ? "" : cfg.optString("name", "");
            if (n.isEmpty() && cfg != null) {
                n = cfg.optString("title", "");
            }
            n = n == null ? "" : n.trim();
            if (!n.isEmpty()) {
                res.historyDoneNames.add(n);
            }
        }
    }

    private static boolean isMillisInRange(Object v, long start, long end) {
        if (v == null) {
            return false;
        }
        long ms;
        if (v instanceof Number) {
            ms = ((Number) v).longValue();
        } else {
            try {
                ms = Long.parseLong(String.valueOf(v).trim());
            } catch (Throwable ignored) {
                return false;
            }
        }
        if (ms > 0 && ms < 10_000_000_000L) {
            ms *= 1000L;
        }
        return ms >= start && ms < end;
    }

    private static void collectCategories(JSONArray cats, ListResult res) {
        if (cats == null) {
            return;
        }
        for (int i = 0; i < cats.length(); i++) {
            JSONObject cat = cats.optJSONObject(i);
            if (cat == null) {
                continue;
            }
            String type = cat.optString("type", "");
            if (!"BROWSE".equals(type)) {
                res.nonBrowseCategories.add(cat);
            }
            collectTaskArray(cat.optJSONArray("taskList"), res, false);
            collectTaskArray(cat.optJSONArray("taskVOList"), res, false);
        }
    }

    private static void collectTaskArray(JSONArray arr, ListResult res, boolean forceAd) {
        if (arr == null) {
            return;
        }
        for (int i = 0; i < arr.length(); i++) {
            JSONObject t = arr.optJSONObject(i);
            if (t == null) {
                continue;
            }
            res.addTask(TaskItem.from(t, forceAd));
        }
    }

    /** 从响应里收集任务名称候选：广告任务归广告候选，其余归普通候选；只提供候选项，不改黑名单。 */
    static void collectCandidateNames(JSONObject jo, Set<String> normalNames, Set<String> adNames) {
        if (jo == null || normalNames == null || adNames == null) {
            return;
        }
        try {
            JSONObject data = jo.optJSONObject("resultData");
            JSONObject root = data == null ? jo : data;
            List<JSONArray> arrays = new ArrayList<>();
            arrays.add(root.optJSONArray("taskProcessVOList"));
            arrays.add(root.optJSONArray("availableTaskList"));
            arrays.add(jo.optJSONArray("availableTaskList"));
            arrays.add(root.optJSONArray("adTaskList"));
            arrays.add(jo.optJSONArray("adTaskList"));
            arrays.add(root.optJSONArray("taskHistoryVOList"));
            arrays.add(jo.optJSONArray("taskHistoryList"));
            arrays.add(root.optJSONArray("categoryTaskVOList"));
            arrays.add(root.optJSONArray("categoryTaskList"));
            arrays.add(jo.optJSONArray("categoryTaskVOList"));
            arrays.add(jo.optJSONArray("categoryTaskList"));
            for (JSONArray arr : arrays) {
                collectCandidateFromArray(arr, normalNames, adNames);
            }
        } catch (Throwable t) {
            Log.err(AUX_TAG, "collectCandidateNames err:", t);
        }
    }

    private static void collectCandidateFromArray(JSONArray arr, Set<String> normalNames, Set<String> adNames) {
        if (arr == null) {
            return;
        }
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) {
                continue;
            }
            if (o.has("taskList") || o.has("taskVOList")) {
                collectCandidateFromArray(o.optJSONArray("taskList"), normalNames, adNames);
                collectCandidateFromArray(o.optJSONArray("taskVOList"), normalNames, adNames);
                continue;
            }
            JSONObject cfg = taskConfig(o);
            if (cfg == null) {
                continue;
            }
            String n = cfg.optString("name", "");
            if (n.isEmpty()) {
                n = cfg.optString("title", "");
            }
            n = n == null ? "" : n.trim();
            if (n.isEmpty()) {
                continue;
            }
            if (isAdTask(o)) {
                adNames.add(n);
            } else {
                normalNames.add(n);
            }
        }
    }

    private static String awardPointOf(JSONObject cfg) {
        if (cfg == null) {
            return "";
        }
        JSONObject awardParam = cfg.optJSONObject("awardParam");
        if (awardParam != null) {
            return awardParam.optString("awardParamPoint", "");
        }
        JSONArray stages = cfg.optJSONArray("stageVOList");
        if (stages != null && stages.length() > 0) {
            JSONObject stage = stages.optJSONObject(0);
            if (stage != null) {
                JSONObject p = stage.optJSONObject("awardParam");
                if (p != null) {
                    return p.optString("awardParamPoint", "");
                }
            }
        }
        return "";
    }

    private static String targetBusinessOf(JSONObject t, JSONObject cfg) {
        JSONArray arr = t.optJSONArray("targetBusiness");
        if (arr == null || arr.length() == 0) {
            arr = cfg == null ? null : cfg.optJSONArray("targetBusiness");
        }
        if (arr != null && arr.length() > 0) {
            return arr.optString(0, "");
        }
        String s = t.optString("targetBusiness", "");
        if (s.isEmpty() && cfg != null) {
            s = cfg.optString("targetBusiness", "");
        }
        return s == null ? "" : s;
    }

    private static int parseIntValue(Object v) {
        if (v == null) {
            return 0;
        }
        if (v instanceof Number) {
            return ((Number) v).intValue();
        }
        try {
            String s = String.valueOf(v).trim();
            if (s.isEmpty()) {
                return 0;
            }
            return (int) Double.parseDouble(s);
        } catch (Throwable ignored) {
            return 0;
        }
    }

    private static int parseIntSafe(String s) {
        try {
            return Integer.parseInt(s == null ? "" : s.trim());
        } catch (Throwable ignored) {
            return 0;
        }
    }

    private static boolean isBrowseBusiness(String tb) {
        return tb != null && tb.startsWith("BROWSE#") && tb.split("#").length >= 2;
    }

    /** 返回 {bizParam, bizSubType}，参数顺序与原浏览任务上报一致。 */
    private static String[] splitBrowseBusiness(String tb) {
        if (tb == null) {
            return null;
        }
        String[] p = tb.split("#");
        if (p.length < 2 || !"BROWSE".equals(p[0])) {
            return null;
        }
        if (p.length > 2) {
            return new String[]{p[2], p[1]};
        }
        return new String[]{p[1], p[0]};
    }

    private static boolean isDoneStatus(String status) {
        return status.endsWith("AWARDED") || status.endsWith("FINISHED") || status.endsWith("RECEIVED")
                || status.endsWith("COMPLETED") || status.endsWith("EXPIRED");
    }

    private static JSONObject resultMapOf(JSONObject jo) {
        if (jo == null) {
            return null;
        }
        JSONObject data = jo.optJSONObject("resultData");
        JSONObject map = data == null ? null : data.optJSONObject("resultMap");
        if (map == null) {
            map = jo.optJSONObject("resultMap");
        }
        return map;
    }

    static boolean isSuccess(JSONObject jo) {
        if (jo == null || isRiskControl(jo)) {
            return false;
        }
        String rc = jo.optString("resultCode", "").trim();
        if ("SUCCESS".equalsIgnoreCase(rc) || "100000000".equals(rc) || "100".equals(rc) || "200".equals(rc)) {
            return true;
        }
        if ("100000000".equals(jo.optString("code", "").trim())) {
            return true;
        }
        if (jo.optBoolean("success")) {
            return true;
        }
        if (jo.has("error") && !jo.optString("error", "").isEmpty()) {
            return false;
        }
        return jo.has("resultData")
                || jo.has("availableTaskList") || jo.has("taskProcessVOList")
                || jo.has("categoryTaskVOList") || jo.has("categoryTaskList")
                || jo.has("taskHistoryList") || jo.has("taskHistoryVOList");
    }

    static boolean isRiskControl(JSONObject jo) {
        if (jo == null) {
            return false;
        }
        for (String field : new String[]{"error", "errorTip", "code", "resultCode", "errorCode"}) {
            if ("1009".equals(jo.optString(field, "").trim())) {
                return true;
            }
        }
        String msg = jo.optString("errorMessage", "") + jo.optString("desc", "")
                + jo.optString("resultDesc", "");
        return msg.contains("人气太旺") || msg.contains("操作频繁") || msg.contains("访问过于频繁");
    }

    private static void markRisk() {
        Status.flagToday(FLAG_LIST_RISK);
    }

    private void setTaskCooldown(String name, long nowSec) {
        Status.setIntFlagToday(KEY_TASK_COOLDOWN + name, (int) (nowSec + TASK_COOLDOWN_SEC));
    }

    private void logSkipOnce(String flag, String message) {
        if (Status.hasFlagToday(flag)) {
            return;
        }
        Status.flagToday(flag);
        Log.i(TAG, message);
    }

    private void logOnceResult(String flag, String message) {
        if (Status.hasFlagToday(flag)) {
            return;
        }
        Status.flagToday(flag);
        Log.other(message);
    }

    private static String multiplyAward(String awardPoint, int times) {
        String base = awardPoint == null || awardPoint.isEmpty() ? "0" : awardPoint.trim();
        if (times <= 1) {
            return base;
        }
        try {
            return String.valueOf(Long.parseLong(base) * times);
        } catch (Throwable ignored) {
            return base + "*" + times;
        }
    }
}
