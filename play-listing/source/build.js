// Renders the Google Play listing graphics: icon, feature graphic and screenshots.
// The screens are HTML copies of the app's Compose screens (ui/*.kt), filled with the
// made-up demo family from data/Demo.kt. Run: npm install && node build.js
const fs = require('fs');
const path = require('path');
const { chromium } = require('playwright');

const cfg = JSON.parse(fs.readFileSync(path.join(__dirname, 'config.json'), 'utf8'));
const OUT = path.join(__dirname, 'out');
const nm = (...p) => path.join(__dirname, 'node_modules', ...p);

// ---------- assets ----------
const font = (w) =>
  `@font-face{font-family:Roboto;font-weight:${w};src:url(data:font/woff2;base64,${fs
    .readFileSync(nm('@fontsource/roboto/files', `roboto-latin-${w}-normal.woff2`))
    .toString('base64')}) format('woff2');}`;
const FONTS = [400, 500, 600, 700].map(font).join('\n');

const icon = (name, size = 24, color = 'currentColor') => {
  const svg = fs.readFileSync(nm('@material-design-icons/svg/filled', `${name}.svg`), 'utf8');
  const inner = svg.replace(/^[\s\S]*?<svg[^>]*>/, '').replace(/<\/svg>\s*$/, '');
  return `<svg class="ic" width="${size}" height="${size}" viewBox="0 0 24 24" fill="${color}">${inner}</svg>`;
};

// The launcher icon, from res/drawable/ic_launcher.xml.
const SHIELD = 'M54,24 L80,34 V54 C80,70 69,81 54,86 C39,81 28,70 28,54 V34 Z';
const launcher = (size, radius = 0) =>
  `<svg width="${size}" height="${size}" viewBox="0 0 108 108" style="border-radius:${radius}px;display:block">
     <path fill="#1565C0" d="M0,0h108v108h-108z"/><path fill="#FFFFFF" d="${SHIELD}"/></svg>`;

