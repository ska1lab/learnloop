package cn.learnloop.module.infra.dal.dataobject;

import cn.learnloop.framework.mybatis.core.dataobject.BaseDO;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.ToString;

@Data
@EqualsAndHashCode(callSuper = true)
@ToString(exclude = "apiKeyEncrypted")
@TableName("infra_ai_model_config")
public class InfraAiModelConfigDO extends BaseDO {

    @TableId(type = IdType.AUTO)
    private Long id;
    private String name;
    /** chat / embedding / rerank */
    private String modelType;
    private String provider;
    private String baseUrl;
    private String modelName;
    /** AES-256-GCM 密文（禁止返回接口或写入日志） */
    private String apiKeyEncrypted;
    /** 脱敏展示值（如 sk-****abcd） */
    private String apiKeyMasked;
    /** 可选环境变量名引用（推荐方式，如 OPENAI_API_KEY） */
    private String apiKeyEnvVar;
    private Boolean enabled;
    private Boolean isDefault;
    private String remark;
}
