package com.example.bowling.service;
import com.example.bowling.repository.*;
import com.example.bowling.repository.UsageRepository.*;
import com.example.bowling.enums.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.*;
import java.util.List;
import static com.example.bowling.enums.ReservationLaneStatus.*;

@Service
@PreAuthorize("hasRole('ADMIN')")
public class UsageService {
 private final UsageRepository repo;
 private final LaneRepository lanes;
 private final int openHour;
 private final Clock clock;
 public UsageService(UsageRepository repo,LaneRepository lanes,@Value("${bowling.business.open-hour:13}") int openHour,Clock clock){this.repo=repo;this.lanes=lanes;this.openHour=openHour;this.clock=clock;}
 LocalDateTime now(){return LocalDateTime.now(clock.withZone(ZoneId.of("Asia/Seoul")));}
 private void usable(Booking b){if(b.status()!=ReservationStatus.CONFIRMED && b.status()!=ReservationStatus.IN_USE)throw new BusinessException("확정 또는 이용 중인 예약만 처리할 수 있습니다.");}
 private void window(Booking b,LocalDateTime n){
  if(n.isBefore(b.start()) || !n.isBefore(b.end()))throw new BusinessException("예약 시작부터 종료 전까지만 이용할 수 있습니다.");
 }
 private void recordPeople(Booking booking, Integer people, LocalDateTime now) {
  if (people == null || people < 1 || people > 40)
   throw new BusinessException("실제 방문 인원은 1~40명이어야 합니다.");
  long usableLanes = repo.assignments(booking.id()).stream()
    .filter(a -> a.status() == WAITING || a.status() == IN_USE)
    .filter(a -> !a.start().isAfter(now))
    .filter(a -> a.status() == IN_USE || (lanes.findOne(a.laneId()).laneStatus().equals("AVAILABLE")
      && lanes.countActiveUsage(a.laneId()) == 0)).count();
  if (people > usableLanes * 4) throw new BusinessException("레인 수용 인원을 초과합니다.");
  repo.attendance(booking.id(), people, now);
 }

 @Transactional public long startUsage(long assignmentId, Integer actualPeople) {
  lanes.lockAll();
  Assignment assignment = repo.assignment(assignmentId);
  Booking booking = repo.lockBooking(assignment.reservationId());
  usable(booking);
  repo.requireCurrentMember(booking);
  LocalDateTime time = now();
  window(booking, time);
  if (booking.status() == ReservationStatus.CONFIRMED) {
   if (!time.isBefore(booking.start().plusMinutes(15)))
    throw new BusinessException("NO_SHOW_REQUIRES_CORRECTION: 첫 이용 가능 시간이 지났습니다. 노쇼 처리 및 관리자 정정이 필요합니다.");
   recordPeople(booking, actualPeople, time);
  }
  return begin(assignment, booking, time);
 }

