package cn.learnloop.web;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.CourseErrorCodeConstants;
import cn.learnloop.common.exception.enums.GlobalErrorCodeConstants;
import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.system.course.domain.bo.CreateCourseBO;
import cn.learnloop.system.course.domain.bo.UpdateCourseBO;
import cn.learnloop.system.course.domain.team.bo.AddCollaboratorBO;
import cn.learnloop.system.course.domain.team.bo.HandoverLookupBO;
import cn.learnloop.system.course.domain.team.bo.HandoverPageQueryBO;
import cn.learnloop.system.course.domain.team.bo.HandoverTransferBO;
import cn.learnloop.system.course.domain.team.bo.TeacherLookupBO;
import cn.learnloop.system.course.domain.team.bo.TeacherMemberEventPageQueryBO;
import cn.learnloop.system.course.domain.team.bo.TransferOwnerBO;
import cn.learnloop.system.course.domain.team.vo.CourseHandoverResultVO;
import cn.learnloop.system.course.domain.team.vo.CourseTransferResultVO;
import cn.learnloop.system.course.domain.team.vo.TeacherLookupVO;
import cn.learnloop.system.course.domain.vo.CourseDetailVO;
import cn.learnloop.system.course.service.lifecycle.ICourseService;
import cn.learnloop.system.course.service.team.ICourseHandoverService;
import cn.learnloop.system.course.service.team.ICourseTeacherTeamService;
import cn.learnloop.system.system.domain.entity.SysUser;
import cn.learnloop.system.system.mapper.SysUserMapper;
import cn.learnloop.system.system.service.auth.AuditLogService;
import cn.learnloop.system.system.service.auth.HttpRequestMeta;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 真实 PostgreSQL + Redis 集成测试（Issue #72：教师团队、并发转让、异常交接与收权补偿）。
 * <p>并行开发阶段不执行，由主控集成阶段设置隔离 DB_URL / DB_PASSWORD / REDIS_DATABASE 后串行补跑。</p>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@EnabledIfEnvironmentVariable(named = "DB_PASSWORD", matches = ".+")
class CourseTeacherTeamHandoverPostgresTest {

    private static final HttpRequestMeta META = new HttpRequestMeta("127.0.0.1", "IntegrationTest", "IntegrationTest");
    private static final String REDIS_PREFIX = "learnloop:it:m2team:" + UUID.randomUUID().toString().replace("-", "").substring(0, 8) + ":";

    @DynamicPropertySource
    static void registerProperties(DynamicPropertyRegistry registry) {
        String dbUrl = System.getenv("DB_URL");
        if (dbUrl != null && !dbUrl.isBlank()) {
            registry.add("spring.datasource.url", () -> dbUrl);
        }
        registry.add("spring.datasource.password", () -> System.getenv("DB_PASSWORD"));
        registry.add("learnloop.retention.enabled", () -> "false");
        registry.add("learnloop.bootstrap.admin.username", () -> "");
        registry.add("learnloop.bootstrap.admin.password", () -> "");
        registry.add("learnloop.redis.key-prefix", () -> REDIS_PREFIX);
    }

    @Autowired
    private ICourseService courseService;
    @Autowired
    private ICourseTeacherTeamService teacherTeamService;
    @Autowired
    private ICourseHandoverService handoverService;
    @Autowired
    private SysUserMapper sysUserMapper;
    @Autowired
    private AuditLogService auditLogService;
    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void concurrentOwnerTransferAllowsOnlySingleOwnerAndRollsBackLoser() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        SeedUser owner = seedUser("T72OWN_" + suffix, "teacher", Set.of("teacher"));
        SeedUser collabA = seedUser("00T72A_" + suffix, "teacher", Set.of("teacher"));
        SeedUser collabB = seedUser("00T72B_" + suffix, "teacher", Set.of("teacher"));

        CourseDetailVO course = createCourse(owner.loginUser, "并发转让课-" + suffix, "1班");
        Long courseId = Long.parseLong(course.getId());

