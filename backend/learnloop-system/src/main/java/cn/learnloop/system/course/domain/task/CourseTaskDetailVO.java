package cn.learnloop.system.course.domain.task;

import lombok.Data;
import lombok.EqualsAndHashCode;

import java.util.ArrayList;
import java.util.List;

@Data
@EqualsAndHashCode(callSuper = true)
public class CourseTaskDetailVO extends CourseTaskListItemVO {

    private String instructions;

    private String learningObjective;

    private Integer estimatedMinutes;

    private String withdrawnAt;

    private List<CourseTaskEventVO> events = new ArrayList<>();
}
