package cn.learnloop.system.course.domain.task;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Mobile 学生端任务查看上报结果（仅首次与最近查看时间及版本）。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class MobileTaskViewVO {

    private String firstViewedAt;

    private String lastViewedAt;

    private int progressVersion;
}
