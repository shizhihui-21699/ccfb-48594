package com.bloodcenter.dispatch.compat;

import com.bloodcenter.dispatch.model.AboGroup;
import com.bloodcenter.dispatch.model.BloodBag;
import com.bloodcenter.dispatch.model.BloodRequest;
import com.bloodcenter.dispatch.model.ComponentType;
import com.bloodcenter.dispatch.model.RhFactor;
import com.bloodcenter.dispatch.policy.AllocationPolicy;

/**
 * 血型相容判定引擎（无状态、纯函数）。
 *
 * <p>规则口径：</p>
 * <ol>
 *   <li><b>成分必须一致</b>：红细胞申请只能用红细胞袋，血浆只能用血浆袋，血小板同理。</li>
 *   <li><b>ABO 方向按成分区分且互为反向</b>：
 *       红细胞/血小板按 {@link AboGroup#rbcDonorCompatibleWith}（供者细胞抗原视角）；
 *       血浆按 {@link AboGroup#plasmaDonorCompatibleWith}（供者血浆抗体视角）。</li>
 *   <li><b>RhD</b>（仅红细胞、血小板）：
 *       <ul>
 *         <li>Rh- 供者 → Rh+ 受者：方向安全（供者细胞无 D 抗原），但属稀有资源替代；</li>
 *         <li>Rh+ 供者 → Rh- 受者：通常禁忌；其中 Rh 阴性育龄/妊娠女性
 *             （{@code PatientProfile.rhProtectedFemale}）<b>任何情况下都不允许</b>，
 *             以防 RhD 致敏影响后续生育；其他 Rh- 患者仅在急诊且策略开关允许时，
 *             以 {@link MatchLevel#RH_EMERGENCY_FALLBACK} 告警兜底。</li>
 *       </ul>
 *   </li>
 *   <li>辐照要求、效期、Rh- 库存保留闸门等<b>策略/库存规则</b>在
 *       {@code BloodAllocationService} 的候选过滤与打分中处理，本类只回答“血型上是否相容、是哪一级”。</li>
 * </ol>
 */
public final class CompatibilityEngine {

    private CompatibilityEngine() {
    }

    /**
     * 判定血袋对申请的血型匹配级别。
     *
     * @return 匹配级别；不相容时返回 {@link MatchLevel#INCOMPATIBLE}
     */
    public static MatchLevel matchLevel(BloodBag bag, BloodRequest request, AllocationPolicy policy) {
        if (bag.component() != request.component()) {
            return MatchLevel.INCOMPATIBLE;
        }

        AboGroup donorAbo = bag.bloodType().abo();
        AboGroup recipientAbo = request.patient().bloodType().abo();
        boolean aboCompatible = switch (request.component()) {
            // 血小板按细胞成分处理（本系统的简化建模，见 ComponentType 说明）
            case RBC, PLATELET -> donorAbo.rbcDonorCompatibleWith(recipientAbo);
            case PLASMA -> donorAbo.plasmaDonorCompatibleWith(recipientAbo);
        };
        if (!aboCompatible) {
            return MatchLevel.INCOMPATIBLE;
        }
        boolean aboExact = donorAbo == recipientAbo;

        // 血浆不含有效量红细胞，RhD 不参与血浆相容
        if (request.component() == ComponentType.PLASMA) {
            return aboExact ? MatchLevel.EXACT : MatchLevel.ABO_SUBSTITUTION;
        }

        RhFactor donorRh = bag.bloodType().rh();
        RhFactor recipientRh = request.patient().bloodType().rh();
        if (donorRh == recipientRh) {
            return aboExact ? MatchLevel.EXACT : MatchLevel.ABO_SUBSTITUTION;
        }

        if (donorRh == RhFactor.NEG && recipientRh == RhFactor.POS) {
            // Rh- 袋给 Rh+ 受者：血型方向安全，代价是消耗稀有 Rh- 库存（打分阶段给高稀有度成本）
            return aboExact ? MatchLevel.RH_SUBSTITUTION : MatchLevel.ABO_AND_RH_SUBSTITUTION;
        }

        // 供者 Rh+ → 受者 Rh-：通常禁忌
        if (request.patient().rhProtectedFemale()) {
            // Rh 阴性育龄女性/孕妇：严格禁止 Rh+ 血，避免致敏
            return MatchLevel.INCOMPATIBLE;
        }
        if (request.emergency() && policy.allowEmergencyRhPositiveFallback()) {
            return MatchLevel.RH_EMERGENCY_FALLBACK;
        }
        return MatchLevel.INCOMPATIBLE;
    }
}
