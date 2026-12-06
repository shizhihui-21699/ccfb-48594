package com.bloodcenter.dispatch.service;

import com.bloodcenter.dispatch.compat.CompatibilityEngine;
import com.bloodcenter.dispatch.compat.MatchLevel;
import com.bloodcenter.dispatch.model.BloodBag;
import com.bloodcenter.dispatch.model.BloodRequest;
import com.bloodcenter.dispatch.model.ComponentType;
import com.bloodcenter.dispatch.model.RhFactor;
import com.bloodcenter.dispatch.policy.AllocationPolicy;
import com.bloodcenter.dispatch.service.AllocationResult.Assignment;
import com.bloodcenter.dispatch.service.AllocationResult.CostBreakdown;
import com.bloodcenter.dispatch.service.AllocationResult.Fulfillment;
import com.bloodcenter.dispatch.service.AllocationResult.Status;
import com.bloodcenter.dispatch.service.AllocationResult.SurplusBag;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 发血分配服务（无框架依赖的领域服务，可直接被 Spring/定时任务/HTTP 层调用）。
 *
 * <p>分配流程（每日一批）：</p>
 * <ol>
 *   <li><b>申请排序（谁先满足）</b>：急诊 &gt; Rh 阴性育龄/妊娠女性 &gt; 其他 Rh 阴性患者
 *       &gt; 要求到位日/提交日更早 &gt; 申请单号（保证确定性）。
 *       总量不足时，排在前面的申请先拿到血，这就是“谁先满足由你权衡”的落地口径。</li>
 *   <li><b>逐条申请候选过滤</b>：成分一致 → 血型相容（红细胞/血浆反向规则、Rh 规则）
 *       → 未过期 → 辐照硬需求 → Rh- 稀有库存保留闸门。</li>
 *   <li><b>候选打分排序（挑哪几袋）</b>：按 {@link AllocationPolicy} 的加权成本升序，
 *       成本综合匹配级别、稀有度、FEFO 效期、辐照错配、临期救援折扣；同分按袋号。</li>
 *   <li><b>贪心取袋</b>：按排序取满申请数量；已发袋从在库快照移除，不会重复分配。</li>
 *   <li><b>诊断与预警</b>：未满足申请给出缺口原因；分配后剩余的临期袋进入报废风险预警。</li>
 * </ol>
 *
 * <p>这是一个<b>优先级驱动的贪心分配</b>： blood bank 日常发血的主流做法，
 * 决策过程完全可解释（每条 assignment 都带评分分解与规则标签）。</p>
 */
public final class BloodAllocationService {

    private final AllocationPolicy policy;

    public BloodAllocationService() {
        this(AllocationPolicy.defaults());
    }

    public BloodAllocationService(AllocationPolicy policy) {
        this.policy = policy;
    }

    /** 申请处理顺序的比较器（公开，便于测试、报告与外部调度层复用）。 */
    public static final Comparator<BloodRequest> TRIAGE_ORDER = Comparator
            // 1) 急诊抢救最优先
            .comparingInt((BloodRequest r) -> r.emergency() ? 0 : 1)
            // 2) Rh 阴性育龄/妊娠女性：稀有 Rh- 血的重点保护对象
            .thenComparing(r -> r.patient().rhProtectedFemale() ? 0 : 1)
            // 3) 其他 Rh 阴性患者
            .thenComparing(r -> r.patient().rhNegative() ? 0 : 1)
            // 4) 要求到位日期更早
            .thenComparing(BloodRequest::requiredBy)
            // 5) 同日提交按提交日期
            .thenComparing(BloodRequest::submittedOn)
            // 6) 单号兜底，保证结果确定
            .thenComparing(BloodRequest::requestId);

    /** 候选袋排序：总成本升序，同分按袋号（确定性 tie-break）。 */
    private static final Comparator<Candidate> CANDIDATE_ORDER =
            Comparator.comparingDouble(Candidate::totalCost)
                    .thenComparing(c -> c.bag().bagId());

