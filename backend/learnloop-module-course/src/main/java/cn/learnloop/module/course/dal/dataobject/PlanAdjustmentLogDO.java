package cn.learnloop.module.course.dal.dataobject;

import cn.learnloop.framework.mybatis.core.dataobject.BaseDO;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

@Data
@EqualsAndHashCode(callSuper = true)
@TableName("plan_adjustment_log")
public class PlanAdjustmentLogDO extends BaseDO {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long courseId;
    private Long planId;
    private Long studentId;
    private String triggerReason;
    private String beforeSnapshot;
    private String afterSnapshot;
    /** PROPOSED / ACCEPTED / MODIFIED / REJECTED */
    private String status;
    private LocalDateTime confirmedAt;
}
