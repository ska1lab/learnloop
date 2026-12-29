package cn.learnloop.system.agent.domain.entity;

import cn.learnloop.common.domain.BaseEntity;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
@TableName("learning_record")
public class LearningRecordEntity extends BaseEntity {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long courseId;
    private Long ownerId;
    private String type;
    private String title;
    private String body;
    private String wrongAnswer;
    private String analysis;
    private Long pointId;
    private Integer version;
    private Long acceptedDraftId;
}
