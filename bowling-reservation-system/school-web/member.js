'use strict';

const byId = (id) => document.getElementById(id);
const formInput = (form) => Object.fromEntries(new FormData(form));
let csrf;
let profileData;
let peopleCount = 2;
let selectedLaneCount = 1;
let selectedDuration = 0;
let selectedStartBlock = null;
let selectedEndBlock = null;
let availableLanes = [];
let selectedLaneIds = [];
let currentStep = 1;
let confirmedThrough = 0;

async function request(action, input) {
    const response = await fetch('./api.php?action=' + encodeURIComponent(action), input === undefined ? {} : {
        method: 'POST',
        headers: {'Content-Type': 'application/json', 'X-CSRF-Token': csrf || ''},
        body: JSON.stringify(input),
    });
    const result = await response.json();
    if (!response.ok) throw new Error(result.message || '요청 처리 중 오류가 발생했습니다.');
    if (result.csrf) csrf = result.csrf;
    return result;
}

function status(message, error = false) {
    const node = byId('status');
    node.classList.toggle('error', error);
    node.textContent = message;
    node.hidden = !message;
}

async function run(button, work) {
    if (button) button.disabled = true;
    status('');
    try {
        await work();
    } catch (error) {
        status(error.message || '오류가 발생했습니다.', true);
    } finally {
        if (button) button.disabled = false;
    }
}

function submit(id, handler) {
    byId(id).addEventListener('submit', (event) => {
        event.preventDefault();
        const form = event.currentTarget;
        run(form.querySelector('button[type="submit"], button:not([type])'), () => handler(form));
    });
}

function todayString() {
    return new Intl.DateTimeFormat('sv-SE', {timeZone: 'Asia/Seoul'}).format(new Date());
}

function dateAfter(days) {
    const date = new Date(todayString() + 'T12:00:00');
    date.setDate(date.getDate() + days);
    return new Intl.DateTimeFormat('sv-SE', {timeZone: 'Asia/Seoul'}).format(date);
}

function formatDate(value) {
    if (!value) return '-';
    return value.slice(0, 10).replaceAll('-', '. ');
}

function formatTime(value) {
    if (!value) return '-';
    return value.replace('T', ' ').slice(0, 16);
}

function updatePeople() {
    peopleCount = Math.max(1, Math.min(40, peopleCount));
    const minimum = Math.ceil(peopleCount / 4);
    selectedLaneCount = Math.max(minimum, Math.min(10, selectedLaneCount));

    byId('peopleValue').textContent = peopleCount;
    byId('summaryPeople').textContent = peopleCount + '명';
    byId('summaryLanes').textContent = selectedLaneCount + '개';
    byId('sidePeople').textContent = peopleCount + '명';
    byId('sideLanes').textContent = selectedLaneCount + '개';

    const select = byId('laneCount');
    select.replaceChildren();
    for (let count = minimum; count <= 10; count++) {
        const option = document.createElement('option');
        option.value = count;
        option.textContent = count + '개 레인';
        option.selected = count === selectedLaneCount;
        select.append(option);
    }

    if (typeof resetTimeSelection === 'function') {
        resetTimeSelection();
    }
}

