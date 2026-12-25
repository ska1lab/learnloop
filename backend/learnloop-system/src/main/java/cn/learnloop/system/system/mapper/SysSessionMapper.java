package cn.learnloop.system.system.mapper;

import cn.learnloop.system.system.domain.bo.SessionPageFilter;
import cn.learnloop.system.system.domain.entity.SysSession;
import cn.learnloop.system.system.domain.vo.SystemSessionQueryRow;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * 登录会话 Mapper（处理 PostgreSQL INET 与 UTC 时间戳）。
 */
@Mapper
public interface SysSessionMapper {

    @Insert("""
            INSERT INTO sys_session (
                user_id, client_type, device_info, login_ip, user_agent,
                login_at, last_active_at, expires_at
            ) VALUES (
                #{userId}, #{clientType}, #{deviceInfo}, CAST(#{loginIp} AS inet), #{userAgent},
                #{loginAt}, #{lastActiveAt}, #{expiresAt}
            )
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insertSession(SysSession session);

    @Select("SELECT id, user_id, client_type, device_info, host(login_ip) AS login_ip, user_agent, " +
            "login_at, last_active_at, expires_at, revoked_at, revoke_reason " +
            "FROM sys_session WHERE id = #{id}")
    SysSession selectById(@Param("id") Long id);

    @Select("SELECT id, user_id, client_type, device_info, host(login_ip) AS login_ip, user_agent, " +
            "login_at, last_active_at, expires_at, revoked_at, revoke_reason " +
            "FROM sys_session WHERE id = #{id} FOR UPDATE")
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    SysSession selectByIdForUpdate(@Param("id") Long id);

    @Update("""
            UPDATE sys_session
            SET revoked_at = #{revokedAt}, revoke_reason = #{reason}
            WHERE id = #{id} AND revoked_at IS NULL
            """)
    int revokeIfActive(@Param("id") Long id,
                       @Param("revokedAt") LocalDateTime revokedAt,
                       @Param("reason") String reason);

    @Update("UPDATE sys_session SET last_active_at = #{activeAt} WHERE id = #{id} AND revoked_at IS NULL")
    int touchLastActive(@Param("id") Long id, @Param("activeAt") LocalDateTime activeAt);

    @Select("""
            SELECT id, user_id, client_type, device_info, host(login_ip) AS login_ip, user_agent,
                   login_at, last_active_at, expires_at, revoked_at, revoke_reason
            FROM sys_session
            WHERE user_id = #{userId}
              AND revoked_at IS NULL
              AND expires_at > #{now}
            ORDER BY login_at ASC, id ASC
            """)
    List<SysSession> selectActiveByUserIdOldestFirst(@Param("userId") Long userId, @Param("now") LocalDateTime now);

    @Select("""
            SELECT id, user_id, client_type, device_info, host(login_ip) AS login_ip, user_agent,
                   login_at, last_active_at, expires_at, revoked_at, revoke_reason
            FROM sys_session
            WHERE user_id = #{userId}
              AND revoked_at IS NULL
              AND expires_at > #{now}
            ORDER BY login_at DESC, id DESC
            """)
    List<SysSession> selectActiveByUserIdNewestFirst(@Param("userId") Long userId, @Param("now") LocalDateTime now);

    @Select("""
            SELECT id, user_id, client_type, device_info, host(login_ip) AS login_ip, user_agent,
                   login_at, last_active_at, expires_at, revoked_at, revoke_reason
            FROM sys_session
            WHERE user_id = #{userId}
              AND revoked_at IS NULL
              AND expires_at > #{now}
            ORDER BY id ASC
            FOR UPDATE
            """)
    List<SysSession> selectAllActiveByUserIdForUpdate(@Param("userId") Long userId, @Param("now") LocalDateTime now);

    @Select("""
            SELECT t.rotated_at, t.access_expires_at,
                   s.revoked_at, s.expires_at,
                   u.status, u.deleted, u.credential_version
            FROM sys_session_token t
            INNER JOIN sys_session s ON s.id = t.session_id
            INNER JOIN sys_user u ON u.id = s.user_id
            WHERE t.access_token_hash = #{accessTokenHash}
            LIMIT 1
            """)
    Map<String, Object> selectAuthoritativeStateByAccessTokenHash(@Param("accessTokenHash") byte[] accessTokenHash);

    long countManagedActiveSessions(@Param("query") SessionPageFilter filter,
                                    @Param("scope") String scope);

    List<SystemSessionQueryRow> selectManagedActiveSessionPage(@Param("query") SessionPageFilter filter,
                                                               @Param("scope") String scope,
                                                               @Param("offset") long offset,
                                                               @Param("limit") int limit);

    /**
     * 分批删除已过绝对到期时间、已过失效留存期且已无子令牌记录的历史会话（遵守 ON DELETE RESTRICT）。
     */
    @Delete("""
            WITH doomed AS (
                SELECT s.id
                FROM sys_session s
                WHERE s.expires_at <= #{nowUtc}
                  AND LEAST(COALESCE(s.revoked_at, s.expires_at), s.expires_at) <= #{sessionCutoffUtc}
                  AND NOT EXISTS (
                      SELECT 1 FROM sys_session_token t WHERE t.session_id = s.id
                  )
                ORDER BY s.id ASC
                LIMIT #{batchSize}
                FOR UPDATE OF s SKIP LOCKED
            )
            DELETE FROM sys_session
            WHERE id IN (SELECT id FROM doomed)
            """)
    int deleteExpiredHistoricalSessionsBatch(@Param("nowUtc") LocalDateTime nowUtc,
                                             @Param("sessionCutoffUtc") LocalDateTime sessionCutoffUtc,
                                             @Param("batchSize") int batchSize);
}
