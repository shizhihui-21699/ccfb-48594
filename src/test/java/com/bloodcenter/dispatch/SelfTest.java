package com.bloodcenter.dispatch;

import com.bloodcenter.dispatch.compat.CompatibilityEngine;
import com.bloodcenter.dispatch.compat.MatchLevel;
import com.bloodcenter.dispatch.model.AboGroup;
import com.bloodcenter.dispatch.model.BloodBag;
import com.bloodcenter.dispatch.model.BloodRequest;
import com.bloodcenter.dispatch.model.BloodType;
import com.bloodcenter.dispatch.model.ComponentType;
import com.bloodcenter.dispatch.model.PatientProfile;
import com.bloodcenter.dispatch.model.Sex;
import com.bloodcenter.dispatch.policy.AllocationPolicy;
import com.bloodcenter.dispatch.report.ReportRenderer;
import com.bloodcenter.dispatch.sample.SampleData;
import com.bloodcenter.dispatch.service.AllocationResult;
import com.bloodcenter.dispatch.service.AllocationResult.Assignment;
import com.bloodcenter.dispatch.service.AllocationResult.Fulfillment;
import com.bloodcenter.dispatch.service.BloodAllocationService;
import com.bloodcenter.dispatch.web.JsonAllocationWriter;

import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 零依赖自检：直接 {@code java com.bloodcenter.dispatch.SelfTest} 运行，
 * 全部通过退出码 0，否则 1。覆盖：ABO 双向相容、Rh 策略、辐照缩效期、
 * 血小板 5 天、FEFO、短缺优先级、Rh- 保留闸门、保护人群兜底禁令、
 * 样例数据端到端不变量与关键剧情。
 */
public class SelfTest {

    static int passed = 0;
    static int failed = 0;
    static final LocalDate T = LocalDate.of(2026, 12, 7);
    static final AllocationPolicy POLICY = AllocationPolicy.defaults();

    public static void main(String[] args) {
        testAboDirectionsAreOpposite();
        testMatchLevelsAndRhRules();
        testIrradiatedShortensShelfLife();
        testPlateletFiveDayShelf();
        testFefoPicksEarlierExpiry();
        testTriageGivesScarceBagToEmergency();
        testRhNegativeReservationGate();
        testProtectedRhFemaleNeverGetsRhPositive();
        testEmergencyRhNegativeMaleCanGetFallback();
        testPlasmaReverseDirectionEndToEnd();
        testSampleEndToEndInvariants();
        testSampleNarrativeScenarios();
        testReportRenders();
        testJsonWriter();

        System.out.println();
        System.out.println("==================================================");
        System.out.printf("自检结果: %d 通过, %d 失败%n", passed, failed);
        System.out.println("==================================================");
        if (failed > 0) {
            System.exit(1);
        }
    }

    // ------------------------------------------------------------------

