package cn.learnloop.system.course.mapper;

import cn.learnloop.system.course.domain.entity.CourseMemberEvent;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;

/**
 * 课程成员变更事件表 Mapper。
 */
@Mapper
public interface CourseMemberEventMapper extends BaseMapper<CourseMemberEvent> {

    @Insert("""
            INSERT INTO course_member_event (
                course_id, user_id, actor_user_id, operation_id,
                event_type, before_status, after_status, source, reason, occurred_at
            ) VALUES (
                #{courseId}, #{userId}, #{actorUserId}, #{operationId},
                #{eventType}, #{beforeStatus}, #{afterStatus}, #{source}, #{reason}, #{occurredAt}
            )
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insertEvent(CourseMemberEvent event);
}
