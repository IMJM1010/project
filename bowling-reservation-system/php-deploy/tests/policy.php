<?php
declare(strict_types=1);
require_once __DIR__ . '/../lib/policy.php';
$now=parseBowlingLocalTime('2026-12-03T12:00');
function rejects(callable $fn,string $code): void {
    try { $fn(); } catch(RuleFailure $e) { if($e->rule===$code) return; throw $e; }
    throw new RuntimeException('Expected rejection: '.$code);
}
validateWindow('2026-12-03T13:00','2026-12-03T15:00',6,$now);
validateWindow('2026-12-10T23:30','2026-12-11T00:00',4,$now);
if(validateLanes([2,1],6)!==[1,2]) throw new RuntimeException('Lane ordering');
rejects(fn()=>validateWindow('2026-12-11T13:00','2026-12-11T14:00',4,$now),'INVALID_TIME');
rejects(fn()=>validateWindow('2026-12-03T13:15','2026-12-03T14:00',4,$now),'INVALID_TIME');
rejects(fn()=>validateWindow('2026-12-03T13:00','2026-12-03T15:30',4,$now),'INVALID_TIME');
rejects(fn()=>validateWindow('2026-12-03T12:30','2026-12-03T13:30',4,$now),'INVALID_TIME');
rejects(fn()=>validateWindow('2026-12-03T13:00','2026-12-03T14:00',41,$now),'INVALID_PERSON_COUNT');
rejects(fn()=>validateLanes([1],6),'INSUFFICIENT_LANES');
rejects(fn()=>validateLanes([1,1],6),'INVALID_LANES');
rejects(fn()=>parseBowlingLocalTime('2026-02-30T13:00'),'INVALID_TIME');
echo "Reservation policy checks passed\n";
