package cn.learnloop.module.course.dal.mapper;

import cn.learnloop.module.course.dal.dataobject.PlanAdjustmentLogDO;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;

import java.util.List;

public interface PlanAdjustmentLogMapper extends BaseMapper<PlanAdjustmentLogDO> {
    default List<PlanAdjustmentLogDO> selectListByPlan(Long courseId, Long planId) {
        return selectList(Wrappers.<PlanAdjustmentLogDO>lambdaQuery()
                .eq(PlanAdjustmentLogDO::getCourseId, courseId)
                .eq(PlanAdjustmentLogDO::getPlanId, planId)
                .orderByDesc(PlanAdjustmentLogDO::getCreateTime));
    }
}
