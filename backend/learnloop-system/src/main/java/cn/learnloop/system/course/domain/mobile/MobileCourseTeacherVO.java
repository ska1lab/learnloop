package cn.learnloop.system.course.domain.mobile;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Mobile 学生端课程详情中的教师团队项（最小展示字段）。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class MobileCourseTeacherVO {

    private String userId;

    private String username;

    private String realName;

    private String college;

    private String professionalTitle;

    @JsonProperty("isOwner")
    private boolean isOwner;
}