    static void testAboDirectionsAreOpposite() {
        // 红细胞方向：O 万能供者
        check(AboGroup.O.rbcDonorCompatibleWith(AboGroup.O), "RBC: O→O");
        check(AboGroup.O.rbcDonorCompatibleWith(AboGroup.A), "RBC: O→A");
        check(AboGroup.O.rbcDonorCompatibleWith(AboGroup.B), "RBC: O→B");
        check(AboGroup.O.rbcDonorCompatibleWith(AboGroup.AB), "RBC: O→AB");
        check(!AboGroup.A.rbcDonorCompatibleWith(AboGroup.O), "RBC: A→O 不相容");
        check(AboGroup.A.rbcDonorCompatibleWith(AboGroup.A), "RBC: A→A");
        check(AboGroup.A.rbcDonorCompatibleWith(AboGroup.AB), "RBC: A→AB");
        check(!AboGroup.A.rbcDonorCompatibleWith(AboGroup.B), "RBC: A→B 不相容");
        check(!AboGroup.B.rbcDonorCompatibleWith(AboGroup.A), "RBC: B→A 不相容");
        check(AboGroup.B.rbcDonorCompatibleWith(AboGroup.B), "RBC: B→B");
        check(AboGroup.B.rbcDonorCompatibleWith(AboGroup.AB), "RBC: B→AB");
        check(AboGroup.AB.rbcDonorCompatibleWith(AboGroup.AB), "RBC: AB→AB");
        check(!AboGroup.AB.rbcDonorCompatibleWith(AboGroup.A), "RBC: AB→A 不相容");

        // 血浆方向恰好相反：AB 万能供者；O 血浆只能给 O
        check(AboGroup.AB.plasmaDonorCompatibleWith(AboGroup.O), "PLASMA: AB→O");
        check(AboGroup.AB.plasmaDonorCompatibleWith(AboGroup.A), "PLASMA: AB→A");
        check(AboGroup.AB.plasmaDonorCompatibleWith(AboGroup.B), "PLASMA: AB→B");
        check(AboGroup.AB.plasmaDonorCompatibleWith(AboGroup.AB), "PLASMA: AB→AB");
        check(AboGroup.O.plasmaDonorCompatibleWith(AboGroup.O), "PLASMA: O→O");
        check(!AboGroup.O.plasmaDonorCompatibleWith(AboGroup.A), "PLASMA: O→A 不相容（O血浆含抗-A）");
        check(!AboGroup.O.plasmaDonorCompatibleWith(AboGroup.B), "PLASMA: O→B 不相容");
        check(!AboGroup.O.plasmaDonorCompatibleWith(AboGroup.AB), "PLASMA: O→AB 不相容");
        check(AboGroup.A.plasmaDonorCompatibleWith(AboGroup.A), "PLASMA: A→A");
        check(AboGroup.A.plasmaDonorCompatibleWith(AboGroup.O), "PLASMA: A→O（A血浆含抗-B，O红细胞无B抗原）");
        check(!AboGroup.A.plasmaDonorCompatibleWith(AboGroup.B), "PLASMA: A→B 不相容");
        check(!AboGroup.A.plasmaDonorCompatibleWith(AboGroup.AB), "PLASMA: A→AB 不相容（AB红细胞带B抗原）");
        check(AboGroup.B.plasmaDonorCompatibleWith(AboGroup.B), "PLASMA: B→B");
        check(AboGroup.B.plasmaDonorCompatibleWith(AboGroup.O), "PLASMA: B→O");
        check(!AboGroup.B.plasmaDonorCompatibleWith(AboGroup.A), "PLASMA: B→A 不相容");
        check(!AboGroup.B.plasmaDonorCompatibleWith(AboGroup.AB), "PLASMA: B→AB 不相容");
        pass("ABO 双向相容表（红细胞/血浆方向相反）");
    }

