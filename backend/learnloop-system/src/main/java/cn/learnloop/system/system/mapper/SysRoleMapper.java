package cn.learnloop.system.system.mapper;

import cn.learnloop.system.system.domain.entity.SysRole;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 系统角色 Mapper。
 */
@Mapper
public interface SysRoleMapper extends BaseMapper<SysRole> {

    @Select("SELECT * FROM sys_role WHERE role_code = #{roleCode} AND deleted = FALSE LIMIT 1")
    SysRole selectByRoleCode(@Param("roleCode") String roleCode);

    @Select("""
            SELECT r.role_code
            FROM sys_role r
            INNER JOIN sys_user_role ur ON ur.role_id = r.id
            WHERE ur.user_id = #{userId} AND r.deleted = FALSE
            ORDER BY r.role_code ASC
            """)
    List<String> selectRoleCodesByUserId(@Param("userId") Long userId);
}
