package cn.learnloop.module.infra.dal.mapper;

import cn.learnloop.module.infra.dal.dataobject.InfraAiModelConfigDO;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;

public interface InfraAiModelConfigMapper extends BaseMapper<InfraAiModelConfigDO> {

    default void clearDefaultByModelType(String modelType) {
        update(null, Wrappers.<InfraAiModelConfigDO>lambdaUpdate()
                .eq(InfraAiModelConfigDO::getModelType, modelType)
                .set(InfraAiModelConfigDO::getIsDefault, Boolean.FALSE));
    }
}
