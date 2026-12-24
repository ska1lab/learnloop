package cn.learnloop.system.system.mapper;

import cn.learnloop.system.system.domain.bo.UserPageFilter;
import cn.learnloop.system.system.domain.entity.SysUser;
import cn.learnloop.system.system.domain.vo.UserQueryRow;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 平台账号 Mapper。
 */
@Mapper
public interface SysUserMapper extends BaseMapper<SysUser> {

    @Select("SELECT * FROM sys_user WHERE lower(btrim(username)) = lower(btrim(#{username})) AND deleted = FALSE LIMIT 1")
    SysUser selectByNormalizedUsername(@Param("username") String username);

    @Select("SELECT COUNT(*) FROM sys_user WHERE user_type = 'admin' AND status = 'ENABLED' AND deleted = FALSE")
    long countEnabledIndependentAdmins();

    @Select("SELECT COUNT(*) FROM sys_user WHERE user_type = 'admin' AND COALESCE(creator, '') <> 'demo-seed' AND deleted = FALSE")
    long countFormalIndependentAdmins();

    @Select("SELECT id FROM sys_user WHERE id = #{id} FOR UPDATE")
    Long lockUserById(@Param("id") Long id);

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
}
