package cn.learnloop.system.course.domain.task;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class CourseTaskActorVO {

    private String userId;

    private String username;

    private String realName;
}
