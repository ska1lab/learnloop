package cn.learnloop.system.ai.monitoring.domain.vo;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 独立管理员 AI 运行概览（仅脱敏运行指标、掩码凭据、最小课程标识，无教学内容或个人问答）。
 */
@Data
public class AiRuntimeOverviewVO {

    private String date;
    private String timezone;
    private boolean globalDisabled;
    private String globalDisabledAt;
    private Integer globalVersion;

    private AiActiveModelVO activeChatModel;
    private AiActiveModelVO activeEmbeddingModel;

    private long todayTotalCalls;
    private long todaySuccessCalls;
    private long todayFailureCalls;
    private long todayTotalRetries;
    private Double todayAvgDurationMs;
    private Double todayP95DurationMs;

    private AiTokenUsageVO tokenUsage;
    private List<AiPurposeStatsVO> purposeStats = new ArrayList<>();
    private List<AiFailureCountVO> failureCounts = new ArrayList<>();

    private AiIndexQueueStatsVO indexQueue;
    private long rebuildCourseTotalCount;
    private boolean rebuildCoursesTruncated;
    private List<AiCourseRebuildOverviewVO> rebuildCourses = new ArrayList<>();

    private List<AiRecentFailureVO> recentFailures = new ArrayList<>();
    private List<AiConfigChangeVO> recentConfigChanges = new ArrayList<>();
    private List<AiRuntimeAlertVO> alerts = new ArrayList<>();
}
