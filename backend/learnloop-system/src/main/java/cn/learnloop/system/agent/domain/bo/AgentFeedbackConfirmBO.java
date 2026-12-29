package cn.learnloop.system.agent.domain.bo;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * 教师编辑反馈并人工填写分数后确认发布请求体。
 */
@Getter
@Setter
@JsonIgnoreProperties(ignoreUnknown = false)
public class AgentFeedbackConfirmBO {

    @NotNull(message = "分数不能为空")
    @DecimalMin(value = "0", message = "分数须为 0 到 100 之间的整数")
    @DecimalMax(value = "100", message = "分数须为 0 到 100 之间的整数")
    private BigDecimal score;

    @NotBlank(message = "评价反馈不能为空")
    @Size(max = 5000, message = "评价反馈不能超过 5000 个字符")
    private String feedback;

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
