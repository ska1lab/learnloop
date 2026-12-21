package cn.learnloop.module.course.dal.mapper;

import cn.learnloop.module.course.dal.dataobject.WrongQuestionDO;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;

import java.util.List;

public interface WrongQuestionMapper extends BaseMapper<WrongQuestionDO> {
    default List<WrongQuestionDO> selectListByCourseAndOwner(Long courseId, Long ownerId) {
        return selectList(Wrappers.<WrongQuestionDO>lambdaQuery()
                .eq(WrongQuestionDO::getCourseId, courseId)
                .eq(WrongQuestionDO::getOwnerId, ownerId));
    }
}
