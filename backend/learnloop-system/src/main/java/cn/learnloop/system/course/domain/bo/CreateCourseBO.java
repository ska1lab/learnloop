package cn.learnloop.system.course.domain.bo;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.Data;

import java.time.LocalDate;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * 创建课程请求体（POST /api/web/courses）。
 * <p>严格拒绝白名单外字段（如 courseNo、status、ownerUserId、id、deleted）。
 * Jackson 3 默认关闭 {@code FAIL_ON_UNKNOWN_PROPERTIES}，因此同时使用 {@link JsonAnySetter} 显式捕获未知字段。</p>
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = false)
public class CreateCourseBO {

    private String name;

    private String className;

    private Integer academicYear;

    /** FIRST / SECOND / SHORT */
    private String term;

    private String description;

    private String objective;

    private String coverKey;

    private LocalDate startDate;

    private LocalDate endDate;

    @JsonIgnore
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
