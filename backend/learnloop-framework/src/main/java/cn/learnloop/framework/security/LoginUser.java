package cn.learnloop.framework.security;

import lombok.Data;

import java.io.Serializable;
import java.util.Collections;
import java.util.Set;

/**
 * 当前登录用户上下文对象。
 */
@Data
public class LoginUser implements Serializable {

    private Long userId;
    private Long sessionId;
    /** 终端类型：Web / Mobile */
    private String clientType;
    /** 用户类型：student / teacher / admin */
    private String userType;
    private Long deptId;
    private Set<String> roles = Collections.emptySet();
    private Set<String> permissions = Collections.emptySet();
}
