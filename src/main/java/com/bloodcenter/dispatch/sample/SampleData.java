package com.bloodcenter.dispatch.sample;

import com.bloodcenter.dispatch.model.BloodBag;
import com.bloodcenter.dispatch.model.BloodRequest;
import com.bloodcenter.dispatch.model.BloodType;
import com.bloodcenter.dispatch.model.ComponentType;
import com.bloodcenter.dispatch.model.PatientProfile;
import com.bloodcenter.dispatch.model.Sex;

import java.time.LocalDate;
import java.util.List;

/**
 * 自造的一小批演示数据：固定分配基准日 {@link #TODAY} = 2026-12-07，
 * 保证任何人、任何时间运行得到相同方案。
 *
 * <p>数据刻意编排了以下业务场景，便于在报告中逐条验证策略：</p>
 * <ul>
 *   <li>红细胞 20 袋（含 6 袋 Rh 阴性、4 袋辐照）、血浆 7 袋、血小板 8 袋（5 天效期）；</li>
 *   <li>REQ-02 市妇幼 A- 产后大出血（急诊 + Rh 阴性育龄女性）：A- 库存只有 2 袋，
 *       需动用 O- 相容袋，其中 O-01 三天后到期——稀有 Rh- 临期袋正好优先给她；</li>
 *   <li>REQ-09 市妇幼 B- 妇科择期手术（Rh 阴性育龄女性，非急诊）：B- 仅 1 袋，
 *       可替代的 O- 已被更高优先级的 REQ-02 用掉 → 部分满足，体现优先级权衡；</li>
 *   <li>REQ-01 市一急诊 A+ 创伤休克申请 6 袋：先吃同型 A+ 近期袋，
 *       临期辐照 A+/O+ 袋经救援评分被急诊用掉；</li>
 *   <li>REQ-03 肿瘤医院移植患者需 2 袋<b>辐照</b>红细胞：最终拿到剩余辐照袋
 *       （1 袋同型 A+ + 1 袋相容 O+）；REQ-13 需辐照血小板，拿到唯一辐照血小板；</li>
 *   <li>血浆方向反转：REQ-06 O 型急诊血浆 3 袋可接受任意 ABO 血浆（O 受者红细胞无抗原），
 *       评分优先同型 O 并按稀有度保守动用 A，AB 万能血浆留给后续；
 *       REQ-14 B 型急诊只能用 B/AB 血浆，AB 库存被前序调用后出现 1 袋缺口；
 *       REQ-07 A 型血浆只能用 A/AB，O 型血浆对 A 受者不相容（与红细胞方向相反）；</li>
 *   <li>REQ-04 A+ 化疗血小板 3 袋：按 FEFO 取当天到期、剩 2 天、剩 4 天的三袋 A+；
 *       REQ-12 O+ 急诊血小板取次日到期的 O+ 袋；</li>
 *   <li>红细胞总需求 26 袋 &gt; 红细胞库存 20 袋：REQ-05/REQ-11 等常规 O+ 申请
 *       在急诊与高优先级申请之后库存不足，出现部分/未满足——总量超库存时的优先级取舍。</li>
 * </ul>
 */
public final class SampleData {

    /** 固定“今天”，与环境日期一致（2026-12-07）。 */
    public static final LocalDate TODAY = LocalDate.of(2026, 12, 7);

    private SampleData() {
    }

    /** 一批每日数据。 */
    public record DailyBatch(LocalDate date, List<BloodBag> inventory, List<BloodRequest> requests) {
    }

    public static DailyBatch build() {
        return new DailyBatch(TODAY, inventory(), requests());
    }

    private static LocalDate d(int year, int month, int day) {
        return LocalDate.of(year, month, day);
    }

    private static BloodType bt(String text) {
        return BloodType.parse(text);
    }

    // ------------------------------------------------------------------
    // 在库血袋（35 袋）
    // ------------------------------------------------------------------

