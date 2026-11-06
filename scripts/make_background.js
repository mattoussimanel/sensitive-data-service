#!/usr/bin/env node
// Generates src/main/resources/static/brand/network.svg: an original abstract background (deep blue
// gradient, glowing network of nodes and lines, soft bokeh circles). The same seed gives the same
// picture. Usage: node scripts/make_background.js
const fs = require('fs');

const W = 1600;
const H = 600;
let seed = 20261106;
function random() { // mulberry32: small deterministic generator
  seed |= 0; seed = (seed + 0x6D2B79F5) | 0;
  let t = Math.imul(seed ^ (seed >>> 15), 1 | seed);
  t = (t + Math.imul(t ^ (t >>> 7), 61 | t)) ^ t;
  return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
}
const between = (a, b) => a + (b - a) * random();
const round = (n) => Math.round(n * 10) / 10;

function cluster(cx, cy, spreadX, spreadY, count) {
  const nodes = [];
  for (let i = 0; i < count; i++) {
    const gaussian = (random() + random() + random() - 1.5) / 1.5;
    const gaussianY = (random() + random() + random() - 1.5) / 1.5;
    nodes.push({ x: cx + gaussian * spreadX, y: cy + gaussianY * spreadY, r: between(1.2, 3.2), hub: false });
  }
  for (let i = 0; i < 3; i++) { nodes[i].hub = true; nodes[i].r = between(4.5, 7); }
  return nodes;
}

const nodes = [
  ...cluster(190, 340, 260, 230, 30),
  ...cluster(1420, 150, 250, 190, 28),
  ...cluster(800, 520, 120, 60, 6),
];

const edges = [];
nodes.forEach((a, i) => {
  nodes.map((b, j) => ({ j, d: Math.hypot(a.x - b.x, a.y - b.y) }))
    .filter((o) => o.j !== i)
    .sort((p, q) => p.d - q.d)
    .slice(0, a.hub ? 9 : 2 + Math.floor(random() * 2))
    .forEach((o) => { if (o.d < 330) edges.push([i, o.j]); });
});

const bokeh = [];
for (let i = 0; i < 46; i++) {
  bokeh.push(`<circle cx="${round(between(0, W))}" cy="${round(between(0, H))}" r="${round(between(5, 40))}" `
    + `fill="${random() < 0.7 ? '#22d3ee' : '#3b82f6'}" opacity="${round(between(0.04, 0.16) * 100) / 100}"/>`);
}

const lines = edges.map(([i, j]) => `<line x1="${round(nodes[i].x)}" y1="${round(nodes[i].y)}" `
  + `x2="${round(nodes[j].x)}" y2="${round(nodes[j].y)}"/>`).join('\n    ');
const dots = nodes.map((n) => `<circle cx="${round(n.x)}" cy="${round(n.y)}" r="${round(n.r)}"/>`).join('\n    ');
const glows = nodes.filter((n) => n.hub).map((n) => `<circle cx="${round(n.x)}" cy="${round(n.y)}" r="${round(n.r * 2.4)}"/>`).join('\n    ');

const svg = `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 ${W} ${H}" preserveAspectRatio="xMidYMid slice">
  <defs>
    <linearGradient id="sky" x1="0" y1="0" x2="0" y2="1">
      <stop offset="0" stop-color="#06335f"/>
      <stop offset="0.55" stop-color="#04264f"/>
      <stop offset="1" stop-color="#080a2b"/>
    </linearGradient>
    <radialGradient id="halo" cx="0.5" cy="0.45" r="0.5">
      <stop offset="0" stop-color="#0e7490" stop-opacity="0.35"/>
      <stop offset="1" stop-color="#0e7490" stop-opacity="0"/>
    </radialGradient>
    <filter id="soft" x="-50%" y="-50%" width="200%" height="200%"><feGaussianBlur stdDeviation="4"/></filter>
    <filter id="glow" x="-200%" y="-200%" width="500%" height="500%"><feGaussianBlur stdDeviation="5"/></filter>
  </defs>
  <rect width="${W}" height="${H}" fill="url(#sky)"/>
  <rect width="${W}" height="${H}" fill="url(#halo)"/>
  <g filter="url(#soft)">
    ${bokeh.join('\n    ')}
  </g>
  <g stroke="#38a3ff" stroke-width="1" stroke-opacity="0.55" fill="none">
    ${lines}
  </g>
  <g fill="#22d3ee" opacity="0.55" filter="url(#glow)">
    ${glows}
  </g>
  <g fill="#67e8f9">
    ${dots}
  </g>
</svg>
`;
fs.writeFileSync('src/main/resources/static/brand/network.svg', svg);
console.log('network.svg:', svg.length, 'bytes,', nodes.length, 'nodes,', edges.length, 'lines');
