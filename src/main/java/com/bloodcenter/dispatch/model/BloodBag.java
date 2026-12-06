package com.bloodcenter.dispatch.model;

import java.time.LocalDate;
import java.util.Objects;

/**
 * 在库血袋（最小分配单元，本系统约定 1 袋 = 1 单位）。
 *
 * <p>{@code expiresOn} 是未辐照状态下按成分保存期算出的原始失效日；
 * 辐照袋的<b>实际有效失效日</b>由策略层
 * {@code AllocationPolicy.effectiveExpiry(BloodBag)} 计算——
 * 辐照后红细胞保存期缩短（本系统取辐照后 14 天），取“原始失效日”与
 * “辐照日 + 辐照后保存期”中较早者。</p>
 */
public record BloodBag(
        String bagId,
        ComponentType component,
        BloodType bloodType,
        LocalDate collectedOn,
        LocalDate expiresOn,
        boolean irradiated,
        LocalDate irradiatedOn
) {

    public BloodBag {
        Objects.requireNonNull(bagId, "bagId");
        Objects.requireNonNull(component, "component");
        Objects.requireNonNull(bloodType, "bloodType");
        Objects.requireNonNull(collectedOn, "collectedOn");
        Objects.requireNonNull(expiresOn, "expiresOn");
        if (irradiated) {
            Objects.requireNonNull(irradiatedOn, "辐照袋必须有辐照日期");
            if (irradiatedOn.isBefore(collectedOn)) {
                throw new IllegalArgumentException("辐照日期不能早于采血日期: " + bagId);
            }
        }
    }

    /** 普通（未辐照）血袋工厂：失效日 = 采血日 + 成分默认保存期。 */
    public static BloodBag standard(String bagId, ComponentType component,
                                    BloodType bloodType, LocalDate collectedOn) {
        return new BloodBag(bagId, component, bloodType, collectedOn,
                collectedOn.plusDays(component.defaultShelfDays()), false, null);
    }

    /** 辐照血袋工厂：原始失效日仍按成分保存期计算，实际效期由策略层按辐照规则缩短。 */
    public static BloodBag irradiated(String bagId, ComponentType component,
                                      BloodType bloodType, LocalDate collectedOn,
                                      LocalDate irradiatedOn) {
        return new BloodBag(bagId, component, bloodType, collectedOn,
                collectedOn.plusDays(component.defaultShelfDays()), true, irradiatedOn);
    }

    /** 报告用短标签，如 {@code RBC-A-}。 */
    public String typeLabel() {
        return component.name() + "-" + bloodType.display()
                + (irradiated ? "-IR" : "");
    }
}
