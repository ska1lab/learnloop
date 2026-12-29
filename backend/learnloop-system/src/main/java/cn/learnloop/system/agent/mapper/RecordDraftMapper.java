package cn.learnloop.system.agent.mapper;

import cn.learnloop.system.agent.record.*;
import cn.learnloop.system.agent.domain.entity.AgentRun;
import org.apache.ibatis.annotations.*;
import java.time.LocalDateTime;

@Mapper
public interface RecordDraftMapper {
    String OWN = " course_id=#{r.courseId} AND created_by=#{r.actor.userId} AND record_id IS NOT NULL ";
    String READ = "SELECT id,record_id,record_version,point_version,member_joined_at,expires_at,status,original_text,final_text FROM agent_draft WHERE " + OWN;

    @Select(READ + " AND id=#{id} FOR UPDATE")
    RecordDraft find(@Param("r") RecordRequest r, @Param("id") Long id);

    @Select(READ + " AND record_id=#{id} AND status='PENDING' FOR UPDATE")
    RecordDraft pending(@Param("r") RecordRequest r, @Param("id") Long id);

    @Select(value = """
            INSERT INTO agent_draft(course_id,created_by,member_role,member_joined_at,scene,run_id,point_id,point_version,
                                    record_id,record_version,original_text,expires_at)
            VALUES (#{run.courseId},#{run.userId},'STUDENT',#{joined},#{run.scene},#{run.id},#{row.pointId},#{pointVersion},
                    #{row.id},#{row.version},#{text},#{expires}) RETURNING id
            """, affectData = true)
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    Long insert(@Param("run") AgentRun run, @Param("row") LearningRecord row, @Param("joined") LocalDateTime joined,
                @Param("pointVersion") Integer pointVersion, @Param("text") String text, @Param("expires") LocalDateTime expires);

    @Update("""
            UPDATE agent_draft SET status=#{status},final_text=#{text},modified=coalesce(original_text <> #{text},false),
              decided_by=created_by,decided_at=#{now},invalidated_reason=#{reason},update_time=#{now},version=version+1 WHERE
            """ + OWN + " AND id=#{id} AND status='PENDING'")
    int decide(@Param("r") RecordRequest r, @Param("id") Long id, @Param("status") String status,
               @Param("text") String text, @Param("reason") String reason, @Param("now") LocalDateTime now);

    @Update("""
            UPDATE learning_record SET accepted_draft_id=#{draft.id},version=version+1,update_time=#{now},updater=CAST(#{r.actor.userId} AS text) WHERE
            """ + LearningRecordMapper.OWN + " AND id=#{draft.recordId} AND version=#{draft.recordVersion}")
    int attach(@Param("r") RecordRequest r, @Param("draft") RecordDraft draft, @Param("now") LocalDateTime now);
}