        addCollab(owner.loginUser, courseId, collabA);
        addCollab(owner.loginUser, courseId, collabB);

        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger successCount = new AtomicInteger(0);
        AtomicInteger conflictCount = new AtomicInteger(0);

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<?> f1 = pool.submit(() -> {
                ready.countDown();
                try {
                    start.await(5, TimeUnit.SECONDS);
                    TransferOwnerBO bo = new TransferOwnerBO();
                    bo.setTargetUserId(String.valueOf(collabA.userId));
                    bo.setVersion(course.getVersion());
                    teacherTeamService.transferOwner(owner.loginUser, courseId, bo, META, "/transfer");
                    successCount.incrementAndGet();
                } catch (ServiceException ex) {
                    if (CourseErrorCodeConstants.COURSE_VERSION_CONFLICT.code().equals(ex.getCode())
                            || GlobalErrorCodeConstants.FORBIDDEN.code().equals(ex.getCode())) {
                        conflictCount.incrementAndGet();
                    }
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                }
            });
            Future<?> f2 = pool.submit(() -> {
                ready.countDown();
                try {
                    start.await(5, TimeUnit.SECONDS);
                    TransferOwnerBO bo = new TransferOwnerBO();
                    bo.setTargetUserId(String.valueOf(collabB.userId));
                    bo.setVersion(course.getVersion());
                    teacherTeamService.transferOwner(owner.loginUser, courseId, bo, META, "/transfer");
                    successCount.incrementAndGet();
                } catch (ServiceException ex) {
                    if (CourseErrorCodeConstants.COURSE_VERSION_CONFLICT.code().equals(ex.getCode())
                            || GlobalErrorCodeConstants.FORBIDDEN.code().equals(ex.getCode())) {
                        conflictCount.incrementAndGet();
                    }
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                }
            });
            assertTrue(ready.await(5, TimeUnit.SECONDS));
            start.countDown();
            f1.get(15, TimeUnit.SECONDS);
            f2.get(15, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }

        assertEquals(1, successCount.get());
        assertEquals(1, conflictCount.get());

        Long finalOwnerId = jdbcTemplate.queryForObject("SELECT owner_user_id FROM course WHERE id = ?", Long.class, courseId);
        assertTrue(Set.of(collabA.userId, collabB.userId).contains(finalOwnerId));
        Integer finalVersion = jdbcTemplate.queryForObject("SELECT version FROM course WHERE id = ?", Integer.class, courseId);
        assertEquals(course.getVersion() + 1, finalVersion);

