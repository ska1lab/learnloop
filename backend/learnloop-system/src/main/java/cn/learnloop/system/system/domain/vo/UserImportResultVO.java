package cn.learnloop.system.system.domain.vo;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;

public record UserImportResultVO(boolean imported, int total, int successCount, List<RowError> errors,
                                 @JsonInclude(JsonInclude.Include.NON_NULL) List<Credential> credentials) {
    public record RowError(int row, String field, String message) {
    }

    public record Credential(int row, String username, String realName, String userType, String temporaryPassword) {
        @Override
        public String toString() {
            return "Credential[PROTECTED]";
        }
    }
}
