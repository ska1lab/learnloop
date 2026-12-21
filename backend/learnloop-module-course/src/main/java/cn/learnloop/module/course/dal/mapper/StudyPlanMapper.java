package cn.learnloop.module.course.dal.mapper;

import cn.learnloop.module.course.dal.dataobject.StudyPlanDO;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;

import java.util.List;

public interface StudyPlanMapper extends BaseMapper<StudyPlanDO> {
    default List<StudyPlanDO> selectListByCourseAndStudent(Long courseId, Long studentId) {
        return selectList(Wrappers.<StudyPlanDO>lambdaQuery()
                .eq(StudyPlanDO::getCourseId, courseId)
                .eq(StudyPlanDO::getStudentId, studentId));
    }
}
