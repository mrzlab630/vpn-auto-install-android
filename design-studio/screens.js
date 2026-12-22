export const pairs = {
  system: 'servers', lock: 'vault', servers: 'diagnostics', diagnostics: 'qr',
  vultr: 'inspector', inspector: 'wizard', wizard: 'deploy', deploy: 'qr', qr: 'vault', vault: 'lock'
};

const paths = {
  phone: 'M6 4Q6 2 8 2H16Q18 2 18 4V20Q18 22 16 22H8Q6 22 6 20ZM11 19H13',
  pair: 'M2 4H10V20H2ZM14 4H22V20H14Z',
  tablet: 'M4 4H20Q22 4 22 6V18Q22 20 20 20H4Q2 20 2 18V6Q2 4 4 4ZM5 11V13',
  shield: 'M12 2 3 6V12Q4 19 12 22Q20 19 21 12V6ZM8.5 12 11 14.5 16 9',
  layers: 'M2 7 12 2 22 7 12 12ZM2 12 12 17 22 12M2 17 12 22 22 17',
  pulse: 'M2 12H7L10 4 14 20 17 12H22',
  servers: 'M3 4H21V10H3ZM3 14H21V20H3ZM6.5 7H7M6.5 17H7',
  cloud: 'M7 19A5 5 0 0 1 5 9.4 7 7 0 0 1 18.6 10 4.5 4.5 0 0 1 18 19Z',
  settings: 'M10 2H14L15 5 17 6 20 5.5 22 9 20 11V13L22 15 20 18.5 17 18 15 19 14 22H10L9 19 7 18 4 18.5 2 15 4 13V11L2 9 4 5.5 7 6 9 5ZM15.5 12A3.5 3.5 0 1 1 8.5 12 3.5 3.5 0 1 1 15.5 12',
  search: 'M17 10A7 7 0 1 1 3 10 7 7 0 1 1 17 10M15 15 21 21',
  check: 'M4 12 9 17 20 6',
  tick: 'M21 12A9 9 0 1 1 3 12 9 9 0 1 1 21 12M8 12 11 15 16 9',
  error: 'M21 12A9 9 0 1 1 3 12 9 9 0 1 1 21 12M12 7V13M12 16V16.2',
  empty: 'M20 12A8 8 0 1 1 4 12 8 8 0 1 1 20 12',
  clock: 'M21 12A9 9 0 1 1 3 12 9 9 0 1 1 21 12M12 7V12L15 14',
  next: 'M9 6 15 12 9 18', back: 'M15 6 9 12 15 18', arrow: 'M20 12H4M11 5 4 12 11 19',
  down: 'M6 9 12 15 18 9', up: 'M6 15 12 9 18 15', plus: 'M4 12H20M12 4V20', close: 'M6 6 18 18M6 18 18 6',
  refresh: 'M20 10A8.3 8.3 0 1 0 19 17M20 4V10H14',
  lock: 'M5 10H19V21H5ZM8 10V7A4 4 0 0 1 16 7V10M12 15V17',
  finger: 'M5 5Q12 -1 19 5M2 12C3 1 21 1 22 12M4 17C6 14 4 8 12 8S18 18 22 17M7 20C10 16 7 11 12 11S14 19 19 20M10 22Q12 19 12 15M14 20 16 22',
  copy: 'M9 8H20V21H9ZM15 5V3H4V16H6',
  qr: 'M3 3H10V10H3ZM14 3H21V10H14ZM3 14H10V21H3ZM14 14H17V17H14ZM21 14V17M14 20V21M18 21H21V20',
  share: 'M9 12A3 3 0 1 1 3 12 3 3 0 1 1 9 12M21 5A3 3 0 1 1 15 5 3 3 0 1 1 21 5M21 19A3 3 0 1 1 15 19 3 3 0 1 1 21 19M9 11 15 6M9 13 15 18',
  sun: 'M17 12A5 5 0 1 1 7 12 5 5 0 1 1 17 12M12 2V4M12 20V22M2 12H4M20 12H22M5 5 6 6M18 18 19 19M5 19 6 18M18 6 19 5',
  key: 'M12 10A5 5 0 1 0 12 14H16V17H19V14H22V10ZM6 12H7',
  trash: 'M3 6H21M9 6V3H15V6M5 6 6 21H18L19 6M10 10V17M14 10V17',
  terminal: 'M3 4H21V20H3ZM7 9 10 12 7 15M13 15H17',
  download: 'M12 3V16M7 11 12 16 17 11M4 17V21H20V17',
  upload: 'M12 16V3M7 8 12 3 17 8M4 17V21H20V17',
  library: 'M4 6H20M4 12H20M4 18H20', diamond: 'M12 3 21 12 12 21 3 12Z',
  sort: 'M3 6H21M6 12H18M9 18H15', more: 'M5 12H5.4M12 12H12.4M19 12H19.4'
};
export function icon(name, size = 22) {
  return `<svg class="icon" width="${size}" height="${size}" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="${name === 'more' ? 3.5 : 1.9}" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="${paths[name]}"/></svg>`;
}
const esc = value => String(value).replaceAll('&', '&amp;').replaceAll('<', '&lt;').replaceAll('>', '&gt;').replaceAll('"', '&quot;');
const btn = (act, body, cls = 'action', attrs = '') => `<button type="button" class="${cls}" data-act="${act}" ${attrs}>${body}</button>`;
const ib = (act, glyph, label) => btn(act, icon(glyph), 'icon-btn', `aria-label="${label}" title="${label}"`);
const action = (act, glyph, text, cls = 'action') => btn(act, icon(glyph, 20) + text, cls);
const pill = (text, tone = 'neutral', glyph = '') => `<span class="pill ${tone}">${glyph ? icon(glyph, 16) : ''}${text}</span>`;
const entry = (act, glyph, label, sub = '') => btn(act, `${icon(glyph)}<span>${label}${sub ? `<small>${sub}</small>` : ''}</span>${icon('next', 18)}`, 'entry');
const field = (key, label, value, type = 'text') => `<label class="field">${label}<input autocomplete="off" type="${type}" data-field="${key}" value="${esc(value)}"></label>`;
const select = (key, label, value, options) => `<label class="field">${label}<select data-field="${key}">${options.map(o => `<option ${value === o ? 'selected' : ''}>${o}</option>`).join('')}</select></label>`;
const bar = (title, back = '', end = '') => `<div class="appbar">${back ? ib(back, 'arrow', 'Назад') : ''}<h2>${title}</h2>${end}</div>`;
const block = (content, cls = '') => `<div class="card ${cls}">${content}</div>`;
const progress = (n, total) => `<div class="progress"><i style="width:${100 * n / total}%"></i></div>`;
const profiles = ['vpn-01', 'vpn-02', 'vpn-03'];
const machines = [
  ['Helsinki-01', 'FI', '192.0.2.41', 'VLESS XHTTP', 'VLESS', 2],
  ['Warsaw-02', 'PL', '198.51.100.27', 'Hysteria 2', 'HY2', 0],
  ['Tokyo-03', 'JP', '203.0.113.58', 'NaiveProxy QUIC', 'NaiveProxy', 0],
  ['Mumbai-04', 'IN', '192.0.2.76', 'VLESS Vision', 'VLESS', 1],
  ['Berlin-03', 'DE', '203.0.113.19', 'Caddy', '', 0],
  ['Singapore-new', 'SG', '198.51.100.8', 'Установка', '', 0]
].map(([name, country, ip, protocol, type, count], id) => ({ id, name, country, ip, protocol, type, count }));
const flags = {
  FI: '<path stroke="#124699" stroke-width="6" d="M0 16H32M12 0V32"/>',
  PL: '<path fill="#ed334c" d="M0 16H32V32H0Z"/>',
  JP: '<circle cx="16" cy="16" r="8" fill="#d52043"/>',
  IN: '<path fill="#ff9933" d="M0 0H32V11H0Z"/><path fill="#138808" d="M0 21H32V32H0Z"/><circle cx="16" cy="16" r="4" fill="none" stroke="#234698"/>',
  DE: '<path fill="#191919" d="M0 0H32V11H0Z"/><path fill="#e23030" d="M0 11H32V21H0Z"/><path fill="#ffce00" d="M0 21H32V32H0Z"/>',
  SG: '<path fill="#ee3344" d="M0 0H32V16H0Z"/><circle cx="12" cy="10" r="4" fill="white"/><circle cx="14" cy="10" r="3.7" fill="#ee3344"/>'
};
function flag(m) {
  return `<svg viewBox="0 0 32 32" width="32" height="32" class="flag" role="img" aria-label="${m.country}">${flags[m.country]}</svg>`;
}

