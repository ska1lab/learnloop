package cn.learnloop.module.course.dal.mapper;

import cn.learnloop.module.course.dal.dataobject.TaskSubmissionDO;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;

import java.util.List;

public interface TaskSubmissionMapper extends BaseMapper<TaskSubmissionDO> {
    default List<TaskSubmissionDO> selectListByTask(Long courseId, Long taskId, Long studentIdOrNull) {
        return selectList(Wrappers.<TaskSubmissionDO>lambdaQuery()
                .eq(TaskSubmissionDO::getCourseId, courseId)
                .eq(TaskSubmissionDO::getTaskId, taskId)
                .eq(studentIdOrNull != null, TaskSubmissionDO::getStudentId, studentIdOrNull));
    }
}
