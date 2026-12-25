package cn.learnloop.system.course.domain.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 当前教师在该课程上可执行的操作提示（最终以服务端鉴权与状态校验为准）。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class CourseAllowedActionsVO {

    private boolean edit;

    private boolean open;

    private boolean archive;

    private boolean restore;

    private boolean delete;
}
