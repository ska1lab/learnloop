package cn.learnloop.system.system.mapper;

import cn.learnloop.system.system.domain.entity.SysUser;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/**
 * 平台账号 Mapper。
 */
@Mapper
public interface SysUserMapper extends BaseMapper<SysUser> {

    @Select("SELECT * FROM sys_user WHERE lower(btrim(username)) = lower(btrim(#{username})) AND deleted = FALSE LIMIT 1")
    SysUser selectByNormalizedUsername(@Param("username") String username);

    @Select("SELECT COUNT(*) FROM sys_user WHERE user_type = 'admin' AND status = 'ENABLED' AND deleted = FALSE")
    long countEnabledIndependentAdmins();

    @Select("SELECT COUNT(*) FROM sys_user WHERE user_type = 'admin' AND deleted = FALSE")
    long countIndependentAdmins();
}
