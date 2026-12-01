package com.example.bowling.service;

import com.example.bowling.dto.LaneInfo;
import com.example.bowling.enums.LaneStatus;
import com.example.bowling.enums.ReservationLaneStatus;
import com.example.bowling.enums.ReservationStatus;
import com.example.bowling.repository.LaneRepository;
import com.example.bowling.repository.UsageRepository;
import com.example.bowling.repository.UsageRepository.Assignment;
import com.example.bowling.repository.UsageRepository.Booking;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.interceptor.TransactionAspectSupport;

import java.time.LocalDateTime;
import java.util.*;

@Service
@PreAuthorize("hasRole('ADMIN')")
public class LaneService {
 private final LaneRepository lanes;
 private final UsageRepository repo;
 private final UsageService usage;

 public LaneService(LaneRepository lanes, UsageRepository repo, UsageService usage) {
  this.lanes = lanes;
  this.repo = repo;
  this.usage = usage;
 }

 @Transactional(readOnly=true)
 public List<LaneInfo> findLanes() { return lanes.findAll(); }
 public record MaintenanceResult(int replaced, List<Long> failedReservations) {}

 private boolean suitable(long lane, LocalDateTime start, Booking b, LocalDateTime now) {
  return !lanes.findOne(lane).laneStatus().equals("MAINTENANCE")
    && (start.isAfter(now) || lanes.countActiveUsage(lane) == 0)
    && !repo.conflict(lane, start, b.end(), b.id());
 }

 // Plan every replacement before deleting any part of the reservation.
 private int replaceBroken(Booking b, LocalDateTime now) {
  List<Assignment> rows = repo.assignments(b.id());
  Set<Long> reserved = new HashSet<>();
  rows.forEach(a -> reserved.add(a.laneId()));
  Map<Assignment,Long> replacements = new LinkedHashMap<>();
  for (Assignment a : rows) {
   if (a.status() != ReservationLaneStatus.WAITING) continue;
   LocalDateTime start = a.start().isAfter(now) ? a.start() : now;
   if (!lanes.findOne(a.laneId()).laneStatus().equals("MAINTENANCE")) continue;
   Optional<Long> candidate = lanes.findAll().stream().map(LaneInfo::laneId)
     .filter(id -> !reserved.contains(id) && suitable(id, start, b, now)).findFirst();
   if (candidate.isEmpty()) throw new BusinessException("필요한 대체 레인이 부족합니다.");
   replacements.put(a,candidate.get());
   reserved.add(candidate.get());
  }
  for (var entry : replacements.entrySet()) {
   Assignment a = entry.getKey();
   repo.removeUnused(a);
   repo.add(b.id(),entry.getValue(),a.start().isAfter(now) ? a.start() : now);
  }
  return replacements.size();
 }

 @Transactional
 public MaintenanceResult markMaintenance(long laneId) {
  lanes.lockAll();
  LocalDateTime now = usage.now();
  List<Long> pending = repo.pendingOnLane(laneId,now).stream().map(Assignment::reservationId).distinct().sorted().toList();
  var affected = new ArrayList<>(pending);
  var active = lanes.findOne(laneId).laneStatus().equals("IN_USE") ? repo.activeOnLane(laneId) : null;
  if (active != null) affected.add(repo.assignment(active.assignmentId()).reservationId());
  else if (lanes.countActiveUsage(laneId)>0) throw new BusinessException("레인과 이용 상태가 일치하지 않습니다.");
  repo.lockBookings(affected);
  if (active != null) {
   if (active.start().toLocalDate().isBefore(now.toLocalDate()))
    throw new BusinessException("이전 영업일의 미종료 기록을 확인한 후 점검 처리하세요.");
   Assignment a = repo.assignment(active.assignmentId());
   usage.finishInternal(active,a,now);
   usage.refresh(a.reservationId(),now);
  }
  lanes.setStatus(laneId,LaneStatus.MAINTENANCE,now);
  int replaced = 0;
  List<Long> failed = new ArrayList<>();
  var tx = TransactionAspectSupport.currentTransactionStatus();
  for (long id : pending) {
   Booking b = repo.booking(id);
   Object checkpoint = tx.createSavepoint();
   try {
    if (b.status()==ReservationStatus.CONFIRMED && !now.isBefore(b.start().plusMinutes(15)))
     throw new BusinessException("관리자 재배정 및 실제 시작이 필요합니다.");
    repo.requireCurrentMember(b);
    replaced += replaceBroken(b,now);
   } catch (BusinessException | DataIntegrityViolationException ex) {
    tx.rollbackToSavepoint(checkpoint);
    if (b.status()==ReservationStatus.CONFIRMED) repo.bookingState(id,ReservationStatus.REALLOCATION_FAILED,now);
    failed.add(id);
   } finally {
    tx.releaseSavepoint(checkpoint);
   }
  }
  return new MaintenanceResult(replaced,List.copyOf(failed));
 }

