package cn.learnloop.system.ai.mapper;

import cn.learnloop.system.ai.domain.entity.AiIdempotencyRecord;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;

/**
 * AI 操作幂等记录 Mapper。
 */
@Mapper
public interface AiIdempotencyRecordMapper extends BaseMapper<AiIdempotencyRecord> {

    String COLUMNS = """
            id, actor_user_id, operation, scope_key, idem_key, request_hash, state,
            response_code, response_json::text AS response_json, created_at, updated_at, expires_at
            """;

    @Insert("""
            INSERT INTO ai_idempotency_record
                (actor_user_id, operation, scope_key, idem_key, request_hash, state,
                 created_at, updated_at, expires_at)
            VALUES
                (#{actorUserId}, #{operation}, #{scopeKey}, #{idemKey}, #{requestHash}, 'IN_PROGRESS',
                 #{createdAt}, #{updatedAt}, #{expiresAt})
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id", keyColumn = "id")
    int insertRecord(AiIdempotencyRecord record);

    @Select("SELECT " + COLUMNS + """
            FROM ai_idempotency_record
            WHERE actor_user_id = #{actorUserId} AND operation = #{operation}
              AND scope_key = #{scopeKey} AND idem_key = #{idemKey}
            """)
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    AiIdempotencyRecord selectByKey(@Param("actorUserId") Long actorUserId,
                                    @Param("operation") String operation,
                                    @Param("scopeKey") String scopeKey,
                                    @Param("idemKey") String idemKey);

    @Update("""
            UPDATE ai_idempotency_record
            SET state = 'COMPLETED', response_code = #{responseCode},
                response_json = CAST(#{responseJson} AS jsonb), updated_at = #{updatedAt}
            WHERE id = #{id} AND state = 'IN_PROGRESS'
            """)
    int complete(@Param("id") Long id,
                 @Param("responseCode") Integer responseCode,
                 @Param("responseJson") String responseJson,
                 @Param("updatedAt") LocalDateTime updatedAt);

    @Delete("DELETE FROM ai_idempotency_record WHERE id = #{id} AND state = 'IN_PROGRESS'")
    int deleteInProgress(@Param("id") Long id);

    @Update("""
            UPDATE ai_idempotency_record
            SET state = 'IN_PROGRESS', response_code = NULL, response_json = NULL,
                request_hash = #{requestHash}, created_at = #{now},
                updated_at = #{now}, expires_at = #{expiresAt}
            WHERE id = #{id} AND state = 'COMPLETED' AND expires_at <= #{now}
            """)
    int reclaimExpired(@Param("id") Long id,
                       @Param("requestHash") String requestHash,
                       @Param("now") LocalDateTime now,
                       @Param("expiresAt") LocalDateTime expiresAt);

    @Update("""
            UPDATE ai_idempotency_record
            SET state = 'IN_PROGRESS', response_code = NULL, response_json = NULL,
                request_hash = #{requestHash}, created_at = #{now},
                updated_at = #{now}, expires_at = #{expiresAt}
            WHERE id = #{id} AND state = 'IN_PROGRESS' AND expires_at <= #{now}
            """)
    int reclaimStaleInProgress(@Param("id") Long id,
                               @Param("requestHash") String requestHash,
                               @Param("now") LocalDateTime now,
                               @Param("expiresAt") LocalDateTime expiresAt);
}
