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
@TableName("task_submission")
public class TaskSubmissionDO extends BaseDO {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long courseId;
    private Long taskId;
    private Long studentId;
    private String content;
    private Long attachmentFileId;
    /** SUBMITTED / GRADED */
    private String status;
    private LocalDateTime submittedAt;
}
