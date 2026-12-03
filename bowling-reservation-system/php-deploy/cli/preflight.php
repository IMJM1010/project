<?php
declare(strict_types=1);
if (PHP_SAPI !== 'cli') { http_response_code(404); exit; }
require_once __DIR__ . '/../lib/db.php';
$expected=[
 'MEMBER_IDENTITY'=>explode(' ','IDENTITY_ID PHONE_NUMBER IS_BANNED BANNED_AT BAN_WINDOW_END_AT CREATED_AT'),
 'MEMBER'=>explode(' ','MEMBER_ID IDENTITY_ID LOGIN_ID PASSWORD_HASH MEMBER_NAME ROLE CREATED_AT UPDATED_AT'),
 'LANE'=>explode(' ','LANE_ID LANE_NUMBER STATUS UPDATED_AT'),
 'RESERVATION'=>explode(' ','RESERVATION_ID IDENTITY_ID RESERVATION_START_TIME RESERVATION_END_TIME PERSON_COUNT ACTUAL_PERSON_COUNT STATUS CANCELLED_AT CANCEL_REASON NO_SHOW_PROCESSED_AT NO_SHOW_CORRECTED_AT NO_SHOW_CORRECTED_BY NO_SHOW_CORRECTION_REASON CREATED_AT UPDATED_AT'),
 'RESERVATION_LANE'=>explode(' ','RESERVATION_LANE_ID RESERVATION_ID LANE_ID ASSIGNED_START_TIME USAGE_STATUS'),
 'USAGE'=>explode(' ','USAGE_ID RESERVATION_LANE_ID ACTUAL_START_TIME ACTUAL_END_TIME')
];
try {
    $db=OracleDb::fromEnvironment();
    $ok=true; $count=0;
    foreach ($expected as $table=>$columns) {
        $rows=$db->rows("SELECT column_name FROM user_tab_columns WHERE table_name=:name ORDER BY column_id",['name'=>$table]);
        $actual=array_column($rows,'COLUMN_NAME'); $count+=count($actual);
        $missing=array_diff($columns,$actual); $extra=array_diff($actual,$columns);
        $match=!$missing && !$extra; $ok=$ok && $match;
        printf("%s: %d/%d %s\n",$table,count($actual),count($columns),$match?'OK':'MISMATCH');
        if(!$match) printf("  missing=%s extra=%s\n",implode(',',$missing),implode(',',$extra));
    }
    printf("Canonical columns: %d/42\n",$count);
    if($ok) {
        $lanes=$db->rows("SELECT lane_id,lane_number FROM LANE ORDER BY lane_id");
        $ok=array_map('intval',array_column($lanes,'LANE_ID'))===range(1,10) && array_map('intval',array_column($lanes,'LANE_NUMBER'))===range(1,10);
        echo "Lane IDs/numbers: ".($ok?'OK':'MISMATCH').PHP_EOL;
    }
    echo $ok?"SCHEMA PREFLIGHT PASS (column names and lane IDs only)\n":"SCHEMA PREFLIGHT FAIL\n";
    exit($ok?0:1);
} catch(Throwable $e) { fwrite(STDERR,"Preflight failed: ".$e->getMessage().PHP_EOL); exit(1); }