    static void testMatchLevelsAndRhRules() {
        BloodBag aNegRbc = standardBag("b1", ComponentType.RBC, "A-", T.minusDays(3));
        BloodRequest aNegElective = request("r1", "A-", Sex.FEMALE, 30, false, false, ComponentType.RBC, 1);
        assertEquals(MatchLevel.EXACT,
                CompatibilityEngine.matchLevel(aNegRbc, aNegElective, POLICY), "A-袋→A-申请 同型");

        assertEquals(MatchLevel.ABO_SUBSTITUTION,
                CompatibilityEngine.matchLevel(standardBag("b2", ComponentType.RBC, "O+", T),
                        request("r2", "A+", Sex.MALE, 40, false, false, ComponentType.RBC, 1), POLICY),
                "O+红细胞→A+ 为 ABO 相容替代");

        assertEquals(MatchLevel.RH_SUBSTITUTION,
                CompatibilityEngine.matchLevel(standardBag("b3", ComponentType.RBC, "A-", T),
                        request("r3", "A+", Sex.MALE, 40, false, false, ComponentType.RBC, 1), POLICY),
                "A-袋→A+受者 为 Rh 阴性替代");

        assertEquals(MatchLevel.ABO_AND_RH_SUBSTITUTION,
                CompatibilityEngine.matchLevel(standardBag("b4", ComponentType.RBC, "O-", T),
                        request("r4", "A+", Sex.MALE, 40, false, false, ComponentType.RBC, 1), POLICY),
                "O-袋→A+受者 为 ABO+Rh 双替代");

        // Rh+ → Rh- 非急诊普通患者：不相容
        assertEquals(MatchLevel.INCOMPATIBLE,
                CompatibilityEngine.matchLevel(standardBag("b5", ComponentType.RBC, "A+", T),
                        request("r5", "A-", Sex.MALE, 60, false, false, ComponentType.RBC, 1), POLICY),
                "A+袋→A-择期男性 不相容");

        // Rh+ → Rh- 急诊男性：紧急兜底级别
        assertEquals(MatchLevel.RH_EMERGENCY_FALLBACK,
                CompatibilityEngine.matchLevel(standardBag("b6", ComponentType.RBC, "A+", T),
                        request("r6", "A-", Sex.MALE, 30, true, false, ComponentType.RBC, 1), POLICY),
                "A+袋→A-急诊男性 允许 Rh+ 紧急兜底");

        // Rh+ → Rh- 育龄女性，即使急诊也禁止
        assertEquals(MatchLevel.INCOMPATIBLE,
                CompatibilityEngine.matchLevel(standardBag("b7", ComponentType.RBC, "A+", T),
                        request("r7", "A-", Sex.FEMALE, 28, true, false, ComponentType.RBC, 1), POLICY),
                "A+袋→A-育龄女性(急诊) 仍不相容");

        // 血浆级别与方向
        assertEquals(MatchLevel.EXACT,
                CompatibilityEngine.matchLevel(standardBag("p1", ComponentType.PLASMA, "A+", T),
                        request("q1", "A+", Sex.FEMALE, 47, false, false, ComponentType.PLASMA, 1), POLICY),
                "A血浆→A申请 同型（Rh不参与）");
        assertEquals(MatchLevel.ABO_SUBSTITUTION,
                CompatibilityEngine.matchLevel(standardBag("p2", ComponentType.PLASMA, "A+", T),
                        request("q2", "O+", Sex.MALE, 55, true, false, ComponentType.PLASMA, 1), POLICY),
                "A血浆→O受者 血浆方向相容替代");
        assertEquals(MatchLevel.INCOMPATIBLE,
                CompatibilityEngine.matchLevel(standardBag("p3", ComponentType.PLASMA, "O+", T),
                        request("q3", "A+", Sex.FEMALE, 47, false, false, ComponentType.PLASMA, 1), POLICY),
                "O血浆→A受者 不相容（反向规则）");

        // 成分不一致
        assertEquals(MatchLevel.INCOMPATIBLE,
                CompatibilityEngine.matchLevel(standardBag("x1", ComponentType.PLATELET, "A+", T),
                        request("xq", "A+", Sex.MALE, 40, false, false, ComponentType.RBC, 1), POLICY),
                "血小板袋不能用于红细胞申请");
        pass("匹配级别与 Rh/血浆方向判定");
    }

    static void testIrradiatedShortensShelfLife() {
        BloodBag irrRbc = BloodBag.irradiated("IR-RBC", ComponentType.RBC, BloodType.parse("A+"),
                LocalDate.of(2026, 11, 20), LocalDate.of(2026, 11, 26));
        assertEquals(LocalDate.of(2026, 12, 25), irrRbc.expiresOn(), "辐照袋原始失效日仍为采血+35天");
        assertEquals(LocalDate.of(2026, 12, 10), POLICY.effectiveExpiry(irrRbc),
                "辐照红细胞实际效期 = 辐照日+14天（早于原始效期）");
        assertEquals(3, POLICY.daysToExpiry(irrRbc, T), "基准日距实际效期 3 天");

        BloodBag irrPlt = BloodBag.irradiated("IR-PLT", ComponentType.PLATELET, BloodType.parse("A+"),
                LocalDate.of(2026, 12, 5), LocalDate.of(2026, 12, 6));
        assertEquals(LocalDate.of(2026, 12, 10), POLICY.effectiveExpiry(irrPlt),
                "辐照血小板效期受 5 天保存期上限约束（原始失效更早）");
        pass("辐照血袋保存期缩短规则");
    }

