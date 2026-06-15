package com.wgos.erp.iam.domain.event;

/**
 * 账号创建事件
 */
public class UserCreatedEvent {

    private final Long userId;
    private final String username;
    private final String realName;

    public UserCreatedEvent(Long userId, String username, String realName) {
        this.userId = userId;
        this.username = username;
        this.realName = realName;
    }

    public Long getUserId() { return userId; }
    public String getUsername() { return username; }
    public String getRealName() { return realName; }
}