// ---------- theme (ui/Theme.kt, light) ----------
const CSS = `
${FONTS}
*{box-sizing:border-box;margin:0;padding:0}
html,body{font-family:Roboto,sans-serif;-webkit-font-smoothing:antialiased}
:root{--primary:#2F55F4;--primaryC:#E4E9FF;--onPrimaryC:#1B2A6B;--header:#1B2A6B;
--good:#D9F5EA;--onGood:#0B4A34;--att:#FFE8CC;--onAtt:#7A3A00;--error:#B3261E;
--bg:#F5F6FA;--on:#111827;--sv:#E3E6F0;--osv:#5D6680;--card:#FFFFFF;--outline:#8A93AD;--ov:#E1E4EE}
.ic{flex:none;display:block}
.screen{background:var(--bg);color:var(--on);display:flex;flex-direction:column;overflow:hidden;position:relative}
.sb{height:32px;display:flex;align-items:center;justify-content:space-between;padding:6px 20px 0 22px;font-size:14px;font-weight:500;letter-spacing:.1px}
.sb .r{display:flex;gap:5px;align-items:center}
.header{background:var(--header);color:#fff}
.hrow{display:flex;align-items:center;padding:12px 16px 16px 20px}
.hrow.back{padding-left:4px}
.ib{width:48px;height:48px;display:flex;align-items:center;justify-content:center;flex:none}
.hs{font-size:24px;line-height:32px;font-weight:600}
.tl{font-size:22px;line-height:28px;font-weight:600}
.tm{font-size:16px;line-height:24px;font-weight:600;letter-spacing:.15px}
.ts{font-size:14px;line-height:20px;font-weight:500;letter-spacing:.1px}
.bl{font-size:16px;line-height:24px;letter-spacing:.5px}
.bm{font-size:14px;line-height:20px;letter-spacing:.25px}
.bs{font-size:12px;line-height:16px;letter-spacing:.4px}
.ll{font-size:14px;line-height:20px;font-weight:500;letter-spacing:.1px}
.lm{font-size:12px;line-height:16px;font-weight:500;letter-spacing:.5px}
.ls{font-size:11px;line-height:16px;font-weight:500;letter-spacing:.5px}
.muted{color:var(--osv)}
.grow{flex:1;min-width:0}
.row{display:flex;align-items:center}
.col{display:flex;flex-direction:column}
.body{flex:1;overflow:hidden;display:flex;justify-content:center}
.pane{display:flex;flex-direction:column;gap:10px;padding:12px 0 24px}
.one{width:100%;max-width:600px;padding:0 16px}
.two{width:100%;max-width:1100px;padding:0 24px;display:flex;gap:24px}
.two>.pane{flex:1;min-width:0}
.pane>*{flex:none}
.card{background:var(--card);border:1px solid var(--ov);border-radius:12px;overflow:hidden}
.card.att{background:var(--att)}
.sh{padding:8px 0 0 4px;display:flex;align-items:center;min-height:24px;font-size:12px;line-height:16px;font-weight:500;letter-spacing:1px;color:var(--osv);text-transform:uppercase}
.sh .tb{text-transform:none;margin:-8px 0}
.bubble{border-radius:10px;display:flex;align-items:center;justify-content:center;flex:none}
.accent{background:var(--primaryC);color:var(--onPrimaryC)}
.goodt{background:var(--good);color:var(--onGood)}
.attt{background:var(--att);color:var(--onAtt)}
.neutral{background:var(--sv);color:var(--osv)}
.chip{border-radius:99px;padding:4px 10px;font-size:12px;line-height:16px;font-weight:500;letter-spacing:.5px;flex:none}
.btn{height:40px;border-radius:10px;display:flex;align-items:center;justify-content:center;gap:8px;font-size:14px;font-weight:500;letter-spacing:.1px;padding:0 24px}
.btn.filled{background:var(--primary);color:#fff}
.btn.outlined{border:1px solid var(--outline);color:var(--primary)}
.btn.tonal{background:var(--primaryC);color:var(--onPrimaryC)}
.btn.wide{width:100%}
.tb{color:var(--primary);font-size:14px;font-weight:500;letter-spacing:.1px;padding:10px 12px;flex:none;line-height:20px}
.bar{height:6px;border-radius:99px;background:var(--sv);overflow:hidden;width:100%}
.bar>i{display:block;height:100%;background:var(--primary)}
.bar.full>i{background:var(--error)}
.div{height:1px;background:var(--ov)}
.nav{background:var(--card);border-top:1px solid var(--ov);height:81px;display:flex}
.nav>div{flex:1;display:flex;flex-direction:column;align-items:center;justify-content:center;gap:4px;color:var(--osv)}
.nav .pill{width:64px;height:32px;border-radius:16px;display:flex;align-items:center;justify-content:center}
.nav .sel{color:var(--on)}
.nav .sel .pill{background:var(--primaryC);color:var(--onPrimaryC)}
.gest{height:24px;background:var(--card);display:flex;align-items:center;justify-content:center}
.gest i{width:108px;height:4px;border-radius:2px;background:#111827;opacity:.75}
.switch{width:52px;height:32px;border-radius:16px;background:var(--primary);position:relative;flex:none}
.switch i{position:absolute;right:4px;top:4px;width:24px;height:24px;border-radius:12px;background:#fff}
.field{height:56px;border:1px solid var(--outline);border-radius:10px;display:flex;align-items:center;gap:16px;padding:0 12px;color:var(--osv)}
`;