    static void testPlateletFiveDayShelf() {
        BloodBag plt = BloodBag.standard("PLT1", ComponentType.PLATELET, BloodType.parse("O+"),
                LocalDate.of(2026, 12, 3));
        assertEquals(5, ComponentType.PLATELET.defaultShelfDays(), "血小板默认保存期 5 天");
        assertEquals(LocalDate.of(2026, 12, 8), plt.expiresOn(), "12-03 采血的血小板 12-08 到期");
        assertEquals(1, POLICY.daysToExpiry(plt, T), "基准日剩 1 天");
        pass("血小板 5 天保存期");
    }

    static void testFefoPicksEarlierExpiry() {
        BloodBag near = BloodBag.standard("B-NEAR", ComponentType.RBC, BloodType.parse("A+"),
                LocalDate.of(2026, 11, 5));  // 12-10 到期，剩 3 天
        BloodBag far = BloodBag.standard("B-FAR", ComponentType.RBC, BloodType.parse("A+"),
                LocalDate.of(2026, 11, 20)); // 12-25 到期，剩 18 天
        BloodRequest req = request("FEFO-1", "A+", Sex.MALE, 50, false, false, ComponentType.RBC, 1);

        AllocationResult r1 = new BloodAllocationService().allocate(T, List.of(far, near), List.of(req));
        assertEquals("B-NEAR", r1.assignments().get(0).bag().bagId(),
                "同型袋应按 FEFO 优先发临近过期的一袋");

        BloodRequest req2 = request("FEFO-2", "A+", Sex.MALE, 50, false, false, ComponentType.RBC, 2);
        AllocationResult r2 = new BloodAllocationService().allocate(T, List.of(far, near), List.of(req2));
        assertEquals(List.of("B-NEAR", "B-FAR"),
                r2.assignments().stream().map(a -> a.bag().bagId()).toList(),
                "申请 2 袋时分配顺序也应是先临期后远期");
        pass("FEFO 临近过期优先");
    }

    static void testTriageGivesScarceBagToEmergency() {
        BloodBag only = standardBag("ONLY-A", ComponentType.RBC, "A+", T.minusDays(2));
        BloodRequest elective = request("REQ-LOW", "A+", Sex.MALE, 70, false, false, ComponentType.RBC, 1);
        BloodRequest emergency = request("REQ-EMG", "A+", Sex.MALE, 30, true, false, ComponentType.RBC, 1);
        // 故意把低优先级申请放在列表前面，验证排序而非输入顺序
        AllocationResult r = new BloodAllocationService()
                .allocate(T, List.of(only), List.of(elective, emergency));
        assertEquals(1, r.assignments().size(), "只有一袋，只发出一条");
        assertEquals("REQ-EMG", r.assignments().get(0).requestId(),
                "总量不足时唯一血袋应给急诊申请");
        Fulfillment low = r.fulfillments().stream()
                .filter(f -> f.request().requestId().equals("REQ-LOW")).findFirst().orElseThrow();
        assertEquals(AllocationResult.Status.NONE, low.status(), "择期申请应为未满足");
        assertEquals(1, low.unmet(), "择期申请缺口 1");
        pass("短缺时急诊优先的权衡口径");
    }

