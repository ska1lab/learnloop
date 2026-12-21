package cn.learnloop.module.system.dal.mapper;

import cn.learnloop.module.system.dal.dataobject.SystemUserRoleDO;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;

import java.util.List;

public interface SystemUserRoleMapper extends BaseMapper<SystemUserRoleDO> {

    default List<SystemUserRoleDO> selectListByUserId(Long userId) {
        return selectList(Wrappers.<SystemUserRoleDO>lambdaQuery()
                .eq(SystemUserRoleDO::getUserId, userId));
    }

    default void deleteByUserId(Long userId) {
        delete(Wrappers.<SystemUserRoleDO>lambdaQuery()
                .eq(SystemUserRoleDO::getUserId, userId));
    }
}
