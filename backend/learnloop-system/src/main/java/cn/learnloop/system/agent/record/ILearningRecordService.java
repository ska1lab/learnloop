package cn.learnloop.system.agent.record;

import java.util.List;

public interface ILearningRecordService {
    record SummaryVO(String id, String type, String title, String body) {}
    record ListVO(boolean readOnly, List<SummaryVO> items) {}
    default ListVO list(RecordRequest request) { return list(request, null); }
    ListVO list(RecordRequest request, String pointId);
    LearningRecordVO get(RecordRequest request, Long id);
    LearningRecordVO save(RecordRequest request, Long id, LearningRecordBO body);
    boolean delete(RecordRequest request, Long id, int version);
}
