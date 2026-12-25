package cn.learnloop.system.course.mapper;

import cn.learnloop.system.course.domain.entity.Course;
import cn.learnloop.system.course.domain.entity.CourseMember;
import cn.learnloop.system.course.domain.team.vo.TeacherAccountLookupRow;
import cn.learnloop.system.course.domain.team.vo.TeacherMemberEventRow;
import cn.learnloop.system.course.domain.team.vo.TeacherMemberRow;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 教师团队管理与负责人正常转让专属 Mapper（#72）。
 * <p>锁后读取方法均显式设置 {@code flushCache = true}，避免 MyBatis SESSION 一级缓存返回加锁前旧状态。</p>
 */
@Mapper
public interface CourseTeacherTeamMapper {

    long countTeacherMembers(@Param("courseId") Long courseId,
                             @Param("memberStatus") String memberStatus,
                             @Param("keywordPattern") String keywordPattern);

    List<TeacherMemberRow> selectTeacherMemberPage(@Param("courseId") Long courseId,
                                                   @Param("memberStatus") String memberStatus,
                                                   @Param("keywordPattern") String keywordPattern,
                                                   @Param("offset") long offset,
                                                   @Param("limit") int limit);

    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    TeacherMemberRow selectTeacherMemberDetail(@Param("courseId") Long courseId,
                                               @Param("userId") Long userId);

    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    TeacherAccountLookupRow selectAccountByExactUsername(@Param("username") String username);

    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    Course selectActiveCourseByIdForUpdate(@Param("courseId") Long courseId);

    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    CourseMember selectMemberForUpdate(@Param("courseId") Long courseId,
                                       @Param("userId") Long userId);

    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    String selectDuplicateOfferingStatus(@Param("ownerUserId") Long ownerUserId,
                                         @Param("academicYear") Integer academicYear,
                                         @Param("term") String term,
                                         @Param("name") String name,
                                         @Param("className") String className,
                                         @Param("excludeCourseId") Long excludeCourseId);

    int reactivateTeacherMember(@Param("courseId") Long courseId,
                                @Param("userId") Long userId,
                                @Param("joinedAt") LocalDateTime joinedAt,
                                @Param("joinSource") String joinSource);

    int endTeacherMember(@Param("courseId") Long courseId,
                         @Param("userId") Long userId,
                         @Param("newStatus") String newStatus,
                         @Param("endedAt") LocalDateTime endedAt);

    int updateCourseOwnerForTransfer(@Param("courseId") Long courseId,
                                     @Param("expectedOwnerUserId") Long expectedOwnerUserId,
                                     @Param("expectedVersion") Integer expectedVersion,
                                     @Param("newOwnerUserId") Long newOwnerUserId,
                                     @Param("lifecycleHistory") String lifecycleHistory,
                                     @Param("updater") String updater,
                                     @Param("updatedAt") LocalDateTime updatedAt);

    long countCourseMemberEvents(@Param("courseId") Long courseId,
                                 @Param("memberRole") String memberRole,
                                 @Param("eventType") String eventType);

    List<TeacherMemberEventRow> selectCourseMemberEventPage(@Param("courseId") Long courseId,
                                                            @Param("memberRole") String memberRole,
                                                            @Param("eventType") String eventType,
                                                            @Param("offset") long offset,
                                                            @Param("limit") int limit);
}
