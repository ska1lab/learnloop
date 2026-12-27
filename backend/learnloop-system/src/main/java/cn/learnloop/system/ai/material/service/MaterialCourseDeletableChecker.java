package cn.learnloop.system.ai.material.service;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.CourseErrorCodeConstants;
import cn.learnloop.system.ai.material.mapper.CourseMaterialMapper;
import cn.learnloop.system.ai.material.mapper.CourseMaterialVersionMapper;
import cn.learnloop.system.ai.material.mapper.RagIndexJobMapper;
import cn.learnloop.system.course.domain.entity.Course;
import cn.learnloop.system.course.service.lifecycle.CourseDeletableChecker;
import lombok.RequiredArgsConstructor;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * 筹备课程删除保护：存在未删除资料、待处理候选版本或活动索引任务时禁止删课；
 * 仅剩已删除资料时由维护任务随已删除课程立即清理。
 */
@Component
@Order(40)
@RequiredArgsConstructor
public class MaterialCourseDeletableChecker implements CourseDeletableChecker {

    private final CourseMaterialMapper materialMapper;
    private final CourseMaterialVersionMapper versionMapper;
    private final RagIndexJobMapper ragIndexJobMapper;

    @Override
    public void assertDeletable(Course course) {
        if (materialMapper.countActiveByCourse(course.getId()) > 0) {
            throw new ServiceException(CourseErrorCodeConstants.COURSE_NOT_EMPTY, "课程仍包含课程资料，不能删除");
        }
        if (versionMapper.countCandidatesByCourse(course.getId()) > 0) {
            throw new ServiceException(CourseErrorCodeConstants.COURSE_NOT_EMPTY, "课程资料仍有待处理候选版本，不能删除");
        }
        if (ragIndexJobMapper.countActiveByCourse(course.getId()) > 0) {
            throw new ServiceException(CourseErrorCodeConstants.COURSE_NOT_EMPTY, "课程资料仍有进行中的索引任务，不能删除");
        }
    }
}
