package cn.learnloop.module.course.config;

import cn.learnloop.module.course.controller.CourseController;
import cn.learnloop.module.course.controller.CourseLoopController;
import cn.learnloop.module.course.dal.mapper.*;
import cn.learnloop.module.course.service.loop.CourseLoopService;
import cn.learnloop.module.course.service.member.CourseMembershipService;
import cn.learnloop.module.infra.service.audit.AuditLogService;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;

@AutoConfiguration
@MapperScan("cn.learnloop.module.course.dal.mapper")
@Import({
        CourseController.class,
        CourseLoopController.class
})
public class LearnLoopCourseAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    public CourseMembershipService courseMembershipService(CourseMemberMapper memberMapper,
                                                           AuditLogService auditLogService) {
        return new CourseMembershipService(memberMapper, auditLogService);
    }

    @Bean
    @ConditionalOnMissingBean
    public CourseLoopService courseLoopService(CourseMembershipService membershipService,
                                               KnowledgePointMapper knowledgePointMapper,
                                               CourseMaterialMapper materialMapper,
                                               CourseTaskMapper taskMapper,
                                               TaskSubmissionMapper submissionMapper,
                                               EvaluationMapper evaluationMapper,
                                               NoteMapper noteMapper,
                                               WrongQuestionMapper wrongQuestionMapper,
                                               StudyPlanMapper studyPlanMapper,
                                               PlanAdjustmentLogMapper adjustmentLogMapper) {
        return new CourseLoopService(membershipService, knowledgePointMapper, materialMapper,
                taskMapper, submissionMapper, evaluationMapper, noteMapper, wrongQuestionMapper,
                studyPlanMapper, adjustmentLogMapper);
    }
}
