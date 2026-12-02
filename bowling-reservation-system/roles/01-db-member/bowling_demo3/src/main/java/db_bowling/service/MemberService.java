package db_bowling.service;

import db_bowling.common.BusinessException;
import db_bowling.common.ErrorCode;
import db_bowling.common.LockManager;
import db_bowling.domain.Member;
import db_bowling.domain.MemberDto;
import db_bowling.domain.MemberIdentity;
import db_bowling.repository.MemberIdentityRepository;
import db_bowling.repository.MemberRepository;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

@Service
public class MemberService {

    private final MemberIdentityRepository identityRepository;
    private final MemberRepository memberRepository;
    private final LockManager lockManager;
    private final BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    public MemberService(MemberIdentityRepository identityRepository,
                         MemberRepository memberRepository,
                         LockManager lockManager) {
        this.identityRepository = identityRepository;
        this.memberRepository = memberRepository;
        this.lockManager = lockManager;
    }

    private String normalizePhone(String rawPhone) {
        if (rawPhone == null) throw new BusinessException(ErrorCode.INVALID_STATE, "전화번호를 입력해 주세요.");
        String digits = rawPhone.replaceAll("[^0-9]", "");
        if (!digits.matches("^01[016789]\\d{7,8}$")) {
            throw new BusinessException(ErrorCode.INVALID_STATE, "올바른 휴대폰 번호 형식(010XXXXXXXX)이 아닙니다.");
        }
        return digits;
    }

    @Transactional(rollbackFor = Exception.class)
    public Long register(String rawPhone, String loginId, String rawPassword, String memberName) {
        String phone = normalizePhone(rawPhone);

        MemberIdentity identity = identityRepository.findByPhone(phone).orElseGet(() -> {
            Long newId = identityRepository.insert(phone);
            return identityRepository.findById(newId).orElseThrow(() -> new BusinessException(ErrorCode.SYSTEM_ERROR));
        });

        lockManager.lockIdentities(List.of(identity.getIdentityId()));
        identity = identityRepository.findById(identity.getIdentityId())
                .orElseThrow(() -> new BusinessException(ErrorCode.SYSTEM_ERROR));

        if (identity.isBanned()) throw new BusinessException(ErrorCode.MEMBER_BANNED);
        if (memberRepository.findByIdentityId(identity.getIdentityId()).isPresent()) {
            throw new BusinessException(ErrorCode.DUPLICATE_PHONE);
        }
        if (memberRepository.findByLoginId(loginId).isPresent()) {
            throw new BusinessException(ErrorCode.DUPLICATE_LOGIN_ID);
        }

        return memberRepository.insert(identity.getIdentityId(), loginId, passwordEncoder.encode(rawPassword), memberName);
    }

    @Transactional(readOnly = true)
    public Member login(String loginId, String rawPassword) {
        Member member = memberRepository.findByLoginId(loginId)
                .orElseThrow(() -> new BusinessException(ErrorCode.MEMBER_NOT_FOUND, "아이디 또는 비밀번호가 일치하지 않습니다."));

        if (!passwordEncoder.matches(rawPassword, member.getPasswordHash())) {
            throw new BusinessException(ErrorCode.MEMBER_NOT_FOUND, "아이디 또는 비밀번호가 일치하지 않습니다.");
        }

        MemberIdentity identity = identityRepository.findById(member.getIdentityId())
                .orElseThrow(() -> new BusinessException(ErrorCode.SYSTEM_ERROR));
        if (identity.isBanned()) throw new BusinessException(ErrorCode.MEMBER_BANNED);

        return member;
    }

    @Transactional(readOnly = true)
    public Member getValidatedMember(Long sessionMemberId) {
        if (sessionMemberId == null) throw new BusinessException(ErrorCode.FORBIDDEN, "로그인이 필요합니다.");
        Member member = memberRepository.findById(sessionMemberId)
                .orElseThrow(() -> new BusinessException(ErrorCode.MEMBER_NOT_FOUND, "탈퇴되었거나 유효하지 않은 계정입니다."));
        MemberIdentity identity = identityRepository.findById(member.getIdentityId())
                .orElseThrow(() -> new BusinessException(ErrorCode.SYSTEM_ERROR));
        if (identity.isBanned()) throw new BusinessException(ErrorCode.MEMBER_BANNED);
        return member;
    }

    @Transactional(readOnly = true)
    public List<MemberDto> getAllMembers() {
        return memberRepository.findAllMembers(LocalDateTime.now());
    }

    @Transactional(readOnly = true)
    public MemberDto getMemberDetail(Long memberId) {
        return memberRepository.findMemberDto(memberId, LocalDateTime.now())
                .orElseThrow(() -> new BusinessException(ErrorCode.MEMBER_NOT_FOUND));
    }

    @Transactional(rollbackFor = Exception.class)
    public void updateMember(Long memberId, String newName, String newRawPassword) {
        Member target = memberRepository.findById(memberId)
                .orElseThrow(() -> new BusinessException(ErrorCode.MEMBER_NOT_FOUND));

        lockManager.lockIdentities(List.of(target.getIdentityId()));
        lockManager.lockMembers(List.of(target.getMemberId()));

        String hash = (newRawPassword != null && !newRawPassword.isBlank())
                ? passwordEncoder.encode(newRawPassword)
                : target.getPasswordHash();

        memberRepository.updateProfile(memberId, newName, hash);
    }

    @Transactional(rollbackFor = Exception.class)
    public void withdraw(Long memberId, String rawPassword) {
        lockManager.lockAllLanes();

        Member target = memberRepository.findById(memberId)
                .orElseThrow(() -> new BusinessException(ErrorCode.MEMBER_NOT_FOUND));

        if ("ADMIN".equals(target.getRole())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "관리자 계정은 탈퇴할 수 없습니다.");
        }

        lockManager.lockIdentities(List.of(target.getIdentityId()));
        lockManager.lockMembers(List.of(target.getMemberId()));

        if (rawPassword != null && !rawPassword.isBlank() && !passwordEncoder.matches(rawPassword, target.getPasswordHash())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "비밀번호가 일치하지 않습니다.");
        }

        if (memberRepository.hasActiveReservationsOrUsage(target.getIdentityId())) {
            throw new BusinessException(ErrorCode.PENDING_RESERVATION);
        }

        if (memberRepository.deleteMemberAccount(target.getMemberId()) == 0) {
            throw new BusinessException(ErrorCode.INVALID_STATE);
        }
    }
}