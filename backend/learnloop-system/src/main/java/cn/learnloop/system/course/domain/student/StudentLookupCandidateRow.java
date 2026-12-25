package cn.learnloop.system.course.domain.student;

import lombok.Data;

/**
 * 学生精确匹配与导入校验候选用户行（内部使用，不直接暴露给接口）。
 */
@Data
public class StudentLookupCandidateRow {

    private Long userId;

    private String username;

    private String realName;

    private String userType;

    private String status;

    private Boolean deleted;

    private String college;

    private String major;

    private String grade;

    private String className;
}
