package cn.learnloop.system.course.domain.knowledge;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.AccessLevel;
import lombok.Data;
import lombok.Getter;

import java.util.LinkedHashSet;
import java.util.Set;

/**
 * 移动或调整同级顺序请求体（PUT /api/web/courses/{courseId}/knowledge-points/{pointId}/position）。
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = false)
public class MoveKnowledgePointBO {

    @NotNull(message = "version 不能为空")
    @Min(value = 1, message = "version 必须为正整数")
    private Integer version;

    /** 目标父章节 ID（根层传 null） */
    private String targetParentId;

    /** 目标同级 0-based 位置索引 */
    @NotNull(message = "targetIndex 不能为空")
    @Min(value = 0, message = "targetIndex 不能为负数")
    private Integer targetIndex;

    @Getter(AccessLevel.NONE)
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
