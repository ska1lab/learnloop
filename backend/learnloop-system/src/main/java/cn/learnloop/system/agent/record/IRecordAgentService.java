package cn.learnloop.system.agent.record;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import jakarta.validation.constraints.*;

public interface IRecordAgentService {
    record GenerateBO(@NotNull @AssertTrue Boolean authorized, @NotNull @Positive Integer version) {
        @JsonAnySetter public void unknown(String key, Object value) { throw new IllegalArgumentException(); }
    }
    record ConfirmBO(@NotBlank @Size(max = 5000) String text, @NotNull @Positive Integer version) {
        @JsonAnySetter public void unknown(String key, Object value) { throw new IllegalArgumentException(); }
    }
    record DraftVO(String id, String text, java.util.List<RecordCitationVO> citations) {}
    DraftVO generate(RecordRequest request, Long id, GenerateBO body);
    String confirm(RecordRequest request, Long id, ConfirmBO body);
    String reject(RecordRequest request, Long id);
}
