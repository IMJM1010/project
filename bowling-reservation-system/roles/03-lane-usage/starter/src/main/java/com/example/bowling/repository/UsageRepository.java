package com.example.bowling.repository;
import com.example.bowling.dto.UsageInfo;
import com.example.bowling.enums.*;
import com.example.bowling.service.BusinessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.List;

@Repository
public class UsageRepository {
 private final JdbcTemplate jdbc;
 public UsageRepository(JdbcTemplate jdbc){this.jdbc=jdbc;}
 public record Booking(long id,long identityId,ReservationStatus status,LocalDateTime start,LocalDateTime end,int people,Integer actual){}
 public record Assignment(long id,long reservationId,long laneId,LocalDateTime start,ReservationLaneStatus status){}
 public record UsageState(long id,long assignmentId,LocalDateTime start,LocalDateTime end){}
 private static Timestamp ts(LocalDateTime t){return Timestamp.valueOf(t);}
 private static LocalDateTime dt(java.sql.ResultSet rs,int i)throws java.sql.SQLException{Timestamp t=rs.getTimestamp(i);return t==null?null:t.toLocalDateTime();}
 private static <T>T one(List<T> l,String message){return l.stream().findFirst().orElseThrow(()->new BusinessException(message));}
 public Booking booking(long id){
  return one(jdbc.query("SELECT reservation_id,identity_id,status,reservation_start_time,reservation_end_time,person_count,actual_person_count FROM RESERVATION WHERE reservation_id=?",
   (rs,i)->new Booking(rs.getLong(1),rs.getLong(2),ReservationStatus.valueOf(rs.getString(3)),dt(rs,4),dt(rs,5),rs.getInt(6),rs.getObject(7,Integer.class)),id),"예약이 없습니다.");
 }
 public Booking lockBooking(long id){
  lockBookings(List.of(id));
  return booking(id);
 }
 // Call after the ten lane locks. Acquire each class of rows globally in ID order.
 public void lockBookings(List<Long> bookingIds){
  var ids=bookingIds.stream().distinct().sorted().toList();
  var owners=ids.stream().map(this::booking).map(Booking::identityId).distinct().sorted().toList();
  for(long owner:owners) jdbc.queryForObject("SELECT identity_id FROM MEMBER_IDENTITY WHERE identity_id=? FOR UPDATE",Long.class,owner);
  var members=owners.stream().flatMap(owner->jdbc.queryForList("SELECT member_id FROM MEMBER WHERE identity_id=?",Long.class,owner).stream()).sorted().toList();
  for(long member:members) jdbc.queryForObject("SELECT member_id FROM MEMBER WHERE member_id=? FOR UPDATE",Long.class,member);
  for(long id:ids)
  jdbc.queryForObject("SELECT reservation_id FROM RESERVATION WHERE reservation_id=? FOR UPDATE",Long.class,id);
  var rows=ids.stream().flatMap(id->assignments(id).stream()).sorted(java.util.Comparator.comparingLong(Assignment::id)).toList();
  for(Assignment a:rows) jdbc.queryForObject("SELECT reservation_lane_id FROM RESERVATION_LANE WHERE reservation_lane_id=? FOR UPDATE",Long.class,a.id());
  var usages=rows.stream().flatMap(a->byAssignment(a.id()).stream()).sorted(java.util.Comparator.comparingLong(UsageState::id)).toList();
  for(UsageState u:usages) jdbc.queryForObject("SELECT usage_id FROM USAGE WHERE usage_id=? FOR UPDATE",Long.class,u.id());
 }
 public void requireCurrentMember(Booking b){
  int count=jdbc.queryForObject("""
   SELECT COUNT(*) FROM MEMBER_IDENTITY i JOIN MEMBER m ON m.identity_id=i.identity_id
   WHERE i.identity_id=? AND i.is_banned=0 AND m.role='MEMBER'
   """,Integer.class,b.identityId());
  if(count!=1) throw new BusinessException("유효한 회원 계정이 필요합니다. 진행 중인 이용은 종료할 수 있습니다.");
 }
 /**
  * Participates in role 1's no-show/penalty transaction after its ordered lane,
  * identity, member and booking locks. True grants ownership of this one event.
  */
 @org.springframework.transaction.annotation.Transactional(propagation=org.springframework.transaction.annotation.Propagation.MANDATORY)
 public boolean claimNoShow(long reservationId, LocalDateTime time) {
  int changed=jdbc.update("""
   UPDATE RESERVATION SET status='NO_SHOW',no_show_processed_at=?,updated_at=?
   WHERE reservation_id=? AND status='CONFIRMED' AND no_show_processed_at IS NULL
     AND reservation_start_time<=?
     AND NOT EXISTS (SELECT 1 FROM USAGE u JOIN RESERVATION_LANE rl
       ON rl.reservation_lane_id=u.reservation_lane_id WHERE rl.reservation_id=?)
   """,ts(time),ts(time),reservationId,ts(time.minusMinutes(15)),reservationId);
  if (changed==0) return false;
  jdbc.update("UPDATE RESERVATION_LANE SET usage_status='UNUSED' WHERE reservation_id=? AND usage_status='WAITING'",reservationId);
  return true;
 }
 public boolean corrected(long reservationId){
  return jdbc.queryForObject("""
   SELECT COUNT(*) FROM RESERVATION WHERE reservation_id=? AND status='CANCELLED' AND cancel_reason='NO_SHOW_CORRECTED'
    AND no_show_corrected_at IS NOT NULL AND no_show_processed_at IS NOT NULL
   """,Integer.class,reservationId)==1;
 }
 public void clearCancellationAndStart(long id,LocalDateTime time){
  if(jdbc.update("UPDATE RESERVATION SET status='IN_USE', cancelled_at=NULL,cancel_reason=NULL,updated_at=? WHERE reservation_id=? AND status='CANCELLED' AND cancel_reason='NO_SHOW_CORRECTED'",ts(time),id)!=1)
   throw new BusinessException("정정된 노쇼 예약만 재개할 수 있습니다.");
 }
 public void removeUnused(Assignment a){
  if(jdbc.update("""
    DELETE FROM RESERVATION_LANE WHERE reservation_lane_id=? AND usage_status IN ('WAITING','UNUSED')
     AND NOT EXISTS (SELECT 1 FROM USAGE WHERE reservation_lane_id=?)
    """,a.id(),a.id())!=1) throw new BusinessException("사용한 배정은 교체할 수 없습니다.");
 }
 private Assignment assignmentRow(java.sql.ResultSet rs,int i)throws java.sql.SQLException{
  return new Assignment(rs.getLong(1),rs.getLong(2),rs.getLong(3),dt(rs,4),ReservationLaneStatus.valueOf(rs.getString(5)));
 }
 private static final String A="SELECT reservation_lane_id,reservation_id,lane_id,assigned_start_time,usage_status FROM RESERVATION_LANE";
 public Assignment assignment(long id){return one(jdbc.query(A+" WHERE reservation_lane_id=?",this::assignmentRow,id),"배정된 레인이 아닙니다.");}
 public Assignment assignment(long reservation,long lane){return one(jdbc.query(A+" WHERE reservation_id=? AND lane_id=?",this::assignmentRow,reservation,lane),"배정된 레인이 아닙니다.");}
 public List<Assignment> assignments(long reservation){return jdbc.query(A+" WHERE reservation_id=? ORDER BY reservation_lane_id",this::assignmentRow,reservation);}
 public List<Assignment> pendingOnLane(long lane,LocalDateTime now){return jdbc.query("""
 SELECT rl.reservation_lane_id,rl.reservation_id,rl.lane_id,rl.assigned_start_time,rl.usage_status
 FROM RESERVATION_LANE rl JOIN RESERVATION r ON r.reservation_id=rl.reservation_id
 WHERE rl.lane_id=? AND rl.usage_status='WAITING' AND r.status IN ('CONFIRMED','IN_USE')
 AND r.reservation_end_time>? ORDER BY rl.assigned_start_time,rl.reservation_lane_id
 """,this::assignmentRow,lane,ts(now));}
 public List<UsageState> byAssignment(long id){return jdbc.query("SELECT usage_id,reservation_lane_id,actual_start_time,actual_end_time FROM USAGE WHERE reservation_lane_id=?",(rs,i)->new UsageState(rs.getLong(1),rs.getLong(2),dt(rs,3),dt(rs,4)),id);}
 public UsageState usage(long id){return one(jdbc.query("SELECT usage_id,reservation_lane_id,actual_start_time,actual_end_time FROM USAGE WHERE usage_id=?",(rs,i)->new UsageState(rs.getLong(1),rs.getLong(2),dt(rs,3),dt(rs,4)),id),"이용 기록이 없습니다.");}
 public UsageState activeOnLane(long lane){
  return one(jdbc.query("""
   SELECT u.usage_id,u.reservation_lane_id,u.actual_start_time,u.actual_end_time
   FROM USAGE u JOIN RESERVATION_LANE rl ON rl.reservation_lane_id=u.reservation_lane_id
   WHERE rl.lane_id=? AND u.actual_end_time IS NULL
   """,(rs,i)->new UsageState(rs.getLong(1),rs.getLong(2),dt(rs,3),dt(rs,4)),lane),"진행 중 이용 기록이 없습니다.");
 }
 public long create(long assignmentId,LocalDateTime now){
  jdbc.update("INSERT INTO USAGE(reservation_lane_id,actual_start_time) VALUES(?,?)",assignmentId,ts(now));
  return byAssignment(assignmentId).get(0).id();
 }
 public void finish(long id,LocalDateTime now){
  if(jdbc.update("UPDATE USAGE SET actual_end_time=? WHERE usage_id=? AND actual_end_time IS NULL AND actual_start_time<=?",ts(now),id,ts(now))!=1)
   throw new BusinessException("이미 종료되었거나 종료시간이 올바르지 않습니다.");
 }
 public void state(long assignmentId,ReservationLaneStatus s){jdbc.update("UPDATE RESERVATION_LANE SET usage_status=? WHERE reservation_lane_id=?",s.name(),assignmentId);}
 public void bookingState(long id,ReservationStatus s,LocalDateTime now){jdbc.update("UPDATE RESERVATION SET status=?,updated_at=? WHERE reservation_id=?",s.name(),ts(now),id);}
 public void attendance(long id,int n,LocalDateTime now){jdbc.update("UPDATE RESERVATION SET actual_person_count=?,updated_at=? WHERE reservation_id=?",n,ts(now),id);}
 public void extend(long id,LocalDateTime end,LocalDateTime now){jdbc.update("UPDATE RESERVATION SET reservation_end_time=?,updated_at=? WHERE reservation_id=?",ts(end),ts(now),id);}
 public Assignment add(long reservation,long lane,LocalDateTime now){
  jdbc.update("INSERT INTO RESERVATION_LANE(reservation_id,lane_id,assigned_start_time,usage_status) VALUES(?,?,?,'WAITING')",reservation,lane,ts(now));
  return assignment(reservation,lane);
 }
 public boolean conflict(long lane,LocalDateTime start,LocalDateTime end,long excludedReservation){
  return jdbc.queryForObject("""
  SELECT COUNT(*) FROM RESERVATION_LANE rl JOIN RESERVATION r ON r.reservation_id=rl.reservation_id
  WHERE rl.lane_id=? AND r.reservation_id<>? AND r.status IN ('CONFIRMED','IN_USE','COMPLETED','REALLOCATION_FAILED')
  AND rl.assigned_start_time<? AND r.reservation_end_time>?
  """,Integer.class,lane,excludedReservation,ts(end),ts(start))>0;
 }
 public boolean memberConflict(long identityId,LocalDateTime start,LocalDateTime end,long excludedReservation){
  return jdbc.queryForObject("""
  SELECT COUNT(*) FROM RESERVATION WHERE identity_id=? AND reservation_id<>?
  AND status IN ('CONFIRMED','IN_USE','COMPLETED','REALLOCATION_FAILED')
  AND reservation_start_time<? AND reservation_end_time>?
  """,Integer.class,identityId,excludedReservation,ts(end),ts(start))>0;
 }
 private static final String HISTORY="""
 SELECT u.usage_id,rl.reservation_lane_id,r.reservation_id,l.lane_id,l.lane_number,COALESCE(m.member_name,'탈퇴 회원'),u.actual_start_time,u.actual_end_time,rl.usage_status
 FROM USAGE u JOIN RESERVATION_LANE rl ON rl.reservation_lane_id=u.reservation_lane_id JOIN LANE l ON l.lane_id=rl.lane_id
 JOIN RESERVATION r ON r.reservation_id=rl.reservation_id LEFT JOIN MEMBER m ON m.identity_id=r.identity_id
 """;
 public List<UsageInfo> listAll(){return jdbc.query(HISTORY+" ORDER BY u.usage_id DESC FETCH FIRST 100 ROWS ONLY",this::usageInfo);}
 public List<UsageInfo> unfinishedBefore(LocalDateTime cutoff){
  return jdbc.query(HISTORY+" WHERE u.actual_end_time IS NULL AND u.actual_start_time<? ORDER BY u.actual_start_time,u.usage_id",this::usageInfo,ts(cutoff));
 }
 private UsageInfo usageInfo(java.sql.ResultSet rs,int row) throws java.sql.SQLException {
  return new UsageInfo(rs.getLong(1),rs.getLong(2),rs.getLong(3),rs.getLong(4),rs.getInt(5),rs.getString(6),dt(rs,7),dt(rs,8),rs.getString(9));}
}
