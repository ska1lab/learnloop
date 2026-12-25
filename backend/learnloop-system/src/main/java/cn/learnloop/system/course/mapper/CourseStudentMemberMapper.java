package cn.learnloop.system.course.mapper;

import cn.learnloop.system.course.domain.entity.CourseMember;
import cn.learnloop.system.course.domain.student.CourseMemberEventQueryRow;
import cn.learnloop.system.course.domain.student.CourseStudentMemberQueryRow;
import cn.learnloop.system.course.domain.student.StudentLookupCandidateRow;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;

/**
 * 课程学生成员管理与全课程成员变更记录 Mapper（Issue #73 独占）。
 */
@Mapper
public interface CourseStudentMemberMapper {

    long countStudentMembers(@Param("courseId") Long courseId,
                             @Param("memberStatus") String memberStatus,
                             @Param("className") String className,
                             @Param("keywordPattern") String keywordPattern);

    List<CourseStudentMemberQueryRow> selectStudentMemberPage(@Param("courseId") Long courseId,
                                                              @Param("memberStatus") String memberStatus,
                                                              @Param("className") String className,
                                                              @Param("keywordPattern") String keywordPattern,
                                                              @Param("offset") long offset,
                                                              @Param("limit") int limit);

    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    CourseStudentMemberQueryRow selectStudentMemberDetailRow(@Param("courseId") Long courseId,
                                                             @Param("userId") Long userId);

    long countCourseMemberEvents(@Param("courseId") Long courseId,
                                 @Param("memberRole") String memberRole,
                                 @Param("eventType") String eventType);

    List<CourseMemberEventQueryRow> selectCourseMemberEventPage(@Param("courseId") Long courseId,
                                                                @Param("memberRole") String memberRole,
                                                                @Param("eventType") String eventType,
                                                                @Param("offset") long offset,
                                                                @Param("limit") int limit);

    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    StudentLookupCandidateRow selectStudentCandidateByNormalizedUsername(@Param("normalizedUsername") String normalizedUsername);

    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    List<StudentLookupCandidateRow> selectStudentCandidatesByNormalizedUsernames(
            @Param("normalizedUsernames") Collection<String> normalizedUsernames);

    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    StudentLookupCandidateRow selectStudentCandidateByIdForUpdate(@Param("userId") Long userId);

    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    List<CourseMember> selectMembersByCourseAndUserIdsForUpdate(@Param("courseId") Long courseId,
                                                                @Param("userIds") Collection<Long> userIds);

    int upsertStudentMemberActive(@Param("courseId") Long courseId,
                                  @Param("userId") Long userId,
                                  @Param("joinedAt") LocalDateTime joinedAt,
                                  @Param("joinSource") String joinSource);

    int updateStudentMemberStatus(@Param("courseId") Long courseId,
                                  @Param("userId") Long userId,
                                  @Param("expectedStatus") String expectedStatus,
                                  @Param("newStatus") String newStatus,
                                  @Param("endedAt") LocalDateTime endedAt);
}
