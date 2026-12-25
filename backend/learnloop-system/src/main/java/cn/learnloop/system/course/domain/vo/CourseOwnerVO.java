package cn.learnloop.system.course.domain.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 课程负责人简要信息。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class CourseOwnerVO {

    private String userId;

    private String realName;

    private String username;
}
