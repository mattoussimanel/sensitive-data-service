'use strict';

// Everything shown comes from the API and is written with textContent, never as markup.

const el = (id) => document.getElementById(id);
let chosen = [];
let lastHealth = null; // the answer of /v1/health, or 'unreachable'
let lastRun = null; // { results, files } of the last analysis, shown again when the language changes
let currentMessage = null; // { key, values, isError }

// ---- language -------------------------------------------------------------
// The choice is not stored anywhere (the page keeps nothing in the browser): ?lang=fr or ?lang=en, otherwise the
// language of the browser, French or English.

const LANGUAGES = ['fr', 'en'];

function initialLanguage() {
  const asked = new URLSearchParams(window.location.search).get('lang');
  if (LANGUAGES.includes(asked)) return asked;
  return (navigator.language || '').toLowerCase().startsWith('fr') ? 'fr' : 'en';
}

let language = initialLanguage();

/** The message of the current language, with {0}, {1}... replaced; English, then the key itself, if it is missing. */
function t(key, ...values) {
  const text = (MESSAGES[language] && MESSAGES[language][key]) || MESSAGES.en[key] || key;
  return text.replace(/\{(\d+)\}/g, (match, index) => (values[index] !== undefined ? String(values[index]) : match));
}

/** The message of a value of the API (a level, a category, a state...), or the value itself when it is unknown. */
function tv(prefix, value, fallback) {
  const key = prefix + '.' + value;
  if (MESSAGES[language] && MESSAGES[language][key]) return t(key);
  return fallback !== undefined ? fallback : String(value);
}

/** What the page says for a refusal of the service: its own words for the codes it knows, else the detail. */
const FAILURE_KEYS = { 400: null, 401: 'error.401', 413: 'error.413', 503: 'error.503' };
const DETAIL_KEYS = {
  'detector not completed': 'detail.detectorNotCompleted',
  'truncated': 'detail.truncated',
  'unsupported format': 'detail.unsupportedFormat',
  'file too large': 'error.413',
  'internal error': 'reason.INTERNAL_ERROR'
};

function failureText(status, detail) {
  if (FAILURE_KEYS[status]) return t(FAILURE_KEYS[status]);
  if (detail && DETAIL_KEYS[detail]) return t(DETAIL_KEYS[detail]);
  return detail || t('error.http', status);
}

function node(tag, text, className) {
  const element = document.createElement(tag);
  if (text !== undefined && text !== null) element.textContent = String(text);
  if (className) element.className = className;
  return element;
}

function setMessage(key, values, isError) {
  currentMessage = key ? { key, values: values || [], isError: Boolean(isError) } : null;
  renderMessage();
}

function renderMessage() {
  const message = el('message');
  message.textContent = currentMessage ? t(currentMessage.key, ...currentMessage.values) : '';
  message.className = currentMessage && currentMessage.isError ? 'message error' : 'message';
}

function selectedDetectors() {
  return Array.from(document.querySelectorAll('input[name="detector"]:checked')).map((box) => box.value);
}

/** The optional API key typed by the user, sent only when there is one. */
function authHeaders() {
  const key = el('apikey').value.trim();
  return key ? { 'X-API-Key': key } : {};
}

function formatSize(bytes) {
  if (bytes < 1024) return bytes + ' ' + t('unit.b');
  if (bytes < 1024 * 1024) return (bytes / 1024).toFixed(0) + ' ' + t('unit.kb');
  return (bytes / (1024 * 1024)).toFixed(1) + ' ' + t('unit.mb');
}

// ---- service state -------------------------------------------------------

async function loadHealth() {
  try {
    const response = await fetch('/v1/health');
    lastHealth = await response.json();
  } catch (error) {
    lastHealth = 'unreachable';
  }
  renderHealth();
}

function renderHealth() {
  const list = el('health');
  list.replaceChildren();
  if (lastHealth === null) return;
  if (lastHealth === 'unreachable') {
    list.append(node('li', t('health.unreachable')));
    return;
  }
  list.append(node('li', t('service') + ' ' + lastHealth.status, lastHealth.status === 'UP' ? 'ok' : ''));
  Object.entries(lastHealth.detectors || {}).forEach(([name, state]) => {
    list.append(node('li', name + ': ' + tv('state', state), state === 'ok' ? 'ok' : ''));
  });
}

// ---- file choice ---------------------------------------------------------

function renderChosen() {
  el('chosen').replaceChildren(...chosen.map((file, index) => {
    const item = node('li');
    item.append(node('span', file.name, 'name'), node('span', formatSize(file.size), 'size'));
    const remove = node('button', '×', 'remove');
    remove.type = 'button';
    remove.setAttribute('aria-label', t('remove', file.name));
    remove.addEventListener('click', () => {
      chosen.splice(index, 1);
      renderChosen();
    });
    item.append(remove);
    return item;
  }));
  el('analyze').disabled = chosen.length === 0;
}

