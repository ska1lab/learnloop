package cn.learnloop.system.ai.monitoring.mapper;

import cn.learnloop.system.ai.monitoring.domain.vo.AiActiveModelVO;
import cn.learnloop.system.ai.monitoring.domain.vo.AiConfigChangeVO;
import cn.learnloop.system.ai.monitoring.domain.vo.AiCourseRebuildOverviewVO;
import cn.learnloop.system.ai.monitoring.domain.vo.AiFailureCountVO;
import cn.learnloop.system.ai.monitoring.domain.vo.AiIndexQueueStatsVO;
import cn.learnloop.system.ai.monitoring.domain.vo.AiPurposeStatsVO;
import cn.learnloop.system.ai.monitoring.domain.vo.AiRecentFailureVO;
import cn.learnloop.system.ai.monitoring.domain.vo.AiTokenUsageVO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDateTime;
import java.util.List;

@Mapper
public interface AiMonitoringMapper {

    AiActiveModelVO selectActiveModel(@Param("modelType") String modelType);

    AiPurposeStatsVO selectDailySummary(@Param("fromUtc") LocalDateTime fromUtc,
                                        @Param("toUtcExclusive") LocalDateTime toUtcExclusive);

    AiTokenUsageVO selectDailyTokenUsage(@Param("fromUtc") LocalDateTime fromUtc,
                                         @Param("toUtcExclusive") LocalDateTime toUtcExclusive);

    List<AiPurposeStatsVO> selectDailyPurposeStats(@Param("fromUtc") LocalDateTime fromUtc,
                                                   @Param("toUtcExclusive") LocalDateTime toUtcExclusive);

    List<AiFailureCountVO> selectDailyFailureCounts(@Param("fromUtc") LocalDateTime fromUtc,
                                                    @Param("toUtcExclusive") LocalDateTime toUtcExclusive);

    AiIndexQueueStatsVO selectIndexQueueStats(@Param("fromUtc") LocalDateTime fromUtc,
                                              @Param("toUtcExclusive") LocalDateTime toUtcExclusive);

    long countRebuildCourses();

    List<AiCourseRebuildOverviewVO> selectRebuildCourses(@Param("limit") int limit);

    List<AiRecentFailureVO> selectRecentFailures(@Param("limit") int limit);

    List<AiConfigChangeVO> selectRecentConfigChanges(@Param("limit") int limit);

    int deleteExpiredInvocationLogs(@Param("cutoff") LocalDateTime cutoff,
                                    @Param("limit") int limit);

    int deleteExpiredTerminalIndexJobs(@Param("cutoff") LocalDateTime cutoff,
                                       @Param("limit") int limit);

    int deleteExpiredIdempotencyRecords(@Param("now") LocalDateTime now,
                                        @Param("limit") int limit);
}