 // Caller holds the common locks and has validated the exceptional transition.
 long startAfterReallocation(Assignment first, Booking booking, int people, LocalDateTime time) {
  repo.requireCurrentMember(booking);
  window(booking, time);
  recordPeople(booking, people, time);
  return begin(first, booking, time);
 }
 private long begin(Assignment a,Booking b,LocalDateTime n){
  if(a.status()!=WAITING||!repo.byAssignment(a.id()).isEmpty())throw new BusinessException("이용대기 배정만 시작할 수 있습니다.");
  if(!lanes.findOne(a.laneId()).laneStatus().equals("AVAILABLE")||lanes.countActiveUsage(a.laneId())>0)throw new BusinessException("이용가능 레인만 시작할 수 있습니다.");
  if(n.isBefore(a.start()))throw new BusinessException("배정 시작시간 이전입니다.");
  if(repo.conflict(a.laneId(),n,b.end(),b.id()))throw new BusinessException("다른 예약과 시간이 중복됩니다.");
  long id=repo.create(a.id(),n);lanes.setStatus(a.laneId(),LaneStatus.IN_USE,n);
  repo.state(a.id(),IN_USE);repo.bookingState(b.id(),ReservationStatus.IN_USE,n);return id;
 }
 @Transactional public void endUsage(long usageId){
  lanes.lockAll();UsageState u=repo.usage(usageId);Assignment a=repo.assignment(u.assignmentId());repo.lockBooking(a.reservationId());
  LocalDateTime time=now();finishInternal(u,a,time);refresh(a.reservationId(),time);
 }
 @Transactional(readOnly=true)
 public List<com.example.bowling.dto.UsageInfo> findUnfinishedUsages() {
  return repo.unfinishedBefore(now().toLocalDate().atStartOfDay());
 }
 @Transactional public void correctUnfinishedEnd(long usageId, LocalDateTime actualEnd) {
  lanes.lockAll();
  UsageState u = repo.usage(usageId);
  Assignment a = repo.assignment(u.assignmentId());
  repo.lockBooking(a.reservationId());
  LocalDateTime time=now();
  if (!u.start().toLocalDate().isBefore(time.toLocalDate()))
   throw new BusinessException("당일 이용은 일반 종료로 처리하세요.");
  if (actualEnd==null || actualEnd.isAfter(time) || actualEnd.isBefore(u.start()))
   throw new BusinessException("확인한 종료시각은 실제 시작과 현재 사이여야 합니다.");
  closeUsage(u,a,actualEnd,time);
  refresh(a.reservationId(),time);
 }
 void finishInternal(UsageState u,Assignment a,LocalDateTime n){
  if (u.start().toLocalDate().isBefore(n.toLocalDate()))
   throw new BusinessException("이전 영업일의 이용은 실제 종료시각을 확인해 정정하세요.");
  closeUsage(u,a,n,n);
 }
 private void closeUsage(UsageState u, Assignment a, LocalDateTime actualEnd, LocalDateTime n) {
  if(a.status()!=IN_USE||u.end()!=null)throw new BusinessException("이용 중인 기록만 종료할 수 있습니다.");
  repo.finish(u.id(),actualEnd);repo.state(a.id(),COMPLETED);lanes.setStatus(a.laneId(),LaneStatus.AVAILABLE,n);
 }
 void refresh(long id,LocalDateTime n){
  Booking b=repo.booking(id);List<Assignment> list=repo.assignments(id);
  if(b.status()==ReservationStatus.REALLOCATION_FAILED||b.status()==ReservationStatus.CANCELLED||b.status()==ReservationStatus.NO_SHOW)return;
  boolean used=list.stream().anyMatch(a->a.status()==COMPLETED||a.status()==IN_USE);
  boolean done=list.stream().allMatch(a->a.status()==COMPLETED||a.status()==UNUSED);
  if(done&&!used)throw new BusinessException("전체 미사용 예약은 관리자 노쇼 정책에 따라 별도로 처리하세요.");
  repo.bookingState(id,done?ReservationStatus.COMPLETED:used?ReservationStatus.IN_USE:ReservationStatus.CONFIRMED,n);
 }
 @Transactional public void markUnused(long assignmentId){
  lanes.lockAll();Assignment a=repo.assignment(assignmentId);Booking b=repo.lockBooking(a.reservationId());usable(b);
  if(a.status()!=WAITING||!repo.byAssignment(a.id()).isEmpty())throw new BusinessException("이용대기 레인만 미사용 처리할 수 있습니다.");
  repo.state(a.id(),UNUSED);refresh(b.id(),now());
 }
 @Transactional public void finishReservation(long id){
  lanes.lockAll();Booking b=repo.lockBooking(id);usable(b);LocalDateTime n=now();
  for(Assignment a:repo.assignments(id)){
   if(a.status()==IN_USE)finishInternal(repo.byAssignment(a.id()).get(0),a,n);
   else if(a.status()==WAITING)repo.state(a.id(),UNUSED);
  }
  refresh(id,n);
 }
 @Transactional public void extendReservation(long id,int minutes){
  lanes.lockAll();Booking b=repo.lockBooking(id);usable(b);LocalDateTime n=now();
  if(b.status()!=ReservationStatus.IN_USE||minutes<=0||!n.isBefore(b.end()))throw new BusinessException("이용 중 예약만 종료 전에 양수 분만큼 연장할 수 있습니다.");
  LocalDateTime end=b.end().plusMinutes(minutes),close=b.start().toLocalDate().plusDays(1).atStartOfDay();
  if(b.start().getHour()<openHour||end.isAfter(close))throw new BusinessException("영업시간을 초과합니다.");
  repo.requireCurrentMember(b);
  if(repo.memberConflict(b.identityId(),b.start(),end,id))throw new BusinessException("회원의 다른 예약과 시간이 중복됩니다.");
  for(Assignment a:repo.assignments(id)){
   if(lanes.findOne(a.laneId()).laneStatus().equals("MAINTENANCE")||repo.conflict(a.laneId(),a.start(),end,id))throw new BusinessException("점검 또는 다음 예약과 충돌하여 전체 연장할 수 없습니다.");
  }
  repo.extend(id,end,n);
 }
 @Transactional
 public long addLane(long id,long laneId,Integer actualPeople) {
  return updateAttendanceAndLanes(id,actualPeople,java.util.List.of(laneId)).getFirst();
 }

 @Transactional
 public List<Long> updateAttendanceAndLanes(long id,Integer actualPeople,List<Long> newLaneIds) {
  lanes.lockAll();
  Booking b=repo.lockBooking(id);
  if (b.status()!=ReservationStatus.IN_USE) throw new BusinessException("이용 중인 예약만 변경할 수 있습니다.");
  repo.requireCurrentMember(b);
  LocalDateTime time=now();
  window(b,time);
  var existing=new java.util.HashSet<Long>();
  repo.assignments(id).forEach(a->existing.add(a.laneId()));
  var added=new java.util.ArrayList<Assignment>();
  for(long laneId:newLaneIds) {
   if(!existing.add(laneId)) throw new BusinessException("이미 배정되었거나 중복 선택한 레인입니다.");
   if(!lanes.findOne(laneId).laneStatus().equals("AVAILABLE") || lanes.countActiveUsage(laneId)>0
     || repo.conflict(laneId,time,b.end(),id)) throw new BusinessException("추가할 수 없는 레인입니다.");
   added.add(repo.add(id,laneId,time));
  }
  recordPeople(b,actualPeople==null ? b.actual() : actualPeople,time);
  return added.stream().map(a->begin(a,b,time)).toList();
 }
}
