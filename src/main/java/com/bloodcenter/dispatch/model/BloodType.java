package com.bloodcenter.dispatch.model;

import java.util.Objects;

/**
 * 完整血型 = ABO + RhD，例如 {@code A-}、{@code O+}、{@code AB-}。
 *
 * <p>不可变值对象，可作为 Map 的键（稀有度表按血型配置）。</p>
 */
public record BloodType(AboGroup abo, RhFactor rh) {

    public BloodType {
        Objects.requireNonNull(abo, "abo");
        Objects.requireNonNull(rh, "rh");
    }

    /** 解析形如 {@code "A+"}、{@code "AB-"}、{@code "O-"} 的字符串（末尾必须是 + 或 -）。 */
    public static BloodType parse(String text) {
        Objects.requireNonNull(text, "bloodType 为空");
        String t = text.trim().replace(" ", "");
        RhFactor rh;
        String aboPart;
        if (t.endsWith("+")) {
            rh = RhFactor.POS;
            aboPart = t.substring(0, t.length() - 1);
        } else if (t.endsWith("-")) {
            rh = RhFactor.NEG;
            aboPart = t.substring(0, t.length() - 1);
        } else {
            throw new IllegalArgumentException("血型字符串必须以 + 或 - 结尾: " + text);
        }
        return new BloodType(AboGroup.valueOf(aboPart.toUpperCase()), rh);
    }

    /** 紧凑展示，如 {@code A-}。 */
    public String display() {
        return abo.name() + rh.symbol();
    }

    public boolean rhNegative() {
        return rh == RhFactor.NEG;
    }

    @Override
    public String toString() {
        return display();
    }
}
