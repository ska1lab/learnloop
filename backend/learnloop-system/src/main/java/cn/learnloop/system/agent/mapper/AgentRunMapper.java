package cn.learnloop.system.agent.mapper;

import cn.learnloop.system.agent.domain.entity.AgentRun;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;

/**
 * 助手运行记录 Mapper。
 */
@Mapper
public interface AgentRunMapper {

    int insertRun(AgentRun run);

    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    AgentRun selectRunById(@Param("id") Long id);

    int updateRunFinal(@Param("id") Long id,
                       @Param("status") String status,
                       @Param("failureCode") String failureCode,
                       @Param("failureCategory") String failureCategory,
                       @Param("modelConfigId") Long modelConfigId,
                       @Param("modelVersionId") Long modelVersionId,
                       @Param("modelCalls") Integer modelCalls,
                       @Param("toolCalls") Integer toolCalls,
                       @Param("toolRounds") Integer toolRounds,
                       @Param("durationMs") Integer durationMs,
                       @Param("finishedAt") LocalDateTime finishedAt);
}