    static void testRhNegativeReservationGate() {
        BloodBag rhNeg = standardBag("RHNEG-O", ComponentType.RBC, "O-", T.minusDays(5));
        BloodRequest rhPosElective = request("RH+ELEC", "O+", Sex.MALE, 50, false, false, ComponentType.RBC, 1);

        AllocationResult elective = new BloodAllocationService()
                .allocate(T, List.of(rhNeg), List.of(rhPosElective));
        check(elective.assignments().isEmpty(),
                "Rh- 袋不得发给非急诊 Rh+ 申请（保留闸门）");
        assertEquals(AllocationResult.Status.NONE,
                elective.fulfillments().get(0).status(), "该申请应未满足");

        BloodRequest rhPosEmergency = request("RH+EMG", "O+", Sex.MALE, 50, true, false, ComponentType.RBC, 1);
        AllocationResult emergency = new BloodAllocationService()
                .allocate(T, List.of(rhNeg), List.of(rhPosEmergency));
        assertEquals(1, emergency.assignments().size(), "急诊 Rh+ 申请可以动用 Rh- 袋");
        Assignment a = emergency.assignments().get(0);
        check(a.tags().contains("稀有Rh-出库"), "分配标签应标注稀有 Rh- 出库");
        pass("Rh 阴性库存保留闸门（非急诊 Rh+ 不可动用）");
    }

    static void testProtectedRhFemaleNeverGetsRhPositive() {
        BloodBag rhPos = standardBag("RH-POS-A", ComponentType.RBC, "A+", T.minusDays(1));
        // Rh- 育龄女性，且即使挂急诊标志
        BloodRequest protectedFemale = request("PROT-F", "A-", Sex.FEMALE, 28, true, false,
                ComponentType.RBC, 1);
        AllocationResult r = new BloodAllocationService()
                .allocate(T, List.of(rhPos), List.of(protectedFemale));
        check(r.assignments().isEmpty(), "Rh 阴性育龄女性不得接受 Rh+ 血（含急诊情形）");
        Fulfillment f = r.fulfillments().get(0);
        assertEquals(AllocationResult.Status.NONE, f.status(), "应判未满足而非违规兜底");
        check(f.diagnosis().stream().anyMatch(s -> s.contains("育龄")), "诊断应说明育龄女性禁令");
        pass("Rh 阴性育龄女性保护（禁止 Rh+ 致敏）");
    }

    static void testEmergencyRhNegativeMaleCanGetFallback() {
        BloodBag rhPos = standardBag("RH-POS-A2", ComponentType.RBC, "A+", T.minusDays(1));
        BloodRequest emergencyMale = request("EMG-M", "A-", Sex.MALE, 45, true, false,
                ComponentType.RBC, 1);
        AllocationResult r = new BloodAllocationService()
                .allocate(T, List.of(rhPos), List.of(emergencyMale));
        assertEquals(1, r.assignments().size(), "急诊 Rh- 男性在无 Rh- 库存时可 Rh+ 救命兜底");
        Assignment a = r.assignments().get(0);
        assertEquals(MatchLevel.RH_EMERGENCY_FALLBACK, a.matchLevel(), "匹配级别应为紧急兜底");
        check(a.tags().stream().anyMatch(t -> t.contains("Rh+紧急兜底")), "应有显著告警标签");
        pass("急诊 Rh- 患者 Rh+ 兜底（带告警）");
    }

    static void testPlasmaReverseDirectionEndToEnd() {
        BloodBag oPlasma = standardBag("PL-O", ComponentType.PLASMA, "O+", T.minusDays(10));
        BloodBag aPlasma = standardBag("PL-A", ComponentType.PLASMA, "A+", T.minusDays(10));

        // A 型受者不能用 O 血浆
        BloodRequest aPatient = request("PL-A-REQ", "A+", Sex.FEMALE, 47, false, false,
                ComponentType.PLASMA, 1);
        AllocationResult r1 = new BloodAllocationService().allocate(T, List.of(oPlasma), List.of(aPatient));
        check(r1.assignments().isEmpty(), "端到端：O 血浆不能发给 A 型患者（反向相容）");

        // A 型受者可以用 A 血浆（同型）
        AllocationResult r2 = new BloodAllocationService().allocate(T, List.of(aPlasma), List.of(aPatient));
        assertEquals("PL-A", r2.assignments().get(0).bag().bagId(), "A 血浆发给 A 患者");

        // O 型受者可以用 A 血浆（血浆方向：O 红细胞无抗原）
        BloodRequest oPatient = request("PL-O-REQ", "O+", Sex.MALE, 55, true, false,
                ComponentType.PLASMA, 1);
        AllocationResult r3 = new BloodAllocationService().allocate(T, List.of(aPlasma), List.of(oPatient));
        assertEquals("PL-A", r3.assignments().get(0).bag().bagId(), "A 血浆可发给 O 患者（血浆反向规则）");
        assertEquals(MatchLevel.ABO_SUBSTITUTION, r3.assignments().get(0).matchLevel(), "应为相容替代级别");
        pass("血浆 ABO 反向相容端到端");
    }

