package cn.learnloop.system.system.mapper;

import cn.learnloop.system.system.domain.entity.SysRole;
import cn.learnloop.system.system.domain.vo.UserRoleCodeRow;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.Collection;
import java.util.List;

/**
 * 系统角色 Mapper。
 */
@Mapper
public interface SysRoleMapper extends BaseMapper<SysRole> {

    @Select("SELECT * FROM sys_role WHERE role_code = #{roleCode} AND deleted = FALSE LIMIT 1")
    SysRole selectByRoleCode(@Param("roleCode") String roleCode);

    @Select("SELECT * FROM sys_role WHERE deleted = FALSE ORDER BY id ASC")
    List<SysRole> selectAllActiveRoles();

    @Select("""
            SELECT r.role_code
            FROM sys_role r
            INNER JOIN sys_user_role ur ON ur.role_id = r.id
            WHERE ur.user_id = #{userId} AND r.deleted = FALSE
            ORDER BY r.role_code ASC
            """)
    List<String> selectRoleCodesByUserId(@Param("userId") Long userId);

    @Select("""
            SELECT r.role_code
            FROM sys_role r
            INNER JOIN sys_user_role ur ON ur.role_id = r.id
            WHERE ur.user_id = #{userId} AND r.deleted = FALSE
            ORDER BY r.role_code ASC
            """)
    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    List<String> selectRoleCodesByUserIdFresh(@Param("userId") Long userId);

    @Select("""
            <script>
            SELECT ur.user_id AS userId, r.role_code AS roleCode
            FROM sys_user_role ur
            INNER JOIN sys_role r ON r.id = ur.role_id AND r.deleted = FALSE
            WHERE ur.user_id IN
            <foreach collection="userIds" item="id" open="(" separator="," close=")">
                #{id}
            </foreach>
            ORDER BY ur.user_id ASC, r.role_code ASC
            </script>
            """)
    List<UserRoleCodeRow> selectRoleCodesByUserIds(@Param("userIds") Collection<Long> userIds);
}
