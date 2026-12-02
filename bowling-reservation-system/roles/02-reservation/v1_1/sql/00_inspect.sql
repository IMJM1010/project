-- Read-only checks: run against personal Oracle account.
SELECT table_name,column_name,data_type,data_precision,data_scale,nullable,identity_column
FROM user_tab_cols WHERE table_name IN ('MEMBER','LANE','RESERVATION','RESERVATION_LANE','USAGE','MEMBER_IDENTITY')
AND hidden_column='NO' ORDER BY table_name,column_id;
SELECT table_name,constraint_name,constraint_type,status FROM user_constraints
WHERE table_name IN ('MEMBER_IDENTITY','MEMBER','LANE','RESERVATION','RESERVATION_LANE','USAGE') ORDER BY table_name,constraint_name;
SELECT lane_id,lane_number,status FROM LANE ORDER BY lane_id;
SELECT SESSIONTIMEZONE, LOCALTIMESTAMP FROM dual;
