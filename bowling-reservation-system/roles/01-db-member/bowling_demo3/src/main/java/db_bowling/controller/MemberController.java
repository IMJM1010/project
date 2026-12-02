package db_bowling.controller;

import db_bowling.common.BusinessException;
import db_bowling.domain.Member;
import db_bowling.service.MemberService;
import db_bowling.service.NoShowService;
import jakarta.servlet.http.HttpSession;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
@RequestMapping("/members")
public class MemberController {

    private final MemberService memberService;
    private final NoShowService noShowService;

    public MemberController(MemberService memberService, NoShowService noShowService) {
        this.memberService = memberService;
        this.noShowService = noShowService;
    }

    @GetMapping
    public String list(Model model) {
        model.addAttribute("members", memberService.getAllMembers());
        return "members/list";
    }

    @GetMapping("/new")
    public String createForm() {
        return "members/form";
    }

    @PostMapping
    public String register(@RequestParam String phoneNumber, @RequestParam String loginId,
                           @RequestParam String password, @RequestParam String memberName,
                           RedirectAttributes ra) {
        try {
            memberService.register(phoneNumber, loginId, password, memberName);
            ra.addFlashAttribute("message", "회원가입이 완료되었습니다.");
            return "redirect:/members";
        } catch (BusinessException e) {
            ra.addFlashAttribute("error", e.getMessage());
            return "redirect:/members/new";
        }
    }

    @PostMapping("/login")
    public String login(@RequestParam String loginId, @RequestParam String password,
                        HttpSession session, RedirectAttributes ra) {
        try {
            Member member = memberService.login(loginId, password);
            session.setAttribute("LOGIN_MEMBER_ID", member.getMemberId());
            ra.addFlashAttribute("message", "로그인 되었습니다.");
        } catch (BusinessException e) {
            ra.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/members";
    }

    @PostMapping("/logout")
    public String logout(HttpSession session, RedirectAttributes ra) {
        session.invalidate();
        ra.addFlashAttribute("message", "로그아웃 되었습니다.");
        return "redirect:/members";
    }

    @GetMapping("/{memberId}")
    public String detail(@PathVariable Long memberId, Model model, RedirectAttributes ra) {
        try {
            model.addAttribute("member", memberService.getMemberDetail(memberId));
            return "members/detail";
        } catch (BusinessException e) {
            ra.addFlashAttribute("error", e.getMessage());
            return "redirect:/members";
        }
    }

    @PostMapping("/{memberId}/edit")
    public String update(@PathVariable Long memberId, @RequestParam String memberName,
                         @RequestParam(required = false) String password, RedirectAttributes ra) {
        try {
            memberService.updateMember(memberId, memberName, password);
            ra.addFlashAttribute("message", "회원정보가 수정되었습니다.");
        } catch (BusinessException e) {
            ra.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/members/" + memberId;
    }

    @PostMapping("/{memberId}/withdraw")
    public String withdraw(@PathVariable Long memberId, @RequestParam(required = false) String password,
                           HttpSession session, RedirectAttributes ra) {
        try {
            memberService.withdraw(memberId, password);
            if (memberId.equals(session.getAttribute("LOGIN_MEMBER_ID"))) session.invalidate();
            ra.addFlashAttribute("message", "회원 탈퇴(계정 삭제)가 완료되었습니다.");
            return "redirect:/members";
        } catch (BusinessException e) {
            ra.addFlashAttribute("error", e.getMessage());
            return "redirect:/members/" + memberId;
        }
    }

    @PostMapping("/noshow/{reservationId}/correct")
    public String correctNoShow(@PathVariable Long reservationId, @RequestParam String reason,
                                HttpSession session, RedirectAttributes ra) {
        try {
            Member admin = memberService.getValidatedMember((Long) session.getAttribute("LOGIN_MEMBER_ID"));
            noShowService.correctNoShow(admin, reservationId, reason);
            ra.addFlashAttribute("message", "노쇼 정정 및 차단 재판정이 완료되었습니다.");
        } catch (BusinessException e) {
            ra.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/members";
    }
}