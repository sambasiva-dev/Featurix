import { defineConfig } from '@playwright/test';

const baseURL = process.env.BASE_URL;
if (!baseURL) {
  throw new Error('BASE_URL must point at a deployed Featurix API instance.');
}

export default defineConfig({
  testDir: '.',
  testMatch: '*.spec.ts',
  // Journeys share one database; the fresh-seed journeys must not see other journeys' rows.
  workers: 1,
  fullyParallel: false,
  retries: 0,
  forbidOnly: !!process.env.CI,
  reporter: 'list',
  use: { baseURL },
});
