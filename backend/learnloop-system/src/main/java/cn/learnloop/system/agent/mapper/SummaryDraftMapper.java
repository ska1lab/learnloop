package cn.learnloop.system.agent.mapper;

import cn.learnloop.system.agent.summary.ClassSummaryDraft;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;

@Mapper
public interface SummaryDraftMapper {

    String COLS = "id, course_id, created_by, member_role, member_joined_at, scene, run_id, "
            + "original_summary, final_summary, summary_basis::text AS summary_basis, modified, status, "
            + "expires_at, decided_by, decided_at, invalidated_reason, version, create_time, update_time";

    @Select("SELECT " + COLS + " FROM agent_draft WHERE id=#{id}")
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    ClassSummaryDraft findAnyById(@Param("id") Long id);

    @Select("SELECT " + COLS + " FROM agent_draft WHERE id=#{id} AND course_id=#{courseId} "
            + "AND scene='CLASS_SUMMARY' AND summary_basis IS NOT NULL FOR UPDATE")
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    ClassSummaryDraft findForUpdate(@Param("courseId") Long courseId, @Param("id") Long id);

    @Select("SELECT " + COLS + " FROM agent_draft WHERE course_id=#{courseId} AND created_by=#{createdBy} "
            + "AND scene='CLASS_SUMMARY' AND summary_basis IS NOT NULL AND status='PENDING' "
            + "ORDER BY id DESC LIMIT 1")
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    ClassSummaryDraft selectOwnPending(@Param("courseId") Long courseId, @Param("createdBy") Long createdBy);

    @Select("SELECT " + COLS + " FROM agent_draft WHERE course_id=#{courseId} "
            + "AND scene='CLASS_SUMMARY' AND summary_basis IS NOT NULL AND status='ACCEPTED' "
            + "ORDER BY decided_at DESC, id DESC LIMIT 1")
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    ClassSummaryDraft selectLatestAccepted(@Param("courseId") Long courseId);

    @Select(value = """
            INSERT INTO agent_draft(course_id, created_by, member_role, member_joined_at, scene, run_id,
                                    original_summary, summary_basis, modified, status, expires_at,
                                    version, create_time, update_time)
            VALUES (#{courseId}, #{createdBy}, 'TEACHER', #{memberJoinedAt}, 'CLASS_SUMMARY', #{runId},
                    #{originalSummary}, CAST(#{summaryBasis} AS jsonb), FALSE, 'PENDING', #{expiresAt},
                    1, #{now}, #{now})
            RETURNING id
            """, affectData = true)
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    Long insert(@Param("courseId") Long courseId,
                @Param("createdBy") Long createdBy,
                @Param("memberJoinedAt") LocalDateTime memberJoinedAt,
                @Param("runId") Long runId,
                @Param("originalSummary") String originalSummary,
                @Param("summaryBasis") String summaryBasis,
                @Param("expiresAt") LocalDateTime expiresAt,
                @Param("now") LocalDateTime now);

    @Update("""
            UPDATE agent_draft
            SET status='INVALIDATED', invalidated_reason=#{reason}, decided_by=#{decidedBy},
                decided_at=#{now}, final_summary=NULL, version=version+1, update_time=#{now}
            WHERE id=#{id} AND course_id=#{courseId} AND scene='CLASS_SUMMARY'
              AND summary_basis IS NOT NULL AND status='PENDING'
            """)
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    int invalidate(@Param("courseId") Long courseId, @Param("id") Long id, @Param("reason") String reason,
                   @Param("decidedBy") Long decidedBy, @Param("now") LocalDateTime now);

    @Update("""
            UPDATE agent_draft
            SET status='INVALIDATED', invalidated_reason=#{reason}, decided_by=#{decidedBy},
                decided_at=#{now}, version=version+1, update_time=#{now}
            WHERE course_id=#{courseId} AND created_by=#{createdBy} AND scene='CLASS_SUMMARY'
              AND summary_basis IS NOT NULL AND status='PENDING' AND id <> #{excludeId}
            """)
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    int invalidateOtherPending(@Param("courseId") Long courseId, @Param("createdBy") Long createdBy,
                               @Param("excludeId") Long excludeId, @Param("reason") String reason,
                               @Param("decidedBy") Long decidedBy, @Param("now") LocalDateTime now);

    @Update("""
            UPDATE agent_draft
            SET final_summary=#{finalSummary}, modified=#{modified}, status='ACCEPTED',
                decided_by=#{decidedBy}, decided_at=#{now}, version=version+1, update_time=#{now}
            WHERE id=#{id} AND course_id=#{courseId} AND created_by=#{createdBy}
              AND scene='CLASS_SUMMARY' AND status='PENDING'
            """)
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    int accept(@Param("courseId") Long courseId, @Param("id") Long id, @Param("createdBy") Long createdBy,
               @Param("finalSummary") String finalSummary, @Param("modified") boolean modified,
               @Param("decidedBy") Long decidedBy, @Param("now") LocalDateTime now);

    @Update("""
            UPDATE agent_draft
            SET final_summary=original_summary, modified=FALSE, status='REJECTED',
                decided_by=#{decidedBy}, decided_at=#{now}, version=version+1, update_time=#{now}
            WHERE id=#{id} AND course_id=#{courseId} AND created_by=#{createdBy}
              AND scene='CLASS_SUMMARY' AND status='PENDING'
            """)
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    int reject(@Param("courseId") Long courseId, @Param("id") Long id, @Param("createdBy") Long createdBy,
               @Param("decidedBy") Long decidedBy, @Param("now") LocalDateTime now);
}
