import { pages, pageIds, reviewHTML } from './council.js';
import { icon, mountDevice, pairs } from './screens.js';

const tabs = document.querySelector('#pages');
const modes = document.querySelector('#modes');
const stage = document.querySelector('#stage');
const devices = document.querySelector('#devices');
const review = document.querySelector('#review');
const prev = document.querySelector('#prev');
const next = document.querySelector('#next');
const titles = ['Pixel 6', 'Поток (2 рядом)', 'Планшет'];
let active = 'servers';
let mode = 0;
let primary, secondary;
let decisions = {};
const storageKey = 'vpn-studio:decisions:v1';
try {
  decisions = { ...JSON.parse(localStorage.getItem(storageKey)) };
} catch { /* Хранилище недоступно: используем память вкладки. */ }

tabs.innerHTML = pageIds.map(id => `<button data-id="${id}">${pages[id].tab}</button>`).join('');
modes.innerHTML = titles.map((title, i) => `<button data-mode="${i}" aria-label="${title}" title="${title}">
  ${icon(['phone', 'pair', 'tablet'][i], 17)}<span>${title}</span></button>`).join('');
prev.innerHTML = icon('back', 16);
next.innerHTML = icon('next', 16);
function scrollState() {
  prev.disabled = tabs.scrollLeft < 1;
  next.disabled = tabs.scrollWidth - tabs.clientWidth - tabs.scrollLeft < 1;
}
function centerTab() {
  const tab = tabs.querySelector('[aria-current]');
  tabs.scrollLeft = tab.offsetLeft - (tabs.clientWidth - tab.offsetWidth) / 2;
  scrollState();
}
tabs.addEventListener('scroll', scrollState);
prev.onclick = () => tabs.scrollBy({ left: -tabs.clientWidth * .72 });
next.onclick = () => tabs.scrollBy({ left: tabs.clientWidth * .72 });
tabs.onwheel = e => {
  if (Math.abs(e.deltaY) > Math.abs(e.deltaX)) {
    e.preventDefault();
    tabs.scrollLeft += e.deltaY;
  }
};

function showChoices() {
  for (const button of review.querySelectorAll('[data-decision]')) {
    button.setAttribute('aria-pressed', decisions[button.dataset.decision] === button.textContent);
  }
}
review.onclick = e => {
  const button = e.target.closest('[data-decision]');
  if (!button) return;
  decisions[button.dataset.decision] = button.textContent;
  showChoices();
  try { localStorage.setItem(storageKey, JSON.stringify(decisions)); } catch { /* Режим без записи */ }
};

function updatePage(id) {
  active = id;
  for (const button of tabs.children) {
    if (button.dataset.id === id) button.setAttribute('aria-current', 'page');
    else button.removeAttribute('aria-current');
  }
  centerTab();
  review.innerHTML = reviewHTML(id, icon);
  review.scrollTop = 0;
  showChoices();
  secondary?.go(pairs[id]);
}
function fit() {
  const width = devices.offsetWidth;
  const height = devices.offsetHeight;
  const scale = Math.min((stage.clientWidth - 40) / width, (stage.clientHeight - 36) / height);
  devices.style.setProperty('--scale', Math.max(.01, scale));
  stage.classList.toggle('tight', (stage.clientWidth - width * scale) / 2 < 134);
}
function setMode(value) {
  mode = value;
  for (const button of modes.children) button.setAttribute('aria-pressed', Number(button.dataset.mode) === mode);
  secondary?.destroy();
  secondary = null;
  if (primary) primary.setTablet(mode === 2);
  else primary = mountDevice(devices, active, mode === 2, updatePage);
  if (mode === 1) secondary = mountDevice(devices, pairs[active], false);
  stage.querySelector('.dimensions').textContent = mode === 2 ? '840 × 600 dp' : '412 × 915 dp';
  fit();
}
tabs.onclick = e => {
  const button = e.target.closest('[data-id]');
  if (button) primary.go(button.dataset.id);
};
modes.onclick = e => {
  const button = e.target.closest('[data-mode]');
  if (button && mode !== Number(button.dataset.mode)) setMode(Number(button.dataset.mode));
};
document.addEventListener('keydown', e => {
  if (e.defaultPrevented || e.ctrlKey || e.metaKey || e.altKey || e.target.closest('input, select, textarea, [contenteditable], [role="dialog"]')) return;
  if (e.key !== 'ArrowRight' && e.key !== 'ArrowLeft') return;
  e.preventDefault();
  const index = pageIds.indexOf(active) + (e.key === 'ArrowRight' ? 1 : -1);
  primary.go(pageIds[(index + pageIds.length) % pageIds.length]);
  if (tabs.contains(document.activeElement)) tabs.querySelector('[aria-current]').focus({ preventScroll: true });
});

updatePage(active);
setMode(mode);
const observer = new ResizeObserver(() => { fit(); centerTab(); });
observer.observe(stage);
observer.observe(tabs);
document.fonts.ready.then(centerTab);
