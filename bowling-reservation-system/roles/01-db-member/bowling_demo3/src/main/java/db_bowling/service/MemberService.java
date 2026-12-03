package db_bowling.service;

import db_bowling.common.BusinessException;
import db_bowling.common.ErrorCode;
import db_bowling.common.LockManager;
import db_bowling.domain.Member;
import db_bowling.domain.MemberDto;
import db_bowling.domain.MemberIdentity;
import db_bowling.repository.MemberIdentityRepository;
import db_bowling.repository.MemberRepository;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;

@Service
public class MemberService {

    private final MemberIdentityRepository identityRepository;
    private final MemberRepository memberRepository;
    private final Clock clock;
    private final LockManager lockManager;
    private final BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    public MemberService(MemberIdentityRepository identityRepository,
                         MemberRepository memberRepository,
                         LockManager lockManager, Clock clock) {
        this.clock = clock;
        this.identityRepository = identityRepository;
        this.memberRepository = memberRepository;
        this.lockManager = lockManager;
    }

    private void validateText(String value, int limit, String field) {
        if (value == null || value.isBlank() || value.codePointCount(0, value.length()) > limit) {
            throw new BusinessException(ErrorCode.INVALID_STATE, field + "은(는) 1~" + limit + "자로 입력해 주세요.");
        }
    }

    private void validatePassword(String password) {
        if (password == null || password.isBlank() || password.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 72) {
            throw new BusinessException(ErrorCode.INVALID_STATE, "비밀번호를 입력하세요. 최대 길이는 72바이트입니다.");
        }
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
        validateText(loginId, 50, "아이디");
        validateText(memberName, 50, "이름");
        validatePassword(rawPassword);
        String phone = normalizePhone(rawPhone);

        MemberIdentity identity = identityRepository.findByPhone(phone).orElseGet(() -> {
            try {
                Long newId = identityRepository.insert(phone);
                return identityRepository.findById(newId).orElseThrow(() -> new BusinessException(ErrorCode.SYSTEM_ERROR));
            } catch (DuplicateKeyException e) {
                // A concurrent registration may have created this identity while we waited.
                return identityRepository.findByPhone(phone).orElseThrow(() -> e);
            }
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

        try {
            return memberRepository.insert(identity.getIdentityId(), loginId, passwordEncoder.encode(rawPassword), memberName);
        } catch (DuplicateKeyException e) {
            if (memberRepository.findByLoginId(loginId).isPresent()) throw new BusinessException(ErrorCode.DUPLICATE_LOGIN_ID);
            throw e;
        }
    }

    @Transactional(readOnly = true)
    public Member login(String loginId, String rawPassword) {
        validatePassword(rawPassword);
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
    public List<MemberDto> getAllMembers(Long actorId) {
        if (!"ADMIN".equals(getValidatedMember(actorId).getRole())) throw new AccessDeniedException(ErrorCode.FORBIDDEN.getDefaultMessage());
        return memberRepository.findAllMembers(LocalDateTime.now(clock));
    }

    @Transactional(readOnly = true)
    public MemberDto getMemberDetail(Long actorId, Long memberId) {
        Member actor = getValidatedMember(actorId);
        if (!actorId.equals(memberId) && !"ADMIN".equals(actor.getRole())) throw new AccessDeniedException(ErrorCode.FORBIDDEN.getDefaultMessage());
        return memberRepository.findMemberDto(memberId, LocalDateTime.now(clock))
                .orElseThrow(() -> new BusinessException(ErrorCode.MEMBER_NOT_FOUND));
    }

    private Member lockedSelf(Long actorId, Long memberId) {
        if (actorId == null || !actorId.equals(memberId)) throw new AccessDeniedException(ErrorCode.FORBIDDEN.getDefaultMessage());
        Member current = getValidatedMember(actorId);
        lockManager.lockIdentities(List.of(current.getIdentityId()));
        lockManager.lockMembers(List.of(memberId));
        return getValidatedMember(actorId);
    }

    @Transactional(rollbackFor = Exception.class)
    public void updateMember(Long actorId, Long memberId, String newName, String newRawPassword) {
        Member target = lockedSelf(actorId, memberId);
        validateText(newName, 50, "이름");
        if (newRawPassword != null && !newRawPassword.isBlank()) validatePassword(newRawPassword);
        String hash = (newRawPassword != null && !newRawPassword.isBlank())
                ? passwordEncoder.encode(newRawPassword)
                : target.getPasswordHash();

        memberRepository.updateProfile(memberId, newName, hash);
    }

    @Transactional(rollbackFor = Exception.class)
    public void withdraw(Long actorId, Long memberId, String rawPassword) {
        lockManager.lockAllLanes();

        Member target = lockedSelf(actorId, memberId);
        if ("ADMIN".equals(target.getRole())) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "관리자 계정은 탈퇴할 수 없습니다.");
        }

        if (rawPassword == null || rawPassword.isBlank() || !passwordEncoder.matches(rawPassword, target.getPasswordHash())) {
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