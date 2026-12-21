package cn.learnloop.module.ai.dal.mapper;

import cn.learnloop.module.ai.dal.dataobject.AiAgentDraftDO;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;

import java.util.List;

public interface AiAgentDraftMapper extends BaseMapper<AiAgentDraftDO> {

    default List<AiAgentDraftDO> selectListByCourseAndOwner(Long courseId, Long ownerUserId) {
        return selectList(Wrappers.<AiAgentDraftDO>lambdaQuery()
                .eq(AiAgentDraftDO::getCourseId, courseId)
                .eq(AiAgentDraftDO::getOwnerUserId, ownerUserId)
                .orderByDesc(AiAgentDraftDO::getCreateTime));
    }

    default List<AiAgentDraftDO> selectListByCourse(Long courseId) {
        return selectList(Wrappers.<AiAgentDraftDO>lambdaQuery()
                .eq(AiAgentDraftDO::getCourseId, courseId)
                .orderByDesc(AiAgentDraftDO::getCreateTime));
    }
}
