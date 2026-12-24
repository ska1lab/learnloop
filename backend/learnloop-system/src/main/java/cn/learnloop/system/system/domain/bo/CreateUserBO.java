package cn.learnloop.system.system.domain.bo;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.Getter;
import lombok.Setter;

import java.util.LinkedHashSet;
import java.util.Set;

/**
 * 管理员创建账号入参（POST /api/web/system/users）。
 * <p>严格白名单：拒绝 {@code password}、{@code status}、{@code roles}、{@code avatarUrl}、
 * {@code mustChangePassword} 等受限或未知字段。</p>
 */
@Getter
@Setter
public class CreateUserBO {

    private String username;
    private String realName;
    private String userType;
    private String college;
    private String mobile;
    private String email;
    private String remark;
    private StudentProfileInput studentProfile;
    private TeacherProfileInput teacherProfile;

    @JsonIgnore
    private final Set<String> unknownFields = new LinkedHashSet<>();

    @JsonAnySetter
    public void captureUnknownField(String name, Object value) {
        if (name != null) {
            unknownFields.add(name);
        }
    }

    public boolean hasUnknownFields() {
        if (!unknownFields.isEmpty()) {
            return true;
        }
        if (studentProfile != null && !studentProfile.getUnknownFields().isEmpty()) {
            return true;
        }
        return teacherProfile != null && !teacherProfile.getUnknownFields().isEmpty();
    }

    @Getter
    @Setter
    public static class StudentProfileInput {
        private String major;
        private String grade;
        private String className;

        @JsonIgnore
        private final Set<String> unknownFields = new LinkedHashSet<>();

        @JsonAnySetter
        public void captureUnknownField(String name, Object value) {
            if (name != null) {
                unknownFields.add(name);
            }
        }
    }

    @Getter
    @Setter
    public static class TeacherProfileInput {
        private String professionalTitle;

        @JsonIgnore
        private final Set<String> unknownFields = new LinkedHashSet<>();

        @JsonAnySetter
        public void captureUnknownField(String name, Object value) {
            if (name != null) {
                unknownFields.add(name);
            }
        }
    }
}
