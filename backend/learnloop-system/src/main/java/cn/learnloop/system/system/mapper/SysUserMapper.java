package cn.learnloop.system.system.mapper;

import cn.learnloop.system.system.domain.bo.UserPageFilter;
import cn.learnloop.system.system.domain.entity.SysUser;
import cn.learnloop.system.system.domain.vo.UserQueryRow;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 平台账号 Mapper。
 */
@Mapper
public interface SysUserMapper extends BaseMapper<SysUser> {

    // 与 uk_sys_user_username_norm 保持一致，禁用和软删除账号仍占用登录名。
    @Select("""
            <script>
            SELECT lower(btrim(username)) FROM sys_user WHERE lower(btrim(username)) IN
            <foreach collection="names" item="name" open="(" separator="," close=")">#{name}</foreach>
            </script>
            """)
    List<String> selectOccupiedUsernames(@Param("names") java.util.Set<String> names);

    @Select("SELECT * FROM sys_user WHERE lower(btrim(username)) = lower(btrim(#{username})) AND deleted = FALSE LIMIT 1")
    SysUser selectByNormalizedUsername(@Param("username") String username);

    /** 独立管理员启用计数保护的 PostgreSQL 事务级咨询锁键（ASCII "LLADMIN1"）。 */
    long INDEPENDENT_ADMIN_GUARD_LOCK_KEY = 0x4C4C_4144_4D49_4E31L;

    @Select("SELECT COUNT(*) FROM sys_user WHERE user_type = 'admin' AND status = 'ENABLED' AND deleted = FALSE")
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    long countEnabledIndependentAdmins();

    @Select("SELECT pg_advisory_xact_lock(" + INDEPENDENT_ADMIN_GUARD_LOCK_KEY + ") IS NOT NULL")
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    Boolean lockIndependentAdminGuard();

    @Select("SELECT COUNT(*) FROM sys_user WHERE user_type = 'admin' AND COALESCE(creator, '') <> 'demo-seed' AND deleted = FALSE")
    long countFormalIndependentAdmins();

    @Select("SELECT id FROM sys_user WHERE id = #{id} FOR UPDATE")
    Long lockUserById(@Param("id") Long id);

    @Select("SELECT * FROM sys_user WHERE id = #{id} AND deleted = FALSE FOR UPDATE")
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    SysUser selectByIdForUpdate(@Param("id") Long id);

    @Update("UPDATE sys_user SET avatar_url=#{key}, updater=#{actor}, update_time=#{updatedAt} "
            + "WHERE id=#{id} AND deleted=FALSE")
    int updateAvatar(@Param("id") Long id,
                     @Param("key") String key,
                     @Param("actor") String actor,
                     @Param("updatedAt") LocalDateTime updatedAt);

    @org.apache.ibatis.annotations.Update("""
            UPDATE sys_user
            SET password_hash = #{passwordHash},
                must_change_password = FALSE,
                credential_version = credential_version + 1,
                password_changed_at = #{changedAt},
                update_time = #{changedAt}
            WHERE id = #{userId}
              AND credential_version = #{expectedCredentialVersion}
              AND status = 'ENABLED'
              AND must_change_password = TRUE
              AND deleted = FALSE
            """)
    int completeRequiredPasswordChange(@Param("userId") Long userId,
                                       @Param("expectedCredentialVersion") Long expectedCredentialVersion,
                                       @Param("passwordHash") String passwordHash,
                                       @Param("changedAt") java.time.LocalDateTime changedAt);

    @org.apache.ibatis.annotations.Update("""
            UPDATE sys_user
            SET password_hash = #{passwordHash},
                must_change_password = FALSE,
                credential_version = credential_version + 1,
                password_changed_at = #{changedAt},
                updater = #{updater},
                update_time = #{changedAt}
            WHERE id = #{userId}
              AND credential_version = #{expectedCredentialVersion}
              AND status = 'ENABLED'
              AND deleted = FALSE
            """)
    int updatePasswordBySelf(@Param("userId") Long userId,
                             @Param("expectedCredentialVersion") Long expectedCredentialVersion,
                             @Param("passwordHash") String passwordHash,
                             @Param("updater") String updater,
                             @Param("changedAt") java.time.LocalDateTime changedAt);

