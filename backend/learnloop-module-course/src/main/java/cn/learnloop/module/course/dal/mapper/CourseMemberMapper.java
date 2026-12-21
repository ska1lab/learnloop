package cn.learnloop.module.course.dal.mapper;

import cn.learnloop.module.course.dal.dataobject.CourseMemberDO;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;

import java.util.List;

public interface CourseMemberMapper extends BaseMapper<CourseMemberDO> {
    default CourseMemberDO selectByCourseAndUser(Long courseId, Long userId) {
        return selectOne(Wrappers.<CourseMemberDO>lambdaQuery()
                .eq(CourseMemberDO::getCourseId, courseId)
                .eq(CourseMemberDO::getUserId, userId));
    }

    default List<CourseMemberDO> selectListByCourse(Long courseId) {
        return selectList(Wrappers.<CourseMemberDO>lambdaQuery()
                .eq(CourseMemberDO::getCourseId, courseId));
    }
}
