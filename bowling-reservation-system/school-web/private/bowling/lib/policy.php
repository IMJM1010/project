<?php
declare(strict_types=1);
require_once __DIR__ . '/db.php';

function kstNow(): DateTimeImmutable {
    return new DateTimeImmutable('now', new DateTimeZone('Asia/Seoul'));
}
function requireRule(bool $condition, string $code, string $message, int $http = 400): void {
    if (!$condition) throw new RuleFailure($code, $message, $http);
}
function parseBowlingLocalTime(mixed $raw): DateTimeImmutable {
    requireRule(is_string($raw) && preg_match('/^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}(?::00)?$/D', $raw) === 1,
        'INVALID_TIME', '날짜와 시간을 확인하세요.');
    $input = strlen($raw) === 16 ? $raw . ':00' : $raw;
    $t = DateTimeImmutable::createFromFormat('!Y-m-d\TH:i:s', $input, new DateTimeZone('Asia/Seoul'));
    requireRule($t !== false && $t->format('Y-m-d\TH:i:s') === $input, 'INVALID_TIME', '유효하지 않은 날짜입니다.');
    return $t;
}
function validateWindow(mixed $start, mixed $end, mixed $people, mixed $laneCount, DateTimeImmutable $now): array {
    $s = parseBowlingLocalTime($start); $e = parseBowlingLocalTime($end);

    requireRule(is_int($people) && $people >= 1 && $people <= 40,
        'INVALID_PERSON_COUNT', '인원은 1~40명입니다.');

    requireRule(is_int($laneCount) && $laneCount >= 1 && $laneCount <= 10,
        'INVALID_LANES', '레인 수를 확인하세요.');

    requireRule($laneCount >= intdiv($people + 3, 4),
        'INSUFFICIENT_LANES', '인원 대비 레인 수가 부족합니다.');

    $maxBlocks = (int)ceil($people / $laneCount);
    $maxMinutes = $maxBlocks * 30;

    requireRule($s >= $now && $s->format('Y-m-d') <= $now->modify('+7 days')->format('Y-m-d'),
        'INVALID_TIME', '오늘부터 D+7까지만 예약할 수 있습니다.');

    requireRule((int)$s->format('i') % 30 === 0 && (int)$e->format('i') % 30 === 0,
        'INVALID_TIME', '30분 단위로 예약하세요.');

    $duration = ($e->getTimestamp() - $s->getTimestamp()) / 60;

    requireRule($duration >= 30 && $duration <= $maxMinutes,
        'INVALID_TIME', '선택한 인원과 레인 수에 따른 최대 이용 시간을 초과했습니다.');

    requireRule($s >= $s->setTime(13, 0) && $e <= $s->setTime(0, 0)->modify('+1 day'),
        'INVALID_TIME', '영업시간은 13:00~24:00입니다.');

    return [$s, $e, $people];
}
function validateLanes(mixed $ids, int $people): array {
    requireRule(is_array($ids) && count($ids) >= 1 && count($ids) <= 10,
        'INVALID_LANES', '레인을 선택하세요.');
    foreach ($ids as $id) requireRule(is_int($id) && $id >= 1 && $id <= 10, 'INVALID_LANES', '레인 번호를 확인하세요.');
    requireRule(count(array_unique($ids)) === count($ids), 'INVALID_LANES', '중복 레인을 선택할 수 없습니다.');
    requireRule(count($ids) >= intdiv($people + 3, 4), 'INSUFFICIENT_LANES', '인원 대비 레인 수가 부족합니다.');
    sort($ids, SORT_NUMERIC);
    return $ids;
}
function sqlTime(DateTimeImmutable $time): string { return $time->format('Y-m-d H:i:s'); }