    @org.apache.ibatis.annotations.Update("""
            UPDATE sys_user
            SET password_hash = #{passwordHash},
                must_change_password = TRUE,
                credential_version = credential_version + 1,
                updater = #{updater},
                update_time = #{updatedAt}
            WHERE id = #{userId} AND deleted = FALSE
              AND credential_version = #{expectedCredentialVersion}
            """)
    int resetPasswordByAdmin(@Param("userId") Long userId,
                             @Param("expectedCredentialVersion") Long expectedCredentialVersion,
                             @Param("passwordHash") String passwordHash,
                             @Param("updater") String updater,
                             @Param("updatedAt") LocalDateTime updatedAt);

    @org.apache.ibatis.annotations.Update("""
            UPDATE sys_user
            SET status = 'DISABLED',
                credential_version = credential_version + 1,
                updater = #{updater},
                update_time = #{updatedAt}
            WHERE id = #{userId} AND deleted = FALSE
            """)
    int disableUserByAdmin(@Param("userId") Long userId,
                           @Param("updater") String updater,
                           @Param("updatedAt") LocalDateTime updatedAt);

    @org.apache.ibatis.annotations.Update("""
            UPDATE sys_user
            SET status = 'ENABLED',
                updater = #{updater},
                update_time = #{updatedAt}
            WHERE id = #{userId} AND deleted = FALSE
            """)
    int enableUserByAdmin(@Param("userId") Long userId,
                          @Param("updater") String updater,
                          @Param("updatedAt") LocalDateTime updatedAt);

    @org.apache.ibatis.annotations.Update("""
            UPDATE sys_user
            SET updater = #{updater},
                update_time = #{updatedAt}
            WHERE id = #{userId} AND deleted = FALSE
            """)
    int touchUpdatedByAdmin(@Param("userId") Long userId,
                            @Param("updater") String updater,
                            @Param("updatedAt") LocalDateTime updatedAt);

    @org.apache.ibatis.annotations.Update("""
            UPDATE sys_user
            SET credential_version = credential_version + 1,
                update_time = #{updatedAt}
            WHERE id = #{userId}
              AND status = 'ENABLED'
              AND deleted = FALSE
            """)
    int incrementCredentialVersion(@Param("userId") Long userId,
                                   @Param("updatedAt") LocalDateTime updatedAt);

    long countUserPage(@Param("query") UserPageFilter filter,
                       @Param("scope") String scope);

    List<UserQueryRow> selectUserPage(@Param("query") UserPageFilter filter,
                                      @Param("scope") String scope,
                                      @Param("offset") long offset,
                                      @Param("limit") int limit);

    UserQueryRow selectUserDetailRowById(@Param("id") Long id);

    int updateMyContactInfo(@Param("userId") Long userId,
                            @Param("mobilePresent") boolean mobilePresent,
                            @Param("mobile") String mobile,
                            @Param("emailPresent") boolean emailPresent,
                            @Param("email") String email,
                            @Param("updater") String updater,
                            @Param("updatedAt") java.time.LocalDateTime updatedAt);

    int updateUserByAdmin(@Param("userId") Long userId,
                          @Param("usernamePresent") boolean usernamePresent,
                          @Param("username") String username,
                          @Param("realNamePresent") boolean realNamePresent,
                          @Param("realName") String realName,
                          @Param("collegePresent") boolean collegePresent,
                          @Param("college") String college,
                          @Param("mobilePresent") boolean mobilePresent,
                          @Param("mobile") String mobile,
                          @Param("emailPresent") boolean emailPresent,
                          @Param("email") String email,
                          @Param("remarkPresent") boolean remarkPresent,
                          @Param("remark") String remark,
                          @Param("updater") String updater,
                          @Param("updatedAt") LocalDateTime updatedAt);
}
