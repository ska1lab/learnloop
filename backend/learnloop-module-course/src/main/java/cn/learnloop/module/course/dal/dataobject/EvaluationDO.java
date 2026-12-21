package cn.learnloop.module.course.dal.dataobject;

import cn.learnloop.framework.mybatis.core.dataobject.BaseDO;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Data
@EqualsAndHashCode(callSuper = true)
@TableName("evaluation")
public class EvaluationDO extends BaseDO {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long courseId;
    private Long taskId;
    private Long submissionId;
    private Long studentId;
    private Long teacherId;
    private BigDecimal score;
    private String feedback;
    /** DRAFT / CONFIRMED */
    private String status;
    private LocalDateTime confirmedAt;
}
