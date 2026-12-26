package cn.learnloop.system.course.domain.task;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class CourseTaskFilter {

    private Long courseId;

    private String status;

    private String taskType;

    private String requirement;

    private String keywordPattern;

    private Long pointId;

    private LocalDateTime dueFromUtc;

    private LocalDateTime dueToUtc;
}
