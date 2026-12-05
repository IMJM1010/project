-- Bowling personal Oracle SQL*Plus (file execution ONLY)
-- Existing 5 tables are retained; do NOT paste this into SQL> line by line.
-- Run @01_seed_when_empty_v4.sql at the SQL> prompt.
-- ASCII only: Korean text uses TO_CHAR(UNISTR('\XXXX')).
SET ECHO OFF
SET TERMOUT ON
SET DEFINE OFF
SET SQLBLANKLINES ON
SET SERVEROUTPUT ON SIZE 1000000
SET FEEDBACK ON
SET LINESIZE 160
WHENEVER OSERROR EXIT FAILURE ROLLBACK
WHENEVER SQLERROR EXIT SQL.SQLCODE ROLLBACK
DECLARE
  v_total NUMBER;
  v_m NUMBER;
  v_l NUMBER;
  v_r NUMBER;
  v_rl NUMBER;
  v_u NUMBER;
  v_invalid NUMBER;
  v_usage_id NUMBER := 5000;
  v_start DATE;
  v_end DATE;
  v_status VARCHAR2(40);
  v_people NUMBER;
  v_first_lane NUMBER;
  v_member_ids SYS.ODCINUMBERLIST := SYS.ODCINUMBERLIST(
    3, 2, 7, 3, 3, 7, 8, 1, 12, 13,
    1, 2, 6, 5, 1, 1, 11, 8, 10, 5,
    1, 9, 12, 4, 4, 3, 16, 6, 7, 11,
    4, 2, 14, 8, 9, 2, 15, 5, 10, 6
  );
  v_member_names SYS.ODCIVARCHAR2LIST := SYS.ODCIVARCHAR2LIST(
    TO_CHAR(UNISTR('\AE40\BBFC\C900')),
    TO_CHAR(UNISTR('\C774\C11C\C5F0')),
    TO_CHAR(UNISTR('\BC15\C9C0\D6C8')),
    TO_CHAR(UNISTR('\CD5C\C720\C9C4')),
    TO_CHAR(UNISTR('\C815\D604\C6B0')),
    TO_CHAR(UNISTR('\D55C\C9C0\BBFC')),
    TO_CHAR(UNISTR('\C870\C131\BBFC')),
    TO_CHAR(UNISTR('\C624\D558\B298')),
    TO_CHAR(UNISTR('\C724\C11C\C9C4')),
    TO_CHAR(UNISTR('\AC15\BBFC\C11C')),
    TO_CHAR(UNISTR('\C804\B3C4\C724')),
    TO_CHAR(UNISTR('\C7A5\D558\B9B0')),
    TO_CHAR(UNISTR('\C1A1\C9C0\D638')),
    TO_CHAR(UNISTR('\C2E0\C608\B9B0')),
    TO_CHAR(UNISTR('\D64D\BBFC\C7AC')),
    TO_CHAR(UNISTR('\AD8C\C218\BE48')),
    TO_CHAR(UNISTR('\C548\C9C0\D601')),
    TO_CHAR(UNISTR('\BC31\C608\C9C0')),
    TO_CHAR(UNISTR('\B0A8\D0DC\C724')),
    TO_CHAR(UNISTR('\C720\B2E4\C740'))
  );
  k_available CONSTANT VARCHAR2(40) := TO_CHAR(UNISTR('\C774\C6A9\AC00\B2A5'));
  k_maintenance CONSTANT VARCHAR2(40) := TO_CHAR(UNISTR('\C810\AC80\C911'));
  k_unavailable CONSTANT VARCHAR2(40) := TO_CHAR(UNISTR('\C0AC\C6A9\BD88\AC00'));
  k_wait CONSTANT VARCHAR2(40) := TO_CHAR(UNISTR('\C608\C57D\B300\AE30'));
  k_confirm CONSTANT VARCHAR2(40) := TO_CHAR(UNISTR('\C608\C57D\D655\C815'));
  k_using CONSTANT VARCHAR2(40) := TO_CHAR(UNISTR('\C774\C6A9\C911'));
  k_done CONSTANT VARCHAR2(40) := TO_CHAR(UNISTR('\C774\C6A9\C644\B8CC'));
  k_cancel CONSTANT VARCHAR2(40) := TO_CHAR(UNISTR('\CDE8\C18C'));
