package com.bloodcenter.dispatch.model;

/**
 * 受血患者画像。
 *
 * @param bloodType 患者 ABO/Rh 血型（由医院申请单填写，视为已做正反向定型）
 * @param sex       性别
 * @param age       年龄（岁）
 * @param pregnant  是否妊娠/产后近期（妊娠期 Rh 阴性女性必须避免 RhD 致敏）
 */
public record PatientProfile(BloodType bloodType, Sex sex, int age, boolean pregnant) {

    /** 育龄女性年龄窗口（本系统取 15–49 岁，可在策略中调整的常量口径）。 */
    public static final int CHILDBEARING_AGE_MIN = 15;
    public static final int CHILDBEARING_AGE_MAX = 49;

    public PatientProfile {
        if (age < 0 || age > 130) {
            throw new IllegalArgumentException("年龄异常: " + age);
        }
    }

    /** 是否为育龄女性（含妊娠）。 */
    public boolean childbearingAgeFemale() {
        return sex == Sex.FEMALE
                && age >= CHILDBEARING_AGE_MIN
                && age <= CHILDBEARING_AGE_MAX;
    }

    public boolean rhNegative() {
        return bloodType.rhNegative();
    }

    /**
     * Rh 阴性且属于“必须优先保留 Rh 阴性血”的人群：
     * 育龄女性或妊娠女性。给该人群输注 Rh 阳性血可能导致 RhD 致敏，
     * 进而影响后续妊娠，因此分配策略对其禁止 Rh 阳性兜底。
     */
    public boolean rhProtectedFemale() {
        return rhNegative() && (pregnant || childbearingAgeFemale());
    }

    /** 报告用患者描述，如 {@code "女29岁 A-（育龄）"}。 */
    public String describe() {
        StringBuilder sb = new StringBuilder()
                .append(sex.chinese()).append(age).append("岁 ")
                .append(bloodType.display());
        if (pregnant) {
            sb.append(" 妊娠/产后");
        } else if (rhProtectedFemale()) {
            sb.append(" 育龄女性");
        }
        return sb.toString();
    }
}