function updateSideSummary() {
    const setSummary = (id, value, confirmed) => {
        const element = byId(id);
        const hasValue = value !== null && value !== undefined && String(value).trim() !== '';
        element.textContent = hasValue ? value : '미선택';
        element.classList.toggle('is-confirmed', confirmed && hasValue);
        element.classList.toggle('is-pending', !(confirmed && hasValue));
    };

    setSummary('sidePeople', peopleCount + '명', confirmedThrough >= 1);
    setSummary('sideLanes', selectedLaneCount + '개', confirmedThrough >= 1);

    const date = byId('bookingDate').value;
    setSummary('sideDate', date, confirmedThrough >= 2);

    const start = byId('startTime').value;
    let timeValue = '';

    if (start && selectedDuration > 0) {
        const [hour, minute] = start.split(':').map(Number);
        const total = hour * 60 + minute + selectedDuration;
        const end = String(Math.floor(total / 60)).padStart(2, '0') + ':' +
            String(total % 60).padStart(2, '0');
        timeValue = start + ' ~ ' + end;
        byId('timeSummary').textContent =
            start + '부터 ' + end + '까지 이용합니다. (' + selectedDuration + '분)';
    } else if (start) {
        timeValue = start + '부터 종료 시간 선택 중';
        byId('timeSummary').textContent =
            start + ' 시작 블록을 선택했습니다. 종료 블록을 선택해 주세요.';
    } else {
        byId('timeSummary').textContent = '시작 시간을 선택해 주세요.';
    }
    setSummary('sideTime', timeValue, confirmedThrough >= 3);

    const numbers = selectedLaneIds.map((id) => {
        const lane = availableLanes.find((item) => Number(item.id) === Number(id));
        return lane ? lane.number : null;
    }).filter((value) => value !== null).sort((a, b) => a - b);

    const laneValue = numbers.length ? numbers.join(', ') + '번' : '';
    setSummary(
        'sideLaneNumbers',
        laneValue,
        confirmedThrough >= 4 && selectedLaneIds.length === selectedLaneCount
    );
}
function showStep(step) {
    currentStep = step;
    confirmedThrough = step - 1;

    for (let i = 1; i <= 4; i++) {
        byId('bookingStep' + i).hidden = i !== step;
        const indicator = document.querySelector('[data-step-indicator="' + i + '"]');
        indicator.classList.toggle('active', i === step);
        indicator.classList.toggle('done', i < step);
    }

    updateSideSummary();
}

// 이전 단계 버튼 이벤트
document.querySelectorAll('[data-back]').forEach((button) => {
    button.addEventListener('click', () => {
        showStep(Number(button.dataset.back));
    });
});

function resetTimeSelection() {
    selectedStartBlock = null;
    selectedEndBlock = null;
    selectedDuration = 0;

    const select = byId('startTime');
    if (select) select.value = '';

    if (byId('timeGrid')) renderTimeGrid();
    if (byId('timeSummary')) updateSideSummary();
}

