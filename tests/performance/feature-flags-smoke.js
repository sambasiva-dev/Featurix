// Smoke profile for the Feature Flag API (feature-flag-api): one virtual user for 30 seconds.
// It proves the write and read paths respond with the expected status and that the SLI thresholds hold at minimum
// concurrency. It is not a capacity test. Proposed thresholds: see performance-test.md, section 1.
//
// THRESHOLDS ARE PROPOSED AND NON-GATING until a baseline is agreed. Every threshold is still computed and printed in
// the k6 end-of-test summary, but each is declared with abortOnFail: false so a miss never aborts the run.
//
// Run against a running, packaged featurix-api on a disposable database:
//   BASE_URL=http://localhost:8080 k6 run tests/performance/feature-flags-smoke.js
import { flagLifecycle, listGlobal, setupFixture, sliThresholds } from './support/feature-flags.js';

const SEED_FLAGS = Number(__ENV.SEED_FLAGS || 200);
const WARMUP_MS = Number(__ENV.WARMUP_MS || 5000);

// Report-only: the same threshold expressions, each marked abortOnFail: false.
const reportOnly = (thresholds) =>
  Object.fromEntries(
    Object.entries(thresholds).map(([metric, expressions]) => [
      metric,
      expressions.map((expression) => ({ threshold: expression, abortOnFail: false })),
    ]),
  );

export const options = {
  scenarios: {
    smoke: {
      executor: 'constant-vus',
      vus: 1,
      duration: '30s',
    },
  },
  setupTimeout: '120s',
  thresholds: reportOnly(sliThresholds(['create', 'get', 'update', 'update_share', 'list_seeded', 'list_global'])),
};

export function setup() {
  return setupFixture({ seedCount: SEED_FLAGS, warmupMs: WARMUP_MS });
}

export default function (data) {
  flagLifecycle(data);
  listGlobal(data);
}
