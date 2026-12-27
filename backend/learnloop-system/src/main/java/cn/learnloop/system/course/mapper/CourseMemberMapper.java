package cn.learnloop.system.course.mapper;

import cn.learnloop.system.course.domain.entity.CourseMember;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 课程成员表 Mapper。
 */
@Mapper
public interface CourseMemberMapper extends BaseMapper<CourseMember> {

    @Insert("""
            INSERT INTO course_member (course_id, user_id, member_role, member_status, joined_at, ended_at, join_source)
            VALUES (#{courseId}, #{userId}, #{memberRole}, #{memberStatus}, #{joinedAt}, #{endedAt}, #{joinSource})
            """)
    int insertMember(CourseMember member);

    @Select("""
            SELECT course_id, user_id, member_role, member_status, joined_at, ended_at, join_source
            FROM course_member
            WHERE course_id = #{courseId} AND user_id = #{userId}
            """)
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    CourseMember selectMember(@Param("courseId") Long courseId, @Param("userId") Long userId);

    @Select("""
            SELECT course_id, user_id, member_role, member_status, joined_at, ended_at, join_source
            FROM course_member
            WHERE course_id = #{courseId} AND user_id = #{userId}
            FOR UPDATE
            """)
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    CourseMember selectMemberForUpdate(@Param("courseId") Long courseId, @Param("userId") Long userId);

    @Select("""
            SELECT course_id, user_id, member_role, member_status, joined_at, ended_at, join_source
            FROM course_member
            WHERE course_id = #{courseId} AND member_role = 'STUDENT'
            ORDER BY user_id ASC
            """)
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    List<CourseMember> selectStudentsByCourseId(@Param("courseId") Long courseId);

    @Select("""
            SELECT COUNT(*)
            FROM course_member
            WHERE course_id = #{courseId} AND user_id <> #{ownerUserId}
            """)
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    long countOtherMembers(@Param("courseId") Long courseId, @Param("ownerUserId") Long ownerUserId);
}