function status(s, m) {
  if (s.batch === m.id) return pill('Проверка…', 'info', 'pulse');
  if (m.id === 0) return pill('TLS/SNI обрыв', 'bad', 'error');
  if (m.id === 3 && !s.checked) return pill('Не проверено', 'neutral', 'empty');
  return pill('Работает', 'ok', 'tick');
}
function listHTML(s, cloud) {
  const view = cloud ? s.vultr : s.servers;
  const ids = cloud ? [0, 3, 4, 5].filter(id => !s.destroyed.includes(id)) : [0, 1, 2, 3];
  const rows = ids.map(i => machines[i]).filter(m => {
    const matches = `${m.name} ${m.ip} ${m.protocol} ${m.type} ${m.country}`.toLowerCase().includes(view.query.trim().toLowerCase());
    const filter = view.filter;
    if (!matches || !filter) return matches;
    if (cloud) return [false, m.count > 0, !m.count, m.id === 0][filter];
    return [false, m.id === 0, m.type === 'VLESS', m.type === 'HY2', m.type === 'NaiveProxy', m.count > 0 && !s.destroyed.includes(m.id)][filter];
  });
  if (view.sort) rows.sort((a, b) => a.name.localeCompare(b.name));
  return rows.map(m => {
    const tag = m.count ? pill(`В библиотеке · ${m.count}`, 'info', 'library') :
      m.id === 5 ? pill('Создаётся', 'warn', 'clock') : pill('Только Vultr', 'violet', 'diamond');
    return btn(`${cloud ? 'inspect' : 'details'}:${m.id}`, `<span class="host">${flag(m)}<span><strong>${m.name}</strong><small>${m.ip}${cloud ? '' : ' : 443'}</small></span>${icon('next', 20)}</span>
      <span class="host-meta">${cloud ? tag : `<span>${m.protocol}</span>${status(s, m)}`}${cloud ? `<small>${m.id === 0 ? '$10' : '$6'}/мес</small>` : ''}</span>`, 'host-card');
  }).join('') || block(`<p>Серверы не найдены</p>${btn(`reset:${cloud ? 'vultr' : 'servers'}`, 'Сбросить фильтры', 'text-btn')}`);
}
function library(s, cloud = false) {
  const key = cloud ? 'vultr' : 'servers';
  const view = s[key];
  const chips = cloud ? [`Все ${4 - s.destroyed.length}`, 'В библиотеке', 'Только Vultr', 'Проблемы'] : ['Все', 'Проблемы', 'VLESS', 'HY2', 'NaiveProxy', 'Vultr'];
  const header = cloud ? bar('Vultr', '', ib('refresh', 'refresh', 'Обновить баланс')) +
    block(`<div class="credit"><b>Кредит $24.80</b>${icon('cloud', 28)}</div><p>Баланс -$24.80 · Начислено $3.20</p><small>${s.refreshing ? 'Обновляем…' : 'Через прокси'}</small>`, 'credit-card') :
    bar('Серверы', '', ib('go:lock', 'lock', 'Заблокировать') + ib('sheet:menu', 'more', 'Другие действия'));
  return header + `<div class="search">${icon('search')}<input type="search" data-field="search-${key}" placeholder="Поиск по имени или IP" aria-label="Поиск по имени или IP" value="${esc(view.query)}">${ib(`sort:${key}`, 'sort', 'Сортировка')}</div>
    <div class="chips">${chips.map((text, i) => btn(`filter:${key}:${i}`, (i === view.filter ? icon('check', 17) : '') + text, 'chip', `aria-pressed="${i === view.filter}"`)).join('')}</div>
    ${cloud ? '' : btn('batch', icon('pulse', 20) + (s.batch < 0 ? 'Проверить все · 4' : `Проверяем · ${s.batch + 1} из 4`) + (s.batch >= 0 ? progress(s.batch + 1, 4) : ''), 'batch', s.batch >= 0 ? 'disabled' : '')}
    <div class="host-list" data-list="${key}">${listHTML(s, cloud)}</div>
    ${action(cloud ? 'go:wizard' : 'sheet:add', 'plus', cloud ? 'Создать VPS' : 'Добавить', 'fab' + (cloud ? ' purple' : ''))}`;
}