    /**
     * 执行一批分配。
     *
     * @param today     分配基准日（效期计算的“今天”，样例固定为 2026-12-07 以便复现）
     * @param inventory 当日在库血袋
     * @param requests  各医院提交的用血申请
     * @return 分配方案与诊断报告数据
     */
    public AllocationResult allocate(LocalDate today,
                                     List<BloodBag> inventory,
                                     List<BloodRequest> requests) {
        // 用 LinkedHashMap 保留库存顺序；分配即移除，保证一袋最多发出一次
        Map<String, BloodBag> remaining = new LinkedHashMap<>();
        for (BloodBag bag : inventory) {
            if (remaining.put(bag.bagId(), bag) != null) {
                throw new IllegalArgumentException("血袋号重复: " + bag.bagId());
            }
        }

        List<BloodRequest> orderedRequests = requests.stream()
                .sorted(TRIAGE_ORDER)
                .toList();

        List<Assignment> assignments = new ArrayList<>();
        List<Fulfillment> fulfillments = new ArrayList<>();
        int totalRequested = requests.stream().mapToInt(BloodRequest::quantityUnits).sum();
        int totalAllocated = 0;

        for (BloodRequest request : orderedRequests) {
            List<Candidate> candidates = new ArrayList<>();
            for (BloodBag bag : remaining.values()) {
                Candidate candidate = evaluate(request, bag, today);
                if (candidate != null) {
                    candidates.add(candidate);
                }
            }
            candidates.sort(CANDIDATE_ORDER);

            int need = request.quantityUnits();
            int taken = 0;
            for (Candidate candidate : candidates) {
                if (taken >= need) {
                    break;
                }
                remaining.remove(candidate.bag().bagId());
                assignments.add(toAssignment(request, candidate));
                taken++;
                totalAllocated++;
            }

            int unmet = need - taken;
            Status status = taken == 0 ? Status.NONE : (unmet == 0 ? Status.FULL : Status.PARTIAL);
            List<String> diagnosis = unmet > 0 ? diagnose(request, candidates.size(), unmet) : List.of();
            fulfillments.add(new Fulfillment(request, taken, unmet, status, diagnosis));
        }

        // 剩余临期袋预警
        List<SurplusBag> surplus = remaining.values().stream()
                .map(bag -> {
                    int daysLeft = policy.daysToExpiry(bag, today);
                    String note = daysLeft < 0
                            ? "已过有效失效日，应隔离报废"
                            : daysLeft <= policy.rescueWindowDays()
                                    ? "进入临期救援窗口仍未分配，存在报废风险"
                                    : "临近效期，请优先安排";
                    return new SurplusBag(bag, daysLeft, note);
                })
                .filter(s -> s.daysLeft() <= policy.expiryWarningDays())
                .sorted(Comparator.comparingInt(SurplusBag::daysLeft)
                        .thenComparing(s -> s.bag().bagId()))
                .toList();

        return new AllocationResult(today, List.copyOf(assignments), List.copyOf(fulfillments),
                surplus, totalRequested, totalAllocated);
    }

    /**
     * 评估单个“申请-血袋”对。返回候选（含评分与标签）；被硬规则排除时返回 null。
     */
    private Candidate evaluate(BloodRequest request, BloodBag bag, LocalDate today) {
        MatchLevel level = CompatibilityEngine.matchLevel(bag, request, policy);
        if (!level.assignable()) {
            return null;
        }

        int daysLeft = policy.daysToExpiry(bag, today);
        if (daysLeft < 0) {
            // 已过有效失效日（含辐照缩短后的效期），不得发放
            return null;
        }

        // 辐照硬需求：TA-GVHD 高风险患者只能用辐照袋
        if (request.irradiatedRequired() && !bag.irradiated()) {
            return null;
        }

        // Rh- 稀有库存保留闸门：Rh- 袋优先留给 Rh- 患者、育龄女性与急诊；
        // 非急诊的 Rh+ 申请即使血型方向安全，也不消耗 Rh- 袋。
        boolean rhNegToRhPositive = bag.bloodType().rh() == RhFactor.NEG
                && request.patient().bloodType().rh() == RhFactor.POS;
        if (rhNegToRhPositive && !request.emergency()) {
            return null;
        }

        CostBreakdown cost = score(request, bag, level, daysLeft);
        List<String> tags = buildTags(request, bag, level, daysLeft, rhNegToRhPositive);
        return new Candidate(bag, level, daysLeft, cost, tags);
    }

