import { defineConfig } from '@playwright/test';

// BASE_URL points at the Featurix API under test. The default targets a local API on port 8080.
const baseURL = process.env.BASE_URL ?? 'http://localhost:8080';

// Specs whose assertions expect a freshly migrated database: the seeded Global workspace, Standard Release and the four
// default environments, and no feature flag yet. They run only in the `fresh` project, against a database that no
// journey has written to. The `default` project excludes them.
const FRESH_SPECS = [
  'environments-grants.spec.ts',
  'environments.spec.ts',
  'feature-flags-fresh.spec.ts',
  'global-workspace.spec.ts',
  'roles.spec.ts',
  'standard-release.spec.ts',
  'workflows.spec.ts',
];

// api-authentication.spec.ts is deliberately not listed: it needs no fresh database (admin journeys delete what they
// create, the rest are rejected requests), so it runs in `default`. Identities are chosen per context in
// support/fixtures.ts; there is no global Authorization header here, so no journey is authenticated by accident.
export default defineConfig({
  testDir: '.',
  testMatch: '*.spec.ts',
  // Journeys share one database. Each project runs with one worker. Run `fresh` first, alone, on a freshly reset
  // database (E2E_FRESH_DB=1 --project=fresh); then run `default` on that database (--project=default). Do not use
  // Playwright `dependencies` for this: it would re-run `fresh` against a database the default journeys have changed.
  workers: 1,
  fullyParallel: false,
  retries: 0,
  forbidOnly: !!process.env.CI,
  reporter: 'list',
  use: { baseURL },
  projects: [
    {
      name: 'fresh',
      testMatch: FRESH_SPECS,
      workers: 1,
    },
    {
      name: 'default',
      testMatch: '*.spec.ts',
      testIgnore: FRESH_SPECS,
      workers: 1,
    },
  ],
});
