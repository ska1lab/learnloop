package cn.learnloop.system.course.service.analytics;

import cn.learnloop.system.course.domain.analytics.AnalyticsDataset;
import cn.learnloop.system.course.domain.analytics.AnalyticsMetaVO;
import cn.learnloop.system.course.domain.analytics.AnalyticsPairRow;
import cn.learnloop.system.course.domain.analytics.AnalyticsRatioVO;
import cn.learnloop.system.course.domain.analytics.AnalyticsRecordedCountRow;
import cn.learnloop.system.course.domain.analytics.AnalyticsSnapshotKnowledgePayload;
import cn.learnloop.system.course.domain.analytics.AnalyticsSnapshotStudentPayload;
import cn.learnloop.system.course.domain.analytics.AnalyticsSnapshotSummary;
import cn.learnloop.system.course.domain.analytics.AnalyticsStatusDistributionVO;
import cn.learnloop.system.course.domain.analytics.AnalyticsStudentRow;
import cn.learnloop.system.course.domain.analytics.AnalyticsTaskRow;
import cn.learnloop.system.course.domain.analytics.CourseAnalyticsKnowledgeListVO;
import cn.learnloop.system.course.domain.analytics.CourseAnalyticsOverviewVO;
import cn.learnloop.system.course.domain.analytics.CourseAnalyticsSnapshot;
import cn.learnloop.system.course.domain.analytics.CourseAnalyticsSnapshotDetail;
import cn.learnloop.system.course.domain.entity.Course;
import cn.learnloop.system.course.domain.entity.CourseTaskKnowledgePoint;
import cn.learnloop.system.course.domain.entity.KnowledgePoint;
import cn.learnloop.system.course.domain.enums.CourseTaskRequirement;
import cn.learnloop.system.course.mapper.CourseAnalyticsMapper;
import cn.learnloop.system.course.mapper.CourseAnalyticsSnapshotMapper;
import cn.learnloop.system.course.mapper.CourseTaskKnowledgePointMapper;
import cn.learnloop.system.course.mapper.KnowledgePointMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.math.BigInteger;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 统一学情数据集加载器：LIVE 一次读当前事实并计算，快照从不可变 JSONB 明细还原同一结构。
 * <p>快照还原不读取当前成员、任务或知识点名称，也不重新判断学生资格。</p>
 */
@Component
@RequiredArgsConstructor
public class AnalyticsDatasetLoader {

    private static final int LOW_COMPLETION_LIMIT = 5;

    private final CourseAnalyticsMapper analyticsMapper;
    private final CourseAnalyticsSnapshotMapper snapshotMapper;
    private final CourseTaskKnowledgePointMapper taskKnowledgePointMapper;
    private final KnowledgePointMapper knowledgePointMapper;
    private final ObjectMapper objectMapper;

    public AnalyticsDataset loadLive(Course course, LocalDateTime asOf) {
        Long courseId = course.getId();
        List<AnalyticsTaskRow> tasks = safeList(analyticsMapper.selectPublishedTasks(courseId, null, null));
        List<AnalyticsPairRow> currentPairs = safeList(analyticsMapper.selectCurrentPairs(courseId, null));
        List<AnalyticsStudentRow> currentStudents = safeList(analyticsMapper.selectAllCurrentStudents(courseId, null));
        List<AnalyticsStudentRow> historicalStudents = safeList(analyticsMapper.selectAllHistoricalStudents(courseId, null));
        List<AnalyticsPairRow> recordedPairs = safeList(analyticsMapper.selectAllRecordedPairs(courseId));
        List<AnalyticsRecordedCountRow> recordedCounts = safeList(analyticsMapper.selectAllRecordedCounts(courseId));

        List<KnowledgePoint> points = safeList(knowledgePointMapper.selectActiveByCourseId(courseId));
        List<Long> taskIds = tasks.stream().map(AnalyticsTaskRow::getTaskId).toList();
        List<CourseTaskKnowledgePoint> links = taskIds.isEmpty()
                ? List.of()
                : safeList(taskKnowledgePointMapper.selectByTaskIds(courseId, taskIds));
        List<CourseAnalyticsKnowledgeListVO.Item> knowledgeItems = AnalyticsCalculator.buildKnowledgeItems(
                points, links, tasks, currentPairs);

        AnalyticsDataset dataset = new AnalyticsDataset();
        dataset.setSource(AnalyticsMetaVO.SOURCE_LIVE);
        dataset.setMetricVersion(AnalyticsRules.METRIC_VERSION);
        dataset.setAsOf(asOf);
        dataset.setSummary(buildSummary(course, tasks, currentPairs, currentStudents.size(), asOf));
        dataset.setTasks(tasks);
        dataset.setCurrentStudents(currentStudents);
        dataset.setHistoricalStudents(historicalStudents);
        dataset.setCurrentPairs(currentPairs);
        dataset.setRecordedPairs(recordedPairs);
        dataset.setRecordedCounts(recordedCounts);
        dataset.setKnowledgeItems(knowledgeItems);
        dataset.setRawKnowledgePoints(points);
        dataset.setRawKnowledgeLinks(links);
        return dataset;
    }

