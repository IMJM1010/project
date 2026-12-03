package db_bowling.domain;

import java.time.LocalDateTime;

public class MemberIdentity {
    private Long identityId;
    private String phoneNumber;
    private boolean banned;
    private LocalDateTime bannedAt;
    private LocalDateTime banWindowEndAt;
    private LocalDateTime createdAt;

    public Long getIdentityId() { return identityId; }
    public void setIdentityId(Long identityId) { this.identityId = identityId; }
    public String getPhoneNumber() { return phoneNumber; }
    public void setPhoneNumber(String phoneNumber) { this.phoneNumber = phoneNumber; }
    public boolean isBanned() { return banned; }
    public void setBanned(boolean banned) { this.banned = banned; }
    public LocalDateTime getBannedAt() { return bannedAt; }
    public void setBannedAt(LocalDateTime bannedAt) { this.bannedAt = bannedAt; }
    public LocalDateTime getBanWindowEndAt() { return banWindowEndAt; }
    public void setBanWindowEndAt(LocalDateTime banWindowEndAt) { this.banWindowEndAt = banWindowEndAt; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}