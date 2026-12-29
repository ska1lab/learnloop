package cn.learnloop.system.agent.record;

import java.time.LocalDateTime;

public record LearningRecord(Long id, String type, String title, String body, String wrongAnswer,
                             String analysis, Long pointId, Integer version, LocalDateTime createTime,
                             LocalDateTime updateTime, Long acceptedDraftId) {}
