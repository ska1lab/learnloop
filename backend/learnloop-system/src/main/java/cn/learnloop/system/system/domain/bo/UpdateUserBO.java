package cn.learnloop.system.system.domain.bo;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonSetter;
import lombok.Getter;

import java.util.LinkedHashSet;
import java.util.Set;

/**
 * 管理员局部更新用户资料与登录名入参（PATCH /api/web/system/users/{id}）。
 * <p>严格白名单与 PATCH 存在性语义：通过 {@code *Present} 区分“省略字段（保持原值）”与
 * “显式 null（仅允许清空可选字段）”；任何受限或未知字段（如 {@code userType}、{@code password}、
 * {@code roles}、{@code status}、{@code avatarUrl}）均会被捕获并拒绝。</p>
 */
@Getter
public class UpdateUserBO {

    private String username;
    private boolean usernamePresent;

    private String realName;
    private boolean realNamePresent;

    private String college;
    private boolean collegePresent;

    private String mobile;
    private boolean mobilePresent;

    private String email;
    private boolean emailPresent;

    private String remark;
    private boolean remarkPresent;

    private StudentProfilePatch studentProfile;
    private boolean studentProfilePresent;

    private TeacherProfilePatch teacherProfile;
    private boolean teacherProfilePresent;

    @JsonIgnore
    private final Set<String> unknownFields = new LinkedHashSet<>();

    @JsonSetter("username")
    public void setUsername(String username) {
        this.username = username;
        this.usernamePresent = true;
    }

    @JsonSetter("realName")
    public void setRealName(String realName) {
        this.realName = realName;
        this.realNamePresent = true;
    }

    @JsonSetter("college")
    public void setCollege(String college) {
        this.college = college;
        this.collegePresent = true;
    }

    @JsonSetter("mobile")
    public void setMobile(String mobile) {
        this.mobile = mobile;
        this.mobilePresent = true;
    }

    @JsonSetter("email")
    public void setEmail(String email) {
        this.email = email;
        this.emailPresent = true;
    }

    @JsonSetter("remark")
    public void setRemark(String remark) {
        this.remark = remark;
        this.remarkPresent = true;
    }

    @JsonSetter("studentProfile")
    public void setStudentProfile(StudentProfilePatch studentProfile) {
        this.studentProfile = studentProfile;
        this.studentProfilePresent = true;
    }

    @JsonSetter("teacherProfile")
    public void setTeacherProfile(TeacherProfilePatch teacherProfile) {
        this.teacherProfile = teacherProfile;
        this.teacherProfilePresent = true;
    }

    @JsonAnySetter
    public void captureUnknownField(String name, Object value) {
        if (name != null) {
            this.unknownFields.add(name);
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

    public boolean hasAnyPresentField() {
        return usernamePresent
                || realNamePresent
                || collegePresent
                || mobilePresent
                || emailPresent
                || remarkPresent
                || studentProfilePresent
                || teacherProfilePresent;
    }

    @Getter
    public static class StudentProfilePatch {

        private String major;
        private boolean majorPresent;

        private String grade;
        private boolean gradePresent;

        private String className;
        private boolean classNamePresent;

        @JsonIgnore
        private final Set<String> unknownFields = new LinkedHashSet<>();

        @JsonSetter("major")
        public void setMajor(String major) {
            this.major = major;
            this.majorPresent = true;
        }

        @JsonSetter("grade")
        public void setGrade(String grade) {
            this.grade = grade;
            this.gradePresent = true;
        }

        @JsonSetter("className")
        public void setClassName(String className) {
            this.className = className;
            this.classNamePresent = true;
        }

        @JsonAnySetter
        public void captureUnknownField(String name, Object value) {
            if (name != null) {
                this.unknownFields.add(name);
            }
        }
    }

    @Getter
    public static class TeacherProfilePatch {

        private String professionalTitle;
        private boolean professionalTitlePresent;

        @JsonIgnore
        private final Set<String> unknownFields = new LinkedHashSet<>();

        @JsonSetter("professionalTitle")
        public void setProfessionalTitle(String professionalTitle) {
            this.professionalTitle = professionalTitle;
            this.professionalTitlePresent = true;
        }

        @JsonAnySetter
        public void captureUnknownField(String name, Object value) {
            if (name != null) {
                this.unknownFields.add(name);
            }
        }
    }
}
