package com.bloodcenter.dispatch.policy;

import com.bloodcenter.dispatch.model.AboGroup;
import com.bloodcenter.dispatch.model.BloodBag;
import com.bloodcenter.dispatch.model.BloodType;
import com.bloodcenter.dispatch.model.ComponentType;
import com.bloodcenter.dispatch.model.RhFactor;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Map;

/**
 * 分配策略参数与评分口径。所有“权衡”都集中在这一个不可变配置里，
 * 便于血站按本地口径调整（例如把临期救援窗口从 4 天改成 3 天）。
 *
 * <p>候选血袋对某条申请的总成本（越低越优先）：</p>
 * <pre>
 *   cost = wMatch   * 匹配级别序值        // 临床同型优先，替代相容有代价
 *        + wRarity  * 稀有度(0..1)         // 保护 Rh- / AB 等稀有资源，避免提前耗光
 *        + wExpiry  * 归一化效期紧迫度     // FEFO：越早过期成本越低（按 30 天封顶归一）
 *        + wIrr     * 辐照错配惩罚          // 辐照袋给非辐照适应症时的代价
 *        - wRescue  * 临期救援折扣          // 救援窗口内按剩余天数线性给折扣，
 *                                          // 使“明天就过期”的袋子可以跨匹配档被优先用掉
 * </pre>
 *
 * <p>此外还有两条硬/闸门规则在服务层执行：</p>
 * <ul>
 *   <li>Rh- 血袋保留闸门：Rh- 袋不发给<b>非急诊</b>的 Rh+ 受者
 *       （Rh 阴性血优先留给 Rh- 患者、育龄女性与急诊）；</li>
 *   <li>辐照硬需求：{@code irradiatedRequired} 的申请只能用辐照袋。</li>
 * </ul>
 */
public record AllocationPolicy(
        int rescueWindowDays,
        int expiryHorizonDays,
        int expiryWarningDays,
        int irradiatedRbcShelfDays,
        int irradiatedPlateletShelfDays,
        double weightMatch,
        double weightRarity,
        double weightExpiry,
        double weightIrradiationMismatch,
        double weightRescue,
        boolean allowEmergencyRhPositiveFallback
) {

    /** 与样例数据配套的默认策略（演示用调参结果，权重均有明确业务含义）。 */
    public static AllocationPolicy defaults() {
        return new AllocationPolicy(
                4,    // rescueWindowDays：剩余 ≤4 天进入临期救援通道
                30,   // expiryHorizonDays：效期项按 30 天封顶归一，避免血浆一年效期压过匹配项
                5,    // expiryWarningDays：报告中预警剩余 ≤5 天的库存
                14,   // 辐照红细胞自辐照日起保存 14 天（辐照缩短保存期）
                5,    // 辐照血小板仍受 5 天上限约束
                10.0, // 每差一个匹配档的代价（同型 ≫ 替代）
                5.0,  // 稀有度满分代价
                3.0,  // 效期项最大代价（FEFO 主要在同档/同稀有度内起决定作用）
                12.0, // 辐照袋用于非辐照需求的惩罚：高于一个匹配档，保护辐照专用库存，
                      // 仅当辐照袋进入临期救援窗口（折扣最大 10）或普通相容袋耗尽时才会被跨用
                10.0, // 临期救援最大折扣（当天到期可抵消约一个匹配档）
                true  // 允许非育龄保护人群的 Rh- 患者在急诊且 Rh- 耗尽时 Rh+ 兜底
        );
    }

    /**
     * 血袋的实际有效失效日：
     * 辐照袋取 {@code min(原始失效日, 辐照日 + 辐照后保存期)}；普通袋取原始失效日。
     */
    public LocalDate effectiveExpiry(BloodBag bag) {
        LocalDate expiry = bag.expiresOn();
        if (bag.irradiated() && bag.irradiatedOn() != null) {
            int irrShelf = switch (bag.component()) {
                case RBC -> irradiatedRbcShelfDays;
                case PLATELET -> irradiatedPlateletShelfDays;
                case PLASMA -> irradiatedRbcShelfDays; // 血浆通常不辐照，兜底口径
            };
            LocalDate irradiatedExpiry = bag.irradiatedOn().plusDays(irrShelf);
            return irradiatedExpiry.isBefore(expiry) ? irradiatedExpiry : expiry;
        }
        return expiry;
    }

    /** 距有效失效日的天数（负数表示已过期）。 */
    public int daysToExpiry(BloodBag bag, LocalDate today) {
        return (int) ChronoUnit.DAYS.between(today, effectiveExpiry(bag));
    }

    /**
     * 稀有度评分 0（常见、应优先消耗）～ 1（最稀有、应尽量保留给高优先级人群）。
     * 数值为演示口径，血站可按本地人群血型频率与库存水位调整。
     */
    public double rarityScore(BloodBag bag) {
        return switch (bag.component()) {
            // 红细胞/血小板按完整 ABO+Rh 血型
            case RBC, PLATELET -> CELLULAR_RARITY.getOrDefault(bag.bloodType(), 0.5);
            // 血浆相容只看 ABO；AB 血浆是万能供者且长期偏紧，稀有度最高
            case PLASMA -> PLASMA_RARITY.getOrDefault(bag.bloodType().abo(), 0.3);
        };
    }

    private static final Map<BloodType, Double> CELLULAR_RARITY = Map.of(
            new BloodType(AboGroup.O, RhFactor.POS), 0.05,
            new BloodType(AboGroup.A, RhFactor.POS), 0.15,
            new BloodType(AboGroup.B, RhFactor.POS), 0.25,
            new BloodType(AboGroup.AB, RhFactor.POS), 0.45,
            new BloodType(AboGroup.O, RhFactor.NEG), 0.85,
            new BloodType(AboGroup.A, RhFactor.NEG), 0.90,
            new BloodType(AboGroup.B, RhFactor.NEG), 0.95,
            new BloodType(AboGroup.AB, RhFactor.NEG), 1.00
    );

    private static final Map<AboGroup, Double> PLASMA_RARITY = Map.of(
            AboGroup.O, 0.15,
            AboGroup.A, 0.25,
            AboGroup.B, 0.35,
            AboGroup.AB, 0.85
    );
}
