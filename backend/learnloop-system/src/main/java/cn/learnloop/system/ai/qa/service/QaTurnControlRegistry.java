package cn.learnloop.system.ai.qa.service;

import cn.learnloop.system.ai.service.model.AiCallControl;
import org.springframework.stereotype.Component;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * 本实例在途问答轮次的取消控制注册表；跨实例由交付前数据库状态复核兜底。
 */
@Component
public class QaTurnControlRegistry {

    private final ConcurrentMap<Long, AiCallControl> controls = new ConcurrentHashMap<>();

    public AiCallControl register(Long turnId) {
        AiCallControl control = new AiCallControl();
        controls.put(turnId, control);
        return control;
    }

    public void cancel(Long turnId) {
        if (turnId == null) {
            return;
        }
        AiCallControl control = controls.get(turnId);
        if (control != null) {
            control.cancel();
        }
    }

    public void unregister(Long turnId, AiCallControl control) {
        if (turnId != null && control != null) {
            controls.remove(turnId, control);
        }
    }
}
