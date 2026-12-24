package cn.learnloop.system.system.domain.bo;

import lombok.Builder;
import lombok.Value;

/**
 * 内部规范化与转义后的用户分页筛选条件（专供 Mapper XML 使用）。
 */
@Value
@Builder
public class UserPageFilter {

    String keywordPattern;
    String userType;
    String status;
    String roleCode;
    String collegePattern;
    String majorPattern;
    String grade;
    String classNamePattern;
    String professionalTitlePattern;
}
