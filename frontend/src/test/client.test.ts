import { afterEach, expect, it, vi } from 'vitest';

afterEach(() => {
  vi.unstubAllEnvs();
});

it.each([
  ['https://api.example.test', 'https://api.example.test'],
  ['https://api.example.test/', 'https://api.example.test'],
  ['https://api.example.test/base///', 'https://api.example.test/base'],
  ['/prefix//nested///', '/prefix//nested'],
  ['///', ''],
  ['https://api.example.test' + '/'.repeat(20_000) + 'path///', 'https://api.example.test' + '/'.repeat(20_000) + 'path'],
])('normalizes a configured API URL (case %#)', async (configuredUrl, expectedUrl) => {
  vi.stubEnv('VITE_API_BASE_URL', configuredUrl);
  vi.resetModules();
  const { apiBaseUrl } = await import('../api/client');
  expect(apiBaseUrl).toBe(expectedUrl);
});
