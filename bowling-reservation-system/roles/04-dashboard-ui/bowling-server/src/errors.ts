/** HTTP 상태 코드 + 화면 분기용 code + 추가 데이터(예: 탈퇴를 막은 예약 목록)를 담는 오류 */
export class ApiError extends Error {
  constructor(
    public status: number,
    message: string,
    public code?: string,
    public data?: Record<string, unknown>,
  ) {
    super(message);
  }
}
