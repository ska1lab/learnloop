package cn.learnloop.system.course.domain.task;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.Setter;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 新建教学任务草稿请求体（POST /api/web/courses/{courseId}/tasks）。
 * 允许不完整内容；严格拒绝 status / courseId / createdBy / publishedBy / version 等白名单外字段。
 */
@Getter
@Setter
@JsonIgnoreProperties(ignoreUnknown = false)
public class CreateCourseTaskBO {

    private String title;

    private String taskType;

    private String instructions;

    private String learningObjective;

    private Integer estimatedMinutes;

    private String priority;

    private String requirement;

    /** SELF_MARK / SUBMISSION，省略默认 SELF_MARK */
    private String completionMode;

    /** UTC ISO-8601 分钟起点字符串（例如 2026-12-28T15:59:00Z） */
    private String dueAt;

    private List<String> pointIds;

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