// ---------- demo data (data/Demo.kt) ----------
const fmt = (min) => {
  min = Math.floor(min);
  if (min < 1) return 'Less than a minute';
  if (min < 60) return `${min} min`;
  if (min % 60 === 0) return `${min / 60} h`;
  return `${Math.floor(min / 60)} h ${min % 60} min`;
};
const mia = {
  name: 'Mia',
  apps: [
    { label: 'YouTube', min: 58, limit: 60, group: null },
    { label: 'TikTok', min: 45, limit: 45, group: null },
    { label: 'Roblox', min: 32, group: null },
    { label: 'WhatsApp', min: 12, group: 'always' },
    { label: 'Chrome', min: 8, group: 'learning' },
    { label: 'Instagram', min: 0, blocked: true, group: null },
    { label: 'Duolingo', min: 0, group: 'learning' },
  ],
  dailyLimit: 180,
  groups: [{ id: 'learning', name: 'Learning', limit: 240 }],
  zones: [
    { name: 'Home', r: 150 },
    { name: 'School', r: 200 },
    { name: 'Park', r: 300, here: true },
  ],
  alerts: [
    ['Arrived at Park.', '25 minutes ago'],
    ['Left School.', '40 minutes ago'],
    ['Protected settings were opened with the parent PIN.', '3 hours ago'],
    ['A protected settings screen was opened and closed again.', 'Yesterday'],
  ],
};
const total = mia.apps.reduce((s, a) => s + a.min, 0);
const groupUsed = (g) => mia.apps.filter((a) => a.group === g).reduce((s, a) => s + a.min, 0);
// Demo.history(): each earlier day between 40% and 150% of today's time per app.
const TODAY = new Date(Date.UTC(2026, 11, 3));
const week = [6, 5, 4, 3, 2, 1, 0].map((back) => {
  const d = new Date(TODAY.getTime() - back * 86400000);
  const min = back === 0 ? total
    : mia.apps.reduce((s, a, i) => s + Math.floor((a.min * (40 + ((back * 37 + i * 53) % 111))) / 100), 0);
  return { d, min };
});
const WD = ['Sun', 'Mon', 'Tue', 'Wed', 'Thu', 'Fri', 'Sat'];
const MON = ['Jan', 'Feb', 'Mar', 'Apr', 'May', 'Jun', 'Jul', 'Aug', 'Sep', 'Oct', 'Nov', 'Dec'];
const shortDate = (d) => `${d.getUTCDate()} ${MON[d.getUTCMonth()]}`;

// ---------- components (ui/Components.kt) ----------
const statusBar = (dark) => {
  const c = dark ? '#111827' : '#fff';
  return `<div class="sb" style="color:${c}"><span>9:41</span><span class="r">
  <svg width="17" height="13" viewBox="0 0 17 13"><path fill="${c}" d="M8.5 13 0 3.2C2.3 1.2 5.3 0 8.5 0s6.2 1.2 8.5 3.2z"/></svg>
  <svg width="14" height="13" viewBox="0 0 14 13"><path fill="${c}" d="M14 0v13H0z"/></svg>
  <svg width="10" height="15" viewBox="0 0 10 15"><path fill="${c}" d="M3 0h4v1.5h1.5A1.5 1.5 0 0 1 10 3v10.5A1.5 1.5 0 0 1 8.500 15h-7A1.5 1.5 0 0 1 0 13.500V3a1.5 1.5 0 0 1 1.500-1.500H3z"/></svg>
  </span></div>`;
};
const header = (title, subtitle, { back, trailing = '' } = {}) => `<div class="header">${statusBar(false)}
  <div class="hrow ${back ? 'back' : ''}">${back ? `<div class="ib">${icon('arrow_back')}</div>` : ''}
  <div class="grow"><div class="${back ? 'tl' : 'hs'}">${title}</div>${subtitle ? `<div class="bm" style="opacity:.78">${subtitle}</div>` : ''}</div>${trailing}</div></div>`;
const bubble = (name, tone = 'accent', size = 36) =>
  `<div class="bubble ${tone}" style="width:${size}px;height:${size}px">${icon(name, size * 0.55)}</div>`;
const avatar = (name, tone = 'accent', size = 44) =>
  `<div class="bubble ${tone} ${size >= 44 ? 'tm' : 'll'}" style="width:${size}px;height:${size}px">${name[0].toUpperCase()}</div>`;
