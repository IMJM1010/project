'use strict';

const byId = (id) => document.getElementById(id);
const formInput = (form) => Object.fromEntries(new FormData(form));
let csrf;
let selection;

async function request(action, input) {
    const response = await fetch('./api.php?action=' + encodeURIComponent(action), input === undefined ? {} : {
        method: 'POST',
        headers: {'Content-Type': 'application/json', 'X-CSRF-Token': csrf},
        body: JSON.stringify(input),
    });
    const result = await response.json();
    if (!response.ok) throw new Error(result.message);
    if (result.csrf) csrf = result.csrf;
    return result;
}

function status(message, error = false) {
    const node = byId('status');
    node.classList.toggle('error', error);
    node.textContent = message;
    node.hidden = !message;
}

async function load() {
    const {profile} = await request('session');
    byId('guest').hidden = !!profile;
    byId('account').hidden = !profile;
    byId('booking').hidden = profile?.ROLE !== 'MEMBER';
    byId('admin').hidden = profile?.ROLE !== 'ADMIN';
    if (!profile) return;
    byId('member').textContent = profile.MEMBER_NAME;
    byId('profile').elements.name.value = profile.MEMBER_NAME;
    if (profile.ROLE === 'MEMBER') await listReservations();
}

async function listReservations() {
    const {data} = await request('reservations');
    const container = byId('reservations');
    container.replaceChildren();
    if (!data.length) container.textContent = '예약 내역이 없습니다.';
    for (const item of data) {
        const card = document.createElement('article');
        card.className = 'panel';
        const title = document.createElement('strong');
        title.textContent = item.reservationStartTime.replace('T', ' ').slice(0, 16) + ' ~ ' +
            item.reservationEndTime.replace('T', ' ').slice(0, 16);
        const detail = document.createElement('p');
        const labels = {CONFIRMED:'확정', IN_USE:'이용 중', COMPLETED:'종료', CANCELLED:'취소', NO_SHOW:'노쇼', REALLOCATION_FAILED:'재배정 실패'};
        detail.textContent = labels[item.status] + ' / ' + item.personCount + '명 / 레인 ' +
            item.lanes.map((lane) => lane.laneNumber).join(', ');
        card.append(title, detail);
        const today = new Intl.DateTimeFormat('sv-SE', { timeZone: 'Asia/Seoul' }).format(new Date());
        if (item.status === 'CONFIRMED' && item.reservationStartTime.slice(0, 10) > today) {
            const cancel = document.createElement('button');
            cancel.textContent = '예약 취소';
            cancel.addEventListener('click', () => {
                if (window.confirm('예약을 취소할까요?')) run(cancel, async () => {
                    await request('cancel', {id: item.reservationId});
                    await listReservations();
                    status('예약을 취소했습니다.');
                });
            });
            card.append(cancel);
        }
        container.append(card);
    }
}

async function run(button, work) {
    button.disabled = true;
    status('');
    try { await work(); }
    catch (error) { status(error.message, true); }
    finally { button.disabled = false; }
}

function submit(id, handler) {
    byId(id).addEventListener('submit', (event) => {
        event.preventDefault();
        const form = event.currentTarget;
        run(form.querySelector('button'), () => handler(form));
    });
}

submit('login', async (form) => {
    await request('login', formInput(form));
    form.reset();
    await load();
});
submit('register', async (form) => {
    await request('register', formInput(form));
    form.reset();
    status('가입했습니다. 로그인하세요.');
});
submit('profile', async (form) => {
    await request('profile', formInput(form));
    form.reset();
    await load();
    status('저장했습니다.');
});
submit('withdraw', async (form) => {
    if (!window.confirm('회원 계정을 탈퇴할까요?')) return;
    await request('withdraw', formInput(form));
    window.location.reload();
});
byId('logout').addEventListener('click', (event) => run(event.currentTarget, async () => {
    await request('logout', {});
    window.location.reload();
}));

byId('availability').addEventListener('input', () => {
    selection = undefined;
    byId('book').hidden = true;
});
submit('availability', async (form) => {
    byId('book').hidden = true;
    const input = formInput(form);
    input.personCount = Number(input.personCount);
    const {data} = await request('available', input);
    const latest = formInput(form);
    if (input.startTime !== latest.startTime || input.endTime !== latest.endTime ||
        input.personCount !== Number(latest.personCount)) return;
    selection = input;
    byId('lanes').replaceChildren();
    for (const lane of data) {
        const label = document.createElement('label');
        const checkbox = document.createElement('input');
        checkbox.type = 'checkbox';
        checkbox.name = 'laneIds';
        checkbox.value = lane.id;
        label.append(checkbox, lane.number + '번 ');
        byId('lanes').append(label);
    }
    byId('book').hidden = data.length < Math.ceil(input.personCount / 4);
    if (byId('book').hidden) status('해당 시간에 인원을 수용할 레인이 부족합니다.', true);
});
submit('book', async (form) => {
    if (!selection) return;
    const laneIds = new FormData(form).getAll('laneIds').map(Number);
    await request('book', {...selection, laneIds});
    form.hidden = true;
    selection = undefined;
    await listReservations();
    status('예약했습니다.');
});

load().catch((error) => status(error.message, true));
