package cn.learnloop.system.course.domain.task;

import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.ArrayList;
import java.util.List;

/**
 * Mobile 学生端课程任务列表视图。
 */
@Data
@NoArgsConstructor
public class MobileTaskListVO {

    private String courseId;

    private String courseStatus;

    private boolean readOnly;

    private MobileTaskListCountsVO counts = new MobileTaskListCountsVO();

    private List<MobileTaskSummaryVO> items = new ArrayList<>();
}
