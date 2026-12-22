package cn.learnloop.system.system.mapper;

import cn.learnloop.system.system.domain.entity.SysSessionToken;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;

/**
 * 会话令牌摘要 Mapper。
 */
@Mapper
public interface SysSessionTokenMapper {

    @Insert("""
            INSERT INTO sys_session_token (
                session_id, generation, access_token_hash, refresh_token_hash,
                issued_at, access_expires_at, refresh_expires_at
            ) VALUES (
                #{sessionId}, #{generation}, #{accessTokenHash}, #{refreshTokenHash},
                #{issuedAt}, #{accessExpiresAt}, #{refreshExpiresAt}
            )
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id")
    int insertToken(SysSessionToken token);

    @Select("SELECT id, session_id, generation, access_token_hash, refresh_token_hash, " +
            "issued_at, access_expires_at, refresh_expires_at, rotated_at " +
            "FROM sys_session_token WHERE access_token_hash = #{hash} LIMIT 1")
    SysSessionToken selectByAccessTokenHash(@Param("hash") byte[] hash);

    @Select("SELECT id, session_id, generation, access_token_hash, refresh_token_hash, " +
            "issued_at, access_expires_at, refresh_expires_at, rotated_at " +
            "FROM sys_session_token WHERE refresh_token_hash = #{hash} LIMIT 1")
    SysSessionToken selectByRefreshTokenHash(@Param("hash") byte[] hash);

    /**
     * 加行锁并刷新本地一级缓存读取刷新令牌状态；调用方须先锁定 {@code sys_session} 行以保证锁顺序一致。
     */
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    @Select("SELECT id, session_id, generation, access_token_hash, refresh_token_hash, " +
            "issued_at, access_expires_at, refresh_expires_at, rotated_at " +
            "FROM sys_session_token WHERE refresh_token_hash = #{hash} FOR UPDATE")
    SysSessionToken selectByRefreshTokenHashForUpdate(@Param("hash") byte[] hash);

    @Select("SELECT id, session_id, generation, access_token_hash, refresh_token_hash, " +
            "issued_at, access_expires_at, refresh_expires_at, rotated_at " +
            "FROM sys_session_token WHERE session_id = #{sessionId} AND rotated_at IS NULL LIMIT 1")
    SysSessionToken selectActiveBySessionId(@Param("sessionId") Long sessionId);

    @Update("""
            UPDATE sys_session_token
            SET rotated_at = #{rotatedAt}
            WHERE id = #{id} AND rotated_at IS NULL
            """)
    int markRotated(@Param("id") Long id, @Param("rotatedAt") LocalDateTime rotatedAt);
}
