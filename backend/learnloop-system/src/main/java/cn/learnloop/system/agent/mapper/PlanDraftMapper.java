package cn.learnloop.system.agent.mapper;

import cn.learnloop.system.agent.plan.PlanDraft;
import cn.learnloop.system.agent.plan.PlanRequest;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface PlanDraftMapper {
    String COLS = "id, course_id, created_by, member_role, member_joined_at, scene, run_id, plan_id, plan_version, "
            + "plan_payload::text AS plan_payload, final_plan_payload::text AS final_plan_payload, plan_reason, "
            + "plan_basis::text AS plan_basis, plan_diff::text AS plan_diff, applied_plan_id, status, modified, "
            + "expires_at, decided_at, invalidated_reason, create_time";
    String OWN = " course_id=#{r.courseId} AND created_by=#{r.actor.userId} AND plan_payload IS NOT NULL ";

    @Select("SELECT " + COLS + " FROM agent_draft WHERE " + OWN + " AND id=#{id} FOR UPDATE")
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    PlanDraft findForUpdate(@Param("r") PlanRequest r, @Param("id") Long id);

    @Select("SELECT " + COLS + " FROM agent_draft WHERE " + OWN + " AND id=#{id}")
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    PlanDraft find(@Param("r") PlanRequest r, @Param("id") Long id);

    @Select("SELECT " + COLS + " FROM agent_draft WHERE " + OWN + " AND status='PENDING' FOR UPDATE")
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    List<PlanDraft> selectPendingForUpdate(@Param("r") PlanRequest r);

    @Select("SELECT " + COLS + " FROM agent_draft WHERE " + OWN + " AND status='PENDING' ORDER BY id DESC LIMIT 1")
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    PlanDraft selectPending(@Param("r") PlanRequest r);

    @Select(value = """
            INSERT INTO agent_draft(course_id, created_by, member_role, member_joined_at, scene, run_id,
                                    plan_id, plan_version, plan_payload, plan_reason, plan_basis, plan_diff,
                                    modified, status, expires_at, version, create_time, update_time)
            VALUES (#{r.courseId}, #{r.actor.userId}, 'STUDENT', #{joined}, #{draft.scene}, #{draft.runId},
                    #{draft.planId}, #{draft.planVersion}, CAST(#{draft.planPayload} AS jsonb), #{draft.planReason},
                    CAST(#{draft.planBasis} AS jsonb), CAST(#{draft.planDiff} AS jsonb),
                    FALSE, 'PENDING', #{draft.expiresAt}, 1, #{now}, #{now})
            RETURNING id
            """, affectData = true)
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    Long insert(@Param("r") PlanRequest r, @Param("joined") LocalDateTime joined,
                @Param("draft") PlanDraft draft, @Param("now") LocalDateTime now);

    @Update("""
            UPDATE agent_draft SET status='ACCEPTED', final_plan_payload=CAST(#{payload} AS jsonb),
                   plan_diff=CAST(#{diff} AS jsonb),
                   modified=#{modified}, applied_plan_id=#{planId}, decided_by=#{r.actor.userId},
                   decided_at=#{now}, update_time=#{now}, version=version+1
            WHERE id=#{id} AND """ + OWN + " AND status='PENDING'")
    int accept(@Param("r") PlanRequest r, @Param("id") Long id, @Param("payload") String payload,
               @Param("diff") String diff, @Param("modified") boolean modified,
               @Param("planId") Long planId, @Param("now") LocalDateTime now);

    @Update("""
            UPDATE agent_draft SET status='REJECTED', final_plan_payload=CAST(#{payload} AS jsonb),
                   modified=FALSE, decided_by=#{r.actor.userId}, decided_at=#{now}, update_time=#{now},
                   version=version+1
            WHERE id=#{id} AND """ + OWN + " AND status='PENDING'")
    int reject(@Param("r") PlanRequest r, @Param("id") Long id, @Param("payload") String payload,
               @Param("now") LocalDateTime now);

    @Update("""
            UPDATE agent_draft SET status='INVALIDATED', invalidated_reason=#{reason},
                   decided_by=#{r.actor.userId}, decided_at=#{now}, update_time=#{now}, version=version+1
            WHERE id=#{id} AND """ + OWN + " AND status='PENDING'")
    int invalidate(@Param("r") PlanRequest r, @Param("id") Long id, @Param("reason") String reason,
                   @Param("now") LocalDateTime now);
}
