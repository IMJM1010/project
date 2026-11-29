package db_bowling.service;

import db_bowling.domain.Member;
import db_bowling.repository.MemberRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Service
public class MemberService {

    private final MemberRepository memberRepository;

    public MemberService(MemberRepository memberRepository) {
        this.memberRepository = memberRepository;
    }

    public List<Member> getMembers(String keyword) {
        return memberRepository.findAll(keyword);
    }

    public Member getMember(Long memberId) {
        return memberRepository.findById(memberId);
    }

    // 전화번호 하이픈/공백 제거 정규화
    private String normalizePhone(String phone) {
        if (phone == null) return "";
        return phone.replaceAll("[^0-9]", "");
    }

    // 1. 회원가입 (탈퇴 이력이 있는 동일 전화번호는 본인 확인 후 기존 계정 재활성화)
    @Transactional
    public void registerMember(Member member) {
        String normalizedPhone = normalizePhone(member.getPhoneNumber());
        if (normalizedPhone.isEmpty()) {
            throw new IllegalArgumentException("전화번호를 정확히 입력해 주세요.");
        }
        member.setPhoneNumber(normalizedPhone);

        Optional<Member> existingByPhone = memberRepository.findByPhoneNumber(normalizedPhone);
        if (existingByPhone.isPresent()) {
            Member existing = existingByPhone.get();
            if ("ACTIVE".equals(existing.getStatus())) {
                throw new IllegalArgumentException("이미 가입되어 활성화된 전화번호입니다.");
            }
            // 탈퇴(INACTIVE) 상태인 경우: loginId가 일치하면 기존 계정을 재활성화(재가입)
            if (!existing.getLoginId().equals(member.getLoginId())) {
                throw new IllegalArgumentException("기존 탈퇴 계정이 존재합니다. 기존 로그인 ID(" + existing.getLoginId() + ")로 재가입해 주세요.");
            }
            memberRepository.reactivateMember(
                    existing.getMemberId(),
                    member.getPasswordHash(),
                    member.getMemberName(),
                    member.getEmail()
            );
            return;
        }

        if (memberRepository.findByLoginId(member.getLoginId()).isPresent()) {
            throw new IllegalArgumentException("이미 사용 중인 로그인 ID입니다.");
        }

        memberRepository.save(member);
    }

    // 2. 회원 정보 수정 (로그인 ID 변경 불가)
    @Transactional
    public void modifyMember(Member member) {
        String normalizedPhone = normalizePhone(member.getPhoneNumber());
        Optional<Member> existingByPhone = memberRepository.findByPhoneNumber(normalizedPhone);
        if (existingByPhone.isPresent() && !existingByPhone.get().getMemberId().equals(member.getMemberId())) {
            throw new IllegalArgumentException("다른 회원이 사용 중인 전화번호입니다.");
        }
        member.setPhoneNumber(normalizedPhone);
        memberRepository.update(member);
    }

    // 3. 회원 탈퇴 (미완료 예약 존재 시 차단, 완료/취소/노쇼 이력만 있으면 INACTIVE 처리로 이력 보존)
    @Transactional
    public void withdrawMember(Long memberId) {
        Member member = memberRepository.findById(memberId);
        if ("INACTIVE".equals(member.getStatus())) {
            throw new IllegalStateException("이미 탈퇴 처리된 회원입니다.");
        }

        int incompleteCount = memberRepository.countIncompleteReservations(memberId);
        if (incompleteCount > 0) {
            throw new IllegalStateException("미완료 예약(" + incompleteCount + "건)이 남아 있어 탈퇴할 수 없습니다.");
        }

        memberRepository.deactivateMember(memberId);
    }

    // 4. 노쇼 1회 누적 처리 (누적 3회 도달 시 처리 시각부터 30일간 신규 예약 제한)
    @Transactional
    public void recordNoShow(Long memberId) {
        Member member = memberRepository.findById(memberId);
        LocalDateTime now = LocalDateTime.now();

        int currentCount = member.getNoShowCount() != null ? member.getNoShowCount() : 0;
        // 이전 제한 기간이 이미 만료된 상태라면 누적 횟수 0부터 다시 계산
        if (member.getReservationBlockUntil() != null && !member.getReservationBlockUntil().isAfter(now)) {
            currentCount = 0;
        }

        int newCount = currentCount + 1;
        LocalDateTime blockUntil = member.getReservationBlockUntil();

        if (newCount >= 3) {
            blockUntil = now.plusDays(30);
        }

        memberRepository.updateNoShowPenalty(memberId, newCount, blockUntil);
    }

    // 5. 신규 예약 가능 여부 검증 (2번 예약 파트에서 호출할 공통 검증 메서드)
    // ※ 기존에 이미 등록된 미래 예약은 이 메서드를 거치지 않으므로 그대로 유지됨
    @Transactional
    public void validateCanCreateReservation(Long memberId) {
        Member member = memberRepository.findById(memberId);
        if (!"ACTIVE".equals(member.getStatus())) {
            throw new IllegalStateException("탈퇴(비활성) 상태의 회원은 예약할 수 없습니다.");
        }

        LocalDateTime now = LocalDateTime.now();
        if (member.getReservationBlockUntil() != null) {
            if (member.getReservationBlockUntil().isAfter(now)) {
                throw new IllegalStateException("노쇼 누적으로 인해 " + member.getReservationBlockUntil() + "까지 신규 예약이 제한됩니다.");
            } else {
                // 30일 제한 만료 시 현재 누적 횟수 초기화 및 제한 해제 (과거 RESERVATION의 NO_SHOW 기록은 유지)
                memberRepository.updateNoShowPenalty(memberId, 0, null);
            }
        }
    }
}