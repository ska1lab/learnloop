package cn.learnloop.system.ai.qa.domain.bo;

import lombok.Data;

@Data
public class CourseQaQualityQueryBO {

    /**
     * LAST_7_DAYS / LAST_30_DAYS / SEMESTER / CUSTOM
     */
    private String preset;

    /**
     * 北京时间自然日 yyyy-MM-dd（仅 CUSTOM 必填）
     */
    private String fromDate;

    /**
     * 北京时间自然日 yyyy-MM-dd（仅 CUSTOM 必填）
     */
    private String toDate;
}
