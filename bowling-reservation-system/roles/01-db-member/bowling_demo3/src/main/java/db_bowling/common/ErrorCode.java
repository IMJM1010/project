package db_bowling.common;

public enum ErrorCode {
    FORBIDDEN("접근 권한이 없습니다."),
    MEMBER_NOT_FOUND("존재하지 않는 회원입니다."),
    MEMBER_BANNED("강제 탈퇴(노쇼 누적)로 가입 및 이용이 차단된 번호입니다."),
    DUPLICATE_LOGIN_ID("이미 사용 중인 로그인 아이디입니다."),
    DUPLICATE_PHONE("이미 가입된 전화번호입니다."),
    INVALID_STATE("현재 상태에서는 해당 작업을 수행할 수 없습니다."),
    PENDING_RESERVATION("진행 중이거나 예정된 예약이 있어 탈퇴할 수 없습니다."),
    LOCK_TIMEOUT("동시 요청이 많아 처리 시간이 초과되었습니다. 잠시 후 다시 시도해 주세요."),
    SYSTEM_ERROR("시스템 오류가 발생했습니다.");

    private final String defaultMessage;

    ErrorCode(String defaultMessage) {
        this.defaultMessage = defaultMessage;
    }

    public String getDefaultMessage() {
        return defaultMessage;
    }
}