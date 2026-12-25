package cn.learnloop.system.system.domain.bo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * 管理员在线会话分页查询规范化条件（供 MyBatis XML 使用）。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class SessionPageFilter {

    private Long userId;
    private String keywordPattern;
    private String clientType;
    private LocalDateTime loginFromUtc;
    private LocalDateTime loginToUtc;
    private LocalDateTime nowUtc;
}