function renderTimeGrid() {
    const grid = byId('timeGrid');
    if (!grid) return;

    grid.replaceChildren();

    const maxBlocks = Math.ceil(peopleCount / selectedLaneCount);

    for (let minutes = 13 * 60; minutes <= 23 * 60 + 30; minutes += 30) {
        const hour = String(Math.floor(minutes / 60)).padStart(2, '0');
        const minute = String(minutes % 60).padStart(2, '0');
        const value = hour + ':' + minute;

        const button = document.createElement('button');
        button.type = 'button';
        button.className = 'time-slot';
        button.textContent = value;

        const isSelected =
            selectedStartBlock !== null &&
            selectedEndBlock !== null &&
            minutes >= selectedStartBlock &&
            minutes <= selectedEndBlock;

        if (isSelected) {
            button.classList.add('selected');
        }

        button.addEventListener('click', () => {
            // 선택된 마지막 블록을 다시 누르면 한 블록 취소
            if (
                selectedStartBlock !== null &&
                selectedEndBlock !== null &&
                minutes === selectedEndBlock
            ) {
                if (selectedEndBlock === selectedStartBlock) {
                    selectedStartBlock = null;
                    selectedEndBlock = null;
                    selectedDuration = 0;
                    byId('startTime').value = '';
                } else {
                    selectedEndBlock -= 30;
                    selectedDuration -= 30;
                }
            }
            // 아무것도 선택하지 않았거나 연속되지 않은 블록을 누르면 새로 시작
            else if (
                selectedStartBlock === null ||
                selectedEndBlock === null ||
                minutes !== selectedEndBlock + 30
            ) {
                selectedStartBlock = minutes;
                selectedEndBlock = minutes;
                selectedDuration = 30;

                const startHour = String(Math.floor(minutes / 60)).padStart(2, '0');
                const startMinute = String(minutes % 60).padStart(2, '0');
                byId('startTime').value = startHour + ':' + startMinute;
            }
            // 바로 다음 블록을 누르면 연속으로 추가
            else {
                const blocks = Math.floor(
                    (minutes - selectedStartBlock) / 30
                ) + 1;

                if (blocks > maxBlocks) {
                    status(
                        '선택한 인원과 레인 수에서는 최대 ' +
                        maxBlocks + '개 블록까지 이용할 수 있습니다.',
                        true
                    );
                    return;
                }

                selectedEndBlock = minutes;
                selectedDuration = blocks * 30;
            }

            renderTimeGrid();
            updateSideSummary();
            status('');
        });

        grid.append(button);
    }
}
function initTimeOptions() {
    const select = byId('startTime');
    select.replaceChildren();

    for (let minutes = 13 * 60; minutes <= 23 * 60 + 30; minutes += 30) {
        const hour = String(Math.floor(minutes / 60)).padStart(2, '0');
        const minute = String(minutes % 60).padStart(2, '0');
        const value = hour + ':' + minute;

        const option = document.createElement('option');
        option.value = value;
        option.textContent = value;
        select.append(option);
    }

    select.value = '';
    renderTimeGrid();
}
function buildLaneGrid() {
    const grid = byId('laneGrid');
    grid.replaceChildren();
    selectedLaneIds = [];

    const availableByNumber = new Map(
        availableLanes.map((lane) => [Number(lane.number), lane])
    );

    for (let number = 1; number <= 10; number++) {
        const lane = availableByNumber.get(number);
        const button = document.createElement('button');

        button.type = 'button';
        button.className = 'lane-tile';
        button.dataset.number = number;

        const label = document.createElement('span');
        label.className = 'lane-number';
        label.textContent = 'LANE ' + number;
        button.append(label);

        if (!lane) {
            button.classList.add('unavailable');
            button.disabled = true;
            button.setAttribute('aria-disabled', 'true');
            button.title = '예약할 수 없는 레인';
        } else {
            button.classList.add('available');

            const state = document.createElement('small');
            state.className = 'lane-state';
            state.textContent = '선택 가능';
            button.append(state);

            button.addEventListener('click', () => {
                const id = Number(lane.id);

                if (selectedLaneIds.includes(id)) {
                    selectedLaneIds = selectedLaneIds.filter(
                        (item) => item !== id
                    );
                    button.classList.remove('chosen');
                    state.textContent = '선택 가능';
                } else if (selectedLaneIds.length < selectedLaneCount) {
                    selectedLaneIds.push(id);
                    button.classList.add('chosen');
                    state.textContent = '선택 완료';
                }

                updateLaneHelp();
                updateSideSummary();
            });
        }

        grid.append(button);
    }

    updateLaneHelp();
    updateSideSummary();
}

function updateLaneHelp() {
    const selected = selectedLaneIds.length;
    const required = selectedLaneCount;
    const remaining = Math.max(0, required - selected);

    let message;

    if (remaining > 0) {
        message = required + '개 라인을 선택해야 해요. (' +
            selected + '/' + required + ') ' +
            remaining + '개 더 선택해 주세요.';
    } else {
        message = required + '개 라인 선택이 완료되었어요. (' +
            selected + '/' + required + ')';
    }

    byId('laneSelectionHelp').textContent = message;
    byId('confirmBooking').disabled = selected !== required;
    byId('sideBookBtn').disabled = selected !== required;
}
async function searchAvailableLanes() {
    const date = byId('bookingDate').value;
    const start = byId('startTime').value;
    if (!start || selectedEndBlock === null || selectedDuration < 30) {
        throw new Error('시작 블록과 종료 블록을 모두 선택해 주세요.');
    }
    const [hour, minute] = start.split(':').map(Number);
    const endMinutes = hour * 60 + minute + selectedDuration;
    const end = String(Math.floor(endMinutes / 60)).padStart(2, '0') + ':' +
        String(endMinutes % 60).padStart(2, '0');

    const input = {
        startTime: date + 'T' + start + ':00',
        endTime: date + 'T' + end + ':00',
        personCount: peopleCount,
        laneCount: selectedLaneCount
    };

    const result = await request('available', input);
    availableLanes = result.data || [];
    selectedLaneIds = [];
    if (availableLanes.length < selectedLaneCount) {
        buildLaneGrid();
        status('해당 시간에는 필요한 레인 수를 확보할 수 없습니다. 다른 시간을 선택해 주세요.', true);
        return false;
    }

    buildLaneGrid();
    byId('sideDate').textContent = date;
    updateSideSummary();
    return true;
}

