package cn.learnloop.system.ai.domain.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * 模型配置列表响应（含全局紧急停用状态）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AiModelConfigListVO {

    private Boolean globalDisabled;
    private Integer globalVersion;
    private String disabledAt;
    private String disabledBy;
    private List<AiModelConfigSummaryVO> items;
}
