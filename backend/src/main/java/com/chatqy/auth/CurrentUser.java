package com.chatqy.auth;

/** 当前请求的登录用户，由 AuthInterceptor 校验后放入 request attribute。 */
public record CurrentUser(long id, String username, String role) {

    public static final String REQUEST_ATTRIBUTE = "chatqy.currentUser";

    public boolean isAdmin() {
        return UserRecord.ROLE_ADMIN.equals(role);
    }
}