'use strict';

// Everything shown comes from the API and is written with textContent, never as markup.

const el = (id) => document.getElementById(id);
let chosen = [];

function node(tag, text, className) {
  const element = document.createElement(tag);
  if (text !== undefined && text !== null) element.textContent = String(text);
  if (className) element.className = className;
  return element;
}

function setMessage(text, isError) {
  const message = el('message');
  message.textContent = text || '';
  message.className = isError ? 'message error' : 'message';
}

function selectedDetectors() {
  return Array.from(document.querySelectorAll('input[name="detector"]:checked')).map((box) => box.value);
}

// ---- service state -------------------------------------------------------

async function loadHealth() {
  const list = el('health');
  list.replaceChildren();
  try {
    const response = await fetch('/v1/health');
    const health = await response.json();
    const status = node('li', 'service ' + health.status, health.status === 'UP' ? 'ok' : '');
    list.append(status);
    Object.entries(health.detectors || {}).forEach(([name, state]) => {
      list.append(node('li', name + ': ' + state, state === 'ok' ? 'ok' : ''));
    });
  } catch (error) {
    list.append(node('li', 'service unreachable'));
  }
}

// ---- file choice ---------------------------------------------------------

function setFiles(files) {
  chosen = Array.from(files);
  const list = el('chosen');
  list.replaceChildren(...chosen.map((file) => node('li', file.name)));
  el('analyze').disabled = chosen.length === 0;
  setMessage('');
}

// ---- analysis ------------------------------------------------------------

async function analyze() {
  const detectors = selectedDetectors();
  if (chosen.length === 0) return;
  if (detectors.length === 0) {
    setMessage('Select at least one detector.', true);
    return;
  }
  const form = new FormData();
  chosen.forEach((file) => form.append('files', file, file.name));
  const url = '/v1/analyze?include_locations=false&detectors=' + encodeURIComponent(detectors.join(','));
  el('analyze').disabled = true;
  setMessage('Analyzing... the first request after a start can take a few seconds.');
  try {
    const response = await fetch(url, { method: 'POST', body: form });
    const body = await response.json();
    if (!response.ok) throw new Error(body.detail || ('HTTP ' + response.status));
    const results = el('results');
    results.replaceChildren(...body.results.map((result, index) => card(result, chosen[index])));
    setMessage('Done.');
  } catch (error) {
    setMessage('Analysis failed: ' + error.message, true);
  } finally {
    el('analyze').disabled = chosen.length === 0;
    loadHealth();
  }
}

function card(result, file) {
  const box = node('article', null, 'card');
  box.append(node('h3', result.filename));

  const summary = node('p');
  const level = result.level || 'none';
  summary.append(node('span', result.level || 'NO LEVEL', 'badge ' + level));
  if (result.score !== undefined) summary.append(node('span', 'score ' + result.score + ' / 100'));
  box.append(summary);

  if (result.status !== 'analyzed') {
    box.append(node('p', 'Not analyzed (' + result.status + '): ' + (result.reason || 'unknown reason')));
    return box;
  }
  if (!result.level) {
    box.append(node('p', 'No reliable level: the document could not be judged completely.'));
  }
  if (result.truncated) box.append(node('p', 'The text is over the limit: it was truncated.'));
  if (result.categories && result.categories.length) {
    box.append(node('p', 'Categories: ' + result.categories.join(', ')));
  }
  box.append(findingsTable(result.findings || []));
  box.append(detectorStates(result));
  if (file && file.name.toLowerCase().endsWith('.pdf')) box.append(redactControls(file));
  return box;
}

function findingsTable(findings) {
  if (findings.length === 0) return node('p', 'No finding.', 'muted');
  const table = node('table');
  const head = node('tr');
  ['Type', 'Category', 'Count', 'Detector'].forEach((name) => head.append(node('th', name)));
  table.append(head);
  findings.forEach((finding) => {
    const row = node('tr');
    [finding.type, finding.category, finding.count, finding.detector].forEach((cell) => row.append(node('td', cell)));
    table.append(row);
  });
  return table;
}

function detectorStates(result) {
  const line = node('p', null, 'detectors');
  Object.entries(result.detectors || {}).forEach(([name, state]) => line.append(node('span', name + ': ' + state)));
  if (result.timings) line.append(node('span', 'total ' + result.timings.total_ms + ' ms'));
  return line;
}

// ---- redaction -----------------------------------------------------------

function redactControls(file) {
  const actions = node('div', null, 'actions');
  const style = node('select');
  style.setAttribute('aria-label', 'Redaction style');
  [['black', 'Black boxes'], ['label', 'Labels']].forEach(([value, text]) => {
    const option = node('option', text);
    option.value = value;
    style.append(option);
  });
  const button = node('button', 'Redact and download', 'secondary');
  button.type = 'button';
  const status = node('span', null, 'muted');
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
  status.textContent = 'Redacting...';
  try {
    const response = await fetch('/v1/redact', { method: 'POST', body: form });
    if (!response.ok) {
      const problem = await response.json();
      throw new Error(problem.detail || ('HTTP ' + response.status));
    }
    const boundary = /boundary=([^;\s]+)/.exec(response.headers.get('Content-Type') || '');
    if (!boundary) throw new Error('unexpected answer');
    const parts = parseMultipart(new Uint8Array(await response.arrayBuffer()), boundary[1]);
    if (!parts.file) throw new Error('no file in the answer');
    download(new Blob([parts.file], { type: 'application/pdf' }), 'redacted-' + file.name);
    status.textContent = 'Downloaded. ' + redactionNote(parts.result);
  } catch (error) {
    status.textContent = 'Redaction refused: ' + error.message;
  } finally {
    button.disabled = false;
  }
}

function redactionNote(resultBytes) {
  try {
    const result = JSON.parse(new TextDecoder().decode(resultBytes));
    const unavailable = Object.entries(result.detectors || {})
      .filter(([name, state]) => name !== 'llm' && state !== 'ok' && state !== 'skipped');
    return unavailable.length
      ? 'Warning: ' + unavailable.map(([name, state]) => name + ' ' + state).join(', ') + ' (not applied).'
      : '';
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

el('files').addEventListener('change', (event) => setFiles(event.target.files));
el('analyze').addEventListener('click', analyze);
['dragenter', 'dragover'].forEach((name) => el('drop').addEventListener(name, (event) => {
  event.preventDefault();
  el('drop').classList.add('over');
}));
['dragleave', 'drop'].forEach((name) => el('drop').addEventListener(name, (event) => {
  event.preventDefault();
  el('drop').classList.remove('over');
}));
el('drop').addEventListener('drop', (event) => setFiles(event.dataTransfer.files));
loadHealth();
