package cn.learnloop.system.agent.record;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.GlobalErrorCodeConstants;
import cn.learnloop.system.agent.domain.entity.AgentDraftEvidence;
import cn.learnloop.system.agent.mapper.LearningRecordMapper;
import cn.learnloop.system.agent.mapper.RecordDraftMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import java.util.List;

@Service
@RequiredArgsConstructor
public class LearningRecordServiceImpl implements ILearningRecordService {
    private final RecordAccess access;
    private final LearningRecordMapper records;
    private final RecordDraftMapper drafts;
    private final RecordDecisions decisions;
    private final RecordEvidence evidence;

    public List<LearningRecordVO> list(RecordRequest r) {
        return access.inCourse(r, false, false, ctx -> records.list(r).stream().map(row -> view(r, row)).toList());
    }

    public LearningRecordVO get(RecordRequest r, Long id) {
        return access.inCourse(r, false, false, ctx -> view(r, access.owned(r, id)));
    }

    public LearningRecordVO save(RecordRequest r, Long id, LearningRecordBO body) {
        return access.inCourse(r, true, false, ctx -> {
            access.pointVersion(r, body.pointId());
            if (id == null) return view(r, access.owned(r, records.create(r, body)));
            access.owned(r, id);
            checkUpdate(records.edit(r, id, body));
            decisions.invalidate(r, id, "RECORD_CHANGED");
            return view(r, access.owned(r, id));
        });
    }

    public boolean delete(RecordRequest r, Long id, int version) {
        return access.inCourse(r, true, false, ctx -> {
            access.owned(r, id);
            checkUpdate(records.delete(r, id, version));
            decisions.invalidate(r, id, "RECORD_DELETED");
            return true;
        });
    }

    private void checkUpdate(int updated) {
        if (updated != 1) throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "记录已变化，请刷新");
    }

    private LearningRecordVO view(RecordRequest r, LearningRecord row) {
        var draft = row.acceptedDraftId() == null ? null : drafts.find(r, row.acceptedDraftId());
        List<AgentDraftEvidence> sources = draft == null ? List.of() : evidence.load(r, draft.id());
        boolean visible = draft != null && draft.recordId().equals(row.id()) && "ACCEPTED".equals(draft.status())
                && evidence.valid(r, row, sources);
        return new LearningRecordVO(row.id().toString(), row.type(), row.title(), row.body(), row.wrongAnswer(),
                row.analysis(), row.pointId() == null ? null : row.pointId().toString(), row.version(), row.createTime(), row.updateTime(),
                visible ? draft.finalText() : null, visible ? evidence.citations(sources) : List.of());
    }
}