function addFiles(files) {
  chosen = chosen.concat(Array.from(files));
  renderChosen();
  setMessage(null);
}

// ---- analysis ------------------------------------------------------------

async function analyze() {
  const detectors = selectedDetectors();
  if (chosen.length === 0) return;
  if (detectors.length === 0) {
    setMessage('msg.noDetector', [], true);
    return;
  }
  const analyzed = chosen.slice();
  const form = new FormData();
  analyzed.forEach((file) => form.append('files', file, file.name));
  const url = '/v1/analyze?include_locations=false&detectors=' + encodeURIComponent(detectors.join(','));
  const button = el('analyze');
  button.disabled = true;
  button.setAttribute('aria-busy', 'true');
  setMessage('msg.analyzing');
  try {
    const response = await fetch(url, { method: 'POST', body: form, headers: authHeaders() });
    const body = await response.json();
    if (!response.ok) throw new Error(failureText(response.status, body.detail));
    lastRun = { results: body.results, files: analyzed };
    renderResults();
    setMessage('msg.done');
  } catch (error) {
    setMessage('msg.failed', [error.message], true);
  } finally {
    button.removeAttribute('aria-busy');
    button.disabled = chosen.length === 0;
    loadHealth();
  }
}

function renderResults() {
  if (lastRun === null) {
    const empty = node('p', t('results.empty'), 'empty');
    empty.dataset.i18n = 'results.empty';
    el('results').replaceChildren(empty);
    return;
  }
  el('results').replaceChildren(...lastRun.results.map((result, index) => card(result, lastRun.files[index])));
}

function card(result, file) {
  const box = node('article', null, 'card' + (result.level ? ' level-' + result.level : ''));
  box.append(node('h3', result.filename));

  const verdict = node('div', null, 'verdict');
  verdict.append(node('span', result.level ? tv('level', result.level) : t('level.none'),
    'badge ' + (result.level || 'none')));
  if (result.score !== undefined) verdict.append(scoreBlock(result.score));
  box.append(verdict);

  if (result.status !== 'analyzed') {
    const reason = result.reason_code
      ? tv('reason', result.reason_code, result.reason)
      : (result.reason || t('reason.unknown'));
    box.append(node('p', t('card.notAnalyzed', tv('status', result.status), reason), 'note'));
    return box;
  }
  if (!result.level) {
    box.append(node('p', t('card.noReliableLevel'), 'note'));
  }
  if (result.truncated) {
    box.append(node('p', t('card.truncated'), 'note'));
  }
  if (result.categories && result.categories.length) {
    const chips = node('ul', null, 'chips');
    result.categories.forEach((category) => chips.append(node('li', tv('category', category), 'chip')));
    box.append(chips);
  }
  box.append(findingsTable(result.findings || []));
  box.append(detectorStates(result));
  if (file && file.name.toLowerCase().endsWith('.pdf')) box.append(redactControls(file));
  return box;
}

function scoreBlock(score) {
  const block = node('div', null, 'score');
  const text = node('p', null, 'score-text');
  text.append(node('strong', score), ' / 100');
  const meter = node('div', null, 'meter');
  meter.setAttribute('role', 'img');
  meter.setAttribute('aria-label', 'Score ' + score + ' out of 100');
  const fill = node('div', null, 'meter-fill');
  fill.style.width = Math.max(0, Math.min(100, score)) + '%';
  meter.append(fill);
  block.append(text, meter);
  return block;
}

function findingsTable(findings) {
  if (findings.length === 0) return node('p', t('card.noFinding'), 'note neutral');
  const table = node('table');
  const head = node('tr');
  [t('col.type'), t('col.category'), t('col.count'), t('col.detector')]
    .forEach((name) => head.append(node('th', name)));
  table.append(head);
  findings.forEach((finding) => {
    const row = node('tr');
    row.append(node('td', finding.type), node('td', tv('category', finding.category)),
      node('td', finding.count, 'count'),
      node('td', finding.detector));
    table.append(row);
  });
  return table;
}

function detectorStates(result) {
  const list = node('ul', null, 'states');
  Object.entries(result.detectors || {}).forEach(([name, state]) => {
    list.append(node('li', name + ': ' + tv('state', state), 'state ' + state));
  });
  if (result.timings) list.append(node('li', t('total', result.timings.total_ms), 'total'));
  return list;
}

// ---- redaction -----------------------------------------------------------

function redactControls(file) {
  const actions = node('div', null, 'actions');
  const style = node('select');
  style.setAttribute('aria-label', t('redact.styleLabel'));
  [['black', t('redact.black')], ['label', t('redact.labels')]].forEach(([value, text]) => {
    const option = node('option', text);
    option.value = value;
    style.append(option);
  });
  const button = node('button', t('redact.button'), 'secondary');
  button.type = 'button';
  const status = node('span', null, 'status');
  status.setAttribute('role', 'status');
  button.addEventListener('click', () => redact(file, style.value, button, status));
  actions.append(style, button, status);
  return actions;
}

