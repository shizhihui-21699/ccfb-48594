package com.bloodcenter.dispatch.compat;

/**
 * 一袋血与一条申请之间的匹配级别。级别既用于可行性判定，也用于分配打分
 * （级别越高表示临床匹配越差、越应尽量避免）。
 */
public enum MatchLevel {
    /** ABO + Rh 完全同型（血浆只看 ABO）。 */
    EXACT(0, "同型"),
    /** ABO 不同但符合该成分方向的相容规则，Rh 一致（血浆即此类）。 */
    ABO_SUBSTITUTION(1, "ABO相容替代"),
    /** ABO 相同，供者 Rh 阴性 → Rh 阳性受者（方向安全，但消耗稀有 Rh- 资源）。 */
    RH_SUBSTITUTION(2, "Rh阴性替代"),
    /** ABO 相容替代且同时动用 Rh 阴性袋给 Rh 阳性受者（最稀有组合）。 */
    ABO_AND_RH_SUBSTITUTION(3, "ABO+Rh替代"),
    /**
     * 供者 Rh 阳性 → Rh 阴性受者，通常属于禁忌；仅在急诊且 Rh- 库存耗尽时
     * 作为救命兜底，必须显著告警（临床上需评估 RhIG 等）。
     */
    RH_EMERGENCY_FALLBACK(6, "Rh+紧急兜底(告警)"),
    /** 不相容，禁止分配。 */
    INCOMPATIBLE(Integer.MAX_VALUE, "不相容");

    private final int rank;
    private final String chinese;

    MatchLevel(int rank, String chinese) {
        this.rank = rank;
        this.chinese = chinese;
    }

    /** 打分权重使用的序值（越大越不优先）。 */
    public int rank() {
        return rank;
    }

    public String chinese() {
        return chinese;
    }

    public boolean assignable() {
        return this != INCOMPATIBLE;
    }
}
