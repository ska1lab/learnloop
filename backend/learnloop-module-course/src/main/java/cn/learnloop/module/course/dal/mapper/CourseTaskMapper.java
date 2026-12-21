package cn.learnloop.module.course.dal.mapper;

import cn.learnloop.module.course.dal.dataobject.CourseTaskDO;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;

import java.util.List;

public interface CourseTaskMapper extends BaseMapper<CourseTaskDO> {
    default List<CourseTaskDO> selectListByCourse(Long courseId, boolean publishedOnly) {
        return selectList(Wrappers.<CourseTaskDO>lambdaQuery()
                .eq(CourseTaskDO::getCourseId, courseId)
                .eq(publishedOnly, CourseTaskDO::getStatus, "PUBLISHED"));
    }
}