const chip = (text, tone) => `<span class="chip ${tone}">${text}</span>`;
const chev = () => icon('keyboard_arrow_right', 24, 'var(--osv)');
const bar = (f, style = '') => `<div class="bar ${f >= 1 ? 'full' : ''}" style="${style}"><i style="width:${Math.min(1, f) * 100}%"></i></div>`;
const sh = (text, trailing = '') => `<div class="sh"><span class="grow">${text}</span>${trailing}</div>`;
const tb = (t) => `<span class="tb">${t}</span>`;
const cardHeader = (ic, title, trailing = '', tone = 'accent') =>
  `<div class="row" style="gap:12px">${bubble(ic, tone)}<div class="tm grow">${title}</div>${trailing}</div>`;
const alertRow = ([text, when], who) =>
  `<div><div class="bm">${text}</div><div class="bs muted">${who ? who + ' · ' : ''}${when}</div></div>`;
const tabs = (sel) => `<div class="nav">${[['home', 'Overview'], ['menu', 'Apps'], ['location_on', 'Location'], ['settings', 'Device']]
  .map(([ic, l]) => `<div class="${l === sel ? 'sel' : ''}"><div class="pill">${icon(ic)}</div><div class="lm" style="${l === sel ? 'font-weight:700' : ''}">${l}</div></div>`).join('')}</div>`;
const gest = `<div class="gest"><i></i></div>`;

// AdaptivePanes: one column on phones, two from 720dp.
const panes = (wide, first, second) => wide
  ? `<div class="body"><div class="two"><div class="pane">${first}</div><div class="pane">${second}</div></div></div>`
  : `<div class="body"><div class="pane one">${first}${second}</div></div>`;

// ---------- screens ----------
function home(wide) {
  const childCard = (name, line, chipHtml, tone) => `<div class="card"><div class="row" style="padding:14px;gap:12px">
    ${avatar(name, tone)}<div class="grow"><div class="tm">${name}</div><div class="bs muted">${line}</div></div>${chipHtml}${chev()}</div></div>`;
  const alerts = [
    [mia.alerts[0], 'Mia'], [mia.alerts[1], 'Mia'],
    [['Mobile data was cut off away from Wi-Fi. Apps were locked.', '47 minutes ago'], 'Leo'],
    [mia.alerts[2], 'Mia'],
  ];
  const first = sh('Children')
    + childCard('Mia', `${fmt(total)} today · At Park`, chip('OK', 'goodt'))
    + childCard('Leo', 'Mobile data is off', chip('Check', 'attt'), 'attt')
    + `<div class="btn filled wide">${icon('add', 18)}Add child's phone</div>`;
  const second = sh('Recent alerts', tb('Show more'))
    + `<div class="card">${alerts.map(([a, who], i) => `${i ? '<div class="div"></div>' : ''}<div style="padding:10px 14px">${alertRow(a, who)}</div>`).join('')}</div>`;
  return header(cfg.familyName, '2 children, 2 parents', { trailing: `<div class="ib">${icon('settings')}</div>` })
    + panes(wide, first, second) + gest.replace('var(--card)', 'var(--bg)').replace('class="gest"', 'class="gest" style="background:var(--bg)"');
}

const childHeader = () => header(mia.name, 'Last report 2 minutes ago', { back: true });

