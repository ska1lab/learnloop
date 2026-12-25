package cn.learnloop.system.course.domain.knowledge;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.AccessLevel;
import lombok.Data;
import lombok.Getter;

import java.util.LinkedHashSet;
import java.util.Set;

/**
 * 创建章节或知识点请求体（POST /api/web/courses/{courseId}/knowledge-points）。
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = false)
public class CreateKnowledgePointBO {

    /** CHAPTER / POINT */
    @NotBlank(message = "节点类型不能为空")
    private String nodeType;

    /** 父章节 ID（十进制字符串，根层为 null） */
    private String parentId;

    @NotBlank(message = "名称不能为空")
    @Size(max = 128, message = "名称不能超过 128 个字符")
    private String name;

    @Size(max = 2000, message = "说明不能超过 2000 个字符")
    private String description;

    @Size(max = 2000, message = "学习目标不能超过 2000 个字符")
    private String learningObjective;

    /** BASIC / INTERMEDIATE / CHALLENGE / null */
    private String difficulty;

    @Min(value = 1, message = "预计学习时长必须为正整数")
    @Max(value = 10080, message = "预计学习时长不能超过 10080 分钟")
    private Integer estimatedMinutes;

    private Boolean isKeyPoint;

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
