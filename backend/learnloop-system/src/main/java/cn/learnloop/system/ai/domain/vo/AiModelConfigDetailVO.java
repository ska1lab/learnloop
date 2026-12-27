package cn.learnloop.system.ai.domain.vo;

import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;

/**
 * 模型配置详情（字段与列表项一致，明确类型便于后续扩展）。
 */
@Data
@NoArgsConstructor
@EqualsAndHashCode(callSuper = true)
public class AiModelConfigDetailVO extends AiModelConfigSummaryVO {
}
