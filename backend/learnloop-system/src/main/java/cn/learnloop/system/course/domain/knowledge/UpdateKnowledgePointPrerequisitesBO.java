package cn.learnloop.system.course.domain.knowledge;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.AccessLevel;
import lombok.Data;
import lombok.Getter;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 设置前置知识点完整集合请求体（PUT /api/web/courses/{courseId}/knowledge-points/{pointId}/prerequisites）。
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = false)
public class UpdateKnowledgePointPrerequisitesBO {

    @NotNull(message = "version 不能为空")
    @Min(value = 1, message = "version 必须为正整数")
    private Integer version;

    /** 完整前置知识点 ID 列表，空列表清空前置关系 */
    @NotNull(message = "pointIds 不能为空")
    @jakarta.validation.constraints.Size(max = 200, message = "前置知识点数量不能超过 200 个")
    private List<String> pointIds;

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
