package cn.learnloop.system.agent.record;

import java.time.LocalDateTime;

public record LearningRecordVO(String id, String type, String title, String body, String wrongAnswer,
                               String analysis, String pointId, Integer version, LocalDateTime createTime,
                               LocalDateTime updateTime, String generated, java.util.List<RecordCitationVO> citations) {}
