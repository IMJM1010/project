package db_bowling.controller;

import db_bowling.domain.Member;
import db_bowling.service.MemberService;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
@RequestMapping("/members")
public class MemberController {

    private final MemberService memberService;

    public MemberController(MemberService memberService) {
        this.memberService = memberService;
    }

    @GetMapping
    public String list(@RequestParam(required = false) String keyword, Model model) {
        model.addAttribute("members", memberService.getMembers(keyword));
        model.addAttribute("keyword", keyword);
        return "members/list";
    }

    @GetMapping("/new")
    public String createForm(Model model) {
        model.addAttribute("member", new Member());
        return "members/form";
    }

    @PostMapping
    public String create(@ModelAttribute Member member, RedirectAttributes rttr) {
        try {
            memberService.registerMember(member);
            rttr.addFlashAttribute("message", "회원가입(또는 탈퇴 계정 재활성화)이 완료되었습니다.");
            return "redirect:/members";
        } catch (IllegalArgumentException e) {
            rttr.addFlashAttribute("errorMessage", e.getMessage());
            return "redirect:/members/new";
        }
    }

    @GetMapping("/{id}")
    public String detail(@PathVariable Long id, Model model) {
        model.addAttribute("member", memberService.getMember(id));
        return "members/detail";
    }

    @PostMapping("/{id}/edit")
    public String edit(@PathVariable Long id, @ModelAttribute Member member, RedirectAttributes rttr) {
        try {
            member.setMemberId(id);
            memberService.modifyMember(member);
            rttr.addFlashAttribute("message", "회원 정보가 수정되었습니다.");
        } catch (IllegalArgumentException e) {
            rttr.addFlashAttribute("errorMessage", e.getMessage());
        }
        return "redirect:/members/" + id;
    }

    // 탈퇴(비활성화) 처리
    @PostMapping("/{id}/withdraw")
    public String withdraw(@PathVariable Long id, RedirectAttributes rttr) {
        try {
            memberService.withdrawMember(id);
            rttr.addFlashAttribute("message", "회원 탈퇴(INACTIVE) 처리가 완료되었습니다. 기존 예약 이력은 보존됩니다.");
            return "redirect:/members";
        } catch (IllegalStateException e) {
            rttr.addFlashAttribute("errorMessage", e.getMessage());
            return "redirect:/members/" + id;
        }
    }

    // 노쇼 1회 추가 테스트용 엔드포인트
    @PostMapping("/{id}/noshow")
    public String addNoShow(@PathVariable Long id, RedirectAttributes rttr) {
        memberService.recordNoShow(id);
        rttr.addFlashAttribute("message", "노쇼 1회가 누적되었습니다. (3회 도달 시 30일 신규 예약 제한)");
        return "redirect:/members/" + id;
    }
}