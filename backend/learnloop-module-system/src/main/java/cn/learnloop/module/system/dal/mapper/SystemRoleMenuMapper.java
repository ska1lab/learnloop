package cn.learnloop.module.system.dal.mapper;

import cn.learnloop.module.system.dal.dataobject.SystemRoleMenuDO;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;

import java.util.Collection;
import java.util.List;

public interface SystemRoleMenuMapper extends BaseMapper<SystemRoleMenuDO> {

    default List<SystemRoleMenuDO> selectListByRoleIds(Collection<Long> roleIds) {
        return selectList(Wrappers.<SystemRoleMenuDO>lambdaQuery()
                .in(SystemRoleMenuDO::getRoleId, roleIds));
    }
}
