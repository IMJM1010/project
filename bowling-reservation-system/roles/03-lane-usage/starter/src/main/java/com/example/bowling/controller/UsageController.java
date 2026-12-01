package com.example.bowling.controller;
import com.example.bowling.repository.UsageRepository;
import com.example.bowling.service.*;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller @RequestMapping("/usages")
public class UsageController {
 private final UsageRepository repo;private final UsageService service;private final LaneService laneService;
 public UsageController(UsageRepository repo,UsageService service,LaneService laneService){this.repo=repo;this.service=service;this.laneService=laneService;}
 @GetMapping public String list(Model m){m.addAttribute("usages",repo.listAll());m.addAttribute("unfinished",service.findUnfinishedUsages());return "usages/list";}
 private String action(Runnable f,String redirect,RedirectAttributes r){try{f.run();r.addFlashAttribute("message","처리 완료");}catch(BusinessException|DataAccessException e){r.addFlashAttribute("error",e instanceof BusinessException?e.getMessage():"DB 처리 실패");}return "redirect:"+redirect;}
 @PostMapping("/start") public String start(@RequestParam long reservationLaneId,@RequestParam(required=false) Integer actualPersonCount,@RequestParam long laneId,RedirectAttributes r){return action(()->service.startUsage(reservationLaneId,actualPersonCount),"/lanes/"+laneId,r);}
 @PostMapping("/{id}/end") public String end(@PathVariable long id,RedirectAttributes r){return action(()->service.endUsage(id),"/usages",r);}
 @PostMapping("/unused") public String unused(@RequestParam long reservationLaneId,@RequestParam long laneId,RedirectAttributes r){return action(()->service.markUnused(reservationLaneId),"/lanes/"+laneId,r);}
 @PostMapping("/finish-reservation") public String finish(@RequestParam long reservationId,@RequestParam long laneId,RedirectAttributes r){return action(()->service.finishReservation(reservationId),"/lanes/"+laneId,r);}
 @PostMapping("/extend") public String extend(@RequestParam long reservationId,@RequestParam int minutes,@RequestParam long laneId,RedirectAttributes r){return action(()->service.extendReservation(reservationId,minutes),"/lanes/"+laneId,r);}
 @PostMapping("/add-lane") public String add(@RequestParam long reservationId,@RequestParam(required=false) Integer actualPersonCount,@RequestParam(required=false) java.util.List<Long> newLaneId,@RequestParam long laneId,RedirectAttributes r){return action(()->service.updateAttendanceAndLanes(reservationId,actualPersonCount,newLaneId==null ? java.util.List.of() : newLaneId),"/lanes/"+laneId,r);}
 @PostMapping("/{id}/correct-end")
 public String correctEnd(@PathVariable long id,@RequestParam java.time.LocalDateTime actualEnd,RedirectAttributes r){
  return action(()->service.correctUnfinishedEnd(id,actualEnd),"/usages",r);
 }
 @PostMapping("/retry")
 public String retry(@RequestParam long reservationId,@RequestParam(required=false) Integer actualPersonCount,RedirectAttributes r){
  return action(()->laneService.retryReallocation(reservationId,actualPersonCount),"/lanes",r);
 }
 @PostMapping("/resume")
 public String resume(@RequestParam long reservationId,@RequestParam int actualPersonCount,RedirectAttributes r){
  return action(()->laneService.resumeCorrectedReservation(reservationId,actualPersonCount),"/lanes",r);
 }
}
