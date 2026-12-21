package cn.learnloop.module.course.service.loop;

import cn.learnloop.framework.common.exception.ServiceException;
import cn.learnloop.module.course.dal.dataobject.*;
import cn.learnloop.module.course.dal.mapper.*;
import cn.learnloop.module.course.enums.CourseErrorCodeConstants;
import cn.learnloop.module.course.service.member.CourseMembershipService;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 课程教学闭环服务：知识点、资料、任务发布、作业提交、评价确认、个人笔记/错题、学习计划与调整日志。
 */
public class CourseLoopService {

    private final CourseMembershipService membershipService;
    private final KnowledgePointMapper knowledgePointMapper;
    private final CourseMaterialMapper materialMapper;
    private final CourseTaskMapper taskMapper;
    private final TaskSubmissionMapper submissionMapper;
    private final EvaluationMapper evaluationMapper;
    private final NoteMapper noteMapper;
    private final WrongQuestionMapper wrongQuestionMapper;
    private final StudyPlanMapper studyPlanMapper;
    private final PlanAdjustmentLogMapper adjustmentLogMapper;

    public CourseLoopService(CourseMembershipService membershipService,
                             KnowledgePointMapper knowledgePointMapper,
                             CourseMaterialMapper materialMapper,
                             CourseTaskMapper taskMapper,
                             TaskSubmissionMapper submissionMapper,
                             EvaluationMapper evaluationMapper,
                             NoteMapper noteMapper,
                             WrongQuestionMapper wrongQuestionMapper,
                             StudyPlanMapper studyPlanMapper,
                             PlanAdjustmentLogMapper adjustmentLogMapper) {
        this.membershipService = membershipService;
        this.knowledgePointMapper = knowledgePointMapper;
        this.materialMapper = materialMapper;
        this.taskMapper = taskMapper;
        this.submissionMapper = submissionMapper;
        this.evaluationMapper = evaluationMapper;
        this.noteMapper = noteMapper;
        this.wrongQuestionMapper = wrongQuestionMapper;
        this.studyPlanMapper = studyPlanMapper;
        this.adjustmentLogMapper = adjustmentLogMapper;
    }

    // ========== 知识点 ==========
    public List<KnowledgePointDO> listKnowledgePoints(Long courseId, Long userId) {
        membershipService.requireMember(courseId, userId, "/api/course/" + courseId + "/knowledge-points");
        return knowledgePointMapper.selectListByCourse(courseId);
    }

    public Long createKnowledgePoint(Long courseId, Long userId, Long parentId, String name, String code, String description, Integer sort) {
        membershipService.requireTeacher(courseId, userId, "/api/course/" + courseId + "/knowledge-points");
        KnowledgePointDO kp = new KnowledgePointDO();
        kp.setCourseId(courseId);
        kp.setParentId(parentId == null ? 0L : parentId);
        kp.setName(name);
        kp.setCode(code == null ? "" : code);
        kp.setDescription(description == null ? "" : description);
        kp.setSort(sort == null ? 0 : sort);
        knowledgePointMapper.insert(kp);
        return kp.getId();
    }

    // ========== 课程资料 ==========
    public List<CourseMaterialDO> listMaterials(Long courseId, Long userId) {
        CourseMemberDO member = membershipService.requireMember(courseId, userId, "/api/course/" + courseId + "/materials");
        boolean isTeacher = "teacher".equals(member.getMemberRole());
        return materialMapper.selectListByCourse(courseId, isTeacher);
    }

    public Long createMaterial(Long courseId, Long userId, Long knowledgePointId, Long fileId,
                               String title, String contentText, String visibility) {
        membershipService.requireTeacher(courseId, userId, "/api/course/" + courseId + "/materials");
        CourseMaterialDO material = new CourseMaterialDO();
        material.setCourseId(courseId);
        material.setKnowledgePointId(knowledgePointId);
        material.setFileId(fileId);
        material.setTitle(title);
        material.setContentText(contentText == null ? "" : contentText);
        material.setVisibility("teacher_only".equals(visibility) ? "teacher_only" : "course");
        material.setIndexStatus("PENDING");
        material.setVersion(1);
        material.setUploaderId(userId);
        materialMapper.insert(material);
        return material.getId();
    }

    // ========== 任务发布 ==========
    public List<CourseTaskDO> listTasks(Long courseId, Long userId) {
        CourseMemberDO member = membershipService.requireMember(courseId, userId, "/api/course/" + courseId + "/tasks");
        boolean isTeacher = "teacher".equals(member.getMemberRole());
        return taskMapper.selectListByCourse(courseId, !isTeacher);
    }

    public Long createDraftTask(Long courseId, Long userId, Long knowledgePointId, String title,
                                String description, LocalDateTime dueTime) {
        membershipService.requireTeacher(courseId, userId, "/api/course/" + courseId + "/tasks");
        CourseTaskDO task = new CourseTaskDO();
        task.setCourseId(courseId);
        task.setKnowledgePointId(knowledgePointId);
        task.setTitle(title);
        task.setDescription(description == null ? "" : description);
        task.setStatus("DRAFT");
        task.setDueTime(dueTime);
        taskMapper.insert(task);
        return task.getId();
    }