const probes = [
  ['SSH доступ', 'Доступен', 'Установлено соединение с SSH на порту 22. Оболочка отвечает.'],
  ['Служба VPS', 'Активна', 'Служба запущена через systemd. Это не гарантирует доступ из внешней сети.'],
  ['Сокет VPS', 'Слушает', 'Процесс принимает подключения на порту 443. Проверьте правила межсетевого экрана, если TCP недоступен.'],
  ['Смена портов', 'Доступна', 'Резервный порт 8443 доступен для настройки. Проверка не меняет конфигурацию.'],
  ['Прямой IP', 'Доступен', 'Устройство видит адрес сервера напрямую, без туннеля SSH.'],
  ['TCP VPN', 'Есть ответ', 'Установлено прямое TCP-соединение с портом 443. Проверка TLS выполняется отдельно.'],
  ['TLS / SNI', 'Обрыв', 'Удалённая сторона сбросила соединение после ClientHello. Сверьте домен в профиле и повторите тест через другую сеть.'],
  ['UDP / QUIC', 'Есть ответ', 'Получен ответ на пробный пакет QUIC по UDP. Если TLS недоступен, попробуйте Hysteria 2.']
];
function probeSkipped(m, i) {
  if (i === 3) return m.type !== 'HY2';
  if (i === 7) return m.type === 'VLESS';
  if (i === 5 || i === 6) return m.type === 'HY2';
  return false;
}
function diagnostics(s) {
  const m = machines[s.server];
  const failed = m.id === 0;
  const unknown = m.id === 3 && !s.checked;
  const rows = probes.map(([label, value], i) => {
    const skipped = probeSkipped(m, i);
    const error = !skipped && i === 6 && failed;
    const desc = skipped ? '— Не применяется' : unknown ? 'Нет данных' : i === 6 && !failed ? 'Успешно' : value;
    const tone = skipped || unknown ? 'neutral' : error ? 'bad' : 'ok';
    const glyph = skipped ? '' : unknown ? 'empty' : error ? 'error' : 'check';
    return (i === 0 || i === 4 ? `<h4>${i === 0 ? 'Через SSH' : 'С устройства · без SSH-прокси'}</h4>` : '') +
      btn(`probe:${i}`, `${label}${pill(desc, tone, glyph)}${icon('next', 16)}`, 'probe');
  }).join('');
  return bar(m.name, 'go:servers') +
    block(`<div class="row">${flag(m)}<span>${m.protocol}<small>${m.ip}:443</small></span>${status(s, m)}</div>
      <h3>${failed ? 'Возможна блокировка TLS / SNI' : unknown ? 'Нет результатов' : 'Соединение стабильно'}</h3>
      <p>${failed ? 'VPS доступен, но соединение обрывается при согласовании TLS.' : unknown ? 'Запустите первую проверку с устройства.' : 'Служба отвечает, туннель доступен.'}</p>
      ${btn('test', icon('pulse') + (s.testing ? `Проверка · ${s.testing}/8` : 'Проверить'), 'action', s.testing ? 'disabled' : '')}
      ${s.testing ? progress(s.testing, 8) : ''}`) +
    block(btn('expand', `Диагностика состояния ${icon(s.expanded ? 'up' : 'down')}`, 'disclosure', `aria-expanded="${s.expanded}"`) + (s.expanded ? rows : '')) +
    `<h3>Профили (3)</h3>` + profiles.map((profile, i) => block(`<div class="row profile"><b>${profile}</b>${action(`copy:${i}`, 'copy', 'Коп.', 'text-btn')}${action(`qr:${i}`, 'qr', 'QR', 'text-btn')}${action(`share:${i}`, 'share', 'Подел.', 'text-btn')}</div>`, 'profile-card')).join('');
}

function inspector(s) {
  if (s.destroyed.length === 4) return bar('Инспектор VPS', 'go:vultr') + block('Все VPS удалены.' + btn('go:wizard', 'Создать VPS'));
  const m = machines[s.instance];
  const helsinki = m.id === 0;
  const row = (label, value) => `<div class="row addr"><span><small>${label}</small><code>${value}</code></span>${ib('copy', 'copy', 'Копировать ' + label)}</div>`;
  return bar(m.name, 'go:vultr') +
    block(`<div class="row">${flag(m)}<b>Debian 12</b>${pill(m.id === 5 ? 'Создаётся' : 'Запущен', m.id === 5 ? 'warn' : 'ok')}</div>
      <p>1 vCPU · ${helsinki ? '2 ГБ · 55 ГБ · $10' : '1 ГБ · 25 ГБ · $6'}/мес</p>
      ${row('IPv4', m.ip)}${row('IPv6', `2001:db8:${m.id + 1}::41`)}
      <small>ID инстанса</small><code>fb18c10b-907b-41ca-9fe5-d54543f5c80${m.id}</code>`) +
    `<h3>Прокси на VPS</h3>` +
    block(`${m.count ? `<h4>≡ В библиотеке</h4><div class="row">VLESS ${helsinki ? 'XHTTP' : 'Vision'} · TCP 443 ${pill('✓', 'ok')}</div>
      ${helsinki ? `<div class="row">Hysteria 2 · UDP 443 ${pill('✓', 'ok')}</div>` : ''}` : ''}
      <h4>◇ Вне библиотеки</h4><div class="row">Caddy · TCP 8443 ${pill('● Слушает', 'violet')}</div>
      ${s.detected ? '<small>Обнаружено по SSH · только чтение</small>' : ''}
      ${btn('detect', icon('terminal') + (s.detecting ? 'Чтение · --detect…' : 'Обнаружить SSH'), 'tonal', s.detecting ? 'disabled' : '')}`) +
    action('instance-test', 'pulse', 'Проверить блокировку', 'tonal') +
    action('sheet:install', 'plus', 'Установить протокол') +
    `<div class="danger-zone">${action('sheet:destroy', 'trash', 'Уничтожить VPS в Vultr', 'danger')}</div>`;
}

