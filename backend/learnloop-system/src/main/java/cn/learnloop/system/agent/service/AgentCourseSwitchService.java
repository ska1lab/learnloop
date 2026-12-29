package cn.learnloop.system.agent.service;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.AgentErrorCodeConstants;
import cn.learnloop.system.agent.config.AgentProperties;
import cn.learnloop.system.agent.domain.entity.CourseAiSetting;
import cn.learnloop.system.agent.mapper.CourseAiSettingMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;

/**
 * M4 课程 AI 总开关与平台开关读取；无课程设置行时默认开启。
 */
@Service
@RequiredArgsConstructor
public class AgentCourseSwitchService {

    private final AgentProperties properties;
    private final CourseAiSettingMapper settingMapper;

    public boolean isEnabled(Long courseId) {
        if (!properties.isEnabled()) {
            return false;
        }
        try {
            CourseAiSetting setting = settingMapper.selectByCourseId(courseId);
            return setting == null || !Boolean.FALSE.equals(setting.getAgentEnabled());
        } catch (DataAccessException ex) {
            throw new ServiceException(503, "服务暂不可用");
        }
    }

    public void requireEnabled(Long courseId) {
        if (!isEnabled(courseId)) {
            throw new ServiceException(AgentErrorCodeConstants.AGENT_DISABLED);
        }
    }
}