        Integer transferEventCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM course_member_event WHERE course_id = ? AND event_type IN ('OWNER_TRANSFERRED_OUT','OWNER_TRANSFERRED_IN')",
                Integer.class, courseId);
        assertEquals(2, transferEventCount);
    }

    @Test
    void handoverPreservesArchivedStateAndBlocksDualRoleTeacher() {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        SeedUser owner = seedUser("T72HO_" + suffix, "teacher", Set.of("teacher"));
        SeedUser dualTeacher = seedUser("T72DUAL_" + suffix, "teacher", Set.of("teacher", "admin"));
        SeedUser target = seedUser("T72NEW_" + suffix, "teacher", Set.of("teacher"));
        SeedUser admin = seedUser("A72IND_" + suffix, "admin", Set.of("admin"));

        CourseDetailVO course = createCourse(owner.loginUser, "异常交接课-" + suffix, "2班");
        Long courseId = Long.parseLong(course.getId());
        var openBo = new cn.learnloop.system.course.domain.bo.CourseVersionBO();
        openBo.setVersion(course.getVersion());
        CourseDetailVO ongoing = courseService.openCourse(owner.loginUser, courseId, openBo, META, "/open");
        var archiveBo = new cn.learnloop.system.course.domain.bo.CourseVersionBO();
        archiveBo.setVersion(ongoing.getVersion());
        CourseDetailVO archived = courseService.archiveCourse(owner.loginUser, courseId, archiveBo, META, "/archive");

        // Disable owner
        jdbcTemplate.update("UPDATE sys_user SET status = 'DISABLED' WHERE id = ?", owner.userId);

        // Dual-role teacher denied
        assertThrows(ServiceException.class,
                () -> handoverService.pagePendingHandovers(dualTeacher.loginUser, new HandoverPageQueryBO(), META, "/handovers"));

        HandoverLookupBO lookupBo = new HandoverLookupBO();
        lookupBo.setUsername(target.username);
        assertNotNull(handoverService.lookupHandoverTarget(admin.loginUser, courseId, lookupBo, META, "/lookup"));

        HandoverTransferBO transferBo = new HandoverTransferBO();
        transferBo.setTargetUserId(String.valueOf(target.userId));
        transferBo.setVersion(archived.getVersion());
        transferBo.setReason("原负责人停用异常交接验收");
        CourseHandoverResultVO res = handoverService.executeHandover(admin.loginUser, courseId, transferBo, META, "/transfer");
        assertEquals("ARCHIVED", res.getStatus());

        // Re-enable old owner must NOT restore ownership
        jdbcTemplate.update("UPDATE sys_user SET status = 'ENABLED' WHERE id = ?", owner.userId);
        Long currentOwnerId = jdbcTemplate.queryForObject("SELECT owner_user_id FROM course WHERE id = ?", Long.class, courseId);
        assertEquals(target.userId, currentOwnerId);
        String currentStatus = jdbcTemplate.queryForObject("SELECT status FROM course WHERE id = ?", String.class, courseId);
        assertEquals("ARCHIVED", currentStatus);

        // Admin still has NO teaching data access
        ServiceException forbidden = assertThrows(ServiceException.class,
                () -> courseService.getCourseDetail(admin.loginUser, courseId, META, "/api/web/courses/" + courseId));
        assertEquals(GlobalErrorCodeConstants.FORBIDDEN.code(), forbidden.getCode());
    }

    @Test
    void emergencyRemovalFlushesAuditOutboxAndPreservesOtherCourseAccess() {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        SeedUser owner = seedUser("T72RM_" + suffix, "teacher", Set.of("teacher"));
        SeedUser collab = seedUser("T72CL_" + suffix, "teacher", Set.of("teacher"));
        CourseDetailVO c1 = createCourse(owner.loginUser, "收权课1-" + suffix, "1班");
        CourseDetailVO c2 = createCourse(owner.loginUser, "收权课2-" + suffix, "2班");
        Long c1Id = Long.parseLong(c1.getId());
        Long c2Id = Long.parseLong(c2.getId());

        addCollab(owner.loginUser, c1Id, collab);
        addCollab(owner.loginUser, c2Id, collab);

        teacherTeamService.removeCollaborator(owner.loginUser, c1Id, collab.userId, META, "/remove");
        auditLogService.flushOutboxBatch(20);

        assertThrows(ServiceException.class,
                () -> courseService.getCourseDetail(collab.loginUser, c1Id, META, "/c1"));
        CourseDetailVO stillOk = courseService.getCourseDetail(collab.loginUser, c2Id, META, "/c2");
        assertEquals(c2.getId(), stillOk.getId());

        Integer auditCnt = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM sys_audit_log WHERE event_type = 'COURSE_TEACHER_REMOVED' AND target_user_id = ?",
                Integer.class, collab.userId);
        assertEquals(1, auditCnt);
    }

    @Test
    void handoverAndOwnerReEnableRaceWithoutDeadlockOrInvalidState() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        SeedUser owner = seedUser("T72RC_" + suffix, "teacher", Set.of("teacher"));
        SeedUser target = seedUser("T72RT_" + suffix, "teacher", Set.of("teacher"));
        SeedUser admin = seedUser("A72RC_" + suffix, "admin", Set.of("admin"));

        CourseDetailVO course = createCourse(owner.loginUser, "并发交接竞态-" + suffix, "1班");
        Long courseId = Long.parseLong(course.getId());
        jdbcTemplate.update("UPDATE sys_user SET status = 'DISABLED' WHERE id = ?", owner.userId);

        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger handoverSuccess = new AtomicInteger(0);
        AtomicInteger handoverChanged = new AtomicInteger(0);

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<?> fHandover = pool.submit(() -> {
                ready.countDown();
                try {
                    start.await(5, TimeUnit.SECONDS);
                    HandoverTransferBO bo = new HandoverTransferBO();
                    bo.setTargetUserId(String.valueOf(target.userId));
                    bo.setVersion(course.getVersion());
                    bo.setReason("并发交接与恢复启用竞态验证");
                    handoverService.executeHandover(admin.loginUser, courseId, bo, META, "/handover");
                    handoverSuccess.incrementAndGet();
                } catch (ServiceException ex) {
                    if (CourseErrorCodeConstants.COURSE_HANDOVER_CONDITION_CHANGED.code().equals(ex.getCode())) {
                        handoverChanged.incrementAndGet();
                    }
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                }
            });
            Future<?> fReEnable = pool.submit(() -> {
                ready.countDown();
                try {
                    start.await(5, TimeUnit.SECONDS);
                    jdbcTemplate.update("UPDATE sys_user SET status = 'ENABLED' WHERE id = ?", owner.userId);
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                }
            });
            assertTrue(ready.await(5, TimeUnit.SECONDS));
            start.countDown();
            fHandover.get(15, TimeUnit.SECONDS);
            fReEnable.get(15, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }

        assertEquals(1, handoverSuccess.get() + handoverChanged.get());
        Long finalOwner = jdbcTemplate.queryForObject("SELECT owner_user_id FROM course WHERE id = ?", Long.class, courseId);
        if (handoverSuccess.get() == 1) {
            assertEquals(target.userId, finalOwner);
        } else {
            assertEquals(owner.userId, finalOwner);
        }
    }

    @Test
    void collaboratorPermissionsOwnerSelfLeaveAndDuplicateTransferHandoverRejection() {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        SeedUser owner = seedUser("T72B1_" + suffix, "teacher", Set.of("teacher"));
        SeedUser collab = seedUser("T72B2_" + suffix, "teacher", Set.of("teacher"));
        SeedUser conflictTarget = seedUser("T72B3_" + suffix, "teacher", Set.of("teacher"));
        SeedUser admin = seedUser("A72B4_" + suffix, "admin", Set.of("admin"));

        String courseName = "重复冲突课-" + suffix;
        CourseDetailVO course = createCourse(owner.loginUser, courseName, "1班");
        Long courseId = Long.parseLong(course.getId());
        addCollab(owner.loginUser, courseId, collab);
        addCollab(owner.loginUser, courseId, conflictTarget);

        // B01: collaborator can read course & list events, but cannot update course or manage team
        assertNotNull(courseService.getCourseDetail(collab.loginUser, courseId, META, "/c"));
        assertTrue(teacherTeamService.pageMemberEvents(collab.loginUser, courseId, new TeacherMemberEventPageQueryBO(), META, "/events").getTotal() >= 2);
        UpdateCourseBO updateBo = new UpdateCourseBO();
        updateBo.setVersion(course.getVersion());
        updateBo.setName("越权修改");
        ServiceException collabUpdateDenied = assertThrows(ServiceException.class,
                () -> courseService.updateCourse(collab.loginUser, courseId, updateBo, META, "/update"));
        assertEquals(GlobalErrorCodeConstants.FORBIDDEN.code(), collabUpdateDenied.getCode());

        // B02: owner direct leave rejected -> 200102
        ServiceException ownerLeaveEx = assertThrows(ServiceException.class,
                () -> teacherTeamService.leaveCourse(owner.loginUser, courseId, META, "/leave"));
        assertEquals(CourseErrorCodeConstants.COURSE_MEMBER_CONDITION_NOT_MET.code(), ownerLeaveEx.getCode());

        // B04: normal transfer duplicate offering rejected with 200001 and zero partial writes
        createCourse(conflictTarget.loginUser, courseName, "1班");
        TransferOwnerBO dupTransfer = new TransferOwnerBO();
        dupTransfer.setTargetUserId(String.valueOf(conflictTarget.userId));
        dupTransfer.setVersion(course.getVersion());
        ServiceException dupTransferEx = assertThrows(ServiceException.class,
                () -> teacherTeamService.transferOwner(owner.loginUser, courseId, dupTransfer, META, "/transfer"));
        assertEquals(CourseErrorCodeConstants.COURSE_DUPLICATE_OFFERING.code(), dupTransferEx.getCode());
        assertEquals(owner.userId, jdbcTemplate.queryForObject("SELECT owner_user_id FROM course WHERE id = ?", Long.class, courseId));

        // B04: handover duplicate offering rejected with 200702 and zero partial writes
        jdbcTemplate.update("UPDATE sys_user SET status = 'DISABLED' WHERE id = ?", owner.userId);
        HandoverTransferBO dupHandover = new HandoverTransferBO();
        dupHandover.setTargetUserId(String.valueOf(conflictTarget.userId));
        dupHandover.setVersion(course.getVersion());
        dupHandover.setReason("重复开课异常交接冲突测试");
        ServiceException dupHandoverEx = assertThrows(ServiceException.class,
                () -> handoverService.executeHandover(admin.loginUser, courseId, dupHandover, META, "/handover"));
        assertEquals(CourseErrorCodeConstants.COURSE_HANDOVER_DUPLICATE_OFFERING.code(), dupHandoverEx.getCode());
        assertEquals(owner.userId, jdbcTemplate.queryForObject("SELECT owner_user_id FROM course WHERE id = ?", Long.class, courseId));

        // Re-enable owner, transfer to non-conflicting collab, then old owner leaves and loses access
        jdbcTemplate.update("UPDATE sys_user SET status = 'ENABLED' WHERE id = ?", owner.userId);
        TransferOwnerBO okTransfer = new TransferOwnerBO();
        okTransfer.setTargetUserId(String.valueOf(collab.userId));
        okTransfer.setVersion(course.getVersion());
        CourseTransferResultVO transferRes = teacherTeamService.transferOwner(owner.loginUser, courseId, okTransfer, META, "/transfer");
        assertEquals(String.valueOf(collab.userId), transferRes.getNewOwnerUserId());

        teacherTeamService.leaveCourse(owner.loginUser, courseId, META, "/leave");
        auditLogService.flushOutboxBatch(20);
        auditLogService.flushOutboxBatch(20); // idempotent replay
        assertThrows(ServiceException.class,
                () -> courseService.getCourseDetail(owner.loginUser, courseId, META, "/c"));
        Integer leaveAuditCount = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM sys_audit_log WHERE event_type = 'COURSE_TEACHER_LEFT' AND actor_user_id = ?",
                Integer.class, owner.userId);
        assertEquals(1, leaveAuditCount);
    }

    private void addCollab(LoginUser owner, Long courseId, SeedUser target) {
        TeacherLookupBO lookup = new TeacherLookupBO();
        lookup.setUsername(target.username);
        TeacherLookupVO vo = teacherTeamService.lookupTeacher(owner, courseId, lookup, META, "/lookup");
        AddCollaboratorBO add = new AddCollaboratorBO();
        add.setUserId(vo.getUserId());
        add.setUsername(vo.getUsername());
        teacherTeamService.addCollaborator(owner, courseId, add, META, "/add");
    }

    private CourseDetailVO createCourse(LoginUser owner, String name, String className) {
        CreateCourseBO bo = new CreateCourseBO();
        bo.setName(name);
        bo.setClassName(className);
        bo.setAcademicYear(2026);
        bo.setTerm("FIRST");
        return courseService.createCourse(owner, bo, null, META, "/api/web/courses");
    }

    private SeedUser seedUser(String username, String userType, Set<String> roleCodes) {
        SysUser user = new SysUser();
        user.setUsername(username);
        user.setPasswordHash("$2a$10$dummyhashvalue000000000000000000000000000000000000000");
        user.setRealName("测试_" + username);
        user.setUserType(userType);
        user.setStatus("ENABLED");
        user.setMustChangePassword(false);
        user.setCredentialVersion(1L);
        sysUserMapper.insert(user);

        for (String roleCode : roleCodes) {
            Long roleId = jdbcTemplate.queryForObject("SELECT id FROM sys_role WHERE role_code = ?", Long.class, roleCode);
            jdbcTemplate.update("INSERT INTO sys_user_role (user_id, role_id) VALUES (?, ?)", user.getId(), roleId);
        }

        LocalDateTime nowUtc = LocalDateTime.now(ZoneOffset.UTC);
        Long sessionId = jdbcTemplate.queryForObject(
                "INSERT INTO sys_session (user_id, client_type, login_at, last_active_at, expires_at) VALUES (?, 'Web', ?, ?, ?) RETURNING id",
                Long.class, user.getId(), nowUtc, nowUtc, nowUtc.plusHours(2));

        List<String> perms = jdbcTemplate.queryForList(
                "SELECT p.permission_code FROM sys_user_role ur JOIN sys_role_permission rp ON rp.role_id = ur.role_id JOIN sys_permission p ON p.id = rp.permission_id WHERE ur.user_id = ?",
                String.class, user.getId());
        LoginUser loginUser = new LoginUser();
        loginUser.setUserId(user.getId());
        loginUser.setSessionId(sessionId);
        loginUser.setUserType(userType);
        loginUser.setClientType("Web");
        loginUser.setRoles(roleCodes);
        loginUser.setPermissions(Set.copyOf(perms));
        return new SeedUser(user.getId(), username, loginUser);
    }

    private record SeedUser(Long userId, String username, LoginUser loginUser) {
    }
}
