package cn.learnloop.system.system.mapper;

import cn.learnloop.system.system.domain.bo.AuditLogPageFilter;
import cn.learnloop.system.system.domain.vo.AuditLogQueryRow;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * 安全审计日志与补偿表 Mapper（只追加、按 event_id 幂等去重）。
 */
@Mapper
public interface SysAuditMapper {

    @Insert("""
            INSERT INTO sys_audit_log (
                event_id, event_type, actor_user_id, target_user_id, session_id,
                client_type, ip_address, result, reason_code, detail, occurred_at
            ) VALUES (
                #{eventId}, #{eventType}, #{actorUserId}, #{targetUserId}, #{sessionId},
                #{clientType}, CAST(#{ipAddress} AS inet), #{result}, #{reasonCode},
                CAST(#{detailJson} AS jsonb), #{occurredAt}
            )
            ON CONFLICT (event_id) DO NOTHING
            """)
    int insertAuditLogIgnoreDuplicate(@Param("eventId") String eventId,
                                      @Param("eventType") String eventType,
                                      @Param("actorUserId") Long actorUserId,
                                      @Param("targetUserId") Long targetUserId,
                                      @Param("sessionId") Long sessionId,
                                      @Param("clientType") String clientType,
                                      @Param("ipAddress") String ipAddress,
                                      @Param("result") String result,
                                      @Param("reasonCode") String reasonCode,
                                      @Param("detailJson") String detailJson,
                                      @Param("occurredAt") LocalDateTime occurredAt);

    @Insert("""
            INSERT INTO sys_audit_outbox (
                event_id, event_type, payload, retry_count, next_retry_at, created_at
            ) VALUES (
                #{eventId}, #{eventType}, CAST(#{payloadJson} AS jsonb), 0, #{nextRetryAt}, #{createdAt}
            )
            ON CONFLICT (event_id) DO NOTHING
            """)
    int insertOutbox(@Param("eventId") String eventId,
                     @Param("eventType") String eventType,
                     @Param("payloadJson") String payloadJson,
                     @Param("nextRetryAt") LocalDateTime nextRetryAt,
                     @Param("createdAt") LocalDateTime createdAt);

    @Select("""
            SELECT id, event_id, event_type, payload::text AS payload_json, retry_count
            FROM sys_audit_outbox
            WHERE next_retry_at <= #{now}
            ORDER BY id ASC
            LIMIT #{limit}
            FOR UPDATE SKIP LOCKED
            """)
    List<Map<String, Object>> selectDueOutbox(@Param("now") LocalDateTime now, @Param("limit") int limit);

    @Delete("DELETE FROM sys_audit_outbox WHERE id = #{id}")
    int deleteOutbox(@Param("id") Long id);

    @Update("""
            UPDATE sys_audit_outbox
            SET retry_count = retry_count + 1, next_retry_at = #{nextRetryAt}
            WHERE id = #{id}
            """)
    int markOutboxRetry(@Param("id") Long id, @Param("nextRetryAt") LocalDateTime nextRetryAt);

    long countManagedAuditLogs(@Param("query") AuditLogPageFilter filter,
                               @Param("scope") String scope,
                               @Param("currentUserId") Long currentUserId,
                               @Param("allowedEventTypes") List<String> allowedEventTypes);

    List<AuditLogQueryRow> selectManagedAuditLogPage(@Param("query") AuditLogPageFilter filter,
                                                     @Param("scope") String scope,
                                                     @Param("currentUserId") Long currentUserId,
                                                     @Param("allowedEventTypes") List<String> allowedEventTypes,
                                                     @Param("offset") long offset,
                                                     @Param("limit") int limit);

    AuditLogQueryRow selectManagedAuditLogById(@Param("id") Long id,
                                               @Param("scope") String scope,
                                               @Param("currentUserId") Long currentUserId,
                                               @Param("allowedEventTypes") List<String> allowedEventTypes);

    /**
     * 分批删除超过留存期限的正式安全审计日志（严禁触碰 {@code sys_audit_outbox}）。
     */
    @Delete("""
            WITH doomed AS (
                SELECT a.id
                FROM sys_audit_log a
                WHERE a.occurred_at <= #{auditCutoffUtc}
                ORDER BY a.occurred_at ASC, a.id ASC
                LIMIT #{batchSize}
                FOR UPDATE OF a SKIP LOCKED
            )
            DELETE FROM sys_audit_log
            WHERE id IN (SELECT id FROM doomed)
            """)
    int deleteExpiredAuditLogsBatch(@Param("auditCutoffUtc") LocalDateTime auditCutoffUtc,
                                    @Param("batchSize") int batchSize);
}
