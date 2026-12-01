package com.example.bowling;
import com.example.bowling.repository.*;
import com.example.bowling.service.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.context.annotation.Import;
import java.time.*;
import java.sql.Timestamp;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.security.test.context.support.WithMockUser;
import static org.assertj.core.api.Assertions.*;

@SpringBootTest @Import(LaneUsageIntegrationTest.FixedClock.class) @ActiveProfiles("demo") @WithMockUser(roles="ADMIN")
@DirtiesContext(classMode=DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class LaneUsageIntegrationTest {
 @Autowired LaneRepository lanes;@Autowired UsageRepository repo;@Autowired UsageService usage;@Autowired LaneService service;@Autowired JdbcTemplate jdbc;
 static final LocalDateTime NOW=LocalDateTime.of(2026,11,28,13,14,59);
 @TestConfiguration static class FixedClock {
  @Bean @Primary Clock testClock(){return Clock.fixed(NOW.atZone(ZoneId.of("Asia/Seoul")).toInstant(),ZoneId.of("Asia/Seoul"));}
 }
 @BeforeEach void alignFixtures(){
  jdbc.update("UPDATE RESERVATION SET reservation_start_time=?,reservation_end_time=? WHERE reservation_id IN (1001,1002)",Timestamp.valueOf(NOW.minusMinutes(15).plusSeconds(1)),Timestamp.valueOf(NOW.plusMinutes(45)));
  jdbc.update("UPDATE RESERVATION_LANE SET assigned_start_time=? WHERE reservation_id IN (1001,1002)",Timestamp.valueOf(NOW.minusMinutes(15).plusSeconds(1)));
  jdbc.update("UPDATE RESERVATION SET reservation_start_time=?,reservation_end_time=? WHERE reservation_id=1003",Timestamp.valueOf(NOW.minusDays(1)),Timestamp.valueOf(NOW.minusDays(1).plusHours(1)));
  jdbc.update("UPDATE RESERVATION_LANE SET assigned_start_time=? WHERE reservation_id=1003",Timestamp.valueOf(NOW.minusDays(1)));
  jdbc.update("UPDATE USAGE SET actual_start_time=?,actual_end_time=? WHERE usage_id=5001",Timestamp.valueOf(NOW.minusDays(1)),Timestamp.valueOf(NOW.minusDays(1).plusMinutes(55)));
 }
 private void booking(long id,long member,LocalDateTime start,LocalDateTime end,long lane){
  jdbc.update("INSERT INTO RESERVATION(reservation_id,identity_id,reservation_start_time,reservation_end_time,person_count,status) VALUES(?,?,?,?,1,'CONFIRMED')",id,member,Timestamp.valueOf(start),Timestamp.valueOf(end));
  jdbc.update("INSERT INTO RESERVATION_LANE(reservation_id,lane_id,assigned_start_time) VALUES(?,?,?)",id,lane,Timestamp.valueOf(start));
 }
 private String status(long id){return repo.booking(id).status().name();}
 @Test void initial(){assertThat(lanes.findAll()).hasSize(10);assertThat(lanes.findOne(9).laneStatus()).isEqualTo("MAINTENANCE");}
 @Test void startEnd(){long id=usage.startUsage(101,3);assertThat(status(1001)).isEqualTo("IN_USE");assertThat(lanes.findOne(1).occupied()).isTrue();usage.endUsage(id);assertThat(status(1001)).isEqualTo("COMPLETED");assertThat(lanes.findOne(1).laneStatus()).isEqualTo("AVAILABLE");}
 @Test void multi(){long a=usage.startUsage(102,6);long b=usage.startUsage(103,null);usage.endUsage(a);assertThat(status(1002)).isEqualTo("IN_USE");usage.endUsage(b);assertThat(status(1002)).isEqualTo("COMPLETED");}
 @Test void duplicate(){usage.startUsage(101,3);assertThatThrownBy(()->usage.startUsage(101,3)).isInstanceOf(BusinessException.class);assertThat(repo.byAssignment(101)).hasSize(1);}
 @Test void unused(){long a=usage.startUsage(102,6);usage.markUnused(103);usage.endUsage(a);assertThat(status(1002)).isEqualTo("COMPLETED");assertThat(repo.byAssignment(103)).isEmpty();}
 @Test void allUnusedRollback(){assertThatThrownBy(()->usage.markUnused(101)).isInstanceOf(BusinessException.class);assertThat(repo.assignment(101).status().name()).isEqualTo("WAITING");}
 @Test void completedCannotRestart(){assertThatThrownBy(()->usage.startUsage(104,null)).isInstanceOf(BusinessException.class);}
 @Test void completedCannotEndAgain(){assertThatThrownBy(()->usage.endUsage(5001)).isInstanceOf(BusinessException.class);}
 @Test void maintenanceAndRestore(){service.markMaintenance(8);assertThat(lanes.findOne(8).laneStatus()).isEqualTo("MAINTENANCE");service.restoreLane(8);assertThat(lanes.findOne(8).laneStatus()).isEqualTo("AVAILABLE");}
 @Test void reallocate(){var result=service.markMaintenance(1);assertThat(result.replaced()).isEqualTo(1);assertThatThrownBy(()->repo.assignment(101)).isInstanceOf(BusinessException.class);assertThat(repo.assignments(1001).getFirst().laneId()).isEqualTo(4);}
 @Test void activeFailureEndsUsage(){long id=usage.startUsage(101,3);service.markMaintenance(1);assertThat(repo.usage(id).end()).isNotNull();assertThat(lanes.findOne(1).laneStatus()).isEqualTo("MAINTENANCE");assertThat(repo.assignment(101).laneId()).isEqualTo(1);}
 @Test void wholeFinish(){usage.startUsage(102,6);usage.finishReservation(1002);assertThat(status(1002)).isEqualTo("COMPLETED");assertThat(repo.assignment(103).status().name()).isEqualTo("UNUSED");}
 @Test void capacity(){assertThatThrownBy(()->usage.startUsage(101,5)).isInstanceOf(BusinessException.class);assertThat(repo.byAssignment(101)).isEmpty();}
 @Test void addLane(){usage.startUsage(101,3);long id=usage.addLane(1001,5,5);assertThat(repo.usage(id).end()).isNull();assertThat(repo.assignments(1001)).hasSize(2);}
 @Test void additionalBeforeStart(){assertThatThrownBy(()->usage.addLane(1001,5,5)).isInstanceOf(BusinessException.class);assertThat(repo.assignments(1001)).hasSize(1);}
 @Test void noShowCannotStart(){jdbc.update("UPDATE RESERVATION SET status='NO_SHOW',no_show_processed_at=LOCALTIMESTAMP WHERE reservation_id=1001");assertThatThrownBy(()->usage.startUsage(101,3)).isInstanceOf(BusinessException.class);}
 @Test void failureKeepsAssignment(){jdbc.update("UPDATE LANE SET status='MAINTENANCE' WHERE lane_id<>1");var r=service.markMaintenance(1);assertThat(r.failedReservations()).contains(1001L);assertThat(status(1001)).isEqualTo("REALLOCATION_FAILED");assertThat(repo.assignment(101).laneId()).isEqualTo(1);}
 @Test void startsAtThirteenAndExtends(){usage.startUsage(101,3);usage.extendReservation(1001,30);assertThat(repo.booking(1001).end()).isEqualTo(NOW.plusMinutes(75));}
 @Test void memberOverlapBlocksExtension(){usage.startUsage(101,3);booking(2001,101,NOW.plusMinutes(45),NOW.plusMinutes(105),6);assertThatThrownBy(()->usage.extendReservation(1001,30)).isInstanceOf(BusinessException.class);assertThat(repo.booking(1001).end()).isEqualTo(NOW.plusMinutes(45));}
 @Test void oneLaneConflictBlocksWholeExtension(){usage.startUsage(102,6);booking(2002,103,NOW.plusMinutes(45),NOW.plusMinutes(105),3);assertThatThrownBy(()->usage.extendReservation(1002,30)).isInstanceOf(BusinessException.class);assertThat(repo.booking(1002).end()).isEqualTo(NOW.plusMinutes(45));}
 @Test void afterMidnightBlocked(){jdbc.update("UPDATE RESERVATION SET reservation_end_time=? WHERE reservation_id=1001",Timestamp.valueOf(NOW.toLocalDate().atTime(23,30)));usage.startUsage(101,3);assertThatThrownBy(()->usage.extendReservation(1001,60)).isInstanceOf(BusinessException.class);}
 @Test void partialFinishThenStartRemaining(){long first=usage.startUsage(102,6);usage.endUsage(first);usage.startUsage(103,null);assertThat(status(1002)).isEqualTo("IN_USE");}
 @Test void earlyCompletionKeepsSlot(){long id=usage.startUsage(101,3);usage.endUsage(id);assertThat(repo.conflict(1,NOW,NOW.plusMinutes(1),9999)).isTrue();assertThat(repo.conflict(1,NOW.plusMinutes(45),NOW.plusMinutes(60),9999)).isFalse();}
 @Test void unusedAllocationKeepsSlot(){usage.startUsage(102,6);usage.markUnused(103);assertThat(repo.conflict(3,NOW,NOW.plusMinutes(1),9999)).isTrue();}
 @Test void addedLaneStartsAtCurrentTime(){usage.startUsage(101,3);usage.addLane(1001,5,null);assertThat(repo.assignment(1001,5).start()).isEqualTo(NOW);}
 private void reachedBoundary(long id){
  jdbc.update("UPDATE RESERVATION SET reservation_start_time=? WHERE reservation_id=?",Timestamp.valueOf(NOW.minusMinutes(15)),id);
 }
 @Test void exactlyFifteenMinutesBlocksFirstStartEvenBeforeScan(){
  reachedBoundary(1001);
  assertThatThrownBy(()->usage.startUsage(101,3)).hasMessageContaining("NO_SHOW_REQUIRES_CORRECTION");
  assertThat(repo.booking(1001).actual()).isNull();
  assertThat(repo.byAssignment(101)).isEmpty();
 }
 @Test void laterLaneDoesNotRepeatFirstStartDeadline(){
  usage.startUsage(102,6);
  reachedBoundary(1002);
  assertThat(usage.startUsage(103,null)).isPositive();
 }
 @Test void failedStartDoesNotSaveAttendance(){
  jdbc.update("UPDATE LANE SET status='MAINTENANCE' WHERE lane_id=1");
  assertThatThrownBy(()->usage.startUsage(101,3)).isInstanceOf(BusinessException.class);
  assertThat(repo.booking(1001).actual()).isNull();
 }
 @Test void deletedMemberCanFinishAndRemainsInHistory(){
  long id=usage.startUsage(101,3);
  jdbc.update("DELETE FROM MEMBER WHERE identity_id=101");
  assertThatThrownBy(()->usage.addLane(1001,5,4)).isInstanceOf(BusinessException.class);
  assertThatThrownBy(()->usage.extendReservation(1001,5)).isInstanceOf(BusinessException.class);
  usage.endUsage(id);
  assertThat(lanes.schedules(1).getFirst().memberName()).isEqualTo("탈퇴 회원");
  assertThat(repo.listAll()).anyMatch(row->row.usageId()==id && row.memberName().equals("탈퇴 회원"));
 }
 @Test void missingEndCanBeCorrectedTheFollowingDay(){
  long id=usage.startUsage(101,3);
  LocalDateTime start=NOW.minusDays(1);
  jdbc.update("UPDATE USAGE SET actual_start_time=? WHERE usage_id=?",Timestamp.valueOf(start),id);
  assertThat(usage.findUnfinishedUsages()).extracting("usageId").contains(id);
  assertThatThrownBy(()->usage.correctUnfinishedEnd(id,NOW.plusSeconds(1))).isInstanceOf(BusinessException.class);
  usage.correctUnfinishedEnd(id,start.plusMinutes(30));
  assertThat(repo.usage(id).end()).isEqualTo(start.plusMinutes(30));
  assertThat(usage.findUnfinishedUsages()).isEmpty();
 }
 @Test void lateFacilityRetryStartsInSameTransaction(){
  jdbc.update("UPDATE LANE SET status='MAINTENANCE' WHERE lane_id<>1");
  service.markMaintenance(1);
  reachedBoundary(1001);
  service.restoreLane(5);
  assertThatThrownBy(()->service.retryReallocation(1001,null)).isInstanceOf(BusinessException.class);
  assertThat(repo.assignment(101).laneId()).isEqualTo(1);
  service.retryReallocation(1001,3);
  var assignment=repo.assignment(1001,5);
  assertThat(assignment.start()).isEqualTo(NOW);
  assertThat(repo.byAssignment(assignment.id())).hasSize(1);
  assertThat(status(1001)).isEqualTo("IN_USE");
 }
 @Test void failureOnWaitingLaneDoesNotStopInUseReservation(){
  usage.startUsage(102,6);
  jdbc.update("UPDATE LANE SET status='MAINTENANCE' WHERE lane_id NOT IN (2,3)");
  assertThat(service.markMaintenance(3).failedReservations()).contains(1002L);
  assertThat(status(1002)).isEqualTo("IN_USE");
  assertThat(repo.byAssignment(102)).hasSize(1);
 }
 private void correctedReservation(){
  jdbc.update("UPDATE MEMBER SET role='ADMIN' WHERE member_id=103");
  jdbc.update("""
    UPDATE RESERVATION SET status='CANCELLED',cancelled_at=?,cancel_reason='NO_SHOW_CORRECTED',
    no_show_processed_at=?,no_show_corrected_at=?,no_show_corrected_by=103,no_show_correction_reason='방문 확인'
    WHERE reservation_id=1001
    """,Timestamp.valueOf(NOW),Timestamp.valueOf(NOW.minusMinutes(1)),Timestamp.valueOf(NOW));
  jdbc.update("UPDATE RESERVATION_LANE SET usage_status='UNUSED' WHERE reservation_id=1001");
 }
 @Test void correctionSurvivesFailedResumeAndSuccessfulRetryUsesRemainingTime(){
  correctedReservation();
  jdbc.update("UPDATE LANE SET status='MAINTENANCE'");
  assertThatThrownBy(()->service.resumeCorrectedReservation(1001,3)).isInstanceOf(BusinessException.class);
  assertThat(repo.corrected(1001)).isTrue();
  service.restoreLane(6);
  service.resumeCorrectedReservation(1001,3);
  assertThat(repo.assignment(1001,6).start()).isEqualTo(NOW);
  assertThat(repo.booking(1001).end()).isEqualTo(NOW.plusMinutes(45));
  assertThat(status(1001)).isEqualTo("IN_USE");
  assertThat(jdbc.queryForObject("SELECT no_show_corrected_by FROM RESERVATION WHERE reservation_id=1001",Long.class)).isEqualTo(103L);
 }
 @Test void extensionMayExceedTwoHoursBeforeClosing(){
  usage.startUsage(101,3);
  usage.extendReservation(1001,150);
  assertThat(repo.booking(1001).end()).isEqualTo(NOW.plusMinutes(195));
 }
 @Autowired org.springframework.transaction.PlatformTransactionManager transactions;
 private boolean runScan(long reservationId,LocalDateTime time){
  return new org.springframework.transaction.support.TransactionTemplate(transactions).execute(status->{
   lanes.lockAll();repo.lockBooking(reservationId);
   return repo.claimNoShow(reservationId,time);
  });
 }
 @Test void scanAndStartAtBoundaryCannotBothSucceed() throws Exception {
  reachedBoundary(1001);
  var go=new java.util.concurrent.CountDownLatch(1);
  try(var pool=java.util.concurrent.Executors.newSingleThreadExecutor()){
   var scan=pool.submit(()->{go.await();return runScan(1001,NOW);});
   go.countDown();
   assertThatThrownBy(()->usage.startUsage(101,3)).isInstanceOf(BusinessException.class);
   assertThat(scan.get(10,java.util.concurrent.TimeUnit.SECONDS)).isTrue();
  }
  assertThat(runScan(1001,NOW)).isFalse();
  assertThat(repo.assignment(101).status().name()).isEqualTo("UNUSED");
  assertThat(repo.byAssignment(101)).isEmpty();
  assertThat(lanes.findOne(1).laneStatus()).isEqualTo("AVAILABLE");
 }
 @Test void scanExcludesFacilityFailuresAndReservationsWithAStartedLane(){
  usage.startUsage(102,6);
  jdbc.update("UPDATE RESERVATION SET status='REALLOCATION_FAILED' WHERE reservation_id=1001");
  assertThat(runScan(1002,NOW.plusMinutes(1))).isFalse();
  assertThat(runScan(1001,NOW.plusMinutes(1))).isFalse();
 }
 @Test void partialAdditionalLanesRollBackWithAttendance(){
  usage.startUsage(101,3);
  assertThatThrownBy(()->usage.updateAttendanceAndLanes(1001,9,java.util.List.of(5L,2L))).isInstanceOf(BusinessException.class);
  assertThat(repo.assignments(1001)).hasSize(1);
  assertThat(repo.booking(1001).actual()).isEqualTo(3);
  usage.updateAttendanceAndLanes(1001,9,java.util.List.of(5L,6L));
  assertThat(repo.booking(1001).actual()).isEqualTo(9);
 }
 @Test void previousDayOpenLaneBlocksActualStartWithoutChangingEndTime(){
  booking(2004,103,NOW.minusDays(1),NOW.minusDays(1).plusHours(1),1);
  var previous=repo.assignment(2004,1);
  repo.state(previous.id(),com.example.bowling.enums.ReservationLaneStatus.IN_USE);
  long old=repo.create(previous.id(),NOW.minusDays(1));
  jdbc.update("UPDATE LANE SET status='IN_USE' WHERE lane_id=1");
  assertThat(repo.conflict(1,NOW,NOW.plusMinutes(10),1001)).isFalse();
  assertThatThrownBy(()->usage.startUsage(101,3)).isInstanceOf(BusinessException.class);
  assertThatThrownBy(()->service.markMaintenance(1)).isInstanceOf(BusinessException.class);
  assertThat(repo.usage(old).end()).isNull();
 }
 @Test void concurrentStartsCreateExactlyOneUsage() throws Exception {
  var pool=java.util.concurrent.Executors.newFixedThreadPool(2);
  var ready=new java.util.concurrent.CountDownLatch(2);
  var go=new java.util.concurrent.CountDownLatch(1);
  java.util.concurrent.Callable<Boolean> task=()->{
   var context=org.springframework.security.core.context.SecurityContextHolder.createEmptyContext();
   context.setAuthentication(org.springframework.security.authentication.UsernamePasswordAuthenticationToken.authenticated("test-admin","unused",org.springframework.security.core.authority.AuthorityUtils.createAuthorityList("ROLE_ADMIN")));
   org.springframework.security.core.context.SecurityContextHolder.setContext(context);
   try {
    ready.countDown();
    if(!go.await(10,java.util.concurrent.TimeUnit.SECONDS))throw new IllegalStateException("Start barrier timed out");
    try {usage.startUsage(101,3);return true;}catch(BusinessException expected){return false;}
   }finally{org.springframework.security.core.context.SecurityContextHolder.clearContext();}
  };
  try {
   var first=pool.submit(task);var second=pool.submit(task);
   assertThat(ready.await(10,java.util.concurrent.TimeUnit.SECONDS)).isTrue();go.countDown();
   assertThat(java.util.List.of(first.get(15,java.util.concurrent.TimeUnit.SECONDS),second.get(15,java.util.concurrent.TimeUnit.SECONDS))).containsExactlyInAnyOrder(true,false);
   assertThat(repo.byAssignment(101)).hasSize(1);assertThat(lanes.countActiveUsage(1)).isEqualTo(1);
  }finally{go.countDown();pool.shutdownNow();}
 }
}
