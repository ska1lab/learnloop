package cn.learnloop.system.agent.record;

import java.time.Instant;

public record LearningRecordVO(String id, String type, String title, String body, String wrongAnswer,
                               String analysis, String pointId, Integer version, Instant createTime,
                               Instant updateTime, String generated, java.util.List<RecordCitationVO> citations) {}
