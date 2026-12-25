package cn.learnloop.system.infra.service;

import java.util.regex.Pattern;

/** 数据库只保存服务端生成的 UUID，旧值或外部地址不投影到客户端。 */
public final class AvatarReference {
    private static final Pattern KEY = Pattern.compile("[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}");

    private AvatarReference() {
    }

    public static boolean valid(String key) {
        return key != null && KEY.matcher(key).matches();
    }

    public static String personal(String userType, String key) {
        String client = "student".equals(userType) ? "mobile" : "web";
        return valid(key) ? "/api/" + client + "/profile/avatar?v=" + key : null;
    }

    public static String managed(Long id, String key) {
        return valid(key) ? "/api/web/system/users/" + id + "/avatar?v=" + key : null;
    }
}
