package cn.learnloop.system.system.service.user;

/**
 * 管理员账号管理范围（区分独立管理员与兼任管理员的教师）。
 */
public enum ManagementScope {
    /** 独立管理员：全平台账号 */
    ALL,
    /** 兼任管理员的教师：仅限未担任管理员角色的普通师生账号 */
    NON_ADMIN_USERS,
    /** 非管理员或上下文无效（fail-closed） */
    NONE
}
