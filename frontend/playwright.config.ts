import { randomBytes } from 'node:crypto';
import { env } from 'node:process';
import { defineConfig } from '@playwright/test';

const frontend = 'http://127.0.0.1:15179';
const backend = 'http://127.0.0.1:18089';
const database = env.STOCKPILOT_E2E_DB_URL;
const password = env.STOCKPILOT_E2E_ADMIN_PASSWORD;

if (!database || !/^jdbc:postgresql:\/\/(?:127\.0\.0\.1|localhost):\d+\/stockpilot_e2e$/.test(database)) {
  throw new Error('Set STOCKPILOT_E2E_DB_URL to a dedicated local database named stockpilot_e2e.');
}
if (!password) throw new Error('Set STOCKPILOT_E2E_ADMIN_PASSWORD to a disposable test password.');

export default defineConfig({
  testDir: './e2e',
  workers: 1,
  retries: 0,
  timeout: 90_000,
  expect: { timeout: 12_000 },
  reporter: [['list'], ['html', { open: 'never' }]],
  use: {
    baseURL: frontend,
    actionTimeout: 12_000,
    browserName: 'chromium',
    trace: 'retain-on-failure',
    screenshot: 'only-on-failure',
  },
  webServer: [
    {
      command: 'java -jar ../target/stockpilot-0.0.1-SNAPSHOT.jar',
      url: backend + '/actuator/health',
      reuseExistingServer: false,
      timeout: 60_000,
      stdout: 'pipe',
      stderr: 'pipe',
      env: {
        SERVER_ADDRESS: '127.0.0.1',
        SERVER_PORT: '18089',
        SPRING_DATASOURCE_URL: database,
        SPRING_DATASOURCE_USERNAME: env.STOCKPILOT_E2E_DB_USER ?? 'postgres',
        DB_PASSWORD: env.STOCKPILOT_E2E_DB_PASSWORD ?? '',
        SPRING_JPA_SHOW_SQL: 'false',
        STOCKPILOT_CORS_ORIGINS: frontend,
        STOCKPILOT_ADMIN_ENABLED: 'true',
        STOCKPILOT_ADMIN_EMAIL: 'playwright-admin@example.test',
        STOCKPILOT_ADMIN_NAME: 'Playwright test admin',
        STOCKPILOT_ADMIN_PASSWORD: password,
        STOCKPILOT_JWT_SECRET: randomBytes(32).toString('base64'),
        STOCKPILOT_WORKER_ENABLED: 'true',
        STOCKPILOT_WORKER_POLL_INTERVAL_MS: '250',
        STOCKPILOT_WORKER_INITIAL_RETRY_DELAY_MS: '200',
        SPRING_MAIL_HOST: '127.0.0.1',
        SPRING_MAIL_PORT: env.STOCKPILOT_E2E_SMTP_PORT ?? '11025',
      },
    },
    {
      command: 'node node_modules/vite/bin/vite.js --host 127.0.0.1 --port 15179 --strictPort',
      url: frontend,
      reuseExistingServer: false,
      env: { VITE_API_BASE_URL: backend },
      stdout: 'pipe',
      stderr: 'pipe',
    },
  ],
});