function groupTime(name, used, limit) {
  return `<div class="col" style="gap:6px"><div class="row"><div class="bl grow">${name}</div><div class="bs muted">${fmt(used)} of ${fmt(limit)}</div></div>${bar(used / limit)}</div>`;
}
function historyCard() {
  const scale = Math.max(60, ...week.map((w) => w.min));
  const bars = week.map((w, i) => {
    const sel = i === 6;
    const st = sel ? 'color:var(--on);font-weight:700' : 'color:var(--osv)';
    return `<div class="col" style="flex:1;height:100%;padding:4px 0;gap:4px;align-items:center">
      <div style="flex:1;width:100%;display:flex;align-items:flex-end;justify-content:center">
        <div style="width:60%;height:${Math.max(3, (w.min / scale) * 100)}%;border-radius:6px 6px 2px 2px;background:var(--primary);opacity:${sel ? 1 : 0.35}"></div></div>
      <div class="ls" style="${st}">${WD[w.d.getUTCDay()]}</div><div class="ls" style="${st}">${w.d.getUTCDate()}</div></div>`;
  }).join('');
  const used = mia.apps.filter((a) => a.min >= 1);
  return `<div class="card"><div class="col" style="padding:16px;gap:12px">
    ${cardHeader('date_range', 'History', `<div class="ib" style="opacity:1">${icon('keyboard_arrow_left')}</div><div class="ib" style="opacity:.38">${icon('keyboard_arrow_right')}</div>`)}
    <div class="bm muted">${shortDate(week[0].d)} to ${shortDate(week[6].d)}</div>
    <div class="row" style="height:132px;gap:4px;align-items:stretch">${bars}</div>
    <div class="div" style="background:#CAC4D0"></div>
    <div class="col" style="gap:8px"><div class="row"><div class="ts grow">Today</div><div class="ts">${fmt(total)}</div></div>
    ${used.map((a) => `<div class="row"><div class="bm grow">${a.label}</div><div class="bm muted">${fmt(a.min)}</div></div>`).join('')}</div>
  </div></div>`;
}
function overview(wide) {
  const first = `<div class="card"><div class="row" style="padding:16px;gap:12px">${bubble('check_circle', 'goodt')}<div class="tm grow">Rules and protection are working</div></div></div>
    <div class="card"><div class="col" style="padding:16px;gap:12px">
      ${cardHeader('date_range', 'Today', tb('Apps and limits'))}
      <div><div class="hs">${fmt(total)}</div><div class="bm muted">in all apps together</div></div>
      ${groupTime('Default group', groupUsed(null), mia.dailyLimit)}
      ${mia.groups.map((g) => groupTime(g.name, groupUsed(g.id), g.limit)).join('')}
    </div></div>` + historyCard();
  const second = `<div class="card"><div class="row" style="padding:16px;gap:12px">${bubble('location_on')}
      <div class="grow"><div class="tm">At Park</div><div class="bs muted">Updated 4 minutes ago</div></div>${chev()}</div></div>
    <div class="card"><div class="col" style="padding:16px;gap:10px">${cardHeader('notifications', 'Latest alerts', tb('See all'))}
      ${mia.alerts.slice(0, 3).map((a) => alertRow(a)).join('')}</div></div>`;
  return childHeader() + panes(wide, first, second) + tabs('Overview') + gest;
}

function groupSection(group, name, limit, always) {
  const members = mia.apps.filter((a) => a.group === group);
  const used = members.reduce((s, a) => s + a.min, 0);
  const count = members.length === 1 ? '1 app' : `${members.length} apps`;
  const time = limit ? `${fmt(used)} of ${fmt(limit)} today` : always ? 'never counted or locked by a shared limit' : `${fmt(used)} today, no limit`;
  const head = `<div class="row" style="padding:8px 0 0 4px;gap:4px"><div class="col grow" style="gap:4px"><div class="tm">${name}</div>
    <div class="bs muted">${count} · ${time}</div>${limit ? bar(used / limit, 'margin-top:2px') : ''}</div>${tb('Apps')}${always ? '' : tb('Edit')}</div>`;
  const rows = members.map((a) => {
    const line = [a.min > 0 ? `${fmt(a.min)} today` : 'Not used today', a.limit && !a.blocked ? `own limit ${fmt(a.limit)}` : null].filter(Boolean).join(' · ');
    return `<div class="card"><div class="row" style="padding:8px 10px 8px 14px;gap:12px">${avatar(a.label, a.blocked ? 'attt' : 'accent', 36)}
      <div class="col grow" style="gap:2px"><div class="tm">${a.label}</div><div class="bs muted">${line}</div>${a.limit && !a.blocked ? bar(a.min / a.limit, 'margin-top:4px') : ''}</div>
      ${a.blocked ? chip('Blocked', 'attt') : ''}${chev()}</div></div>`;
  }).join('');
  return head + rows;
}
function apps(wide) {
  const first = `<div class="field">${icon('search')}<span class="bl">Search apps</span></div>` + groupSection(null, 'Default group', mia.dailyLimit);
  const second = mia.groups.map((g) => groupSection(g.id, g.name, g.limit)).join('')
    + groupSection('always', 'Always allowed', null, true)
    + `<div class="btn outlined wide">${icon('add', 18)}Add group</div>`;
  return childHeader() + panes(wide, first, second) + tabs('Apps') + gest;
}

