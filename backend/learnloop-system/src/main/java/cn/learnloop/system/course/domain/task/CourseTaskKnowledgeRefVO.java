package cn.learnloop.system.course.domain.task;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class CourseTaskKnowledgeRefVO {

    private String id;

    private String name;

    private String fullPath;

    /** ACTIVE / ARCHIVED */
    private String status;
}
