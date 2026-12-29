package cn.learnloop.system.agent.record;

import java.util.List;

public interface ILearningRecordService {
    record SummaryVO(String id, String type, String title, String body) {}
    record ListVO(boolean readOnly, List<SummaryVO> items) {}
    ListVO list(RecordRequest request);
    LearningRecordVO get(RecordRequest request, Long id);
    LearningRecordVO save(RecordRequest request, Long id, LearningRecordBO body);
    boolean delete(RecordRequest request, Long id, int version);
}
