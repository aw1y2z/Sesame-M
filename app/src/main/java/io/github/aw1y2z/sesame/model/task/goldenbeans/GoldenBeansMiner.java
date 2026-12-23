package io.github.aw1y2z.sesame.model.task.goldenbeans;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import io.github.aw1y2z.sesame.util.Log;
import io.github.aw1y2z.sesame.util.Status;

/**
 * 金猫矿工：按服务端下发的可抓取次数逐次抓取金豆。
 * <p>
 * 每轮抓取后都以响应里的 taskProgress 为准推进剩余次数；一旦服务端未推进次数、
 * 或要求观看广告，就立刻停止，避免无效重复请求。
 */
public final class GoldenBeansMiner {

    private GoldenBeansMiner() {
    }

    public static void run(int interval, Set<String> blacklist) {
        try {
            JSONObject indexJo = GoldenBeansSupport.parse(goldenbeansRpcCall.minerHome());
            if (!GoldenBeansSupport.ok(indexJo)) {
                Log.goldenBeans("金猫矿工⚠️首页查询失败[" + GoldenBeansSupport.describe(indexJo) + "]");
                return;
            }
            if (!indexJo.has("enabled")) {
                Log.goldenBeans("金猫矿工⚠️响应缺少enabled");
                return;
            }
            if (!indexJo.optBoolean("enabled", false)) {
                Log.goldenBeans("金猫矿工⏸️服务端未启用");
                return;
            }
            JSONObject minerInfo = indexJo.optJSONObject("minerInfo");
            if (minerInfo == null) {
                Log.goldenBeans("金猫矿工⚠️响应缺少矿工信息");
                return;
            }
            // 先赚额外挖矿次数，再重取首页按最新剩余次数执行原抓取逻辑
            if (runChanceExtraTasks(minerInfo, interval, blacklist)) {
                indexJo = GoldenBeansSupport.parse(goldenbeansRpcCall.minerHome());
                minerInfo = indexJo.optJSONObject("minerInfo");
                if (minerInfo == null) {
                    return;
                }
            }
            JSONObject taskProgress = minerInfo.optJSONObject("taskProgress");
            if (taskProgress == null || !taskProgress.has("canGrab") || !taskProgress.has("remainingTimes")) {
                Log.goldenBeans("金猫矿工⚠️响应缺少可抓取状态");
                return;
            }
            if (!taskProgress.optBoolean("canGrab", false)) {
                Log.i("金猫矿工⏸️今日无可抓取次数");
                return;
            }

            // 已经抓取过的格子不再重复抓取
            Set<String> grabbedItemIds = new HashSet<>();
            JSONObject progress = minerInfo.optJSONObject("progress");
            JSONArray alreadyGrabbed = progress != null ? progress.optJSONArray("grabbedItemIds") : null;
            if (alreadyGrabbed != null) {
                for (int i = 0; i < alreadyGrabbed.length(); i++) {
                    String itemId = alreadyGrabbed.optString(i, "").trim();
                    if (!itemId.isEmpty()) {
                        grabbedItemIds.add(itemId);
                    }
                }
            }

            JSONObject currentLevel = minerInfo.optJSONObject("currentLevel");
            JSONArray items = currentLevel != null ? currentLevel.optJSONArray("items") : null;
            if (items == null) {
                Log.goldenBeans("金猫矿工⚠️首页缺少items");
                return;
            }
            List<String> beanItemIds = new ArrayList<>();
            for (int i = 0; i < items.length(); i++) {
                JSONObject item = items.optJSONObject(i);
                if (item == null) {
                    continue;
                }
                String itemId = item.optString("itemId", "").trim();
                if ("BEAN".equals(item.optString("type", "")) && !itemId.isEmpty()
                        && !grabbedItemIds.contains(itemId)) {
                    beanItemIds.add(itemId);
                }
            }

            int candidateIndex = 0;
            int remainingTimes = taskProgress.optInt("remainingTimes", 0);
            boolean canGrab = taskProgress.optBoolean("canGrab", false);
            int grabbedTimes = 0;
            while (canGrab && remainingTimes > 0) {
                String itemId = candidateIndex < beanItemIds.size() ? beanItemIds.get(candidateIndex) : "";
                String expectedResult = itemId.isEmpty() ? "EMPTY" : "BEAN";
                GoldenBeansSupport.pause(interval);
                JSONObject grabResponse = GoldenBeansSupport.parse(
                        goldenbeansRpcCall.grabBean(expectedResult, itemId));
                if (!GoldenBeansSupport.ok(grabResponse)) {
                    Log.goldenBeans("金猫矿工⚠️抓取失败[" + GoldenBeansSupport.describe(grabResponse) + "]");
                    return;
                }
                goldenbeansRpcCall.pullBySource(goldenbeansRpcCall.MINER_PAGE_SOURCE, "JAR_INFO");
                if (grabResponse.optBoolean("needAd", false)) {
                    Log.i("金猫矿工⚠️需观看广告#待人工处理");
                    return;
                }
                if ("BEAN".equals(expectedResult)) {
                    candidateIndex++;
                }
                JSONObject updated = grabResponse.optJSONObject("taskProgress");
                if (updated == null || !updated.has("canGrab") || !updated.has("remainingTimes")) {
                    Log.goldenBeans("金猫矿工⚠️响应缺少可抓取状态");
                    return;
                }
                int updatedRemaining = updated.optInt("remainingTimes", remainingTimes);
                if (updatedRemaining >= remainingTimes) {
                    Log.goldenBeans("金猫矿工⚠️次数未推进[" + remainingTimes + "→" + updatedRemaining + "]");
                    return;
                }
                remainingTimes = updatedRemaining;
                canGrab = updated.optBoolean("canGrab", false);
                grabbedTimes++;
                Log.goldenBeans("金猫矿工⛏️抓取[第" + grabbedTimes + "次]"
                        + GoldenBeansSupport.awardText(grabResponse));
            }
            Log.goldenBeans("金猫矿工⛏️完成#共抓取[" + grabbedTimes + "]次");
        } catch (Throwable th) {
            Log.i(GoldenBeansSupport.TAG, "runMiner err:");
            Log.printStackTrace(GoldenBeansSupport.TAG, th);
        }
    }

