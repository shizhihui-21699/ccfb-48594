package com.bloodcenter.dispatch.model;

import java.time.LocalDate;
import java.util.Objects;

/**
 * 医院提交的一条用血申请（一张申请单中的一种成分、一个患者）。
 *
 * @param requestId          申请单号（院内唯一）
 * @param hospital           医院名称
 * @param department         科室
 * @param component          申请成分
 * @param quantityUnits      申请数量（单位：袋；1 袋 = 1 单位）
 * @param patient            患者画像（血型、性别、年龄、妊娠）
 * @param emergency          是否急诊/抢救（最高优先级之一）
 * @param irradiatedRequired 是否要求辐照血（如造血干细胞移植、免疫缺陷、新生儿等 TA-GVHD 高风险患者）
 * @param submittedOn        提交日期
 * @param requiredBy         要求到位日期（通常为当日手术/抢救时间口径的日期）
 * @param clinicalNote       临床说明（仅用于报告展示与优先级解释，不参与硬规则）
 */
public record BloodRequest(
        String requestId,
        String hospital,
        String department,
        ComponentType component,
        int quantityUnits,
        PatientProfile patient,
        boolean emergency,
        boolean irradiatedRequired,
        LocalDate submittedOn,
        LocalDate requiredBy,
        String clinicalNote
) {

    public BloodRequest {
        Objects.requireNonNull(requestId, "requestId");
        Objects.requireNonNull(hospital, "hospital");
        Objects.requireNonNull(department, "department");
        Objects.requireNonNull(component, "component");
        Objects.requireNonNull(patient, "patient");
        Objects.requireNonNull(submittedOn, "submittedOn");
        Objects.requireNonNull(requiredBy, "requiredBy");
        if (quantityUnits <= 0) {
            throw new IllegalArgumentException("申请数量必须为正: " + requestId);
        }
    }

    /** 便捷构造：临床说明可省略。 */
    public static BloodRequest of(String requestId, String hospital, String department,
                                  ComponentType component, int quantityUnits,
                                  PatientProfile patient, boolean emergency,
                                  boolean irradiatedRequired, LocalDate day,
                                  String clinicalNote) {
        return new BloodRequest(requestId, hospital, department, component, quantityUnits,
                patient, emergency, irradiatedRequired, day, day, clinicalNote);
    }
}
