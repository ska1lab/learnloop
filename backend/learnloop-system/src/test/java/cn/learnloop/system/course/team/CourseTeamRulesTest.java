package cn.learnloop.system.course.team;

import cn.learnloop.system.course.domain.team.bo.AddCollaboratorBO;
import cn.learnloop.system.course.domain.team.bo.HandoverLookupBO;
import cn.learnloop.system.course.domain.team.bo.HandoverTransferBO;
import cn.learnloop.system.course.domain.team.bo.TeacherLookupBO;
import cn.learnloop.system.course.domain.team.bo.TransferOwnerBO;
import cn.learnloop.system.course.domain.team.vo.TeacherMemberItemVO;
import cn.learnloop.system.course.service.team.CourseTeacherLookupRateLimiter;
import cn.learnloop.system.course.service.team.CourseTeamRules;
import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.GlobalErrorCodeConstants;
import cn.learnloop.framework.config.RedisConfig;
import org.junit.jupiter.api.Test;
import org.redisson.api.RScript;
import org.redisson.api.RedissonClient;
import org.redisson.client.codec.StringCodec;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 教师团队与异常交接纯规则及 Jackson 3 反序列化契约单测。
 */
class CourseTeamRulesTest {

    private final ObjectMapper objectMapper = JsonMapper.builder().build();

    @Test
    void sortedUniqueLockIdsDeduplicatesAndSortsAscending() {
        assertEquals(List.of(10L, 20L, 30L), CourseTeamRules.sortedUniqueLockIds(30L, 10L, 20L, 10L, null));
        assertEquals(List.of(5L), CourseTeamRules.sortedUniqueLockIds(5L, 5L));
        assertEquals(List.of(), CourseTeamRules.sortedUniqueLockIds(null, null));
    }

    @Test
    void normalizeUsernamePreservesLeadingZerosAndCaseFoldsOnlyForComparison() {
        assertEquals("00T10001", CourseTeamRules.trimUsername("  00T10001  "));
        assertTrue(CourseTeamRules.sameNormalizedUsername("  00t10001 ", "00T10001"));
        assertFalse(CourseTeamRules.sameNormalizedUsername("001001", "1001"));
        assertFalse(CourseTeamRules.sameNormalizedUsername("T10001", null));
    }

    @Test
    void parsePositiveUserIdRejectsMalformedStringsAndZero() {
        assertEquals(42L, CourseTeamRules.parsePositiveUserId("42"));
        assertNull(CourseTeamRules.parsePositiveUserId("0"));
        assertNull(CourseTeamRules.parsePositiveUserId("-1"));
        assertNull(CourseTeamRules.parsePositiveUserId("0012"));
        assertNull(CourseTeamRules.parsePositiveUserId("abc"));
        assertNull(CourseTeamRules.parsePositiveUserId(null));
    }

    @Test
    void normalizeHandoverReasonEnforcesTrimmedLengthBounds() {
        assertEquals("原负责人调离岗位", CourseTeamRules.normalizeHandoverReason("  原负责人调离岗位  "));
        assertNull(CourseTeamRules.normalizeHandoverReason("  短  "));
        assertNull(CourseTeamRules.normalizeHandoverReason("    "));
        assertNull(CourseTeamRules.normalizeHandoverReason("a".repeat(501)));
        assertEquals(500, CourseTeamRules.normalizeHandoverReason("a".repeat(500)).length());
    }

    @Test
    void jackson3CapturesUnknownFieldsOnAllTeamAndHandoverBOs() {
        TeacherLookupBO tLookup = objectMapper.readValue(
                "{\"username\":\"001001\",\"fuzzy\":true}", TeacherLookupBO.class);
        assertTrue(tLookup.hasUnknownFields());

        AddCollaboratorBO add = objectMapper.readValue(
                "{\"userId\":\"10\",\"username\":\"001001\",\"memberRole\":\"STUDENT\"}", AddCollaboratorBO.class);
        assertTrue(add.hasUnknownFields());

        TransferOwnerBO transfer = objectMapper.readValue(
                "{\"targetUserId\":\"12\",\"version\":2,\"ownerUserId\":\"99\"}", TransferOwnerBO.class);
        assertTrue(transfer.hasUnknownFields());

        HandoverLookupBO hLookup = objectMapper.readValue(
                "{\"username\":\"T10002\",\"status\":\"ONGOING\"}", HandoverLookupBO.class);
        assertTrue(hLookup.hasUnknownFields());

        HandoverTransferBO hTransfer = objectMapper.readValue(
                "{\"targetUserId\":\"12\",\"reason\":\"原负责人已离职交接\",\"version\":3,\"status\":\"ONGOING\"}",
                HandoverTransferBO.class);
        assertTrue(hTransfer.hasUnknownFields());
    }

    @Test
    void teacherMemberItemSerializesIsOwnerFieldName() {
        TeacherMemberItemVO vo = new TeacherMemberItemVO();
        vo.setUserId("2");
        vo.setUsername("T10001");
        vo.setOwner(true);

        String json = objectMapper.writeValueAsString(vo);
        assertTrue(json.contains("\"isOwner\":true"), "expected isOwner property in JSON: " + json);
        assertFalse(json.contains("\"owner\":"), "unexpected bare owner property in JSON: " + json);
    }

    @Test
    void rateLimiterFailsClosedWith503WhenRedisReturnsNull() {
        RedissonClient redisson = mock(RedissonClient.class);
        RScript script = mock(RScript.class);
        when(redisson.getScript(StringCodec.INSTANCE)).thenReturn(script);
        when(script.eval(any(RScript.Mode.class), anyString(), any(RScript.ReturnType.class), anyList(), any()))
                .thenReturn(null);

        CourseTeacherLookupRateLimiter limiter = new CourseTeacherLookupRateLimiter(
                redisson, new RedisConfig.RedisProperties(), 30, Duration.ofMinutes(10), 60, Duration.ofMinutes(10));
        ServiceException ex = assertThrows(ServiceException.class,
                () -> limiter.consumeTeacherLookup(10L, "127.0.0.1"));
        assertEquals(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE.code(), ex.getCode());
    }
}