async function redact(file, style, button, status) {
  const form = new FormData();
  form.append('file', file, file.name);
  form.append('redaction_style', style);
  const detectors = selectedDetectors().filter((name) => name !== 'llm');
  if (detectors.length > 0) form.append('detectors', detectors.join(','));
  button.disabled = true;
  button.setAttribute('aria-busy', 'true');
  status.textContent = t('redact.busy');
  try {
    const response = await fetch('/v1/redact', { method: 'POST', body: form, headers: authHeaders() });
    if (!response.ok) {
      const problem = await response.json();
      throw new Error(failureText(response.status, problem.detail));
    }
    const boundary = /boundary=([^;\s]+)/.exec(response.headers.get('Content-Type') || '');
    if (!boundary) throw new Error(t('redact.unexpected'));
    const parts = parseMultipart(new Uint8Array(await response.arrayBuffer()), boundary[1]);
    if (!parts.file) throw new Error(t('redact.noFile'));
    download(new Blob([parts.file], { type: 'application/pdf' }), 'redacted-' + file.name);
    status.textContent = t('redact.done', redactionNote(parts.result));
  } catch (error) {
    status.textContent = t('redact.refused', error.message);
  } finally {
    button.removeAttribute('aria-busy');
    button.disabled = false;
  }
}

function redactionNote(resultBytes) {
  try {
    const result = JSON.parse(new TextDecoder().decode(resultBytes));
    const unavailable = Object.entries(result.detectors || {})
      .filter(([name, state]) => name !== 'llm' && state !== 'ok' && state !== 'skipped');
    return unavailable.length
      ? t('redact.warning', unavailable.map(([name, state]) => name + ' ' + tv('state', state)).join(', '))
      : t('redact.check');
  } catch (error) {
    return '';
  }
}

function download(blob, name) {
  const link = document.createElement('a');
  link.href = URL.createObjectURL(blob);
  link.download = name;
  document.body.append(link);
  link.click();
  link.remove();
  setTimeout(() => URL.revokeObjectURL(link.href), 1000);
}

// ---- multipart/mixed answer of /v1/redact -------------------------------

function indexOf(bytes, pattern, from) {
  outer: for (let i = from; i <= bytes.length - pattern.length; i++) {
    for (let j = 0; j < pattern.length; j++) {
      if (bytes[i + j] !== pattern[j]) continue outer;
    }
    return i;
  }
  return -1;
}

function parseMultipart(bytes, boundary) {
  const encoder = new TextEncoder();
  const delimiter = encoder.encode('--' + boundary);
  const blank = encoder.encode('\r\n\r\n');
  const parts = {};
  let position = indexOf(bytes, delimiter, 0);
  while (position !== -1) {
    const start = position + delimiter.length;
    if (bytes[start] === 45 && bytes[start + 1] === 45) break; // closing delimiter
    const next = indexOf(bytes, delimiter, start);
    const headerEnd = indexOf(bytes, blank, start);
    if (next === -1 || headerEnd === -1) break;
    const headers = new TextDecoder().decode(bytes.slice(start, headerEnd));
    const name = /name="([^"]+)"/.exec(headers);
    if (name) parts[name[1]] = bytes.slice(headerEnd + blank.length, next - 2); // drop the CRLF before the delimiter
    position = next;
  }
  return parts;
}

// ---- wiring --------------------------------------------------------------

el('files').addEventListener('change', (event) => {
  addFiles(event.target.files);
  event.target.value = '';
});
el('analyze').addEventListener('click', analyze);
['dragenter', 'dragover'].forEach((name) => el('drop').addEventListener(name, (event) => {
  event.preventDefault();
  el('drop').classList.add('over');
}));
['dragleave', 'drop'].forEach((name) => el('drop').addEventListener(name, (event) => {
  event.preventDefault();
  el('drop').classList.remove('over');
}));
el('drop').addEventListener('drop', (event) => addFiles(event.dataTransfer.files));
document.querySelectorAll('.lang-button').forEach((languageButton) => languageButton.addEventListener('click', () => {
  language = languageButton.dataset.lang;
  applyLanguage();
}));

/** Writes every text of the page in the current language: the fixed ones, then those built from the answers. */
function applyLanguage() {
  document.documentElement.lang = language;
  document.title = t('title');
  document.querySelectorAll('[data-i18n]').forEach((element) => {
    element.textContent = t(element.dataset.i18n);
  });
  document.querySelectorAll('[data-i18n-label]').forEach((element) => {
    element.setAttribute('aria-label', t(element.dataset.i18nLabel));
  });
  document.querySelectorAll('.lang-button').forEach((languageButton) => {
    const active = languageButton.dataset.lang === language;
    languageButton.setAttribute('aria-pressed', String(active));
    languageButton.classList.toggle('active', active);
  });
  renderChosen();
  renderMessage();
  renderHealth();
  renderResults();
}

applyLanguage();
loadHealth();
