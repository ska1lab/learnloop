package cn.learnloop.module.ai.dal.dataobject;

import cn.learnloop.framework.mybatis.core.dataobject.BaseDO;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 课程资料切片（携带完整溯源元数据与 pgvector 向量字符串）。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("ai_material_chunk")
public class AiMaterialChunkDO extends BaseDO {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long courseId;
    private Long materialId;
    private String materialName;
    /** course / teacher_only */
    private String visibility;
    private Long knowledgePointId;
    private String pageOrSection;
    private Integer version;
    private Integer chunkIndex;
    private String content;
    /** pgvector 文本表示（如 "[0.1,0.2,...]"），由 Mapper 显式 CAST 为 vector */
    @TableField(exist = false)
    private String embeddingLiteral;
}