    static void testSampleEndToEndInvariants() {
        SampleData.DailyBatch batch = SampleData.build();
        AllocationResult r = new BloodAllocationService().allocate(
                batch.date(), batch.inventory(), batch.requests());

        assertEquals(14, r.fulfillments().size(), "样例 14 条申请全部出现在结果中");
        assertEquals(38, r.totalRequested(), "样例申请总量 38 袋");

        // 1) 每袋最多发出一次，且发出的袋都来自库存
        Set<String> assignedIds = new HashSet<>();
        for (Assignment a : r.assignments()) {
            check(assignedIds.add(a.bag().bagId()), "血袋不得重复分配: " + a.bag().bagId());
            check(batch.inventory().stream().anyMatch(b -> b.bagId().equals(a.bag().bagId())),
                    "分配袋必须来自在库清单: " + a.bag().bagId());
            // 2) 每条分配必须通过相容引擎且未过期、辐照规则满足
            MatchLevel ml = CompatibilityEngine.matchLevel(a.bag(),
                    findRequest(r, a.requestId()), POLICY);
            check(ml.assignable(), "分配必须血型相容: " + a.bag().bagId() + " -> " + a.requestId());
            check(POLICY.daysToExpiry(a.bag(), r.allocationDate()) >= 0,
                    "不得发放过期袋: " + a.bag().bagId());
            BloodRequest req = findRequest(r, a.requestId());
            if (req.irradiatedRequired()) {
                check(a.bag().irradiated(), "辐照需求只能发辐照袋: " + a.requestId());
            }
        }

        // 3) 数量勾稽
        int sumAllocated = r.fulfillments().stream().mapToInt(Fulfillment::allocated).sum();
        int sumUnmet = r.fulfillments().stream().mapToInt(Fulfillment::unmet).sum();
        assertEquals(r.totalAllocated(), sumAllocated, "汇总发出数与明细一致");
        assertEquals(r.totalUnmet(), sumUnmet, "汇总缺口数与明细一致");
        assertEquals(r.totalRequested(), sumAllocated + sumUnmet, "申请数 = 已发 + 缺口");
        check(r.totalAllocated() <= batch.inventory().size(), "发出数不超过库存袋数");
        assertEquals(r.assignments().size(), r.totalAllocated(), "分配明细条数 = 发出总数");

        // 4) 确定性：同样输入运行两次，袋序列完全一致
        AllocationResult r2 = new BloodAllocationService().allocate(
                batch.date(), batch.inventory(), batch.requests());
        List<String> seq1 = r.assignments().stream().map(a -> a.requestId() + ":" + a.bag().bagId()).toList();
        List<String> seq2 = r2.assignments().stream().map(a -> a.requestId() + ":" + a.bag().bagId()).toList();
        assertEquals(seq1, seq2, "分配结果必须确定性可复现");

        // 5) 优先级顺序：结果中的 fulfillments 顺序应等于 TRIAGE_ORDER 排序
        List<String> orderedIds = batch.requests().stream()
                .sorted(BloodAllocationService.TRIAGE_ORDER)
                .map(BloodRequest::requestId).toList();
        List<String> resultIds = r.fulfillments().stream().map(f -> f.request().requestId()).toList();
        assertEquals(orderedIds, resultIds, "处理顺序必须符合优先级比较器");
        pass("样例端到端不变量（无重复/相容/勾稽/确定性/顺序）");
    }