function updateProfile(profile) {
    byId('profileName').textContent = profile.MEMBER_NAME || '회원';
    byId('profileInitial').textContent = (profile.MEMBER_NAME || 'S').slice(0, 1);
    byId('profileLogin').textContent = profile.LOGIN_ID || '-';
    byId('profilePhone').textContent = profile.PHONE_NUMBER || '-';
    byId('profileJoinDate').textContent = profile.JOIN_DATE || profile.join_date || '-';
    byId('navMember').textContent = (profile.MEMBER_NAME || '회원') + '님';
    byId('profile').elements.name.value = profile.MEMBER_NAME || '';
}

async function listReservations() {
    const result = await request('reservations');
    const data = result.data || [];
    const upcoming = byId('upcomingReservations');
    const past = byId('pastReservations');
    upcoming.replaceChildren();
    past.replaceChildren();

    const today = todayString();
    const noShowCount = data.filter((item) => item.status === 'NO_SHOW').length;
    byId('profileNoShow').textContent = noShowCount + '회';

    const labels = {
        CONFIRMED: '예약 확정',
        IN_USE: '이용 중',
        COMPLETED: '이용 완료',
        CANCELLED: '예약 취소',
        NO_SHOW: '노쇼',
        REALLOCATION_FAILED: '재배정 실패'
    };

    const sorted = [...data].sort((a, b) =>
        a.reservationStartTime.localeCompare(b.reservationStartTime)
    );

    for (const item of sorted) {
        const startDate = item.reservationStartTime.slice(0, 10);
        const isUpcoming = startDate >= today &&
            ['CONFIRMED', 'IN_USE'].includes(item.status);
        const container = isUpcoming ? upcoming : past;
        const card = document.createElement('article');
        card.className = 'reservation-card';

        const top = document.createElement('div');
        top.className = 'reservation-card-top';
        const title = document.createElement('strong');
        title.textContent = formatDate(startDate);
        const badge = document.createElement('span');
        badge.className = 'reservation-badge ' +
            (item.status === 'CONFIRMED' ? 'confirmed' : item.status === 'IN_USE' ? 'in-use' : 'finished');
        badge.textContent = labels[item.status] || item.status;
        top.append(title, badge);

        const time = document.createElement('p');
        time.className = 'reservation-time';
        time.textContent = formatTime(item.reservationStartTime) + ' ~ ' +
            formatTime(item.reservationEndTime).slice(11);

        const detail = document.createElement('p');
        detail.className = 'reservation-detail';
        const laneNumbers = (item.lanes || []).map((lane) => lane.laneNumber).join(', ');
        detail.textContent = item.personCount + '명 · 레인 ' + (laneNumbers || '-') ;

        card.append(top, time, detail);

        if (item.status === 'CONFIRMED' && startDate > today) {
            const cancel = document.createElement('button');
            cancel.type = 'button';
            cancel.className = 'btn-cancel';
            cancel.textContent = '예약 취소';
            cancel.addEventListener('click', () => {
                run(cancel, async () => {
                    if (!window.confirm('예약을 취소할까요?')) return;
                    await request('cancel', {id: item.reservationId});
                    await listReservations();
                    status('예약을 취소했습니다.');
                });
            });
            card.append(cancel);
        }
        container.append(card);
    }

    if (!upcoming.children.length) {
        upcoming.textContent = '예정된 예약이 없습니다.';
        upcoming.classList.add('empty-state');
    } else upcoming.classList.remove('empty-state');

    if (!past.children.length) {
        past.textContent = '지난 예약 내역이 없습니다.';
        past.classList.add('empty-state');
    } else past.classList.remove('empty-state');
}