    private static List<BloodBag> inventory() {
        return List.of(
                // ---- 悬浮红细胞：Rh 阳性常规库存（保存期 35 天）----
                BloodBag.standard("RBC-O-P-01", ComponentType.RBC, bt("O+"), d(2026, 11, 10)), // 失效 12-15，剩 8 天
                BloodBag.standard("RBC-O-P-02", ComponentType.RBC, bt("O+"), d(2026, 11, 20)), // 12-25，剩 18 天
                BloodBag.standard("RBC-O-P-03", ComponentType.RBC, bt("O+"), d(2026, 11, 28)), // 2027-01-02，剩 26 天
                BloodBag.standard("RBC-A-P-01", ComponentType.RBC, bt("A+"), d(2026, 11, 12)), // 12-17，剩 10 天
                BloodBag.standard("RBC-A-P-02", ComponentType.RBC, bt("A+"), d(2026, 11, 22)), // 12-27，剩 20 天
                BloodBag.standard("RBC-A-P-03", ComponentType.RBC, bt("A+"), d(2026, 11, 30)), // 2027-01-04，剩 28 天
                BloodBag.standard("RBC-B-P-01", ComponentType.RBC, bt("B+"), d(2026, 11, 15)), // 12-20，剩 13 天
                BloodBag.standard("RBC-B-P-02", ComponentType.RBC, bt("B+"), d(2026, 11, 25)), // 12-30，剩 23 天
                BloodBag.standard("RBC-AB-P-01", ComponentType.RBC, bt("AB+"), d(2026, 11, 18)), // 12-23，剩 16 天
                BloodBag.standard("RBC-AB-P-02", ComponentType.RBC, bt("AB+"), d(2026, 11, 29)), // 2027-01-03，剩 27 天

                // ---- 悬浮红细胞：Rh 阴性稀有库存 ----
                BloodBag.standard("RBC-O-N-01", ComponentType.RBC, bt("O-"), d(2026, 11, 5)),  // 12-10，剩 3 天（临期）
                BloodBag.standard("RBC-O-N-02", ComponentType.RBC, bt("O-"), d(2026, 11, 25)), // 12-30，剩 23 天
                BloodBag.standard("RBC-A-N-01", ComponentType.RBC, bt("A-"), d(2026, 11, 8)),  // 12-13，剩 6 天
                BloodBag.standard("RBC-A-N-02", ComponentType.RBC, bt("A-"), d(2026, 11, 27)), // 2027-01-01，剩 25 天
                BloodBag.standard("RBC-B-N-01", ComponentType.RBC, bt("B-"), d(2026, 11, 20)), // 12-25，剩 18 天
                BloodBag.standard("RBC-AB-N-01", ComponentType.RBC, bt("AB-"), d(2026, 11, 15)),// 12-20，剩 13 天

                // ---- 辐照红细胞：辐照后效期缩短为辐照日 +14 天 ----
                BloodBag.irradiated("RBC-A-P-IR-01", ComponentType.RBC, bt("A+"),
                        d(2026, 11, 20), d(2026, 11, 26)), // 原始 12-25；辐照效期 12-10，剩 3 天
                BloodBag.irradiated("RBC-A-P-IR-02", ComponentType.RBC, bt("A+"),
                        d(2026, 11, 22), d(2026, 12, 1)),  // 辐照效期 12-15，剩 8 天
                BloodBag.irradiated("RBC-O-P-IR-01", ComponentType.RBC, bt("O+"),
                        d(2026, 11, 18), d(2026, 11, 24)), // 辐照效期 12-08，剩 1 天（明天到期）
                BloodBag.irradiated("RBC-O-P-IR-02", ComponentType.RBC, bt("O+"),
                        d(2026, 11, 25), d(2026, 12, 3)),  // 辐照效期 12-17，剩 10 天

                // ---- 冰冻血浆（冻存 365 天；Rh 不参与血浆相容）----
                BloodBag.standard("PL-AB-P-01", ComponentType.PLASMA, bt("AB+"), d(2026, 9, 1)),
                BloodBag.standard("PL-AB-P-02", ComponentType.PLASMA, bt("AB+"), d(2026, 10, 10)),
                BloodBag.standard("PL-A-P-01", ComponentType.PLASMA, bt("A+"), d(2026, 8, 20)),
                BloodBag.standard("PL-A-P-02", ComponentType.PLASMA, bt("A+"), d(2026, 11, 1)),
                BloodBag.standard("PL-B-P-01", ComponentType.PLASMA, bt("B+"), d(2026, 9, 15)),
                BloodBag.standard("PL-O-P-01", ComponentType.PLASMA, bt("O+"), d(2026, 10, 5)),
                BloodBag.standard("PL-O-P-02", ComponentType.PLASMA, bt("O+"), d(2026, 11, 20)),

                // ---- 单采血小板：保存期仅 5 天 ----
                BloodBag.standard("PLT-A-P-01", ComponentType.PLATELET, bt("A+"), d(2026, 12, 2)), // 今天到期
                BloodBag.standard("PLT-A-P-02", ComponentType.PLATELET, bt("A+"), d(2026, 12, 4)), // 剩 2 天
                BloodBag.standard("PLT-A-P-03", ComponentType.PLATELET, bt("A+"), d(2026, 12, 6)), // 剩 4 天
                BloodBag.standard("PLT-O-P-01", ComponentType.PLATELET, bt("O+"), d(2026, 12, 3)), // 剩 1 天
                BloodBag.standard("PLT-O-P-02", ComponentType.PLATELET, bt("O+"), d(2026, 12, 5)), // 剩 3 天
                BloodBag.standard("PLT-B-P-01", ComponentType.PLATELET, bt("B+"), d(2026, 12, 4)), // 剩 2 天
                BloodBag.standard("PLT-AB-P-01", ComponentType.PLATELET, bt("AB+"), d(2026, 12, 6)),// 剩 4 天
                BloodBag.irradiated("PLT-A-P-IR-01", ComponentType.PLATELET, bt("A+"),
                        d(2026, 12, 5), d(2026, 12, 6))   // 原始 12-10，辐照后仍受 5 天上限
        );
    }

