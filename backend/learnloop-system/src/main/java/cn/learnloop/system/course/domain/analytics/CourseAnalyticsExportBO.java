package cn.learnloop.system.course.domain.analytics;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.Setter;

import java.util.LinkedHashSet;
import java.util.Set;

/**
 * 教师确认后的课程学情导出请求体（POST /api/web/courses/{courseId}/analytics/export）。
 * <p>严格仅允许 {@code snapshotId}（正整数字符串或 null）与 {@code confirmed=true}；
 * 未知字段、缺失或非布尔确认均由服务层拒绝并返回 400。</p>
 */
@Getter
@Setter
@JsonIgnoreProperties(ignoreUnknown = false)
public class CourseAnalyticsExportBO {

    /** 保留原始 JSON 类型，便于拒绝数字、布尔、对象等非字符串值。 */
    private Object snapshotId;

    /** 保留原始 JSON 类型，便于拒绝字符串 "true"、数字等非布尔确认。 */
    private Object confirmed;

    @Getter(AccessLevel.NONE)
    @Setter(AccessLevel.NONE)
    private final Set<String> unknownFields = new LinkedHashSet<>();

    @JsonAnySetter
    public void captureUnknownField(String name, Object value) {
        if (name != null) {
            this.unknownFields.add(name);
        }
    }

    public boolean hasUnknownFields() {
        return !unknownFields.isEmpty();
    }
}
