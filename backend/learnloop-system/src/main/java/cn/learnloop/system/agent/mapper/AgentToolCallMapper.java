package cn.learnloop.system.agent.mapper;

import cn.learnloop.system.agent.domain.entity.AgentToolCall;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Options;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * 助手只读工具调用记录 Mapper。
 */
@Mapper
public interface AgentToolCallMapper {

    int insertToolCall(AgentToolCall call);

    @Options(flushCache = Options.FlushCachePolicy.TRUE)
    List<AgentToolCall> selectByRunId(@Param("runId") Long runId);
}
