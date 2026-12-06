package com.bloodcenter.dispatch.service;

import com.bloodcenter.dispatch.compat.MatchLevel;
import com.bloodcenter.dispatch.model.BloodBag;
import com.bloodcenter.dispatch.model.BloodRequest;

import java.time.LocalDate;
import java.util.List;

/**
 * 一次每日分配的完整结果。
 *
 * @param allocationDate 分配基准日（“今天”）
 * @param assignments    具体发血明细：哪一袋发给哪条申请
 * @param fulfillments   每条申请的满足情况（含未满足诊断），顺序即优先级处理顺序
 * @param surplusBags    分配结束后仍在库且临近效期的血袋（报废风险预警）
 * @param totalRequested 申请总袋数
 * @param totalAllocated  实际发出总袋数
 */
public record AllocationResult(
        LocalDate allocationDate,
        List<Assignment> assignments,
        List<Fulfillment> fulfillments,
        List<SurplusBag> surplusBags,
        int totalRequested,
        int totalAllocated
) {

    public int totalUnmet() {
        return totalRequested - totalAllocated;
    }

    /** 评分分解，便于审计“为什么选这袋”。 */
    public record CostBreakdown(
            double matchCost,
            double rarityCost,
            double expiryCost,
            double irradiationCost,
            double rescueDiscount,
            double total
    ) {
        /** 报告用紧凑形式，保留两位小数。 */
        public String compact() {
            return String.format(
                    "总分%.2f [匹配%.1f 稀有%.2f 效期%.2f 辐照%.1f 救援-%.2f]",
                    total, matchCost, rarityCost, expiryCost, irradiationCost, rescueDiscount);
        }
    }

    /** 一条具体分配：某袋血 → 某条申请。 */
    public record Assignment(
            String requestId,
            String hospital,
            String department,
            BloodBag bag,
            MatchLevel matchLevel,
            int daysLeft,
            CostBreakdown cost,
            List<String> tags
    ) {
    }

    public enum Status {
        /** 全部数量满足。 */
        FULL("满足"),
        /** 部分满足。 */
        PARTIAL("部分满足"),
        /** 一袋都没能分配。 */
        NONE("未满足");

        private final String chinese;

        Status(String chinese) {
            this.chinese = chinese;
        }

        public String chinese() {
            return chinese;
        }
    }

    /** 单条申请的履行结果。 */
    public record Fulfillment(
            BloodRequest request,
            int allocated,
            int unmet,
            Status status,
            List<String> diagnosis
    ) {
    }

    /** 剩余临期血袋预警。 */
    public record SurplusBag(BloodBag bag, int daysLeft, String note) {
    }
}