// A drawn map in the style of a street map: the real screen shows OpenStreetMap tiles.
function map() {
  return `<svg viewBox="0 0 380 260" preserveAspectRatio="xMidYMid slice" style="width:100%;height:260px;border-radius:10px;display:block">
    <rect width="380" height="260" fill="#F2EFE9"/>
    <path d="M40 18 L330 6 L372 228 L96 252 L22 150 Z" fill="#CDEBB0"/>
    <path d="M150 150 C190 120 250 128 286 150 C300 176 250 196 200 190 C168 186 140 172 150 150 Z" fill="#AAD3DF"/>
    <g fill="none" stroke="#fff" stroke-width="3" stroke-linecap="round"><path d="M40 18 L372 228"/><path d="M22 150 L330 6"/><path d="M96 252 C150 190 180 90 190 12"/><path d="M60 80 C140 100 260 80 350 110"/></g>
    <g fill="none" stroke="#fff" stroke-width="9"><path d="M-10 6 L48 10 L16 152 L92 262"/><path d="M36 -4 L336 -6"/><path d="M336 -10 L384 236"/><path d="M90 262 L390 234"/></g>
    <g fill="none" stroke="#F7FABF" stroke-width="6"><path d="M-10 6 L48 10 L16 152 L92 262"/><path d="M90 262 L390 234"/></g>
    <g fill="#D9D0C9"><rect x="-4" y="30" width="26" height="40" rx="2"/><rect x="-6" y="84" width="18" height="50" rx="2"/><rect x="2" y="186" width="44" height="30" rx="2" transform="rotate(34 24 200)"/><rect x="352" y="20" width="34" height="46" rx="2"/><rect x="364" y="96" width="24" height="60" rx="2"/><rect x="200" y="-22" width="60" height="12" rx="2"/></g>
    <g fill="#9BD08A"><circle cx="90" cy="60" r="7"/><circle cx="120" cy="200" r="8"/><circle cx="300" cy="60" r="7"/><circle cx="320" cy="200" r="8"/><circle cx="250" cy="40" r="6"/><circle cx="70" cy="130" r="6"/></g>
    <circle cx="190" cy="130" r="77" fill="#2F55F4" fill-opacity=".2" stroke="#2F55F4" stroke-width="2"/>
    <path transform="translate(174 98) scale(1.333)" fill="#D93025" d="M12 2C8.13 2 5 5.13 5 9c0 5.250 7 13 7 13s7-7.750 7-13c0-3.870-3.130-7-7-7z"/><circle cx="190" cy="110" r="4" fill="#fff"/>
  </svg>`;
}
function location(wide) {
  const first = `<div class="card"><div class="col" style="padding:16px;gap:12px">${cardHeader('location_on', 'Location')}${map()}
    <div class="bs muted">Updated 4 minutes ago, accurate to about 12 m, battery 76%</div>
    <div class="row" style="gap:8px"><div class="btn tonal">${icon('refresh', 18)}Refresh</div><div class="btn outlined">Open in Maps</div></div></div></div>`;
  const second = sh('Zones', tb('All on the map'))
    + mia.zones.map((z) => `<div class="card"><div class="row" style="padding:14px;gap:12px">${bubble('place')}
      <div class="grow"><div class="tm">${z.name}</div><div class="bs muted">${z.r} m around the centre</div></div>${z.here ? chip('Here now', 'goodt') : ''}${chev()}</div></div>`).join('')
    + `<div class="btn outlined wide">${icon('add', 18)}Add zone</div>`;
  return childHeader() + panes(wide, first, second) + tabs('Location') + gest;
}

