package cn.learnloop.system.agent.record;

import java.time.LocalDateTime;

public record RecordDraft(Long id, Long recordId, Integer recordVersion, Integer pointVersion,
                          LocalDateTime memberJoinedAt, LocalDateTime expiresAt, String status,
                          String originalText, String finalText) {}
