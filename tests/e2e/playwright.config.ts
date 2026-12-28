import { defineConfig } from '@playwright/test';

// BASE_URL points at the Featurix API under test. The default targets a local API on port 8080.
const baseURL = process.env.BASE_URL ?? 'http://localhost:8080';

export default defineConfig({
  testDir: '.',
  testMatch: '*.spec.ts',
  // Journeys share one database; the fresh-seed journeys must not see other journeys' rows. Files run in
  // alphabetical order with one worker, so a file's fresh-seed journeys run before any journey that mutates seeded rows.
  workers: 1,
  fullyParallel: false,
  retries: 0,
  forbidOnly: !!process.env.CI,
  reporter: 'list',
  use: { baseURL },
});