const protocols = [
  ['Hysteria 2', 'UDP · QUIC · высокая скорость'],
  ['VLESS', 'TCP · XHTTP · TLS'],
  ['NaiveProxy', 'HTTPS · QUIC · Caddy']
];
function protocolChoices(s) {
  return protocols.map(([label, desc], i) => btn(`protocol:${i}`, `<span>${label}<small>${desc}</small></span>${icon(s.protocol === i ? 'tick' : 'empty')}`, 'choice', `aria-pressed="${s.protocol === i}"`)).join('');
}
function wizard(s) {
  const f = s.form;
  const pages = [
    block(`<h3>Аккаунт Vultr</h3><p>Проверим доступ к облаку без создания платных ресурсов.</p>
      ${field('api', 'Ключ API Vultr', f.api, 'password')}<small>Демо · не вводите настоящий ключ</small>`) +
      btn('load', icon('cloud') + (s.loading ? 'Загрузка тарифов…' : 'Загрузить баланс и тарифы'), 'action', !f.api.trim() || s.loading ? 'disabled' : ''),
    block(`${pill('Кредит $24.80', 'violet', 'cloud')}
      ${select('region', 'Регион', f.region, ['Хельсинки', 'Варшава', 'Франкфурт', 'Сингапур'])}
      ${select('plan', 'Тариф', f.plan, ['$6/мес · 1 ГБ · 25 ГБ', '$10/мес · 2 ГБ · 55 ГБ'])}
      ${select('os', 'Операционная система', f.os, ['Debian 12', 'Ubuntu 24.04 LTS'])}
      ${toggle('ipv6', 'IPv6', s.ipv6)}
      ${select('auth', 'Доступ root', f.auth, ['SSH · vultr_ed25519', 'Случайный пароль'])}`) +
      btn('step:3', 'Далее · VPN'),
    `<h3>Выберите протокол</h3>${protocolChoices(s)}
      ${block(`<b>${f.region} · ${f.os}</b><p>${f.plan}</p>${f.auth} · IPv6 ${s.ipv6 ? 'вкл' : 'выкл'}`)}
      ${btn('sheet:purchase', 'Перейти к подтверждению')}`
  ];
  return bar('Создать VPS', s.step === 1 ? 'go:vultr' : `step:${s.step - 1}`) +
    `<div class="step-title">${s.step}/3 · ${['Аккаунт', 'Сервер', 'VPN'][s.step - 1]}</div>${progress(s.step, 3)}${pages[s.step - 1]}`;
}

const steps = ['Подключение по SSH', 'Подготовка системы', 'Установка пакетов', 'Выпуск сертификата', 'Настройка протокола', 'Проверка соединения'];
function deploy(s) {
  const done = s.phase === 6;
  const message = done ? 'Установка завершена' : s.phase === 0 ? 'Ожидание DNS' : `Шаг ${s.phase}/6 · ${steps[s.phase - 1]}`;
  const logs = ['[cloud] VPS · 192.0.2.88', '[auth] token=••••••', s.phase ? '[dns] A · OK' : '[dns] A · ожидание',
    ...steps.slice(0, s.phase).map((text, i) => `[${i + 1}/6] ${text}${i + 1 < s.phase || done ? ' ✓' : '…'}`)];
  return bar('Деплой и DNS', 'go:vultr') +
    block(`<div class="row">${icon('cloud')}<b>Vultr · ${s.form.region}</b></div>
      <p class="success">✓ VPS создан　 ✓ Сервер готов</p>${pill(s.phase ? 'DNS подтверждён' : 'Ожидание DNS', s.phase ? 'ok' : 'warn', s.phase ? 'check' : 'clock')}
      ${s.phase ? '' : action('sheet:dns', 'settings', 'Настроить DNS')}`) +
    block(`<h3>Установка · ${protocols[s.protocol][0]}</h3>${progress(s.phase, 6)}
      ${steps.map((text, i) => `<div class="phase ${done || i + 1 < s.phase ? 'complete' : i + 1 === s.phase ? 'running' : ''}"><span>${i + 1}</span>${text}${done || i + 1 < s.phase ? icon('check', 18) : ''}</div>`).join('')}
      ${done ? action('qr:0', 'qr', 'Показать QR') : ''}`) +
    block(btn('log', icon('terminal', 20) + 'Журнал установки' + icon(s.log ? 'up' : 'down'), 'disclosure', `aria-expanded="${s.log}"`) +
      (s.log ? `<pre>${logs.join('\n')}</pre>` : '')) +
    block(`<div class="row">${icon('shield', 18)}<small>VPN AutoInstall · ForegroundService</small></div><b>${message}</b>${progress(s.phase, 6)}`, 'notification');
}

