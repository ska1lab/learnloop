package cn.learnloop.module.course.dal.dataobject;

import cn.learnloop.framework.mybatis.core.dataobject.BaseDO;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Data
@EqualsAndHashCode(callSuper = true)
@TableName("course_material")
public class CourseMaterialDO extends BaseDO {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long courseId;
    private Long knowledgePointId;
    private Long fileId;
    private String title;
    private String contentText;
    /** course / teacher_only */
    private String visibility;
    /** PENDING / INDEXING / READY / FAILED */
    private String indexStatus;
    private Integer version;
    private Long uploaderId;
}
