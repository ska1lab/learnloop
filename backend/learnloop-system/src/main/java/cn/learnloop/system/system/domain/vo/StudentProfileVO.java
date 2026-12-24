package cn.learnloop.system.system.domain.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 学生扩展资料响应体（复用给管理详情与个人中心）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class StudentProfileVO {

    private String major;
    private String grade;
    private String className;
}