BEGIN
  SELECT (SELECT COUNT(*) FROM MEMBER)
       + (SELECT COUNT(*) FROM LANE)
       + (SELECT COUNT(*) FROM RESERVATION)
       + (SELECT COUNT(*) FROM RESERVATION_LANE)
       + (SELECT COUNT(*) FROM USAGE)
    INTO v_total FROM DUAL;
  IF v_total<>0 THEN
    RAISE_APPLICATION_ERROR(-20001,
      'Tables are not empty. Do not rerun this seed file.');
  END IF;
  -- 1. MEMBER: 20 unique members.
  FOR n IN 1..20 LOOP
    INSERT INTO MEMBER (member_id, name, phone, gender, join_date, member_grade)
    VALUES (n, v_member_names(n),
      '010-0000-' || LPAD(n,4,'0'),
      CASE WHEN MOD(n,2)=0 THEN TO_CHAR(UNISTR('\C5EC')) ELSE TO_CHAR(UNISTR('\B0A8')) END,
      TRUNC(SYSDATE)-90+n,
      CASE WHEN MOD(n,7)=0 THEN 'VIP'
           WHEN MOD(n,4)=0 THEN TO_CHAR(UNISTR('\C6B0\C218'))
           ELSE TO_CHAR(UNISTR('\C77C\BC18')) END);
  END LOOP;

  -- 2. LANE: 1..8 available, 9 maintenance, 10 unavailable.
  FOR n IN 1..10 LOOP
    INSERT INTO LANE (lane_id, lane_number, lane_status)
    VALUES (n, n,
      CASE WHEN n=9 THEN k_maintenance
           WHEN n=10 THEN k_unavailable
           ELSE k_available END);
  END LOOP;

  -- 3. RESERVATION: 40, members have varying booking counts.
  FOR n IN 1..40 LOOP
    IF n<=20 THEN
      v_start := TRUNC(SYSDATE)-(21-n)+14/24;
      v_status := k_done;
    ELSIF n<=22 THEN
      v_start := TRUNC(SYSDATE,'MI')-30/1440;
      v_status := k_using;
    ELSIF n<=29 THEN
      v_start := TRUNC(SYSDATE)+(n-22)+14/24;
      v_status := k_confirm;
    ELSIF n<=35 THEN
      v_start := TRUNC(SYSDATE)+(n-22)+14/24;
      v_status := k_wait;
    ELSE
      v_start := TRUNC(SYSDATE)+(n-20)+14/24;
      v_status := k_cancel;
    END IF;
    v_end := v_start+90/1440;
    IF n<=8 OR (n>=23 AND n<=29) THEN
      v_people := 5+MOD(n-1,4);
    ELSE
      v_people := 1+MOD(n-1,4);
    END IF;
    INSERT INTO RESERVATION
      (reservation_id,member_id,start_time,end_time,person_count,reservation_status)
    VALUES (1000+n,v_member_ids(n),v_start,v_end,v_people,v_status);
  END LOOP;

  -- 4. RESERVATION_LANE: 35 primary lanes + 15 secondary lanes.
  -- Cancelled reservations (1036..1040) are not assigned to lanes.
  FOR n IN 1..35 LOOP
    IF n<=8 OR (n>=23 AND n<=29) THEN
      v_first_lane := 1+2*MOD(n-1,4);
      INSERT INTO RESERVATION_LANE (reservation_id,lane_id)
      VALUES (1000+n,v_first_lane);
      INSERT INTO RESERVATION_LANE (reservation_id,lane_id)
      VALUES (1000+n,v_first_lane+1);
    ELSE
      v_first_lane := 1+MOD(n-1,8);
      INSERT INTO RESERVATION_LANE (reservation_id,lane_id)
      VALUES (1000+n,v_first_lane);
    END IF;
  END LOOP;

  -- 5. USAGE: 28 completed lane usages + 2 in-progress = 30.
  FOR rec IN (
    SELECT rl.reservation_id,rl.lane_id,r.start_time,r.end_time,r.reservation_status
    FROM RESERVATION_LANE rl
    JOIN RESERVATION r ON r.reservation_id=rl.reservation_id
    WHERE r.reservation_id BETWEEN 1001 AND 1022
    ORDER BY rl.reservation_id,rl.lane_id
  ) LOOP
    v_usage_id := v_usage_id+1;
    INSERT INTO USAGE
      (usage_id,reservation_id,lane_id,actual_start_time,actual_end_time,usage_status)
    VALUES (v_usage_id,rec.reservation_id,rec.lane_id,
      rec.start_time+5/1440,
      CASE WHEN rec.reservation_status=k_done THEN rec.end_time-5/1440 ELSE NULL END,
      rec.reservation_status);
  END LOOP;

  SELECT COUNT(*) INTO v_m FROM MEMBER;
  SELECT COUNT(*) INTO v_l FROM LANE;
  SELECT COUNT(*) INTO v_r FROM RESERVATION;
  SELECT COUNT(*) INTO v_rl FROM RESERVATION_LANE;
  SELECT COUNT(*) INTO v_u FROM USAGE;
  IF v_m<>20 OR v_l<>10 OR v_r<>40 OR v_rl<>50 OR v_u<>30 THEN
    RAISE_APPLICATION_ERROR(-20002,'Wrong counts - transaction rolled back');
  END IF;

  -- Every allocated lane is bookable; cancelled reservations have no lanes.
  SELECT COUNT(*) INTO v_invalid
  FROM RESERVATION_LANE rl
  JOIN RESERVATION r ON r.reservation_id=rl.reservation_id
  JOIN LANE l ON l.lane_id=rl.lane_id
  WHERE l.lane_status<>k_available OR r.reservation_status=k_cancel;
  IF v_invalid<>0 THEN
    RAISE_APPLICATION_ERROR(-20003,'Nonbookable lane or cancelled reservation allocated');
  END IF;

  -- Capacity check: 4 players maximum per lane.
  SELECT COUNT(*) INTO v_invalid
  FROM RESERVATION r
  WHERE r.reservation_status<>k_cancel
    AND r.person_count>4*(SELECT COUNT(*) FROM RESERVATION_LANE rl
                          WHERE rl.reservation_id=r.reservation_id);
  IF v_invalid<>0 THEN
    RAISE_APPLICATION_ERROR(-20004,'Insufficient lane capacity');
  END IF;

  -- Prevent same-lane overlapping reservations.
  SELECT COUNT(*) INTO v_invalid
  FROM RESERVATION_LANE a
  JOIN RESERVATION_LANE b ON a.lane_id=b.lane_id
    AND a.reservation_id<b.reservation_id
  JOIN RESERVATION ra ON ra.reservation_id=a.reservation_id
  JOIN RESERVATION rb ON rb.reservation_id=b.reservation_id
  WHERE ra.start_time<rb.end_time AND rb.start_time<ra.end_time;
  IF v_invalid<>0 THEN
    RAISE_APPLICATION_ERROR(-20005,'Overlapping lane reservations');
  END IF;

  DBMS_OUTPUT.PUT_LINE('CHECK PASS: 20 MEMBER, 10 LANE, 40 RESERVATION, 50 RESERVATION_LANE, 30 USAGE.');
  DBMS_OUTPUT.PUT_LINE('All integrity checks passed. COMMIT will run next.');
EXCEPTION
  WHEN OTHERS THEN
    ROLLBACK;
    DBMS_OUTPUT.PUT_LINE('ERROR - ROLLBACK: '||SQLERRM);
    RAISE;
END;
/
COMMIT;
PROMPT SUCCESS - DATA COMMITTED
SELECT 'MEMBER' AS TABLE_NAME,COUNT(*) AS CNT FROM MEMBER
UNION ALL SELECT 'LANE',COUNT(*) FROM LANE
UNION ALL SELECT 'RESERVATION',COUNT(*) FROM RESERVATION
UNION ALL SELECT 'RESERVATION_LANE',COUNT(*) FROM RESERVATION_LANE
UNION ALL SELECT 'USAGE',COUNT(*) FROM USAGE;
