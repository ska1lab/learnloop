package cn.learnloop.module.infra.dal.dataobject;

import cn.learnloop.framework.mybatis.core.dataobject.BaseDO;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

@Data
@EqualsAndHashCode(callSuper = true)
@TableName("infra_file")
public class InfraFileDO extends BaseDO {

    @TableId(type = IdType.AUTO)
    private Long id;
    /** 课程 ID（课程资料归属预留，后续 course 模块校验成员关系） */
    private Long courseId;
    private Long uploaderId;
    private String originalName;
    private String storagePath;
    private String storageType;
    private String contentType;
    private Long sizeBytes;
    private String sha256;
}