// Детерминированный демонстрационный узор: ни ключей, ни данных реального профиля.
function matrix(index) {
  const size = 33;
  const cells = Array.from({ length: size }, () => Array(size).fill(null));
  function mark(x, y, radius) {
    for (let dy = -radius - 1; dy <= radius + 1; dy++) {
      for (let dx = -radius - 1; dx <= radius + 1; dx++) {
        const d = Math.max(Math.abs(dy), Math.abs(dx));
        if (cells[y + dy]?.[x + dx] === null) cells[y + dy][x + dx] = d === radius || d < radius - 1;
      }
    }
  }
  mark(3, 3, 3); mark(29, 3, 3); mark(3, 29, 3); mark(26, 26, 2);
  let seed = 539 + 733 * index;
  let path = '';
  cells.forEach((row, y) => row.forEach((cell, x) => {
    seed = (Math.imul(seed, 1664525) + 1013904223) >>> 0;
    if (cell ?? (x === 6 || y === 6 ? (x + y) % 2 === 0 : seed > 0x7fffffff)) path += `M${x} ${y}h1v1h-1z`;
  }));
  return `<svg class="matrix" role="img" aria-label="Демонстрационный QR-код ${profiles[index]}" viewBox="-4 -4 41 41" shape-rendering="crispEdges"><rect x="-4" y="-4" width="41" height="41" fill="#FFF"/><path d="${path}" fill="#000"/></svg>`;
}
function qr(s) {
  return bar('QR и экспорт', 'go:diagnostics', ib('go:lock', 'lock', 'Скрыть код')) +
    `<div class="qr-page">${pill('Показывайте код только доверенным лицам', 'warn', 'shield')}
      ${matrix(s.profile)}
      <div class="pager">${ib('page:-1', 'back', 'Предыдущий профиль')}<b>${profiles[s.profile]} · ${s.profile + 1} из 3</b>${ib('page:1', 'next', 'Следующий профиль')}</div>
      ${btn('bright', icon('sun', 18) + (s.bright ? 'Яркость усилена' : 'Усилить яркость'), 'chip', `aria-pressed="${s.bright}"`)}
      <div class="buttons">${action('copy', 'copy', 'Копировать', 'tonal')}${action(`share:${s.profile}`, 'share', 'Поделиться', 'tonal')}</div>
      ${action('sheet:clients', 'qr', 'Открыть в VPN-клиенте')}<small>Демо-код · без данных подключения</small>
    </div>`;
}
function toggle(key, name, checked, sub = '') {
  return btn(`toggle:${key}`, `<span>${name}${sub ? `<small>${sub}</small>` : ''}</span><i></i>`, 'toggle', `role="switch" aria-checked="${checked}"`);
}
function vault(s) {
  return bar('Хранилище', '', ib('go:lock', 'lock', 'Заблокировать')) +
    block(`<div class="row">${icon('shield', 28)}<b>Tink + Android Keystore</b></div>${pill('StrongBox · активен', 'ok', 'tick')}`, 'secure') +
    `<h3>Приватность</h3>` +
    block(toggle('bio', 'Биометрическая защита', s.bio) + toggle('secure', 'Защита от скриншотов', s.secure, 'FLAG_SECURE') +
      toggle('clear', 'Автоочистка буфера 60с', s.clear) +
      select('timeout', 'Автоблокировка', s.form.timeout, ['Сразу', '1 мин', '5 мин', 'При сворачивании'])) +
    `<h3>Ключи и данные</h3>` +
    block(entry('sheet:api', 'key', 'Ключ API Vultr', s.form.api ? '•••••••• · сохранён' : 'Не задан') + entry('sheet:sshkey', 'terminal', 'SSH-ключи', 'keys/vultr_ed25519') +
      entry('sheet:backup', 'download', 'Зашифрованный бэкап', 'PBKDF2 + AES-GCM') +
      entry('sheet:import', 'upload', 'Импорт с ПК', 'servers.json'));
}
function lock() {
  return `<div class="locked"><div class="lock-emblem">${icon('shield', 76)}</div><h2>VPN AutoInstall</h2>
    <p>Приложение заблокировано</p>${action('unlock', 'finger', 'Разблокировать')}
    <small>Данные скрыты до подтверждения личности</small></div>`;
}

const palette = [
  ['canvas','Холст'], ['surface-lowest','Основа'], ['card','Карточка'], ['raised','Поверхность'], ['high','Высокий'], ['highest','Верхний'],
  ['ink','Текст'], ['muted','Подпись'], ['outline','Контур'], ['outline-var','Разделитель'], ['primary','Основной'], ['on-primary','На основном'],
  ['primary-bg','Акцентный фон'], ['violet','Облако'], ['violet-bg','Фон облака'], ['ok','Успех'], ['ok-bg','Фон успеха'],
  ['warn','Внимание'], ['warn-bg','Фон внимания'], ['bad','Ошибка'], ['bad-bg','Фон ошибки']
];
function system() {
  return bar('Система') + `<div class="token-title">Material 3 Expressive<h2>Obsidian / Aurora</h2></div>
    <h3>Цвет и контраст</h3><div class="swatches">${palette.map(([token, label], i) =>
      btn(`color:${i}`, `<i style="background:var(--${token})"></i>${label}`, 'swatch')).join('')}</div>
    <h3>Состояния</h3><div class="statuses">${pill('Работает', 'ok', 'tick')}${pill('Проверка', 'warn', 'clock')}${pill('Обрыв', 'bad', 'error')}${pill('Нет данных', 'neutral', 'empty')}</div>
    <h3>Шрифт и форма</h3>` + block('<h2>Заголовок · 28</h2><p>Основной текст · Roboto 16</p><code>192.0.2.41 · Mono 13</code>') +
    `<div class="shapes">${[8, 16, 24, 50].map(n => `<span style="border-radius:${n}px">${n} dp</span>`).join('')}</div>`;
}
function colorDetail(index) {
  const [key, name] = palette[index];
  const style = getComputedStyle(document.documentElement);
  const color = key => style.getPropertyValue('--' + key).trim();
  const lum = hex => hex.slice(1).match(/../g).reduce((sum, pair, i) => {
    const c = parseInt(pair, 16) / 255;
    return sum + [0.2126, 0.7152, 0.0722][i] * (c <= .04045 ? c / 12.92 : ((c + .055) / 1.055) ** 2.4);
  }, 0);
  const against = key.endsWith('-bg') ? key.slice(0, -3) : key === 'on-primary' ? 'primary' :
    ['primary','violet','ok','warn','bad'].includes(key) ? key + '-bg' : index < 6 ? 'ink' : 'canvas';
  const [a, b] = [lum(color(key)), lum(color(against))].sort((a, b) => b - a);
  return [name, `<div class="sample" style="background:${color(key)};color:${color(against)}">${color(key)}</div>
    <code>--${key} · ${color(key)}</code><p>Контраст WCAG с --${against} (${color(against)}): <b>${((a + .05) / (b + .05)).toFixed(2)}:1</b></p>`];
}

