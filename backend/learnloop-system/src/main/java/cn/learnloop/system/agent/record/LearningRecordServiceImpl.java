package cn.learnloop.system.agent.record;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.GlobalErrorCodeConstants;
import cn.learnloop.system.agent.domain.entity.AgentDraftEvidence;
import cn.learnloop.system.agent.domain.entity.LearningRecordEntity;
import java.time.ZoneOffset;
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

    public ListVO list(RecordRequest r) {
        return list(r, null);
    }

    public ListVO list(RecordRequest r, String pointId) {
        return access.inCourse(r, false, false, ctx -> {
            Long pointFilter = parsePointFilter(pointId);
            access.requireReadablePoint(r, pointFilter);
            return new ListVO(!"ONGOING".equals(ctx.course().getStatus()), records.list(r, pointFilter));
        });
    }

    private Long parsePointFilter(String raw) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.trim();
        if (trimmed.isEmpty() || !trimmed.matches("[1-9][0-9]*")) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "请选择有效的本课知识点");
        }
        try {
            return Long.valueOf(trimmed);
        } catch (NumberFormatException ex) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "请选择有效的本课知识点");
        }
    }

    public LearningRecordVO get(RecordRequest r, Long id) {
        return access.inCourse(r, false, false, ctx -> view(r, access.owned(r, id)));
    }

    public LearningRecordVO save(RecordRequest r, Long id, LearningRecordBO body) {
        return access.inCourse(r, true, false, ctx -> {
            access.pointVersion(r, body.pointId());
            if (id == null) {
                var entity = writeEntity(r);
                entity.setCreator(r.userId().toString());
                entity.setCourseId(r.courseId());
                entity.setOwnerId(r.userId());
                entity.setType(body.type());
                entity.setTitle(body.title());
                entity.setBody(body.body());
                entity.setWrongAnswer(body.wrongAnswer());
                entity.setAnalysis(body.analysis());
                entity.setPointId(body.pointId());
                records.insert(entity);
                return view(r, access.owned(r, entity.getId()));
            }
            access.owned(r, id);
            checkUpdate(records.edit(r, id, body, writeEntity(r)));
            decisions.invalidate(r, id, "RECORD_CHANGED");
            return view(r, access.owned(r, id));
        });
    }

    public boolean delete(RecordRequest r, Long id, int version) {
        return access.inCourse(r, true, false, ctx -> {
            access.owned(r, id);
            checkUpdate(records.softDelete(r, id, version, writeEntity(r)));
            decisions.invalidate(r, id, "RECORD_DELETED");
            return true;
        });
    }

    private LearningRecordEntity writeEntity(RecordRequest request) {
        var entity = new LearningRecordEntity();
        entity.setUpdater(request.userId().toString());
        return entity;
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
                row.analysis(), row.pointId() == null ? null : row.pointId().toString(), row.version(),
                row.createTime().toInstant(ZoneOffset.UTC), row.updateTime().toInstant(ZoneOffset.UTC),
                visible ? draft.finalText() : null, visible ? evidence.citations(sources) : List.of());
    }
}