    static void testSampleNarrativeScenarios() {
        SampleData.DailyBatch batch = SampleData.build();
        AllocationResult r = new BloodAllocationService().allocate(
                batch.date(), batch.inventory(), batch.requests());
        Map<String, Fulfillment> byReq = r.fulfillments().stream()
                .collect(Collectors.toMap(f -> f.request().requestId(), f -> f));
        Map<String, List<String>> bagsByReq = r.assignments().stream()
                .collect(Collectors.groupingBy(Assignment::requestId,
                        Collectors.mapping(a -> a.bag().bagId(), Collectors.toList())));

        // REQ-02：A- 急诊育龄产后出血 4 袋，必须凑齐 A-×2 + O-×2，且临期 O-01 被用掉
        Fulfillment f02 = byReq.get("REQ-02");
        assertEquals(4, f02.allocated(), "REQ-02 应满足 4 袋");
        assertEquals(AllocationResult.Status.FULL, f02.status(), "REQ-02 应完全满足");
        List<String> bags02 = bagsByReq.get("REQ-02");
        check(bags02.contains("RBC-A-N-01") && bags02.contains("RBC-A-N-02"),
                "REQ-02 应拿到全部 A- 同型袋");
        check(bags02.contains("RBC-O-N-01") && bags02.contains("RBC-O-N-02"),
                "REQ-02 应动用 O- 相容袋（含临期 O-N-01）");

        // REQ-09：B- 育龄择期手术，O- 已被 REQ-02 优先调用，只剩 B-N-01 → 部分满足
        Fulfillment f09 = byReq.get("REQ-09");
        assertEquals(1, f09.allocated(), "REQ-09 仅能拿到 B-N-01 一袋");
        assertEquals(AllocationResult.Status.PARTIAL, f09.status(), "REQ-09 应部分满足");
        assertEquals(List.of("RBC-B-N-01"), bagsByReq.get("REQ-09"), "REQ-09 发出袋应为 RBC-B-N-01");

        // REQ-03：辐照红细胞硬需求 2 袋，全部来自辐照袋
        Fulfillment f03 = byReq.get("REQ-03");
        assertEquals(2, f03.allocated(), "REQ-03 辐照红细胞应满足 2 袋");
        check(bagsByReq.get("REQ-03").stream().allMatch(id -> id.contains("-IR-")),
                "REQ-03 拿到的必须都是辐照袋");

        // REQ-13：辐照血小板唯一一袋
        assertEquals(List.of("PLT-A-P-IR-01"), bagsByReq.get("REQ-13"),
                "REQ-13 应拿到唯一辐照血小板");

        // REQ-04：A+ 血小板 3 袋按 FEFO 取当天/剩2天/剩4天
        assertEquals(List.of("PLT-A-P-01", "PLT-A-P-02", "PLT-A-P-03"), bagsByReq.get("REQ-04"),
                "REQ-04 应按 FEFO 取三袋 A+ 血小板");

        // REQ-12：O+ 急诊血小板取次日到期的 PLT-O-P-01
        assertEquals(List.of("PLT-O-P-01"), bagsByReq.get("REQ-12"),
                "REQ-12 应取临期 O+ 血小板 PLT-O-P-01");

        // REQ-11：O+ 常规骨科申请在红细胞耗尽后未满足
        Fulfillment f11 = byReq.get("REQ-11");
        assertEquals(AllocationResult.Status.NONE, f11.status(), "REQ-11 应因 O+ 红细胞耗尽而未满足");

        // 血浆反向剧情：REQ-06(O急诊) 可拿到任意 ABO 血浆且满 3；REQ-14(B急诊) 至少拿到 B 同型
        assertEquals(3, byReq.get("REQ-06").allocated(), "REQ-06 O 型急诊血浆应满足 3 袋");
        check(bagsByReq.get("REQ-06").stream().allMatch(id -> id.startsWith("PL-")),
                "REQ-06 发出的都是血浆袋");
        check(bagsByReq.get("REQ-14").contains("PL-B-P-01"), "REQ-14 应拿到 B 同型血浆");

        // 总体：38 申请、31 发出（与当前策略调参一致；若调整权重需同步更新此口径）
        assertEquals(31, r.totalAllocated(), "样例策略下总发出应为 31 袋");
        pass("样例关键剧情（Rh 优先级/辐照/FEFO/血浆反向/短缺）");
    }