function sheetContent(s) {
  const m = machines[s.instance];
  const f = s.form;
  const price = f.plan.split(' ')[0];
  switch (s.sheet) {
    case 'menu': return ['Другие действия', entry('go:vault', 'settings', 'Настройки') + entry('sheet:import', 'upload', 'Импорт с ПК') + entry('go:system', 'layers', 'Дизайн-система')];
    case 'add': return ['Добавить сервер', entry('sheet:ssh', 'terminal', 'Новый SSH', 'Подключить существующий сервер') + entry('go:wizard', 'cloud', 'Создать VPS в Vultr · Платно', 'От $6/мес')];
    case 'ssh': return ['Новый SSH', field('host', 'Адрес сервера', f.host) + field('user', 'Пользователь', f.user) +
      entry('sheet:sshkey', 'key', 'Ключ SSH', 'keys/vultr_ed25519') +
      btn('ssh-test', 'Проверить подключение', 'action', !f.host.trim() || !f.user.trim() ? 'disabled' : '')];
    case 'biometric': return ['Подтвердите личность', `<div class="biometric">${icon('finger', 66)}<h3>VPN AutoInstall</h3><p>Проверка отпечатка…</p>${btn('close', 'Отмена', 'text-btn')}</div>`];
    case 'probe': {
      const m = machines[s.server];
      const [name, , desc] = probes[s.probe];
      const skipped = probeSkipped(m, s.probe);
      const unknown = s.server === 3 && !s.checked;
      const skipText = s.probe === 3
        ? 'Смена портов (port hopping) применяется только для протокола Hysteria 2.'
        : s.probe === 7
          ? 'Проверка UDP / QUIC не применяется для TCP-протокола VLESS.'
          : 'Для Hysteria 2 используется транспорт UDP / QUIC — прямая TCP/TLS-проверка пропускается.';
      const explanation = skipped ? skipText : s.probe === 6 && s.server !== 0 ? 'Согласование TLS завершилось успешно.' : desc;
      return [name, `<p>${unknown && !skipped ? 'Запустите проверку, чтобы получить результат.' : explanation}</p>${btn('close', 'Понятно')}`];
    }
    case 'share': return [`Поделиться · ${profiles[s.profile]}`, '<p>Профиль содержит ключ доступа. Выберите доверенного получателя.</p>' +
      entry('send:Quick Share', 'share', 'Quick Share') + entry('send:Файлы', 'download', 'Файлы')];
    case 'clients': return ['Открыть профиль', ['Hiddify', 'v2rayNG', 'Nekobox'].map(name => entry(`send:${name}`, 'shield', name, profiles[s.profile])).join('')];
    case 'destroy': return ['Уничтожить VPS? · 1/2', block(`<b>${m.name}</b><p>${m.ip} · ${m.id === 0 ? '$10' : '$6'}/мес</p>В библиотеке · ${m.count}`) +
      '<p>Диск и данные VPS будут удалены навсегда. Связанные профили перестанут работать.</p>' + btn('sheet:confirm', 'Продолжить', 'danger') + btn('close', 'Отмена', 'text-btn full')];
    case 'confirm': return ['Подтверждение · 2/2', `<p>Введите точное имя <b>${m.name}</b>, чтобы уничтожить VPS. Отменить действие нельзя.</p>
      ${field('confirm', 'Имя VPS', f.confirm)}${btn('destroy', 'Уничтожить VPS в Vultr', 'danger solid', f.confirm === m.name ? '' : 'disabled')}${btn('close', 'Отмена', 'text-btn full')}`];
    case 'install': return ['Установить протокол', protocolChoices(s) + btn('deploy', 'Начать установку')];
    case 'purchase': return ['Подтверждение покупки', `<h2>${price}</h2><p>Vultr · ${f.region} · ${f.os}</p>${block(`${f.plan}<p>${protocols[s.protocol][0]} · IPv6 ${s.ipv6 ? 'вкл' : 'выкл'}</p>Backups: выкл · DDoS: выкл`)}
      <p>Платный ресурс · почасовая тарификация</p>${btn('deploy', `Купить за ${price}`)}${btn('close', 'Вернуться', 'text-btn full')}`];
    case 'dns': return ['DNS для сертификата ACME', `<p>Направьте A-запись <b>vpn.example.org</b> на адрес VPS, чтобы продолжить установку.</p>
      ${entry('dns-auto', 'cloud', 'Обновить в Vultr DNS', 'Записать A → 192.0.2.88')}${entry('sheet:manual', 'settings', 'Настроить вручную')}`];
    case 'manual': return ['Настроить вручную', `<p>Добавьте запись у провайдера DNS.</p>${block('<code>vpn.example.org<br>A　192.0.2.88</code>')}
      ${action('copy', 'copy', 'Копировать IP', 'tonal')}${btn('dns-check', 'Проверить DNS')}`];
    case 'checking': return ['Проверяем DNS…', `<p>${s.auto ? 'Запись обновлена в Vultr DNS.' : 'Запрашиваем запись у провайдера.'}</p>${progress(65, 100)}`];
    case 'api': return ['Ключ API Vultr', field('draft', 'Демонстрационный ключ', f.draft, 'password') + btn('save-key', 'Сохранить', 'action', f.draft.trim() ? '' : 'disabled')];
    case 'sshkey': return ['SSH-ключи', block('<b>keys/vultr_ed25519</b><p>Отпечаток SHA-256</p><code>SHA256:Wb8oDbZnR3a8x9Ql43b20cSjIT7nGYHj9NVexlV5YdA</code>') + action('copy', 'copy', 'Копировать отпечаток')];
    case 'backup': return ['Зашифрованный бэкап', `<p>PBKDF2 + AES-GCM · 4 сервера. Для демонстрации используйте вымышленный пароль.</p>${field('pass', 'Пароль · от 8 символов', f.pass, 'password')}${btn('backup', 'Создать копию', 'action', f.pass.length < 8 ? 'disabled' : '')}`];
    case 'import': return ['Импорт с ПК', block('<b>servers.json</b><p>4 сервера · 3 профиля</p>Совпадения не заменят текущие записи.') + btn('import', 'Импортировать')];
    case 'color': return colorDetail(s.color);
  }
}
function modal(s) {
  if (!s.sheet) return '';
  const [title, body] = sheetContent(s);
  return `<div class="scrim"><section class="sheet" role="dialog" aria-modal="true" aria-label="${title}" tabindex="-1">
    <div class="handle"></div><div class="sheet-title"><h3>${title}</h3>${ib('close', 'close', 'Закрыть')}</div>${body}</section></div>`;
}
const bottomPages = ['servers', 'vultr', 'vault'];
const cloudPages = ['vultr', 'inspector', 'wizard', 'deploy'];
function navigation(id, tablet) {
  const selected = cloudPages.includes(id) ? 'vultr' : id === 'vault' ? 'vault' : 'servers';
  return `<nav class="${tablet ? 'rail' : 'bottom'}" aria-label="Разделы приложения">${bottomPages.map((key, i) =>
    btn(`go:${key}`, `<span>${icon(['servers', 'cloud', 'settings'][i], 23)}</span>${['Серверы', 'Vultr', 'Настройки'][i]}`, 'nav-item', selected === key ? 'aria-current="page"' : '')).join('')}</nav>`;
}
const renderers = { system, lock, servers: s => library(s), diagnostics, vultr: s => library(s, true), inspector, wizard, deploy, qr, vault };
function appHTML(s, tablet) {
  const pane = id => `<div class="pane ${id}" data-pane="${id}"><div class="scroll">${renderers[id](s)}</div></div>`;
  if (!tablet || s.id === 'lock') return pane(s.id) + (bottomPages.includes(s.id) ? navigation(s.id, false) : '');
  const detail = { servers: 'diagnostics', vultr: 'inspector', vault: 'system', system: 'vault' }[s.id];
  const master = cloudPages.includes(s.id) ? 'vultr' : 'servers';
  return navigation(s.id, true) + (detail ? pane(s.id) + pane(detail) : pane(master) + pane(s.id));
}
function initialState(id) {
  return {
    id, server: 0, instance: 0, destroyed: [], servers: { query: '', filter: 0 }, vultr: { query: '', filter: 0 },
    profile: 0, protocol: 0, batch: -1, phase: 0, step: 1, expanded: true, checked: false, bright: false, log: false,
    bio: true, secure: true, clear: true, ipv6: true, sheet: '',
    form: { api: 'demo-vultr-83af', draft: '', region: 'Хельсинки', plan: '$6/мес · 1 ГБ · 25 ГБ', os: 'Debian 12',
      auth: 'SSH · vultr_ed25519', timeout: '1 мин', confirm: '', host: '', user: 'root', pass: '' }
  };
}
const statusBar = `<div class="statusbar"><b>9:41</b><i></i>
  <svg width="66" height="18" viewBox="0 0 66 18" fill="currentColor" aria-hidden="true">
    <path d="M1 5Q10 -2 19 5L10 16Z M21 16 35 2V16Z"/>
    <rect x="42" y="3" width="21" height="12" rx="3" stroke="currentColor" fill="none" stroke-width="1.5"/>
    <rect x="44" y="5" width="15" height="8" rx="1"/><path d="M65 7V11" stroke="currentColor" stroke-width="2"/>
  </svg></div>`;

