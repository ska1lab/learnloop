package cn.learnloop.system.ai.indexing.service;

import cn.learnloop.system.ai.indexing.mapper.IndexContentMapper;
import cn.learnloop.system.ai.indexing.mapper.IndexJobMapper;
import cn.learnloop.system.ai.indexing.mapper.IndexStateMapper;
import cn.learnloop.system.ai.material.service.MaterialPurgeEvent;
import cn.learnloop.system.ai.material.service.MaterialPurgeHook;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;

/**
 * 资料永久清理钩子：在同一事务内取消该资料活动任务、解除任务对 chunk set 的引用、
 * 删除重建目标与全部 chunk set（级联删除切片与向量），并尝试恢复已无未解决目标的暂停课程。
 */
@Component
@RequiredArgsConstructor
public class IndexPurgeHook implements MaterialPurgeHook {

    private static final String ACTOR = "index-purge";

    private final IndexJobMapper jobMapper;
    private final IndexContentMapper contentMapper;
    private final IndexStateMapper stateMapper;
    private final Clock clock;

    @Override
    public void onMaterialPurgedInTx(MaterialPurgeEvent event) {
        if (event == null || event.courseId() == null || event.materialId() == null) {
            return;
        }
        Long courseId = event.courseId();
        Long materialId = event.materialId();
        LocalDateTime now = nowUtc();
        jobMapper.cancelActiveByMaterial(materialId, "MATERIAL_PURGED", ACTOR, now);
        jobMapper.clearChunkSetReferenceByMaterial(courseId, materialId);
        stateMapper.deleteTargetsByMaterial(courseId, materialId);
        contentMapper.deleteChunkSetsByMaterial(courseId, materialId);
        stateMapper.resumeCourseIfResolved(courseId, ACTOR, now);
    }

    private LocalDateTime nowUtc() {
        return LocalDateTime.now(clock.withZone(ZoneOffset.UTC)).truncatedTo(ChronoUnit.MICROS);
    }
}
