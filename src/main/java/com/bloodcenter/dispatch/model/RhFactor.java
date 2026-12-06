package com.bloodcenter.dispatch.model;

/**
 * RhD 血型（阴阳）。汉族人群中 Rh 阴性约占 0.3%，属稀有血型（“熊猫血”）。
 */
public enum RhFactor {
    POS("+", "Rh阳性"),
    NEG("-", "Rh阴性");

    private final String symbol;
    private final String chinese;

    RhFactor(String symbol, String chinese) {
        this.symbol = symbol;
        this.chinese = chinese;
    }

    /** 显示用符号，如 {@code "-"}。 */
    public String symbol() {
        return symbol;
    }

    public String chinese() {
        return chinese;
    }

    /** 解析 {@code "+"} / {@code "-"}（也接受 “阳/阴” 或 POS/NEG）。 */
    public static RhFactor parse(String s) {
        if (s == null) {
            throw new IllegalArgumentException("RhFactor 为空");
        }
        return switch (s.trim()) {
            case "+", "阳", "阳性", "POS", "Pos", "pos" -> POS;
            case "-", "阴", "阴性", "NEG", "Neg", "neg" -> NEG;
            default -> throw new IllegalArgumentException("无法解析 Rh 因子: " + s);
        };
    }
}
