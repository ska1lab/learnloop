package cn.learnloop.system.ai.mapper;

import cn.learnloop.system.ai.domain.entity.AiInvocationLog;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;

/**
 * 模型调用明细 Mapper。
 */
@Mapper
public interface AiInvocationLogMapper extends BaseMapper<AiInvocationLog> {

    @Insert("""
            INSERT INTO ai_invocation_log
                (purpose, model_type, config_id, config_version_id, trace_id, task_ref, turn_ref,
                 started_at, duration_ms, success, failure_category, retry_count, http_status,
                 input_tokens, output_tokens, total_tokens, created_at)
            VALUES
                (#{purpose}, #{modelType}, #{configId}, #{configVersionId}, #{traceId}, #{taskRef}, #{turnRef},
                 #{startedAt}, #{durationMs}, #{success}, #{failureCategory}, #{retryCount}, #{httpStatus},
                 #{inputTokens}, #{outputTokens}, #{totalTokens}, #{createdAt})
            """)
    @Options(useGeneratedKeys = true, keyProperty = "id", keyColumn = "id")
    int insertInvocation(AiInvocationLog log);
}
