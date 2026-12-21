package cn.learnloop.module.course.dal.mapper;

import cn.learnloop.module.course.dal.dataobject.NoteDO;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;

import java.util.List;

public interface NoteMapper extends BaseMapper<NoteDO> {
    default List<NoteDO> selectListByCourseAndOwner(Long courseId, Long ownerId) {
        return selectList(Wrappers.<NoteDO>lambdaQuery()
                .eq(NoteDO::getCourseId, courseId)
                .eq(NoteDO::getOwnerId, ownerId));
    }
}
