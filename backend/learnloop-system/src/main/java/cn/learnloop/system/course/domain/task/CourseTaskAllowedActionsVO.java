package cn.learnloop.system.course.domain.task;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class CourseTaskAllowedActionsVO {

    private boolean edit;

    private boolean publish;

    private boolean delete;
}
