-- Fictional local demo data. Explicit high IDs avoid identity collisions.
INSERT INTO MEMBER_IDENTITY(identity_id,phone_number) VALUES(101,'01000000001');
INSERT INTO MEMBER(member_id,identity_id,login_id,password_hash,member_name) VALUES(101,101,'user01','disabled-demo','테스트회원01');
INSERT INTO MEMBER_IDENTITY(identity_id,phone_number) VALUES(102,'01000000002');
INSERT INTO MEMBER(member_id,identity_id,login_id,password_hash,member_name) VALUES(102,102,'user02','disabled-demo','테스트회원02');
INSERT INTO MEMBER_IDENTITY(identity_id,phone_number) VALUES(103,'01000000003');
INSERT INTO MEMBER(member_id,identity_id,login_id,password_hash,member_name) VALUES(103,103,'user03','disabled-demo','테스트회원03');
INSERT INTO LANE(lane_id,lane_number,status) VALUES(1,1,'AVAILABLE');
INSERT INTO LANE(lane_id,lane_number,status) VALUES(2,2,'AVAILABLE');
INSERT INTO LANE(lane_id,lane_number,status) VALUES(3,3,'AVAILABLE');
INSERT INTO LANE(lane_id,lane_number,status) VALUES(4,4,'AVAILABLE');
INSERT INTO LANE(lane_id,lane_number,status) VALUES(5,5,'AVAILABLE');
INSERT INTO LANE(lane_id,lane_number,status) VALUES(6,6,'AVAILABLE');
INSERT INTO LANE(lane_id,lane_number,status) VALUES(7,7,'AVAILABLE');
INSERT INTO LANE(lane_id,lane_number,status) VALUES(8,8,'AVAILABLE');
INSERT INTO LANE(lane_id,lane_number,status) VALUES(9,9,'MAINTENANCE');
INSERT INTO LANE(lane_id,lane_number,status) VALUES(10,10,'MAINTENANCE');
SET @day_start = DATE_TRUNC('DAY',LOCALTIMESTAMP);
SET @next_slot = DATEADD('MINUTE', CASE
 WHEN EXTRACT(MINUTE FROM LOCALTIMESTAMP)<15 THEN 0
 WHEN EXTRACT(MINUTE FROM LOCALTIMESTAMP)<45 THEN 30 ELSE 60 END, DATE_TRUNC('HOUR',LOCALTIMESTAMP));
SET @demo_start = CASE WHEN @next_slot < DATEADD('HOUR',13,@day_start) THEN DATEADD('HOUR',13,@day_start)
 WHEN @next_slot >= DATEADD('DAY',1,@day_start) THEN DATEADD('HOUR',37,@day_start) ELSE @next_slot END;
SET @demo_end = LEAST(DATEADD('MINUTE',90,@demo_start),DATEADD('DAY',1,DATE_TRUNC('DAY',@demo_start)));
INSERT INTO RESERVATION(reservation_id,identity_id,reservation_start_time,reservation_end_time,person_count,actual_person_count,status) VALUES(1001,101,@demo_start,@demo_end,3,NULL,'CONFIRMED');
INSERT INTO RESERVATION(reservation_id,identity_id,reservation_start_time,reservation_end_time,person_count,actual_person_count,status) VALUES(1002,102,@demo_start,@demo_end,6,NULL,'CONFIRMED');
INSERT INTO RESERVATION(reservation_id,identity_id,reservation_start_time,reservation_end_time,person_count,actual_person_count,status) VALUES(1003,103,DATEADD('HOUR',-11,@day_start),DATEADD('MINUTE',-570,@day_start),2,2,'COMPLETED');
INSERT INTO RESERVATION_LANE(reservation_lane_id,reservation_id,lane_id,assigned_start_time,usage_status) SELECT 101,1001,1,reservation_start_time,'WAITING' FROM RESERVATION WHERE reservation_id=1001;
INSERT INTO RESERVATION_LANE(reservation_lane_id,reservation_id,lane_id,assigned_start_time,usage_status) SELECT 102,1002,2,reservation_start_time,'WAITING' FROM RESERVATION WHERE reservation_id=1002;
INSERT INTO RESERVATION_LANE(reservation_lane_id,reservation_id,lane_id,assigned_start_time,usage_status) SELECT 103,1002,3,reservation_start_time,'WAITING' FROM RESERVATION WHERE reservation_id=1002;
INSERT INTO RESERVATION_LANE(reservation_lane_id,reservation_id,lane_id,assigned_start_time,usage_status) SELECT 104,1003,4,reservation_start_time,'COMPLETED' FROM RESERVATION WHERE reservation_id=1003;
INSERT INTO USAGE(usage_id,reservation_lane_id,actual_start_time,actual_end_time) VALUES(5001,104,DATEADD('MINUTE',-657,@day_start),DATEADD('MINUTE',-575,@day_start));