    public void publishTask(Long courseId, Long taskId, Long userId) {
        membershipService.requireTeacher(courseId, userId, "/api/course/" + courseId + "/tasks/" + taskId + "/publish");
        CourseTaskDO task = taskMapper.selectById(taskId);
        if (task == null || !courseId.equals(task.getCourseId())) {
            throw new ServiceException(CourseErrorCodeConstants.TASK_NOT_EXISTS);
        }
        task.setStatus("PUBLISHED");
        task.setPublisherId(userId);
        task.setPublishedAt(LocalDateTime.now());
        taskMapper.updateById(task);
    }

    // ========== 作业提交 ==========
    public Long submitTask(Long courseId, Long taskId, Long userId, String content, Long attachmentFileId) {
        membershipService.requireMember(courseId, userId, "/api/course/" + courseId + "/tasks/" + taskId + "/submissions");
        CourseTaskDO task = taskMapper.selectById(taskId);
        if (task == null || !courseId.equals(task.getCourseId())) {
            throw new ServiceException(CourseErrorCodeConstants.TASK_NOT_EXISTS);
        }
        if (!"PUBLISHED".equals(task.getStatus())) {
            throw new ServiceException(CourseErrorCodeConstants.TASK_NOT_PUBLISHED);
        }
        TaskSubmissionDO sub = new TaskSubmissionDO();
        sub.setCourseId(courseId);
        sub.setTaskId(taskId);
        sub.setStudentId(userId);
        sub.setContent(content == null ? "" : content);
        sub.setAttachmentFileId(attachmentFileId);
        sub.setStatus("SUBMITTED");
        sub.setSubmittedAt(LocalDateTime.now());
        submissionMapper.insert(sub);
        return sub.getId();
    }

    public List<TaskSubmissionDO> listSubmissions(Long courseId, Long taskId, Long userId) {
        CourseMemberDO member = membershipService.requireMember(courseId, userId, "/api/course/" + courseId + "/tasks/" + taskId + "/submissions");
        Long studentFilter = "teacher".equals(member.getMemberRole()) ? null : userId;
        return submissionMapper.selectListByTask(courseId, taskId, studentFilter);
    }

    // ========== 评价反馈 ==========
    public Long createDraftEvaluation(Long courseId, Long submissionId, Long teacherId, BigDecimal score, String feedback) {
        membershipService.requireTeacher(courseId, teacherId, "/api/course/" + courseId + "/submissions/" + submissionId + "/evaluations");
        TaskSubmissionDO sub = submissionMapper.selectById(submissionId);
        if (sub == null || !courseId.equals(sub.getCourseId())) {
            throw new ServiceException(CourseErrorCodeConstants.SUBMISSION_NOT_EXISTS);
        }
        EvaluationDO eval = new EvaluationDO();
        eval.setCourseId(courseId);
        eval.setTaskId(sub.getTaskId());
        eval.setSubmissionId(sub.getId());
        eval.setStudentId(sub.getStudentId());
        eval.setTeacherId(teacherId);
        eval.setScore(score);
        eval.setFeedback(feedback == null ? "" : feedback);
        eval.setStatus("DRAFT");
        evaluationMapper.insert(eval);
        return eval.getId();
    }

    @Transactional(rollbackFor = Exception.class)
    public void confirmEvaluation(Long courseId, Long evalId, Long teacherId) {
        membershipService.requireTeacher(courseId, teacherId, "/api/course/" + courseId + "/evaluations/" + evalId + "/confirm");
        EvaluationDO eval = evaluationMapper.selectById(evalId);
        if (eval == null || !courseId.equals(eval.getCourseId())) {
            throw new ServiceException(CourseErrorCodeConstants.EVALUATION_NOT_EXISTS);
        }
        eval.setStatus("CONFIRMED");
        eval.setConfirmedAt(LocalDateTime.now());
        evaluationMapper.updateById(eval);

        TaskSubmissionDO sub = submissionMapper.selectById(eval.getSubmissionId());
        if (sub != null) {
            sub.setStatus("GRADED");
            submissionMapper.updateById(sub);
        }
    }

    // ========== 个人笔记 & 错题（严格仅本人可读写） ==========
    public List<NoteDO> listMyNotes(Long courseId, Long userId) {
        membershipService.requireMember(courseId, userId, "/api/course/" + courseId + "/notes");
        return noteMapper.selectListByCourseAndOwner(courseId, userId);
    }

    public NoteDO getNote(Long courseId, Long noteId, Long userId) {
        NoteDO note = noteMapper.selectById(noteId);
        if (note == null || !courseId.equals(note.getCourseId())) {
            membershipService.requireMember(courseId, userId, "/api/course/" + courseId + "/notes/" + noteId);
            return null;
        }
        membershipService.requireOwner(courseId, note.getOwnerId(), userId, "/api/course/" + courseId + "/notes/" + noteId);
        return note;
    }