async function load() {
    const result = await request('session');
    const profile = result.profile;
    profileData = profile;

    byId('guest').hidden = !!profile;
    byId('memberArea').hidden = !profile || profile.ROLE !== 'MEMBER';
    byId('memberNav').hidden = !profile || profile.ROLE !== 'MEMBER';
    byId('admin').hidden = profile?.ROLE !== 'ADMIN';

    if (!profile) return;

    if (profile.ROLE === 'MEMBER') {
        updateProfile(profile);
        await listReservations();
    }
}

function showPage(pageId) {
    byId('bookingPage').hidden = pageId !== 'bookingPage';
    byId('historyPage').hidden = pageId !== 'historyPage';
    document.querySelectorAll('.nav-link').forEach((button) => {
        button.classList.toggle('active', button.dataset.page === pageId);
    });
    status('');
}

document.querySelectorAll('.nav-link').forEach((button) => {
    button.addEventListener('click', () => showPage(button.dataset.page));
});

byId('peopleMinus').addEventListener('click', () => {
    peopleCount--;
    updatePeople();
});
byId('peoplePlus').addEventListener('click', () => {
    peopleCount++;
    updatePeople();
});
byId('laneCount').addEventListener('change', (event) => {
    selectedLaneCount = Number(event.target.value);
    updatePeople();
});
byId('toStep2').addEventListener('click', () => {
    showStep(2);
});
byId('bookingDate').min = todayString();
byId('bookingDate').max = dateAfter(7);
byId('bookingDate').value = todayString();
byId('toStep3').addEventListener('click', () => {
    if (!byId('bookingDate').value) {
        status('예약 날짜를 선택해 주세요.', true);
        return;
    }
    showStep(3);
    updateSideSummary();
});
byId('toStep4').addEventListener('click', () => run(byId('toStep4'), async () => {
    const date = byId('bookingDate').value;
    if (!date || date < todayString() || date > dateAfter(7)) {
        throw new Error('오늘부터 7일 뒤까지의 날짜를 선택해 주세요.');
    }
    const start = byId('startTime').value;
    const [hour, minute] = start.split(':').map(Number);
    if (hour * 60 + minute + selectedDuration > 24 * 60) {
        throw new Error('영업 종료 시간인 24:00을 넘길 수 없습니다.');
    }
    const ok = await searchAvailableLanes();
    if (ok) showStep(4);
}));

let bookingInProgress = false;

async function submitBooking() {
    if (bookingInProgress) return;
    bookingInProgress = true;

    try {
        if (selectedLaneIds.length !== selectedLaneCount) {
            throw new Error('선택한 레인 수를 확인해 주세요.');
        }

        const date = byId('bookingDate').value;
        const start = byId('startTime').value;
        const [hour, minute] = start.split(':').map(Number);
        const endMinutes = hour * 60 + minute + selectedDuration;
        const end = String(Math.floor(endMinutes / 60)).padStart(2, '0') + ':' +
            String(endMinutes % 60).padStart(2, '0');

        const result = await request('book', {
            startTime: date + 'T' + start + ':00',
            endTime: date + 'T' + end + ':00',
            personCount: peopleCount,
            laneIds: selectedLaneIds.map(Number)
        });

        confirmedThrough = 4;
        updateSideSummary();

        const laneNumbers = selectedLaneIds.map((id) => {
            const lane = availableLanes.find((item) => Number(item.id) === Number(id));
            return lane ? lane.number : '';
        }).filter(Boolean).sort((a, b) => a - b);

        const details = byId('completedDetails');
        details.replaceChildren();

        const rows = [
            ['예약 번호', result.data?.reservationId ?? '-'],
            ['이용 인원', peopleCount + '명'],
            ['레인 수', selectedLaneCount + '개'],
            ['예약 날짜', date],
            ['이용 시간', start + ' ~ ' + end],
            ['선택 레인', laneNumbers.join(', ') + '번']
        ];

        for (const [label, value] of rows) {
            const row = document.createElement('div');
            row.className = 'completed-row';
            const name = document.createElement('span');
            name.textContent = label;
            const content = document.createElement('strong');
            content.textContent = String(value);
            row.append(name, content);
            details.append(row);
        }

        byId('bookingModal').hidden = false;
        await listReservations();
    } finally {
        bookingInProgress = false;
    }
}

