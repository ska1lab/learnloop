package cn.learnloop.module.system.dal.mapper;

import cn.learnloop.module.system.dal.dataobject.SystemRoleDO;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;

public interface SystemRoleMapper extends BaseMapper<SystemRoleDO> {

    default SystemRoleDO selectByCode(String code) {
        return selectOne(Wrappers.<SystemRoleDO>lambdaQuery()
                .eq(SystemRoleDO::getCode, code));
    }
}
