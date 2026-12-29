package cn.learnloop.system.agent.mapper;

import cn.learnloop.system.agent.domain.entity.CourseAiSetting;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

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
}
