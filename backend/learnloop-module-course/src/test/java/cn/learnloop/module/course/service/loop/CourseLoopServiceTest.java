package cn.learnloop.module.course.service.loop;

import cn.learnloop.framework.common.exception.ServiceException;
import cn.learnloop.module.course.dal.dataobject.*;
import cn.learnloop.module.course.dal.mapper.*;
import cn.learnloop.module.course.enums.CourseErrorCodeConstants;
import cn.learnloop.module.course.service.member.CourseMembershipService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class CourseLoopServiceTest {

    @Mock
    private CourseMembershipService membershipService;
    @Mock
    private KnowledgePointMapper knowledgePointMapper;
    @Mock
    private CourseMaterialMapper materialMapper;
    @Mock
    private CourseTaskMapper taskMapper;
    @Mock
    private TaskSubmissionMapper submissionMapper;
    @Mock
    private EvaluationMapper evaluationMapper;
    @Mock
    private NoteMapper noteMapper;
    @Mock
    private WrongQuestionMapper wrongQuestionMapper;
    @Mock
    private StudyPlanMapper studyPlanMapper;
    @Mock
    private PlanAdjustmentLogMapper adjustmentLogMapper;

    private CourseLoopService service;

    @BeforeEach
    void setUp() {
        service = new CourseLoopService(
                membershipService, knowledgePointMapper, materialMapper, taskMapper,
                submissionMapper, evaluationMapper, noteMapper, wrongQuestionMapper,
                studyPlanMapper, adjustmentLogMapper
        );
    }

    @Test
    void fullLoopPublishSubmitEvaluateAndAdjustPlan() {
        CourseTaskDO task = new CourseTaskDO();
        task.setId(100L);
        task.setCourseId(1L);
        task.setStatus("DRAFT");
        when(taskMapper.selectById(100L)).thenReturn(task);

        // Cannot submit while still DRAFT
        ServiceException ex = assertThrows(ServiceException.class,
                () -> service.submitTask(1L, 100L, 20L, "my work", null));
        assertEquals(CourseErrorCodeConstants.TASK_NOT_PUBLISHED.code(), ex.getCode());

        // Teacher confirms publish
        service.publishTask(1L, 100L, 10L);
        assertEquals("PUBLISHED", task.getStatus());

        // Student submits
        service.submitTask(1L, 100L, 20L, "my work", null);
        verify(submissionMapper).insert(any(TaskSubmissionDO.class));

        // Teacher drafts and confirms evaluation
        TaskSubmissionDO sub = new TaskSubmissionDO();
        sub.setId(200L);
        sub.setCourseId(1L);
        sub.setTaskId(100L);
        sub.setStudentId(20L);
        when(submissionMapper.selectById(200L)).thenReturn(sub);
        service.createDraftEvaluation(1L, 200L, 10L, new BigDecimal("92.5"), "思路清晰");
        verify(evaluationMapper).insert(any(EvaluationDO.class));

        EvaluationDO eval = new EvaluationDO();
        eval.setId(300L);
        eval.setCourseId(1L);
        eval.setSubmissionId(200L);
        eval.setStatus("DRAFT");
        when(evaluationMapper.selectById(300L)).thenReturn(eval);
        service.confirmEvaluation(1L, 300L, 10L);
        assertEquals("CONFIRMED", eval.getStatus());
        assertEquals("GRADED", sub.getStatus());

        // Student confirms modified plan adjustment
        StudyPlanDO plan = new StudyPlanDO();
        plan.setId(400L);
        plan.setCourseId(1L);
        plan.setStudentId(20L);
        when(studyPlanMapper.selectById(400L)).thenReturn(plan);
        service.proposePlanAdjustment(1L, 400L, 20L, "错题集中在图遍历", "before", "after");
        verify(adjustmentLogMapper).insert(any(PlanAdjustmentLogDO.class));

        PlanAdjustmentLogDO log = new PlanAdjustmentLogDO();
        log.setId(500L);
        log.setCourseId(1L);
        log.setStudentId(20L);
        log.setStatus("PROPOSED");
        when(adjustmentLogMapper.selectById(500L)).thenReturn(log);
        service.confirmPlanAdjustment(1L, 500L, 20L, "MODIFIED", "student-adjusted");
        assertEquals("MODIFIED", log.getStatus());
        assertEquals("student-adjusted", log.getAfterSnapshot());
    }
}
