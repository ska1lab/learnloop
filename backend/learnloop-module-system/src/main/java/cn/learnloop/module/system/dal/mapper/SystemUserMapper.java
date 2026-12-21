package cn.learnloop.module.system.dal.mapper;

import cn.learnloop.module.system.dal.dataobject.SystemUserDO;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;

public interface SystemUserMapper extends BaseMapper<SystemUserDO> {

    default SystemUserDO selectByUsername(String username) {
        return selectOne(Wrappers.<SystemUserDO>lambdaQuery()
                .eq(SystemUserDO::getUsername, username));
    }
}
