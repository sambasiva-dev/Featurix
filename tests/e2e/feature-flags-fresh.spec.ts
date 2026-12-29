import { FEATURES, test } from './support/feature-flags';
import { expect } from './support/featurix';

// The one journey that needs a freshly migrated database: no feature flag exists, so the default list is empty. This file
// sorts before every other feature-flag file (Playwright runs files alphabetically with one worker), so it runs before any
// journey creates a flag. Run it with E2E_FRESH_DB=1 against a database that has never had a flag created.

test.describe('fresh system', () => {
  test.skip(process.env.E2E_FRESH_DB !== '1', 'set E2E_FRESH_DB=1 for a freshly migrated database');

  test('a fresh system lists no feature flags', async ({ request }) => {
    // GIVEN a freshly migrated deployment with no feature flag
    // WHEN a client with the admin token lists feature flags with no filter
    const response = await request.get(FEATURES);

    // THEN the response is 200 with an empty array
    // SPEC feature-flags: S65
    expect(response.status()).toBe(200);
    expect(response.headers()['content-type']).toContain('application/json');
    expect(await response.json()).toEqual([]);
  });
});
