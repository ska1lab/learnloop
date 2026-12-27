package cn.learnloop.system.ai.service.monitoring;

import cn.learnloop.system.ai.domain.entity.AiInvocationLog;
import cn.learnloop.system.ai.mapper.AiInvocationLogMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 调用明细写入：独立短事务、尽力而为，写入失败不影响模型调用结果。
 */
@Service
@RequiredArgsConstructor
public class AiInvocationRecorder {

    private final AiInvocationLogMapper invocationLogMapper;

    @Transactional(propagation = Propagation.REQUIRES_NEW, rollbackFor = Exception.class)
    public void record(AiInvocationLog log) {
        invocationLogMapper.insertInvocation(log);
    }
}