export function mountDevice(parent, id, tablet, onPage) {
  const s = initialState(id);
  const frame = document.createElement('div');
  frame.className = 'frame' + (tablet ? ' tablet' : '');
  frame.innerHTML = `<div class="screen">${statusBar}<div class="app"></div><div class="gesture"></div><div class="overlay"></div><div class="toast" role="status"></div></div>`;
  parent.append(frame);
  const app = frame.querySelector('.app');
  const overlay = frame.querySelector('.overlay');
  const toast = frame.querySelector('.toast');
  const timers = new Map();
  let restoreAction;
  function cancel(key) {
    clearTimeout(timers.get(key));
    timers.delete(key);
  }
  function after(key, delay, fn) {
    cancel(key);
    timers.set(key, setTimeout(() => { timers.delete(key); fn(); }, delay));
  }
  function notify(text) {
    toast.textContent = text;
    toast.classList.add('visible');
    after('toast', 2200, () => toast.classList.remove('visible'));
  }
  function paint() {
    const positions = new Map();
    for (const el of app.querySelectorAll('.scroll')) {
      positions.set(el.parentElement.dataset.pane, el.scrollTop);
    }
    const focused = app.contains(document.activeElement) ? document.activeElement : null;
    app.innerHTML = appHTML(s, tablet);
    frame.classList.toggle('boost', s.id === 'qr' && !!s.bright);
    for (const el of app.querySelectorAll('.scroll')) {
      el.scrollTop = positions.get(el.parentElement.dataset.pane) || 0;
    }
    if (focused && !s.sheet) {
      const { act, field } = focused.dataset;
      const target = app.querySelector(act ? `[data-act="${act}"]` : `[data-field="${field}"]`);
      target?.focus({ preventScroll: true });
      if (target && focused.selectionStart != null) target.setSelectionRange(focused.selectionStart, focused.selectionEnd);
    }
  }
  function show(name = '') {
    cancel('sheet');
    if (!s.sheet && name) restoreAction = document.activeElement.closest('[data-act]')?.dataset.act;
    if (name === 'confirm') s.form.confirm = '';
    s.form.draft = name === 'api' ? s.form.api : '';
    if (name !== 'backup') s.form.pass = '';
    s.sheet = name;
    app.inert = !!name;
    overlay.innerHTML = modal(s);
    if (name) (overlay.querySelector('input:not([type=password])') || overlay.querySelector('.sheet')).focus({ preventScroll: true });
    else if (restoreAction) {
      app.querySelector(`[data-act="${restoreAction}"]`)?.focus({ preventScroll: true });
      restoreAction = null;
    }
  }
  function go(next) {
    show();
    for (const key of ['test', 'detect', 'load', 'batch', 'toast']) cancel(key);
    toast.classList.remove('visible');
    Object.assign(s, { id: next, testing: 0, batch: -1, detecting: false, loading: false, bright: false });
    if (next === 'wizard') s.step = 1;
    if (s.destroyed.includes(s.instance)) {
      s.instance = [0, 3, 4, 5].find(i => !s.destroyed.includes(i)) ?? 0;
      s.detected = false;
    }
    paint();
    app.querySelector(`[data-pane="${next}"]`).classList.add('enter');
    for (const el of app.querySelectorAll('.scroll')) {
      if (!tablet || el.parentElement.dataset.pane === next || !bottomPages.includes(el.parentElement.dataset.pane)) el.scrollTop = 0;
    }
    onPage?.(next);
  }
  function batch() {
    s.batch++;
    if (s.batch === 4) {
      s.checked = true;
      s.batch = -1;
      notify('Проверено 4 · одна проблема');
    } else after('batch', 720, batch);
    paint();
  }
  function test() {
    s.testing = (s.testing || 0) + 1;
    if (s.testing > 8) {
      s.testing = 0;
      if (s.server === 3) s.checked = true;
      notify(s.server === 0 ? 'Проверка завершена · обрыв TLS / SNI' : 'Проверка завершена · доступен');
    } else after('test', 340, test);
    paint();
  }
  function install() {
    s.phase++;
    if (s.id === 'deploy') paint();
    if (s.phase < 6) after('deploy', 1200, install);
    else if (s.id === 'deploy') notify('Установка завершена');
  }
  function listUpdate(key) {
    app.querySelector(`[data-list="${key}"]`).innerHTML = listHTML(s, key === 'vultr');
  }
  frame.addEventListener('input', e => {
    const key = e.target.dataset.field;
    if (!key) return;
    if (key.startsWith('search-')) {
      const view = key.slice(7);
      s[view].query = e.target.value;
      listUpdate(view);
      return;
    }
    const f = s.form;
    f[key] = e.target.value;
    for (const [act, valid] of Object.entries({
      destroy: f.confirm === machines[s.instance].name, backup: f.pass.length >= 8,
      load: !s.loading && !!f.api.trim(), 'save-key': !!f.draft.trim(), 'ssh-test': !!f.host.trim() && !!f.user.trim()
    })) {
      const button = frame.querySelector(`[data-act="${act}"]`);
      if (button) button.disabled = !valid;
    }
    if (key === 'timeout') notify('Автоблокировка · ' + f.timeout);
  });
  frame.addEventListener('keydown', e => {
    if (!s.sheet) return;
    if (e.key === 'Escape') { e.preventDefault(); show(); }
    if (e.key !== 'Tab') return;
    const items = [...overlay.querySelectorAll('input, button:not(:disabled)')];
    if (e.shiftKey && (e.target === items[0] || e.target.matches('.sheet'))) {
      e.preventDefault(); items.at(-1).focus();
    } else if (!e.shiftKey && e.target === items.at(-1)) {
      e.preventDefault(); items[0].focus();
    }
  });
  frame.addEventListener('click', e => {
    if (e.target.matches('.scrim')) return show();
    const button = e.target.closest('button[data-act]');
    if (!button || button.disabled) return;
    const [act, arg, index] = button.dataset.act.split(':');
    switch (act) {
      case 'go': return go(arg);
      case 'sheet': return show(arg);
      case 'close': return show();
      case 'unlock':
        if (!s.bio) return go('servers');
        show('biometric');
        return after('sheet', 1600, () => { go('servers'); notify('Личность подтверждена'); });
      case 'filter':
        s[arg].filter = Number(index);
        paint();
        return;
      case 'sort':
        s[arg].sort = !s[arg].sort;
        listUpdate(arg);
        return notify(s[arg].sort ? 'По имени · А–Я' : 'Исходный порядок');
      case 'reset': s[arg] = { query: '', filter: 0 }; return paint();
      case 'batch': return batch();
      case 'details': s.server = Number(arg); s.expanded = true; return go('diagnostics');
      case 'test': return test();
      case 'expand': s.expanded = !s.expanded; return paint();
      case 'probe': s.probe = Number(arg); return show('probe');
      case 'copy': return notify(s.clear ? 'Скопировано · скрыто от буфера (60с)' : 'Скопировано');
      case 'share': s.profile = Number(arg); return show('share');
      case 'send': show(); return notify(`${profiles[s.profile]} · ${arg} · демо`);
      case 'qr': s.profile = Number(arg); return go('qr');
      case 'page': s.profile = (s.profile + Number(arg) + 3) % 3; return paint();
      case 'bright': s.bright = !s.bright; paint(); return notify(s.bright ? 'Яркость усилена' : 'Обычная яркость');
      case 'refresh':
        s.refreshing = true; paint();
        return after('refresh', 950, () => {
          s.refreshing = false;
          if (app.querySelector('.vultr')) { paint(); notify('Баланс обновлён'); }
        });
      case 'inspect': s.instance = Number(arg); s.detected = false; return go('inspector');
      case 'detect':
        s.detecting = true; paint();
        return after('detect', 1350, () => {
          s.detecting = false; s.detected = true; paint();
          notify(`Найдено служб: ${machines[s.instance].count + 1} · без изменений`);
        });
      case 'instance-test': s.server = s.instance; go('diagnostics'); return test();
      case 'destroy':
        if (s.form.confirm !== machines[s.instance].name) return;
        s.destroyed.push(s.instance);
        go('vultr'); return notify('VPS удалён · демонстрация');
      case 'load':
        s.loading = true; paint();
        return after('load', 950, () => { s.loading = false; s.step = 2; paint(); notify('Баланс и тарифы загружены'); });
      case 'step':
        s.step = Number(arg); paint();
        app.querySelector('.wizard .scroll').scrollTop = 0;
        return;
      case 'protocol':
        s.protocol = Number(arg);
        return s.sheet ? show(s.sheet) : paint();
      case 'deploy':
        cancel('deploy'); s.phase = 0; s.log = false; go('deploy');
        return notify('Установка начата · демо');
      case 'log': s.log = !s.log; return paint();
      case 'dns-auto':
      case 'dns-check':
        s.auto = act === 'dns-auto';
        show('checking');
        return after('sheet', 1300, () => { show(); install(); notify('DNS подтверждён'); });
      case 'toggle':
        s[arg] = !s[arg]; paint();
        return notify(s[arg] ? 'Включено' : 'Выключено');
      case 'save-key': s.form.api = s.form.draft; show(); paint(); return notify('Ключ сохранён · демо');
      case 'ssh-test': show(); return notify('SSH доступен · демо');
      case 'backup': show(); return notify('Копия создана · демо');
      case 'import': show(); return notify('4 сервера уже в библиотеке');
      case 'color': s.color = Number(arg); return show('color');
    }
  });
  paint();
  return {
    go,
    setTablet(value) {
      tablet = value;
      frame.classList.toggle('tablet', tablet);
      paint();
    },
    destroy() { for (const key of timers.keys()) cancel(key); frame.remove(); }
  };
}
