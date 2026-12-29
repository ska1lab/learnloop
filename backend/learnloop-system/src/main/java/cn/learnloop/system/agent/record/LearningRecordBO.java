package cn.learnloop.system.agent.record;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import jakarta.validation.constraints.*;

public record LearningRecordBO(@NotNull @Pattern(regexp = "NOTE|MISTAKE") String type,
                               @NotBlank @Size(max = 120) String title,
                               @NotBlank @Size(max = 5000) String body,
                               @Size(max = 5000) String wrongAnswer, @Size(max = 5000) String analysis,
                               @Positive Long pointId, @Positive Integer version) {
    @JsonAnySetter
    public void unknown(String key, Object value) { throw new IllegalArgumentException("未知字段"); }

    @AssertTrue(message = "笔记只填写正文，错题须填写错误作答")
    public boolean isValidContent() {
        return "NOTE".equals(type) ? wrongAnswer == null && analysis == null
                : wrongAnswer != null && !wrongAnswer.isBlank();
    }
}
