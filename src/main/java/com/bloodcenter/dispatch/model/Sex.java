package com.bloodcenter.dispatch.model;

/** 性别。用于识别 Rh 阴性育龄女性这一重点保护人群。 */
public enum Sex {
    MALE("男"),
    FEMALE("女");

    private final String chinese;

    Sex(String chinese) {
        this.chinese = chinese;
    }

    public String chinese() {
        return chinese;
    }
}
