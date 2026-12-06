package com.bloodcenter.dispatch.model;

/**
 * ABO 血型。
 *
 * <p>本系统最关键的领域规则之一：红细胞与血浆的 ABO 相容方向正好相反。</p>
 * <ul>
 *   <li>红细胞是<b>细胞成分</b>：看供者红细胞上的 A/B 抗原，不能被受者血浆中的抗体攻击。
 *       O 型红细胞不含 A/B 抗原，是红细胞的万能供者（O → O/A/B/AB）。</li>
 *   <li>血浆是<b>抗体成分</b>：看供者血浆中的抗-A/抗-B，不能攻击受者红细胞上的 A/B 抗原。
 *       AB 型血浆不含抗体，是血浆的万能供者（AB → O/A/B/AB）。</li>
 * </ul>
 */
public enum AboGroup {
    O,
    A,
    B,
    AB;

    /**
     * 红细胞方向相容：本血型（供者）的红细胞能否输给 {@code recipient}（受者）。
     */
    public boolean rbcDonorCompatibleWith(AboGroup recipient) {
        return switch (this) {
            // O 型红细胞无 A/B 抗原，任何 ABO 受者都可接受
            case O -> true;
            // A 型红细胞带 A 抗原：受者不能含抗-A，即 A 或 AB
            case A -> recipient == A || recipient == AB;
            // B 型红细胞带 B 抗原：受者不能含抗-B，即 B 或 AB
            case B -> recipient == B || recipient == AB;
            // AB 型红细胞带 A+B 抗原：只有 AB 受者（血浆无抗-A/抗-B）可接受
            case AB -> recipient == AB;
        };
    }

    /**
     * 血浆方向相容：本血型（供者）的血浆能否输给 {@code recipient}（受者）。
     * 与 {@link #rbcDonorCompatibleWith(AboGroup)} 的方向恰好相反。
     */
    public boolean plasmaDonorCompatibleWith(AboGroup recipient) {
        return switch (this) {
            // AB 型血浆既无抗-A 也无抗-B，任何 ABO 受者都可接受（血浆万能供者）
            case AB -> true;
            // A 型血浆含抗-B：受者红细胞不能带 B 抗原，即 A 或 O
            case A -> recipient == A || recipient == O;
            // B 型血浆含抗-A：受者红细胞不能带 A 抗原，即 B 或 O
            case B -> recipient == B || recipient == O;
            // O 型血浆含抗-A 和抗-B：只能给红细胞不带 A/B 抗原的 O 型受者
            case O -> recipient == O;
        };
    }

    /** 中文名称，用于报告。 */
    public String chinese() {
        return switch (this) {
            case O -> "O型";
            case A -> "A型";
            case B -> "B型";
            case AB -> "AB型";
        };
    }
}