    public AnalyticsDataset loadSnapshot(CourseAnalyticsSnapshot snapshot) {
        AnalyticsSnapshotSummary summary = objectMapper.readValue(
                snapshot.getSummaryJson(), AnalyticsSnapshotSummary.class);
        List<CourseAnalyticsSnapshotDetail> details = safeList(snapshotMapper.selectDetails(
                snapshot.getCourseId(), snapshot.getId()));

        List<AnalyticsStudentRow> currentStudents = new ArrayList<>();
        List<AnalyticsStudentRow> historicalStudents = new ArrayList<>();
        List<AnalyticsPairRow> currentPairs = new ArrayList<>();
        List<AnalyticsPairRow> recordedPairs = new ArrayList<>();
        List<AnalyticsRecordedCountRow> recordedCounts = new ArrayList<>();
        List<AnalyticsTaskRow> tasks = new ArrayList<>();
        List<OrderedKnowledge> knowledgeItems = new ArrayList<>();
        Map<Long, List<cn.learnloop.system.course.domain.analytics.MobileCourseAnalyticsVO.KnowledgeProgress>>
                datasetMobileKnowledge = new HashMap<>();

        for (CourseAnalyticsSnapshotDetail detail : details) {
            if (detail == null || detail.getPayloadJson() == null) {
                continue;
            }
            switch (detail.getDimension()) {
                case CourseAnalyticsSnapshotDetail.DIMENSION_STUDENT -> {
                    AnalyticsSnapshotStudentPayload payload = objectMapper.readValue(
                            detail.getPayloadJson(), AnalyticsSnapshotStudentPayload.class);
                    if (payload.getStudent() == null) {
                        break;
                    }
                    if (Boolean.TRUE.equals(payload.getStudent().getCurrentEligible())) {
                        currentStudents.add(payload.getStudent());
                        if (payload.getPairs() != null) {
                            currentPairs.addAll(payload.getPairs());
                        }
                        if (payload.getMobileKnowledgePoints() != null) {
                            datasetMobileKnowledge.put(payload.getStudent().getUserId(),
                                    payload.getMobileKnowledgePoints());
                        }
                    } else {
                        historicalStudents.add(payload.getStudent());
                        if (payload.getPairs() != null) {
                            recordedPairs.addAll(payload.getPairs());
                        }
                        AnalyticsRecordedCountRow count = new AnalyticsRecordedCountRow();
                        count.setStudentId(payload.getStudent().getUserId());
                        count.setRecordedTaskCount(payload.getRecordedTaskCount() == null
                                ? 0L : payload.getRecordedTaskCount());
                        count.setRecordedCompletedCount(payload.getRecordedCompletedCount() == null
                                ? 0L : payload.getRecordedCompletedCount());
                        recordedCounts.add(count);
                    }
                }
                case CourseAnalyticsSnapshotDetail.DIMENSION_TASK ->
                        tasks.add(objectMapper.readValue(detail.getPayloadJson(), AnalyticsTaskRow.class));
                case CourseAnalyticsSnapshotDetail.DIMENSION_KNOWLEDGE_POINT -> {
                    AnalyticsSnapshotKnowledgePayload payload = objectMapper.readValue(
                            detail.getPayloadJson(), AnalyticsSnapshotKnowledgePayload.class);
                    if (payload.getItem() != null) {
                        knowledgeItems.add(new OrderedKnowledge(payload.getOrderIndex(), payload.getItem()));
                    }
                }
                default -> {
                    // 约束拒绝未知维度；防御性忽略。
                }
            }
        }

        tasks.sort(Comparator
                .comparing(AnalyticsTaskRow::getPublishedAt, Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparing(AnalyticsTaskRow::getTaskId, Comparator.reverseOrder()));
        currentStudents.sort(Comparator
                .comparing(AnalyticsStudentRow::getUsername, Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(AnalyticsStudentRow::getUserId, Comparator.nullsLast(Comparator.naturalOrder())));
        historicalStudents.sort(Comparator
                .comparing(AnalyticsStudentRow::getUsername, Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(AnalyticsStudentRow::getUserId, Comparator.nullsLast(Comparator.naturalOrder())));
        currentPairs.sort(Comparator
                .comparing(AnalyticsPairRow::getTaskId, Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(AnalyticsPairRow::getStudentId, Comparator.nullsLast(Comparator.naturalOrder())));
        recordedPairs.sort(Comparator
                .comparing(AnalyticsPairRow::getStudentId, Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(AnalyticsPairRow::getTaskId, Comparator.nullsLast(Comparator.naturalOrder())));
        knowledgeItems.sort(Comparator.comparingInt(OrderedKnowledge::orderIndex));

        AnalyticsDataset dataset = new AnalyticsDataset();
        dataset.setSource(snapshot.getSource());
        dataset.setMetricVersion(snapshot.getMetricVersion());
        dataset.setSnapshotId(snapshot.getId());
        dataset.setSequenceNo(snapshot.getSequenceNo());
        dataset.setArchivedAt(snapshot.getArchivedAt());
        dataset.setCapturedAt(snapshot.getCapturedAt());
        dataset.setAsOf(AnalyticsMetaVO.SOURCE_ARCHIVE.equals(snapshot.getSource())
                ? snapshot.getArchivedAt() : snapshot.getCapturedAt());
        dataset.setSummary(summary);
        dataset.setTasks(tasks);
        dataset.setCurrentStudents(currentStudents);
        dataset.setHistoricalStudents(historicalStudents);
        dataset.setCurrentPairs(currentPairs);
        dataset.setRecordedPairs(recordedPairs);
        dataset.setRecordedCounts(recordedCounts);
        dataset.setKnowledgeItems(knowledgeItems.stream().map(OrderedKnowledge::item).toList());
        dataset.setMobileKnowledgeByStudent(datasetMobileKnowledge);
        return dataset;
    }

    public AnalyticsSnapshotSummary buildSummary(Course course,
                                                 List<AnalyticsTaskRow> tasks,
                                                 List<AnalyticsPairRow> currentPairs,
                                                 long activeStudentCount,
                                                 LocalDateTime asOf) {
        List<AnalyticsTaskRow> safeTasks = safeList(tasks);
        List<AnalyticsPairRow> safePairs = safeList(currentPairs);
        AnalyticsCalculator.RequiredSummary required = AnalyticsCalculator.summarizeRequired(safePairs, asOf);

        long requiredTaskCount = safeTasks.stream()
                .filter(task -> CourseTaskRequirement.REQUIRED.name().equals(task.getRequirement()))
                .count();
        long optionalTaskCount = safeTasks.size() - requiredTaskCount;

        Map<Long, List<AnalyticsPairRow>> pairsByTask = new HashMap<>();
        for (AnalyticsPairRow pair : safePairs) {
            pairsByTask.computeIfAbsent(pair.getTaskId(), k -> new ArrayList<>()).add(pair);
        }
        List<LowCompletionCandidate> lowCandidates = new ArrayList<>();
        for (AnalyticsTaskRow task : safeTasks) {
            if (!CourseTaskRequirement.REQUIRED.name().equals(task.getRequirement())) {
                continue;
            }
            AnalyticsCalculator.RequiredSummary taskSummary = AnalyticsCalculator.summarizeRequired(
                    pairsByTask.getOrDefault(task.getTaskId(), List.of()), asOf);
            if (taskSummary.total() > 0L) {
                lowCandidates.add(new LowCompletionCandidate(task, taskSummary.completionRatio()));
            }
        }
        lowCandidates.sort(Comparator
                .comparing((LowCompletionCandidate candidate) -> candidate.ratio().getPercent())
                .thenComparing(candidate -> new BigInteger(candidate.task().getTaskId().toString())));
        List<CourseAnalyticsOverviewVO.LowCompletionTask> lowTasks = new ArrayList<>();
        for (LowCompletionCandidate candidate : lowCandidates) {
            if (lowTasks.size() >= LOW_COMPLETION_LIMIT) {
                break;
            }
            CourseAnalyticsOverviewVO.LowCompletionTask item = new CourseAnalyticsOverviewVO.LowCompletionTask();
            item.setTaskId(String.valueOf(candidate.task().getTaskId()));
            item.setTitle(candidate.task().getTitle());
            item.setRequiredCompletion(candidate.ratio());
            lowTasks.add(item);
        }

        AnalyticsSnapshotSummary summary = new AnalyticsSnapshotSummary();
        summary.setCourseName(course.getName());
        summary.setClassName(course.getClassName());
        summary.setCourseStatus(course.getStatus());
        summary.setActiveStudentCount(activeStudentCount);
        summary.setPublishedTaskCount(safeTasks.size());
        summary.setRequiredTaskCount(requiredTaskCount);
        summary.setOptionalTaskCount(optionalTaskCount);
        summary.setRequiredCompletion(required.completionRatio());
        summary.setDeadlines(required.deadlines());
        summary.setStatusDistribution(required.statusDistribution());
        summary.setLowCompletionTasks(lowTasks);
        return summary;
    }

    /**
     * 将实时数据集写成不可变快照头与明细；在已有事务内调用，任何序列化/插入失败均向上抛出。
     * 调用方必须持有课程行锁。
     */
    public CourseAnalyticsSnapshot insertSnapshotInCurrentTx(Course course,
                                                             AnalyticsDataset dataset,
                                                             String source,
                                                             Long actorUserId,
                                                             LocalDateTime archivedAt,
                                                             LocalDateTime capturedAt) {
        Long courseId = course.getId();
        int sequenceNo = snapshotMapper.selectMaxSequenceNo(courseId) + 1;
        CourseAnalyticsSnapshot snapshot = new CourseAnalyticsSnapshot();
        snapshot.setCourseId(courseId);
        snapshot.setSequenceNo(sequenceNo);
        snapshot.setSource(source);
        snapshot.setArchivedAt(archivedAt);
        snapshot.setCapturedAt(capturedAt);
        snapshot.setActorUserId(actorUserId);
        snapshot.setMetricVersion(dataset.getMetricVersion());
        snapshot.setSummaryJson(objectMapper.writeValueAsString(dataset.getSummary()));
        snapshotMapper.insertSnapshot(snapshot);

        for (AnalyticsStudentRow student : dataset.getCurrentStudents()) {
            AnalyticsSnapshotStudentPayload payload = new AnalyticsSnapshotStudentPayload();
            payload.setStudent(student);
            List<AnalyticsPairRow> ownPairs = dataset.getCurrentPairs().stream()
                    .filter(pair -> student.getUserId().equals(pair.getStudentId()))
                    .toList();
            payload.setPairs(ownPairs);
            payload.setMobileKnowledgePoints(AnalyticsCalculator.buildMobileKnowledgePoints(
                    dataset.getRawKnowledgePoints(),
                    dataset.getRawKnowledgeLinks(),
                    dataset.getTasks(),
                    ownPairs));
            insertDetail(courseId, snapshot.getId(), CourseAnalyticsSnapshotDetail.DIMENSION_STUDENT,
                    String.valueOf(student.getUserId()), payload);
        }
        Map<Long, AnalyticsRecordedCountRow> countByStudent = new HashMap<>();
        for (AnalyticsRecordedCountRow count : dataset.getRecordedCounts()) {
            countByStudent.put(count.getStudentId(), count);
        }
        for (AnalyticsStudentRow student : dataset.getHistoricalStudents()) {
            AnalyticsSnapshotStudentPayload payload = new AnalyticsSnapshotStudentPayload();
            payload.setStudent(student);
            payload.setPairs(dataset.getRecordedPairs().stream()
                    .filter(pair -> student.getUserId().equals(pair.getStudentId()))
                    .toList());
            AnalyticsRecordedCountRow count = countByStudent.get(student.getUserId());
            payload.setRecordedTaskCount(count == null || count.getRecordedTaskCount() == null
                    ? 0L : count.getRecordedTaskCount());
            payload.setRecordedCompletedCount(count == null || count.getRecordedCompletedCount() == null
                    ? 0L : count.getRecordedCompletedCount());
            insertDetail(courseId, snapshot.getId(), CourseAnalyticsSnapshotDetail.DIMENSION_STUDENT,
                    String.valueOf(student.getUserId()), payload);
        }
        for (AnalyticsTaskRow task : dataset.getTasks()) {
            insertDetail(courseId, snapshot.getId(), CourseAnalyticsSnapshotDetail.DIMENSION_TASK,
                    String.valueOf(task.getTaskId()), task);
        }
        int order = 0;
        for (CourseAnalyticsKnowledgeListVO.Item item : dataset.getKnowledgeItems()) {
            AnalyticsSnapshotKnowledgePayload payload = new AnalyticsSnapshotKnowledgePayload();
            payload.setItem(item);
            payload.setOrderIndex(order++);
            insertDetail(courseId, snapshot.getId(), CourseAnalyticsSnapshotDetail.DIMENSION_KNOWLEDGE_POINT,
                    item.getPointId(), payload);
        }
        return snapshot;
    }

    private void insertDetail(Long courseId, Long snapshotId, String dimension, String itemKey, Object payload) {
        CourseAnalyticsSnapshotDetail detail = new CourseAnalyticsSnapshotDetail();
        detail.setCourseId(courseId);
        detail.setSnapshotId(snapshotId);
        detail.setDimension(dimension);
        detail.setItemKey(itemKey);
        detail.setPayloadJson(objectMapper.writeValueAsString(payload));
        snapshotMapper.insertDetail(detail);
    }

    public static <T> List<T> safeList(List<T> list) {
        return list == null ? List.of() : list;
    }

    private record LowCompletionCandidate(AnalyticsTaskRow task, AnalyticsRatioVO ratio) {
    }

    private record OrderedKnowledge(int orderIndex, CourseAnalyticsKnowledgeListVO.Item item) {
    }
}
