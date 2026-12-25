package cn.learnloop.system.course.service.team;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.GlobalErrorCodeConstants;
import cn.learnloop.system.course.domain.vo.CourseLifecycleRecordVO;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

/**
 * 教师团队与异常交接共享内部工具（fail-closed 解析课程生命周期历史）。
 */
final class CourseTeamSupport {

    private static final TypeReference<List<CourseLifecycleRecordVO>> HISTORY_LIST_TYPE = new TypeReference<>() {
    };

    private CourseTeamSupport() {
    }

    static LocalDateTime nowUtcMicros(Clock clock) {
        return LocalDateTime.now(clock.withZone(ZoneOffset.UTC)).truncatedTo(ChronoUnit.MICROS);
    }

    static String appendHistoryFailClosed(ObjectMapper objectMapper,
                                          String existingJson,
                                          CourseLifecycleRecordVO record) {
        List<CourseLifecycleRecordVO> list = new ArrayList<>();
        if (existingJson != null && !existingJson.isBlank()) {
            try {
                List<CourseLifecycleRecordVO> parsed = objectMapper.readValue(existingJson, HISTORY_LIST_TYPE);
                if (parsed != null) {
                    list.addAll(parsed);
                }
            } catch (Exception ex) {
                throw new ServiceException(GlobalErrorCodeConstants.INTERNAL_SERVER_ERROR, "课程变更历史解析失败");
            }
        }
        list.add(record);
        return objectMapper.writeValueAsString(list);
    }
}
