package cn.learnloop.system.course.mapper;

import cn.learnloop.system.course.domain.entity.CourseInvitation;
import cn.learnloop.system.course.domain.invitation.InvitationLookupRow;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;

/**
 * 课程邀请码表 {@code course_invitation} 及凭码入课 Mapper。
 */
@Mapper
public interface CourseInvitationMapper {

    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    CourseInvitation selectByCourseId(@Param("courseId") Long courseId);

    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    CourseInvitation selectByCourseIdForUpdate(@Param("courseId") Long courseId);

    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    InvitationLookupRow selectOpenByVerifier(@Param("codeVerifier") String codeVerifier);

    int insertOpenInvitation(@Param("courseId") Long courseId,
                             @Param("codeVerifier") String codeVerifier,
                             @Param("codeHint") String codeHint,
                             @Param("expiresAt") LocalDateTime expiresAt,
                             @Param("issuedBy") Long issuedBy,
                             @Param("issuedAt") LocalDateTime issuedAt);

    int updateOpenInvitation(@Param("courseId") Long courseId,
                             @Param("expectedVersion") Integer expectedVersion,
                             @Param("codeVerifier") String codeVerifier,
                             @Param("codeHint") String codeHint,
                             @Param("expiresAt") LocalDateTime expiresAt,
                             @Param("issuedBy") Long issuedBy,
                             @Param("issuedAt") LocalDateTime issuedAt);

    int closeInvitation(@Param("courseId") Long courseId,
                        @Param("expectedVersion") Integer expectedVersion,
                        @Param("updatedAt") LocalDateTime updatedAt);

    int insertStudentMemberFromInvitation(@Param("courseId") Long courseId,
                                          @Param("userId") Long userId,
                                          @Param("joinedAt") LocalDateTime joinedAt);

    /**
     * 仅允许主动退课（LEFT）的学生凭邀请码重入，严禁恢复被教师移除（REMOVED）的学生。
     */
    int rejoinLeftStudentMemberFromInvitation(@Param("courseId") Long courseId,
                                              @Param("userId") Long userId,
                                              @Param("joinedAt") LocalDateTime joinedAt);
}
