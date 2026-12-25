package cn.learnloop.system.system.service.user;

import cn.learnloop.system.infra.service.AvatarReference;
import cn.learnloop.system.system.domain.enums.UserType;
import cn.learnloop.system.system.domain.vo.StudentProfileVO;
import cn.learnloop.system.system.domain.vo.TeacherProfileVO;
import cn.learnloop.system.system.domain.vo.UserDetailVO;
import cn.learnloop.system.system.domain.vo.UserProfileVO;
import cn.learnloop.system.system.domain.vo.UserQueryRow;
import cn.learnloop.system.system.domain.vo.UserSummaryVO;
import cn.learnloop.system.system.service.UtcTimeUtils;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 用户与身份扩展资料 VO 组装器（供管理查询与后续个人中心复用）。
 */
@Component
public class UserProfileAssembler {

    public UserSummaryVO toSummaryVO(UserQueryRow row, List<String> roles) {
        return UserSummaryVO.builder()
                .id(String.valueOf(row.getId()))
                .username(row.getUsername())
                .realName(row.getRealName())
                .userType(row.getUserType())
                .avatarUrl(AvatarReference.managed(row.getId(), row.getAvatarUrl()))
                .college(row.getCollege())
                .status(row.getStatus())
                .roles(roles == null ? List.of() : List.copyOf(roles))
                .studentProfile(toStudentProfile(row))
                .teacherProfile(toTeacherProfile(row))
                .lastLoginAt(UtcTimeUtils.formatUtc(row.getLastLoginAt()))
                .createTime(UtcTimeUtils.formatUtc(row.getCreateTime()))
                .build();
    }

    public UserDetailVO toDetailVO(UserQueryRow row, List<String> roles) {
        return UserDetailVO.builder()
                .id(String.valueOf(row.getId()))
                .username(row.getUsername())
                .realName(row.getRealName())
                .userType(row.getUserType())
                .avatarUrl(AvatarReference.managed(row.getId(), row.getAvatarUrl()))
                .mobile(row.getMobile())
                .email(row.getEmail())
                .college(row.getCollege())
                .status(row.getStatus())
                .roles(roles == null ? List.of() : List.copyOf(roles))
                .studentProfile(toStudentProfile(row))
                .teacherProfile(toTeacherProfile(row))
                .mustChangePassword(row.getMustChangePassword())
                .passwordChangedAt(UtcTimeUtils.formatUtc(row.getPasswordChangedAt()))
                .lastLoginAt(UtcTimeUtils.formatUtc(row.getLastLoginAt()))
                .createTime(UtcTimeUtils.formatUtc(row.getCreateTime()))
                .updateTime(UtcTimeUtils.formatUtc(row.getUpdateTime()))
                .remark(row.getRemark())
                .build();
    }

    public UserProfileVO toUserProfileVO(UserQueryRow row, List<String> roles) {
        return UserProfileVO.builder()
                .id(String.valueOf(row.getId()))
                .username(row.getUsername())
                .realName(row.getRealName())
                .userType(row.getUserType())
                .avatarUrl(AvatarReference.personal(row.getUserType(), row.getAvatarUrl()))
                .mobile(row.getMobile())
                .email(row.getEmail())
                .college(row.getCollege())
                .roles(roles == null ? List.of() : List.copyOf(roles))
                .studentProfile(toStudentProfile(row))
                .teacherProfile(toTeacherProfile(row))
                .lastLoginAt(UtcTimeUtils.formatUtc(row.getLastLoginAt()))
                .passwordChangedAt(UtcTimeUtils.formatUtc(row.getPasswordChangedAt()))
                .createTime(UtcTimeUtils.formatUtc(row.getCreateTime()))
                .build();
    }

    public StudentProfileVO toStudentProfile(UserQueryRow row) {
        if (!UserType.STUDENT.getCode().equals(row.getUserType()) || row.getStudentProfileUserId() == null) {
            return null;
        }
        return StudentProfileVO.builder()
                .major(row.getStudentMajor())
                .grade(row.getStudentGrade())
                .className(row.getStudentClassName())
                .build();
    }

    public TeacherProfileVO toTeacherProfile(UserQueryRow row) {
        if (!UserType.TEACHER.getCode().equals(row.getUserType()) || row.getTeacherProfileUserId() == null) {
            return null;
        }
        return TeacherProfileVO.builder()
                .professionalTitle(row.getTeacherProfessionalTitle())
                .build();
    }
}