 @Transactional
 public void retryReallocation(long reservationId,Integer actualPeople) {
  lanes.lockAll();
  Booking b=repo.lockBooking(reservationId);
  LocalDateTime now=usage.now();
  if (b.status()!=ReservationStatus.REALLOCATION_FAILED || !now.isBefore(b.end()))
   throw new BusinessException("종료 전 재배정 실패 예약만 재시도할 수 있습니다.");
  repo.requireCurrentMember(b);
  replaceBroken(b,now);
  if (now.isBefore(b.start().plusMinutes(15))) {
   repo.bookingState(b.id(),ReservationStatus.CONFIRMED,now);
  } else {
   if (actualPeople==null) throw new BusinessException("지연된 예약은 실제 방문 인원이 필요합니다.");
   Assignment first=repo.assignments(b.id()).stream().filter(a->a.status()==ReservationLaneStatus.WAITING)
     .findFirst().orElseThrow(()->new BusinessException("시작 가능한 배정이 없습니다."));
   usage.startAfterReallocation(first,b,actualPeople,now);
  }
 }

 @Transactional
 public void resumeCorrectedReservation(long reservationId,int actualPeople) {
  lanes.lockAll();
  Booking b=repo.lockBooking(reservationId);
  LocalDateTime now=usage.now();
  if (!repo.corrected(b.id()) || now.isBefore(b.start()) || !now.isBefore(b.end()))
   throw new BusinessException("종료 전 노쇼 정정 예약만 재개할 수 있습니다.");
  repo.requireCurrentMember(b);
  if (actualPeople<1 || actualPeople>40 || repo.memberConflict(b.identityId(),now,b.end(),b.id()))
   throw new BusinessException("방문 인원 또는 회원의 남은 예약 시간을 확인하세요.");
  List<Assignment> previous=repo.assignments(b.id());
  for (Assignment a : previous) {
   if (a.status()!=ReservationLaneStatus.UNUSED || !repo.byAssignment(a.id()).isEmpty())
    throw new BusinessException("실제 이용한 배정은 재개할 수 없습니다.");
  }
  Set<Long> preferred=new LinkedHashSet<>();
  previous.stream().map(Assignment::laneId).sorted().forEach(preferred::add);
  lanes.findAll().forEach(l -> preferred.add(l.laneId()));
  int required=(actualPeople+3)/4;
  List<Long> available=preferred.stream().filter(id->suitable(id,now,b,now))
    .limit(Math.max(previous.size(),required)).toList();
  if (available.size()<required) throw new BusinessException("남은 시간에 필요한 레인을 확보할 수 없습니다.");
  previous.forEach(repo::removeUnused);
  List<Assignment> assigned=available.stream().map(id->repo.add(b.id(),id,now)).toList();
  repo.clearCancellationAndStart(b.id(),now);
  usage.startAfterReallocation(assigned.getFirst(),b,actualPeople,now);
 }

 @Transactional
 public void restoreLane(long id) {
  lanes.lockAll();
  if (!lanes.findOne(id).laneStatus().equals("MAINTENANCE") || lanes.countActiveUsage(id)>0)
   throw new BusinessException("점검 중이며 실제 이용이 없는 레인만 복구할 수 있습니다.");
  lanes.setStatus(id,LaneStatus.AVAILABLE,usage.now());
 }
}
