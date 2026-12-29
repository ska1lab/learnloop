package cn.learnloop.system.agent.record;

import java.util.List;

public interface ILearningRecordService {
    List<LearningRecordVO> list(RecordRequest request);
    LearningRecordVO get(RecordRequest request, Long id);
    LearningRecordVO save(RecordRequest request, Long id, LearningRecordBO body);
    boolean delete(RecordRequest request, Long id, int version);
}