function device(wide) {
  const checks = ['Usage access', 'Accessibility', 'Location, all the time', 'Location switched on', 'Uninstall protection', 'Mobile data'];
  const first = `<div class="card"><div class="col" style="padding:16px;gap:10px">${cardHeader('lock', 'Protection')}
      <div class="row" style="gap:12px"><div class="grow"><div class="bl">Keep mobile data on</div><div class="bs muted">Locks apps while mobile data is switched off or flight mode is on. Never on Wi-Fi. Phone calls still work.</div></div><div class="switch"><i></i></div></div>
      <div class="div"></div>
      <div class="row"><div class="bl grow">Parent PIN</div>${chip('Set', 'goodt')}</div>
      <div class="bs muted">Set. It is asked for on the child's phone before the screens that can uninstall or switch off ${cfg.appName}.</div>
      <div class="row" style="gap:8px"><div class="btn outlined">Change PIN</div>${tb('Remove PIN')}</div></div></div>
    <div class="card"><div class="col" style="padding:16px;gap:10px">${cardHeader('lock', "On the child's phone")}
      ${checks.map((c) => `<div class="row"><div class="bl grow">${c}</div>${chip('On', 'goodt')}</div>`).join('')}
      <div class="bs muted">These are switched on from the child's phone, by opening ${cfg.appName} there.</div></div></div>`;
  const second = `<div class="card"><div class="col" style="padding:16px;gap:10px">${cardHeader('notifications', 'Alert history')}${mia.alerts.map((a) => alertRow(a)).join('')}</div></div>`;
  return childHeader() + panes(wide, first, second) + tabs('Device') + gest;
}

// ui/BlockedScreen.kt, with BlockMessage for an app that used up its own limit.
function blocked() {
  return `<div style="background:var(--bg)">${statusBar(true)}</div>
  <div class="col" style="flex:1;align-items:center;justify-content:center"><div class="col" style="max-width:480px;width:100%;padding:32px;gap:16px;align-items:center;text-align:center">
    ${bubble('lock', 'attt', 72)}<div class="hs">Time is up for TikTok</div>
    <div class="bl muted">Today's 45 min for TikTok has been used up. It can be used again tomorrow.</div>
    <div class="btn filled wide">OK</div></div></div>${gest.replace('class="gest"', 'class="gest" style="background:var(--bg)"')}`;
}

// ---------- pages ----------
const page = (w, h, inner, extra = '') => `<!doctype html><html><head><meta charset="utf-8"><style>${CSS}
html,body{width:${w}px;height:${h}px;overflow:hidden}${extra}</style></head><body>${inner}</body></html>`;

// A screen alone, as a device would show it. dpW is the screen's width in dp.
const plain = (w, h, dpW, screen) => {
  const z = w / dpW;
  return page(w, h, `<div class="screen" style="zoom:${z};width:${dpW}px;height:${h / z}px">${screen}</div>`);
};
// A caption above the screen. The caption band is 15% of the image; Play allows up to 20%.
const captioned = (caption, screen) => {
  const W = 1080, H = 1920, band = 288, sw = 968, z = sw / 412;
  return page(W, H, `<div style="height:${band}px;display:flex;align-items:center;justify-content:center;text-align:center;text-wrap:balance;padding:24px 70px 0;color:#fff;font-size:58px;line-height:70px;font-weight:600;letter-spacing:-.3px">${caption}</div>
  <div style="margin:0 auto;width:${sw}px;height:${H - band}px;border-radius:44px 44px 0 0;overflow:hidden;box-shadow:0 0 0 6px rgba(255,255,255,.14),0 20px 60px rgba(0,0,0,.35)">
  <div class="screen" style="zoom:${z};width:412px;height:${(H - band) / z}px">${screen}</div></div>`,
  `body{background:linear-gradient(160deg,#16225A 0%,#1B2A6B 45%,#2742B8 100%)}`);
};