    /* 额外挖矿机会任务（GAME_30s 浮球时长类）：finishTask 极速结项并回读矿工首页确认次数到账，防响应假成功 */
    private static boolean runChanceExtraTasks(JSONObject minerInfo, int interval, Set<String> blacklist) {
        boolean anyConfirmed = false;
        JSONArray currentList = minerInfo.optJSONArray("chanceExtraTasks");
        if (currentList == null || currentList.length() == 0) {
            return false;
        }
        String donePrefix = "goldenBeans::minerExtraDone::";
        String failPrefix = "goldenBeans::minerExtraFail::";
        for (int i = 0; i < currentList.length(); i++) {
            JSONObject item = currentList.optJSONObject(i);
            if (item == null || item.optBoolean("requiresAdComplete", false)) {
                continue;
            }
            JSONObject spm = item.optJSONObject("spmExtend");
            String tracer = spm == null ? "" : spm.optString("iepTaskTracer", "");
            if (!tracer.contains("taskStatus:TODO")) {
                continue;
            }
            String taskId = item.optString("taskId", "").trim();
            if (taskId.isEmpty() || (blacklist != null && blacklist.contains(taskId))
                    || Status.hasFlagToday(donePrefix + taskId) || Status.hasFlagToday(failPrefix + taskId)) {
                continue;
            }
            String sceneCode = item.optString("sceneCode", "GOLDEN_BEAN_MINER").trim();
            String label = taskId;
            Object rawBiz = item.opt("bizInfo");
            JSONObject biz = rawBiz instanceof JSONObject ? (JSONObject) rawBiz : null;
            if (biz == null && rawBiz instanceof String) {
                try { biz = new JSONObject((String) rawBiz); } catch (Throwable ignored) { }
            }
            if (biz != null) {
                label = biz.optString("desc", "").trim();
                if (label.isEmpty()) {
                    label = biz.optString("title", taskId);
                }
            }
            try {
                JSONObject finishJo = GoldenBeansSupport.parse(goldenbeansRpcCall.finishMinerExtraTask(taskId, sceneCode));
                GoldenBeansSupport.pause(interval);
                boolean respOk = finishJo.optBoolean("success", false) || "100000000".equals(finishJo.optString("code", ""));
                if (respOk) {
                    JSONObject fresh = GoldenBeansSupport.parse(goldenbeansRpcCall.minerHome());
                    JSONObject freshMiner = fresh.optJSONObject("minerInfo");
                    JSONArray freshList = freshMiner == null ? null : freshMiner.optJSONArray("chanceExtraTasks");
                    boolean stillTodo = false;
                    for (int j = 0; freshList != null && j < freshList.length(); j++) {
                        JSONObject fj = freshList.optJSONObject(j);
                        if (fj != null && taskId.equals(fj.optString("taskId", ""))) {
                            JSONObject fspm = fj.optJSONObject("spmExtend");
                            String ftr = fspm == null ? "" : fspm.optString("iepTaskTracer", "");
                            stillTodo = ftr.contains("taskStatus:TODO");
                            break;
                        }
                    }
                    if (!stillTodo) {
                        JSONObject awardVo = finishJo.optJSONObject("finishAwardResultVO");
                        int gained = awardVo != null ? awardVo.optInt("deltaAwardCount", 0) : 0;
                        Status.flagToday(donePrefix + taskId);
                        anyConfirmed = true;
                        Log.goldenBeans("金猫矿工⛏️完成额外任务[" + label + "]#获得挖矿次数[" + gained + "]次");
                        currentList = freshList != null ? freshList : new JSONArray();
                        continue;
                    }
                    Status.flagToday(failPrefix + taskId);
                    Log.i("金猫矿工额外任务[" + label + "]已提交但列表未确认完成，今日不再重试");
                } else {
                    Log.i("金猫矿工额外任务[" + label + "]提交未成功，本轮跳过");
                    if (!io.github.aw1y2z.sesame.util.MessageUtil.isRetryable(finishJo)
                            && !io.github.aw1y2z.sesame.util.MessageUtil.isServerBusy(finishJo)) {
                        Status.flagToday(failPrefix + taskId);
                    }
                }
                GoldenBeansSupport.pause(interval);
            } catch (Throwable t) {
                Log.i("金猫矿工额外任务[" + label + "]执行异常:" + t.getMessage());
            }
        }
        return anyConfirmed;
    }
}
