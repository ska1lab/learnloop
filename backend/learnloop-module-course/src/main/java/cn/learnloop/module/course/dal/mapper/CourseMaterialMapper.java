package cn.learnloop.module.course.dal.mapper;

import cn.learnloop.module.course.dal.dataobject.CourseMaterialDO;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;

import java.util.List;

public interface CourseMaterialMapper extends BaseMapper<CourseMaterialDO> {
    default List<CourseMaterialDO> selectListByCourse(Long courseId, boolean includeTeacherOnly) {
        return selectList(Wrappers.<CourseMaterialDO>lambdaQuery()
                .eq(CourseMaterialDO::getCourseId, courseId)
                .eq(!includeTeacherOnly, CourseMaterialDO::getVisibility, "course"));
    }
}