    static void testReportRenders() {
        AllocationResult r = new BloodAllocationService().allocate(
                SampleData.TODAY, SampleData.build().inventory(), SampleData.build().requests());
        String report = ReportRenderer.render(r);
        check(report.contains("每日发血分配方案"), "报告含标题");
        check(report.contains("REQ-02") && report.contains("RBC-O-N-01"), "报告含申请与血袋明细");
        check(report.contains("缺口诊断") && report.contains("剩余临期血袋预警"), "报告含诊断与预警章节");
        check(report.length() > 3000, "报告内容足够完整");
        pass("报告渲染无异常且含关键内容");
    }

    static void testJsonWriter() {
        SampleData.DailyBatch batch = SampleData.build();
        AllocationResult r = new BloodAllocationService().allocate(
                batch.date(), batch.inventory(), batch.requests());
        String json = JsonAllocationWriter.toJson(r);
        check(json.contains("\"allocationDate\":\"2026-12-07\""), "JSON 含基准日");
        check(json.contains("\"totalAllocated\":31"), "JSON 含发出总数");
        check(json.contains("\"requestId\":\"REQ-02\""), "JSON 含申请号字段");
        check(json.contains("\"bagId\":\"RBC-O-N-01\""), "JSON 含具体血袋号");
        // 括号配平，保证结构完整
        check(countChar(json, '{') == countChar(json, '}'), "JSON 花括号配平");
        check(countChar(json, '[') == countChar(json, ']'), "JSON 方括号配平");
        // 每个分配袋都出现在 JSON 中
        for (Assignment a : r.assignments()) {
            check(json.contains("\"bagId\":\"" + a.bag().bagId() + "\""),
                    "JSON 包含分配袋 " + a.bag().bagId());
        }
        // 转义器基本行为
        assertEquals("\"a\\\"b\\\\c\"", JsonAllocationWriter.quote("a\"b\\c"), "JSON 字符串转义");
        pass("JSON 序列化完整且结构正确");
    }

    static int countChar(String s, char c) {
        int n = 0;
        for (int i = 0; i < s.length(); i++) {
            if (s.charAt(i) == c) {
                n++;
            }
        }
        return n;
    }

    // ------------------------------------------------------------------
    // 测试辅助
    // ------------------------------------------------------------------

    static BloodBag standardBag(String id, ComponentType c, String type, LocalDate collected) {
        return BloodBag.standard(id, c, BloodType.parse(type), collected);
    }

    static BloodRequest request(String id, String bloodType, Sex sex, int age,
                                boolean emergency, boolean irradiatedRequired,
                                ComponentType component, int qty) {
        return BloodRequest.of(id, "测试医院", "测试科室", component, qty,
                new PatientProfile(BloodType.parse(bloodType), sex, age, false),
                emergency, irradiatedRequired, T, "自测申请");
    }

    static BloodRequest findRequest(AllocationResult r, String requestId) {
        return r.fulfillments().stream()
                .map(Fulfillment::request)
                .filter(req -> req.requestId().equals(requestId))
                .findFirst().orElseThrow();
    }

    static void check(boolean condition, String message) {
        if (condition) {
            passed++;
        } else {
            failed++;
            System.out.println("  [FAIL] " + message);
        }
    }

    static void assertEquals(Object expected, Object actual, String message) {
        if (expected == null ? actual == null : expected.equals(actual)) {
            passed++;
        } else {
            failed++;
            System.out.printf("  [FAIL] %s%n         expected: %s%n         actual:   %s%n",
                    message, expected, actual);
        }
    }

    static void pass(String name) {
        System.out.println("  [PASS] " + name);
    }
}