    // ------------------------------------------------------------------
    // 各医院当日申请（14 条，共 38 袋）
    // ------------------------------------------------------------------

    private static List<BloodRequest> requests() {
        LocalDate day = TODAY;
        return List.of(
                BloodRequest.of("REQ-01", "市第一人民医院", "急诊科", ComponentType.RBC, 6,
                        new PatientProfile(bt("A+"), Sex.MALE, 42, false),
                        true, false, day, "车祸多发伤、失血性休克，大量用血预案"),
                BloodRequest.of("REQ-02", "市妇幼保健院", "产科", ComponentType.RBC, 4,
                        new PatientProfile(bt("A-"), Sex.FEMALE, 29, true),
                        true, false, day, "剖宫产术后产后出血、DIC倾向；Rh阴性育龄女性"),
                BloodRequest.of("REQ-03", "市肿瘤医院", "血液移植科", ComponentType.RBC, 2,
                        new PatientProfile(bt("A+"), Sex.MALE, 35, false),
                        false, true, day, "造血干细胞移植后支持治疗，必须辐照红细胞防TA-GVHD"),
                BloodRequest.of("REQ-04", "市肿瘤医院", "化疗科", ComponentType.PLATELET, 3,
                        new PatientProfile(bt("A+"), Sex.FEMALE, 58, false),
                        false, false, day, "大剂量化疗后血小板12×10^9/L，伴出血倾向"),
                BloodRequest.of("REQ-05", "市中心医院", "心外科", ComponentType.RBC, 4,
                        new PatientProfile(bt("O+"), Sex.MALE, 60, false),
                        false, false, day, "冠脉搭桥术中备血"),
                BloodRequest.of("REQ-06", "市中心医院", "ICU", ComponentType.PLASMA, 3,
                        new PatientProfile(bt("O+"), Sex.MALE, 55, false),
                        true, false, day, "感染性休克合并DIC，需新鲜冰冻血浆"),
                BloodRequest.of("REQ-07", "市第一人民医院", "消化内科", ComponentType.PLASMA, 2,
                        new PatientProfile(bt("A+"), Sex.FEMALE, 47, false),
                        false, false, day, "肝硬化凝血功能障碍，PT延长"),
                BloodRequest.of("REQ-08", "市中医医院", "急诊科", ComponentType.RBC, 3,
                        new PatientProfile(bt("B+"), Sex.MALE, 71, false),
                        true, false, day, "食管胃底静脉曲张破裂上消化道大出血"),
                BloodRequest.of("REQ-09", "市妇幼保健院", "妇科", ComponentType.RBC, 2,
                        new PatientProfile(bt("B-"), Sex.FEMALE, 34, false),
                        false, false, day, "子宫肌瘤择期腹腔镜手术术前备血；Rh阴性育龄女性"),
                BloodRequest.of("REQ-10", "市肿瘤医院", "肿瘤科", ComponentType.RBC, 2,
                        new PatientProfile(bt("AB+"), Sex.MALE, 67, false),
                        false, false, day, "晚期肿瘤化疗相关中度贫血"),
                BloodRequest.of("REQ-11", "市中心医院", "骨科", ComponentType.RBC, 3,
                        new PatientProfile(bt("O+"), Sex.FEMALE, 65, false),
                        false, false, day, "全髋关节置换术术前备血"),
                BloodRequest.of("REQ-12", "市第一人民医院", "急诊科", ComponentType.PLATELET, 1,
                        new PatientProfile(bt("O+"), Sex.MALE, 30, false),
                        true, false, day, "重型颅脑损伤，血小板低需紧急输注"),
                BloodRequest.of("REQ-13", "市肿瘤医院", "血液移植科", ComponentType.PLATELET, 1,
                        new PatientProfile(bt("A+"), Sex.FEMALE, 40, false),
                        false, true, day, "移植后血小板输注，要求辐照血小板"),
                BloodRequest.of("REQ-14", "市中医医院", "急诊科", ComponentType.PLASMA, 2,
                        new PatientProfile(bt("B+"), Sex.MALE, 40, false),
                        true, false, day, "急性消化道大出血扩容后需血浆纠正凝血")
        );
    }
}
