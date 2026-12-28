import assert from 'node:assert/strict';
import { cpus, platform, release, totalmem } from 'node:os';
import { performance } from 'node:perf_hooks';

const base = new URL(process.env.STOCKPILOT_PERF_URL || 'http://127.0.0.1:18084');
assert(base.protocol === 'http:' && ['127.0.0.1', 'localhost'].includes(base.hostname)
  && base.pathname === '/' && !base.username && !base.password && !base.search && !base.hash,
'Use an isolated loopback backend');
const password = process.env.STOCKPILOT_PERF_PASSWORD;
const actor = process.env.STOCKPILOT_PERF_EMPLOYEE_ID;
assert(password && /^[1-9][0-9]*$/.test(actor ?? ''), 'Supply the disposable admin password and seeded employee ID');

const login = await fetch(new URL('/api/auth/login', base), {
  method: 'POST',
  headers: { 'content-type': 'application/json' },
  body: JSON.stringify({ email: 'performance-admin@example.test', password }),
  signal: AbortSignal.timeout(10_000),
});
assert.equal(login.status, 200, 'Performance account login failed');
const { accessToken } = await login.json();

async function get(path, accept = 'application/json') {
  const response = await fetch(new URL(path, base), {
    headers: { authorization: 'Bearer ' + accessToken, accept },
    signal: AbortSignal.timeout(180_000),
  });
  assert.equal(response.status, 200, path);
  return response;
}

const rounded = (ms) => Math.round(ms * 100) / 100;
const page = (path, query) => path + '?' + new URLSearchParams({ page: 0, size: 20, ...query });
const date = { dateFrom: '2025-02-10', dateTo: '2025-02-15' };
const combined = { ...date, createdBy: actor, type: 'OUT', status: 'COMPLETED' };
const pages = [
  ['first movement page', page('/api/movements', {})],
  ['deep movement page (offset 100,000)', page('/api/movements', { page: 5000 })],
  ['date range', page('/api/movements', date)],
  ['employee', page('/api/movements', { createdBy: actor })],
  ['date + employee + type + status', page('/api/movements', combined)],
  ['inventory substring + low stock', page('/api/items', { search: 'PERF-01', lowOnly: true })],
];

const jsonResults = [];
for (const [name, path] of pages) {
  const samples = [];
  let matches;
  for (let index = 0; index < 17; index++) {
    const start = performance.now();
    const result = await (await get(path)).json();
    const elapsed = performance.now() - start;
    assert(result.content.length > 0 && result.content.length <= 20, name);
    if (matches !== undefined) assert.equal(result.page.totalElements, matches);
    matches = result.page.totalElements;
    if (index >= 2) samples.push(elapsed);
  }
  samples.sort((a, b) => a - b);
  jsonResults.push({ name, matches, samples: samples.length, p50Ms: rounded(samples[7]), p95Ms: rounded(samples[14]) });
}
assert(jsonResults[0].matches >= 100_000 && jsonResults[1].matches === jsonResults[0].matches,
  'Seed the isolated 100,000+ movement database before benchmarking');

async function csv(path, expected) {
  const start = performance.now();
  const response = await get(path, 'text/csv');
  assert.match(response.headers.get('content-type') ?? '', /^text\/csv/);
  assert.match(response.headers.get('content-disposition') ?? '', /attachment; filename="movements.csv"/);
  let characters = 0;
  let bytes = 0;
  let firstChunkMs;
  for await (const chunk of response.body) {
    firstChunkMs ??= performance.now() - start;
    bytes += chunk.length;
    // Seeded fields have no embedded newlines, so each newline marks one row or the header.
    for (const byte of chunk) if (byte === 10) characters++;
  }
  assert.equal(characters - 1, expected, 'CSV should contain every matching row');
  return { rows: expected, bytes, firstChunkMs: rounded(firstChunkMs), elapsedMs: rounded(performance.now() - start) };
}
const csvResults = {
  combined: await csv('/api/movements/export?' + new URLSearchParams(combined), jsonResults[4].matches),
  full: await csv('/api/movements/export', jsonResults[0].matches),
};
console.log(JSON.stringify({
  host: { os: platform(), release: release(), cpu: cpus()[0]?.model, logicalCpus: cpus().length,
    ramGiB: Math.round(totalmem() / 2 ** 30), node: process.version },
  measurement: 'Loopback, sequential requests, two warm-ups per JSON query, one streamed read per CSV variant',
  json: jsonResults, csv: csvResults,
}, null, 2));
