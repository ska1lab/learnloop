package cn.learnloop.system.course.domain.task;

import lombok.Data;

import java.util.List;

/**
 * Mobile 学生首页近期反馈列表。
 */
@Data
public class MobileRecentFeedbackListVO {

    private List<MobileRecentFeedbackVO> items;
}
