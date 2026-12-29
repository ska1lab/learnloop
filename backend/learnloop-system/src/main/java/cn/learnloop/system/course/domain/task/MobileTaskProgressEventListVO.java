package cn.learnloop.system.course.domain.task;

import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.ArrayList;
import java.util.List;

/**
 * Mobile 学生端任务进度事件列表（按时间/ID 倒序）。
 */
@Data
@NoArgsConstructor
public class MobileTaskProgressEventListVO {

    private String taskId;

    private String completionMode;

    private List<MobileTaskProgressEventVO> events = new ArrayList<>();
}