byId('confirmBooking').addEventListener('click', () =>
    run(byId('confirmBooking'), submitBooking)
);

byId('sideBookBtn').addEventListener('click', () =>
    run(byId('sideBookBtn'), submitBooking)
);

byId('modalClose').addEventListener('click', () => {
    byId('bookingModal').hidden = true;
    showPage('historyPage');
    showStep(1);
});

byId('logout').addEventListener('click', (event) => run(event.currentTarget, async () => {
    await request('logout', {});
    window.location.reload();
}));

submit('login', async (form) => {
    await request('login', formInput(form));
    form.reset();
    await load();
});

submit('register', async (form) => {
    await request('register', formInput(form));
    form.reset();
    status('가입했습니다. 로그인하세요.');
    byId('loginCard').hidden = false;
    byId('registerCard').hidden = true;
});

submit('profile', async (form) => {
    await request('profile', formInput(form));
    form.reset();
    const result = await request('session');
    profileData = result.profile;
    updateProfile(profileData);
    status('회원 정보가 저장되었습니다.');
});

submit('withdraw', async (form) => {
    if (!window.confirm('회원 계정을 탈퇴할까요?')) return;
    await request('withdraw', formInput(form));
    window.location.reload();
});

updatePeople();
initTimeOptions();
updateSideSummary();
load().catch((error) => status(error.message, true));
let calCursor = new Date();
calCursor.setDate(1);

function renderCalendar() {
  const box = byId('calendarBox');
  const inp = byId('bookingDate');
  if (!box || !inp) return;
  const minS = todayString();
  const maxS = dateAfter(7);
  const y = calCursor.getFullYear();
  const m = calCursor.getMonth();
  const fDow = new Date(y, m, 1).getDay();
  const lDay = new Date(y, m + 1, 0).getDate();
  const dows = ['일','월','화','수','목','금','토'];
  let h = '<div class="cal-header">';
  h += '<button type="button" class="btn-secondary" id="calPrev">&lt;</button>';
  h += '<span>' + y + '년 ' + (m + 1) + '월</span>';
  h += '<button type="button" class="btn-secondary" id="calNext">&gt;</button>';
  h += '</div><div class="cal-grid">';
  dows.forEach((w) => { h += '<div class="cal-dow">' + w + '</div>'; });
  for (let i = 0; i < fDow; i++) h += '<div></div>';
  for (let d = 1; d <= lDay; d++) {
    const iso = y + '-' + String(m + 1).padStart(2, '0') + '-' + String(d).padStart(2, '0');
    const dis = (iso < minS || iso > maxS) ? ' disabled' : '';
    const sel = (inp.value === iso) ? ' is-selected' : '';
    const tod = (iso === minS) ? ' is-today' : '';
    h += '<button type="button" class="cal-day' + sel + tod + '" data-date="' + iso + '"' + dis + '>' + d + '</button>';
  }
  box.innerHTML = h + '</div>';
  byId('calPrev').onclick = () => { calCursor.setMonth(calCursor.getMonth() - 1); renderCalendar(); };
  byId('calNext').onclick = () => { calCursor.setMonth(calCursor.getMonth() + 1); renderCalendar(); };
  box.querySelectorAll('.cal-day:not(:disabled)').forEach((b) => {
    b.onclick = () => { inp.value = b.dataset.date; updateSideSummary(); renderCalendar(); };
  });
}

if (byId('bookingDate')) {
  byId('bookingDate').value = byId('bookingDate').value || todayString();
  renderCalendar();
}
