package cn.learnloop.module.course.dal.dataobject;

import cn.learnloop.framework.mybatis.core.dataobject.BaseDO;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Data
@EqualsAndHashCode(callSuper = true)
@TableName("study_plan")
public class StudyPlanDO extends BaseDO {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long courseId;
    private Long studentId;
    private String title;
    private String goal;
    private Integer availableHoursPerWeek;
    /** ACTIVE / ARCHIVED */
    private String status;
}
