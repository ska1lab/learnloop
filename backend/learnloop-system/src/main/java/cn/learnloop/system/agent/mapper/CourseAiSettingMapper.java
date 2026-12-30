package cn.learnloop.system.agent.mapper;

import cn.learnloop.system.agent.domain.entity.CourseAiSetting;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;

/**
 * 课程 AI 总开关 Mapper。
 */
@Mapper
public interface CourseAiSettingMapper {

    @Select("""
            SELECT course_id, agent_enabled, updated_by, updated_at, version
            FROM course_ai_setting
            WHERE course_id = #{courseId}
            """)
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    CourseAiSetting selectByCourseId(@Param("courseId") Long courseId);

    @Update("""
            INSERT INTO course_ai_setting(course_id, agent_enabled, updated_by, updated_at, version)
            VALUES (#{courseId}, #{enabled}, #{updatedBy}, #{now}, 1)
            ON CONFLICT (course_id) DO NOTHING
            """)
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    int insertIfAbsent(@Param("courseId") Long courseId, @Param("enabled") boolean enabled,
                       @Param("updatedBy") Long updatedBy, @Param("now") LocalDateTime now);

    @Update("""
            UPDATE course_ai_setting
            SET agent_enabled = #{enabled}, updated_by = #{updatedBy},
                updated_at = #{now}, version = version + 1
            WHERE course_id = #{courseId} AND version = #{expectedVersion}
            """)
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    int update(@Param("courseId") Long courseId, @Param("enabled") boolean enabled,
               @Param("updatedBy") Long updatedBy, @Param("now") LocalDateTime now,
               @Param("expectedVersion") int expectedVersion);
}