    public Long createNote(Long courseId, Long userId, Long knowledgePointId, String title, String content) {
        membershipService.requireMember(courseId, userId, "/api/course/" + courseId + "/notes");
        NoteDO note = new NoteDO();
        note.setCourseId(courseId);
        note.setKnowledgePointId(knowledgePointId);
        note.setOwnerId(userId);
        note.setTitle(title);
        note.setContent(content == null ? "" : content);
        noteMapper.insert(note);
        return note.getId();
    }

    public List<WrongQuestionDO> listMyWrongQuestions(Long courseId, Long userId) {
        membershipService.requireMember(courseId, userId, "/api/course/" + courseId + "/wrong-questions");
        return wrongQuestionMapper.selectListByCourseAndOwner(courseId, userId);
    }

    public Long createWrongQuestion(Long courseId, Long userId, Long knowledgePointId,
                                    String question, String wrongAnswer, String correctAnswer, String analysis) {
        membershipService.requireMember(courseId, userId, "/api/course/" + courseId + "/wrong-questions");
        WrongQuestionDO wq = new WrongQuestionDO();
        wq.setCourseId(courseId);
        wq.setKnowledgePointId(knowledgePointId);
        wq.setOwnerId(userId);
        wq.setQuestion(question);
        wq.setWrongAnswer(wrongAnswer == null ? "" : wrongAnswer);
        wq.setCorrectAnswer(correctAnswer == null ? "" : correctAnswer);
        wq.setAnalysis(analysis == null ? "" : analysis);
        wrongQuestionMapper.insert(wq);
        return wq.getId();
    }

    // ========== 学习计划与调整日志 ==========
    public List<StudyPlanDO> listMyStudyPlans(Long courseId, Long userId) {
        membershipService.requireMember(courseId, userId, "/api/course/" + courseId + "/study-plans");
        return studyPlanMapper.selectListByCourseAndStudent(courseId, userId);
    }

    public Long createStudyPlan(Long courseId, Long userId, String title, String goal, Integer availableHoursPerWeek) {
        membershipService.requireMember(courseId, userId, "/api/course/" + courseId + "/study-plans");
        StudyPlanDO plan = new StudyPlanDO();
        plan.setCourseId(courseId);
        plan.setStudentId(userId);
        plan.setTitle(title);
        plan.setGoal(goal == null ? "" : goal);
        plan.setAvailableHoursPerWeek(availableHoursPerWeek == null ? 6 : availableHoursPerWeek);
        plan.setStatus("ACTIVE");
        studyPlanMapper.insert(plan);
        return plan.getId();
    }

    public Long proposePlanAdjustment(Long courseId, Long planId, Long userId,
                                      String triggerReason, String beforeSnapshot, String afterSnapshot) {
        StudyPlanDO plan = studyPlanMapper.selectById(planId);
        if (plan == null || !courseId.equals(plan.getCourseId())) {
            throw new ServiceException(CourseErrorCodeConstants.PLAN_NOT_EXISTS);
        }
        membershipService.requireOwnerOrTeacher(courseId, plan.getStudentId(), userId,
                "/api/course/" + courseId + "/study-plans/" + planId + "/adjustments");
        PlanAdjustmentLogDO log = new PlanAdjustmentLogDO();
        log.setCourseId(courseId);
        log.setPlanId(planId);
        log.setStudentId(plan.getStudentId());
        log.setTriggerReason(triggerReason);
        log.setBeforeSnapshot(beforeSnapshot == null ? "" : beforeSnapshot);
        log.setAfterSnapshot(afterSnapshot == null ? "" : afterSnapshot);
        log.setStatus("PROPOSED");
        adjustmentLogMapper.insert(log);
        return log.getId();
    }

    public void confirmPlanAdjustment(Long courseId, Long logId, Long studentId, String decision, String modifiedAfterSnapshot) {
        PlanAdjustmentLogDO log = adjustmentLogMapper.selectById(logId);
        if (log == null || !courseId.equals(log.getCourseId())) {
            throw new ServiceException(CourseErrorCodeConstants.PLAN_ADJUSTMENT_NOT_EXISTS);
        }
        // 严格要求计划所属学生本人确认或修改
        membershipService.requireOwner(courseId, log.getStudentId(), studentId,
                "/api/course/" + courseId + "/study-plans/adjustments/" + logId + "/confirm");
        String status = switch (decision == null ? "" : decision.toUpperCase()) {
            case "MODIFIED" -> "MODIFIED";
            case "REJECTED" -> "REJECTED";
            default -> "ACCEPTED";
        };
        if ("MODIFIED".equals(status) && modifiedAfterSnapshot != null) {
            log.setAfterSnapshot(modifiedAfterSnapshot);
        }
        log.setStatus(status);
        log.setConfirmedAt(LocalDateTime.now());
        adjustmentLogMapper.updateById(log);
    }
}
