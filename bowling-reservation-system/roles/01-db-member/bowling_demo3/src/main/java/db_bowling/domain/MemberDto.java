package db_bowling.domain;

public class MemberDto {
    private Long memberId;
    private Long identityId;
    private String loginId;
    private String memberName;
    private String role;
    private String phoneNumber;
    private int recentNoShowCount;

    public Long getMemberId() { return memberId; }
    public void setMemberId(Long memberId) { this.memberId = memberId; }
    public Long getIdentityId() { return identityId; }
    public void setIdentityId(Long identityId) { this.identityId = identityId; }
    public String getLoginId() { return loginId; }
    public void setLoginId(String loginId) { this.loginId = loginId; }
    public String getMemberName() { return memberName; }
    public void setMemberName(String memberName) { this.memberName = memberName; }
    public String getRole() { return role; }
    public void setRole(String role) { this.role = role; }
    public String getPhoneNumber() { return phoneNumber; }
    public void setPhoneNumber(String phoneNumber) { this.phoneNumber = phoneNumber; }
    public int getRecentNoShowCount() { return recentNoShowCount; }
    public void setRecentNoShowCount(int recentNoShowCount) { this.recentNoShowCount = recentNoShowCount; }
}