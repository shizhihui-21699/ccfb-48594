package com.bloodcenter.dispatch.model;

/**
 * 血液成分种类。
 *
 * <p>不同成分的保存期、相容规则和 Rh 考量不同：</p>
 * <ul>
 *   <li>{@link #RBC} 悬浮红细胞：常规保存期约 35 天；按红细胞方向做 ABO 相容，考虑 RhD。</li>
 *   <li>{@link #PLASMA} 冰冻血浆：冻存约 1 年；按血浆方向做 ABO 相容（与红细胞相反），
 *       血浆不含大量红细胞，RhD 不参与相容判定。</li>
 *   <li>{@link #PLATELET} 单采血小板：只能保存 5 天（22℃ 振荡）；本系统按细胞成分采用
 *       红细胞方向的 ABO 规则并考虑 RhD，同型优先、相容替代。
 *       <b>简化假设</b>：临床实际还需考虑血小板制品中残留血浆的抗体与容量，本模型不展开。</li>
 * </ul>
 */
public enum ComponentType {
    RBC("悬浮红细胞", 35, true),
    PLASMA("冰冻血浆", 365, false),
    PLATELET("单采血小板", 5, true);

    private final String chineseName;
    /** 未辐照条件下的默认保存天数（自采血日起）。 */
    private final int defaultShelfDays;
    /** 是否按细胞成分处理 RhD 相容（红细胞、血小板）。 */
    private final boolean cellularRh;

    ComponentType(String chineseName, int defaultShelfDays, boolean cellularRh) {
        this.chineseName = chineseName;
        this.defaultShelfDays = defaultShelfDays;
        this.cellularRh = cellularRh;
    }

    public String chineseName() {
        return chineseName;
    }

    public int defaultShelfDays() {
        return defaultShelfDays;
    }

    public boolean cellularRh() {
        return cellularRh;
    }
}