    /** 加权成本评分，口径见 {@link AllocationPolicy} 类注释。 */
    private CostBreakdown score(BloodRequest request, BloodBag bag, MatchLevel level, int daysLeft) {
        double matchCost = policy.weightMatch() * level.rank();
        double rarityCost = policy.weightRarity() * policy.rarityScore(bag);

        double expiryNorm = Math.max(0.0,
                Math.min(1.0, daysLeft / (double) policy.expiryHorizonDays()));
        double expiryCost = policy.weightExpiry() * expiryNorm;

        // 辐照袋发给未要求辐照的申请：产品效期已被辐照缩短，且辐照资源应有适应症，给惩罚
        double irradiationCost = (!request.irradiatedRequired() && bag.irradiated())
                ? policy.weightIrradiationMismatch()
                : 0.0;

        double rescueDiscount = 0.0;
        if (daysLeft <= policy.rescueWindowDays()) {
            double factor = (policy.rescueWindowDays() - daysLeft)
                    / (double) policy.rescueWindowDays();
            rescueDiscount = policy.weightRescue() * Math.max(0.0, factor);
        }

        double total = matchCost + rarityCost + expiryCost
                + irradiationCost - rescueDiscount;
        return new CostBreakdown(round2(matchCost), round2(rarityCost), round2(expiryCost),
                round2(irradiationCost), round2(rescueDiscount), round2(total));
    }

    private List<String> buildTags(BloodRequest request, BloodBag bag, MatchLevel level,
                                   int daysLeft, boolean rhNegToRhPositive) {
        List<String> tags = new ArrayList<>();
        if (level != MatchLevel.EXACT) {
            tags.add(level.chinese());
        }
        if (daysLeft <= policy.rescueWindowDays()) {
            tags.add("临期FEFO救援(剩" + daysLeft + "天)");
        }
        if (bag.irradiated() && request.irradiatedRequired()) {
            tags.add("辐照适配");
        } else if (bag.irradiated()) {
            tags.add("辐照袋跨适应症使用(效期缩短)");
        }
        if (rhNegToRhPositive) {
            tags.add("稀有Rh-出库");
        }
        if (level == MatchLevel.RH_EMERGENCY_FALLBACK) {
            tags.add("Rh+紧急兜底(须评估RhIG/知情)");
        }
        return List.copyOf(tags);
    }

    private Assignment toAssignment(BloodRequest request, Candidate candidate) {
        return new Assignment(
                request.requestId(),
                request.hospital(),
                request.department(),
                candidate.bag(),
                candidate.level(),
                candidate.daysLeft(),
                candidate.cost(),
                candidate.tags());
    }

    /** 未满足申请的诊断说明：只陈述本次分配中可确定的原因。 */
    private List<String> diagnose(BloodRequest request, int eligibleCount, int unmet) {
        List<String> reasons = new ArrayList<>();
        reasons.add("相容且可发的在库袋仅 " + eligibleCount + " 袋，缺口 " + unmet + " 袋");
        if (request.patient().rhProtectedFemale()) {
            reasons.add("患者为Rh阴性育龄/妊娠女性，禁止Rh阳性血；Rh阴性相容库存已耗尽");
        } else if (request.patient().rhNegative() && request.emergency()) {
            reasons.add("Rh阴性库存不足；已按急诊兜底策略评估Rh阳性仍无可用袋");
        }
        if (request.irradiatedRequired()) {
            reasons.add("辐照血袋不足（辐照后红细胞仅保存 "
                    + policy.irradiatedRbcShelfDays() + " 天）");
        }
        if (request.component() == ComponentType.PLATELET) {
            reasons.add("血小板保存期仅 5 天，可调配批次与血型受限");
        }
        if (request.component() == ComponentType.PLASMA) {
            reasons.add("血浆ABO方向与红细胞相反：O型血浆只能给O型受者，AB型血浆才是万能供者");
        }
        return List.copyOf(reasons);
    }

    private static double round2(double v) {
        return Math.round(v * 100.0) / 100.0;
    }

    /** 评分后的候选袋（内部结构）。 */
    private record Candidate(
            BloodBag bag,
            MatchLevel level,
            int daysLeft,
            CostBreakdown cost,
            List<String> tags
    ) {
        double totalCost() {
            return cost.total();
        }
    }
}