const featureGraphic = () => page(1024, 500, `
  <svg width="1024" height="500" style="position:absolute;inset:0">
    <defs><linearGradient id="g" x1="0" y1="0" x2="1" y2="1"><stop offset="0" stop-color="#16225A"/><stop offset=".55" stop-color="#1B2A6B"/><stop offset="1" stop-color="#2F55F4"/></linearGradient></defs>
    <rect width="1024" height="500" fill="url(#g)"/>
    <g fill="none" stroke="#fff" stroke-linecap="round">
      <circle cx="930" cy="90" r="120" stroke-opacity=".07" stroke-width="26"/>
      <path d="M930 -30 A120 120 0 0 1 1034 150" stroke="#7F9BFF" stroke-opacity=".5" stroke-width="26"/>
      <circle cx="70" cy="440" r="150" stroke-opacity=".06" stroke-width="30"/>
      <path d="M70 290 A150 150 0 0 1 200 365" stroke="#7F9BFF" stroke-opacity=".4" stroke-width="30"/>
    </g>
    <g fill="#fff"><rect x="820" y="400" width="150" height="12" rx="6" fill-opacity=".1"/><rect x="820" y="400" width="96" height="12" rx="6" fill="#7F9BFF" fill-opacity=".6"/>
      <rect x="820" y="430" width="150" height="12" rx="6" fill-opacity=".1"/><rect x="820" y="430" width="52" height="12" rx="6" fill="#7F9BFF" fill-opacity=".6"/></g>
  </svg>
  <div style="position:absolute;inset:0;display:flex;align-items:center;justify-content:center;gap:44px;color:#fff">
    <div style="box-shadow:0 14px 40px rgba(0,0,0,.35);border-radius:40px">${launcher(176, 40)}</div>
    <div><div style="font-size:66px;line-height:74px;font-weight:700;letter-spacing:-.5px">${cfg.appName}</div>
    <div style="font-size:29px;line-height:38px;margin-top:12px;opacity:.86;max-width:520px">${cfg.tagline}</div></div>
  </div>`);

const phoneShots = [
  ['home', cfg.captions.home, home],
  ['overview', cfg.captions.overview, overview],
  ['apps', cfg.captions.apps, apps],
  ['location', cfg.captions.location, location],
  ['time-is-up', cfg.captions.blocked, blocked],
  ['device', cfg.captions.device, device],
];
const tabletShots = [['home', home], ['overview', overview], ['apps', apps], ['location', location], ['device', device]];

(async () => {
  const browser = await chromium.launch();
  const shoot = async (file, w, h, html, opts = {}) => {
    const ctx = await browser.newContext({ viewport: { width: w, height: h }, deviceScaleFactor: 1 });
    const p = await ctx.newPage();
    await p.setContent(html);
    await p.evaluate(() => document.fonts.ready);
    fs.mkdirSync(path.dirname(path.join(OUT, file)), { recursive: true });
    await p.screenshot({ path: path.join(OUT, file), ...opts });
    await ctx.close();
  };
  await shoot('icon-512.png', 512, 512, page(512, 512, launcher(512)));
  await shoot('feature-graphic-1024x500.png', 1024, 500, featureGraphic());
  let n = 0;
  for (const [name, caption, fn] of phoneShots) {
    n += 1;
    await shoot(`phone-screenshots/${n}-${name}.png`, 1080, 1920, captioned(caption, fn(false)));
    await shoot(`phone-screenshots-no-caption/${n}-${name}.png`, 1080, 1920, plain(1080, 1920, 412, fn(false)));
  }
  n = 0;
  for (const [name, fn] of tabletShots) {
    n += 1;
    await shoot(`tablet-screenshots/${n}-${name}.png`, 1920, 1080, plain(1920, 1080, 1280, fn(true)));
  }
  await browser.close();
})();
