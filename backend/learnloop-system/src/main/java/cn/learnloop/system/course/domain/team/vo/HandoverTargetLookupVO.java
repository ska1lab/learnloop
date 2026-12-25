package cn.learnloop.system.course.domain.team.vo;

import lombok.Data;

/**
 * 异常交接精确工号匹配接管教师核对结果（最小必要字段）。
 */
@Data
public class HandoverTargetLookupVO {

    private String userId;

    private String username;

    private String realName;

    private String college;

    private String professionalTitle;

    /** 是否已是本课程有效协作教师 */
    private boolean alreadyCollaborator;

    /** 预检是否会导致重复开课冲突（实际执行仍在锁内原子复核） */
    private boolean duplicateOfferingConflict;
}
