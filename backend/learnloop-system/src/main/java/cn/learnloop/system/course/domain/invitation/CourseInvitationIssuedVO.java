package cn.learnloop.system.course.domain.invitation;

import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 仅在开启或重置邀请码成功响应中返回一次完整明文 {@code code}。
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class CourseInvitationIssuedVO extends CourseInvitationVO {

    @lombok.ToString.Exclude
    private String code;
}
