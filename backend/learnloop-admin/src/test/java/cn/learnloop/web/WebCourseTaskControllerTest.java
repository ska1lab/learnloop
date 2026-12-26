package cn.learnloop.web;

import cn.learnloop.common.pojo.PageResult;
import cn.learnloop.framework.handler.GlobalExceptionHandler;
import cn.learnloop.system.course.domain.task.CourseTaskDetailVO;
import cn.learnloop.system.course.domain.task.CourseTaskPageQueryBO;
import cn.learnloop.system.course.domain.task.CourseTaskProgressQueryBO;
import cn.learnloop.system.course.domain.task.CourseTaskProgressVO;
import cn.learnloop.system.course.domain.task.CourseTaskPublishPreviewVO;
import cn.learnloop.system.course.domain.task.CreateCourseTaskBO;
import cn.learnloop.system.course.domain.task.PublishCourseTaskBO;
import cn.learnloop.system.course.domain.task.UpdateCourseTaskBO;
import cn.learnloop.system.course.domain.task.WithdrawCourseTaskBO;
import cn.learnloop.system.course.service.task.ICourseTaskService;
import cn.learnloop.web.controller.web.WebCourseTaskController;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.lang.reflect.Method;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class WebCourseTaskControllerTest {

    private ICourseTaskService taskService;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        taskService = mock(ICourseTaskService.class);
        mockMvc = MockMvcBuilders.standaloneSetup(new WebCourseTaskController(taskService))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    void declaresExplicitPreAuthorizeAnnotationsForDraftEndpoints() throws Exception {
        Method page = WebCourseTaskController.class.getMethod(
                "pageTasks", Long.class, CourseTaskPageQueryBO.class,
                HttpServletRequest.class, HttpServletResponse.class);
        assertEquals("@ss.hasPermission('course:task:list')", page.getAnnotation(PreAuthorize.class).value());

        Method detail = WebCourseTaskController.class.getMethod(
                "getTaskDetail", Long.class, Long.class,
                HttpServletRequest.class, HttpServletResponse.class);
        assertEquals("@ss.hasPermission('course:task:query')", detail.getAnnotation(PreAuthorize.class).value());

        Method create = WebCourseTaskController.class.getMethod(
                "createDraft", Long.class, CreateCourseTaskBO.class, String.class,
                HttpServletRequest.class, HttpServletResponse.class);
        assertEquals("@ss.hasPermission('course:task:create')", create.getAnnotation(PreAuthorize.class).value());

        Method update = WebCourseTaskController.class.getMethod(
                "updateDraft", Long.class, Long.class, UpdateCourseTaskBO.class,
                HttpServletRequest.class, HttpServletResponse.class);
        assertEquals("@ss.hasPermission('course:task:update')", update.getAnnotation(PreAuthorize.class).value());

        Method del = WebCourseTaskController.class.getMethod(
                "deleteDraft", Long.class, Long.class, Integer.class,
                HttpServletRequest.class, HttpServletResponse.class);
        assertEquals("@ss.hasPermission('course:task:delete')", del.getAnnotation(PreAuthorize.class).value());

        Method preview = WebCourseTaskController.class.getMethod(
                "getPublishPreview", Long.class, Long.class,
                HttpServletRequest.class, HttpServletResponse.class);
        assertEquals("@ss.hasPermission('course:task:query')", preview.getAnnotation(PreAuthorize.class).value());

        Method publish = WebCourseTaskController.class.getMethod(
                "publishTask", Long.class, Long.class, PublishCourseTaskBO.class,
                HttpServletRequest.class, HttpServletResponse.class);
        assertEquals("@ss.hasPermission('course:task:publish')", publish.getAnnotation(PreAuthorize.class).value());

        Method withdraw = WebCourseTaskController.class.getMethod(
                "withdrawTask", Long.class, Long.class, WithdrawCourseTaskBO.class,
                HttpServletRequest.class, HttpServletResponse.class);
        assertEquals("@ss.hasPermission('course:task:withdraw')", withdraw.getAnnotation(PreAuthorize.class).value());

        Method copy = WebCourseTaskController.class.getMethod(
                "copyTask", Long.class, Long.class, String.class,
                HttpServletRequest.class, HttpServletResponse.class);
        assertEquals("@ss.hasPermission('course:task:create')", copy.getAnnotation(PreAuthorize.class).value());

        Method progress = WebCourseTaskController.class.getMethod(
                "getTaskProgress", Long.class, Long.class, CourseTaskProgressQueryBO.class,
                HttpServletRequest.class, HttpServletResponse.class);
        assertEquals("@ss.hasPermission('course:task:progress')", progress.getAnnotation(PreAuthorize.class).value());
    }

    @Test
    void setsNoStoreHeadersAndDelegatesCrudEndpoints() throws Exception {
        when(taskService.pageTasks(any(), eq(10L), any(), any(), any())).thenReturn(PageResult.empty(0L));
        mockMvc.perform(get("/api/web/courses/10/tasks"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(header().string(HttpHeaders.PRAGMA, "no-cache"))
                .andExpect(jsonPath("$.code").value(0));

        CourseTaskDetailVO created = new CourseTaskDetailVO();
        created.setId("55");
        created.setCourseId("10");
        created.setStatus("DRAFT");
        created.setVersion(1);
        when(taskService.createDraft(any(), eq(10L), any(), eq("tk-1"), any(), any())).thenReturn(created);
        mockMvc.perform(post("/api/web/courses/10/tasks")
                        .header("Idempotency-Key", "tk-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"草稿\"}"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.data.id").value("55"));

        when(taskService.updateDraft(any(), eq(10L), eq(55L), any(), any(), any())).thenReturn(created);
        mockMvc.perform(patch("/api/web/courses/10/tasks/55")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"version\":1,\"title\":\"更新\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));

        mockMvc.perform(delete("/api/web/courses/10/tasks/55").param("version", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));
        verify(taskService).deleteDraft(any(), eq(10L), eq(55L), eq(1), any(), any());

        CourseTaskPublishPreviewVO previewVO = new CourseTaskPublishPreviewVO();
        previewVO.setTaskId("55");
        previewVO.setCourseId("10");
        previewVO.setCanPublish(true);
        when(taskService.getPublishPreview(any(), eq(10L), eq(55L), any(), any())).thenReturn(previewVO);
        mockMvc.perform(get("/api/web/courses/10/tasks/55/publish-preview"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.data.canPublish").value(true));

        when(taskService.publishTask(any(), eq(10L), eq(55L), any(), any(), any())).thenReturn(created);
        mockMvc.perform(post("/api/web/courses/10/tasks/55/publish")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"version\":1}"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.code").value(0));

        CourseTaskDetailVO withdrawn = new CourseTaskDetailVO();
        withdrawn.setId("55");
        withdrawn.setStatus("WITHDRAWN");
        withdrawn.setVersion(3);
        when(taskService.withdrawTask(any(), eq(10L), eq(55L), any(), any(), any())).thenReturn(withdrawn);
        mockMvc.perform(post("/api/web/courses/10/tasks/55/withdraw")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"version\":2,\"reason\":\"内容有误\"}"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.data.status").value("WITHDRAWN"));
        // 缺少撤回原因由 Bean Validation 拒绝（不进入 service）
        mockMvc.perform(post("/api/web/courses/10/tasks/55/withdraw")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"version\":2}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(400));

        CourseTaskDetailVO copied = new CourseTaskDetailVO();
        copied.setId("56");
        copied.setCourseId("10");
        copied.setStatus("DRAFT");
        copied.setVersion(1);
        when(taskService.copyTask(any(), eq(10L), eq(55L), eq("copy-key-1"), any(), any())).thenReturn(copied);
        mockMvc.perform(post("/api/web/courses/10/tasks/55/copy")
                        .header("Idempotency-Key", "copy-key-1"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.data.id").value("56"))
                .andExpect(jsonPath("$.data.status").value("DRAFT"));
        verify(taskService).copyTask(any(), eq(10L), eq(55L), eq("copy-key-1"), any(), any());

        CourseTaskProgressVO progressVO = new CourseTaskProgressVO();
        progressVO.setTaskId("55");
        progressVO.setReadOnly(true);
        when(taskService.getTaskProgress(any(), eq(10L), eq(55L), any(), any(), any())).thenReturn(progressVO);
        mockMvc.perform(get("/api/web/courses/10/tasks/55/progress")
                        .param("pageNo", "1")
                        .param("pageSize", "10")
                        .param("completion", "COMPLETED"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.data.readOnly").value(true));
    }
}
