package cn.learnloop.module.course.dal.mapper;

import cn.learnloop.module.course.dal.dataobject.KnowledgePointDO;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;

import java.util.List;

public interface KnowledgePointMapper extends BaseMapper<KnowledgePointDO> {
    default List<KnowledgePointDO> selectListByCourse(Long courseId) {
        return selectList(Wrappers.<KnowledgePointDO>lambdaQuery()
                .eq(KnowledgePointDO::getCourseId, courseId)
                .orderByAsc(KnowledgePointDO::getSort));
    }
}
