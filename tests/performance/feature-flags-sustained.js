// Sustained-load profile for the Feature Flag API (feature-flag-api): ramp to N virtual users, hold, ramp down.
// Every VU runs the write-and-read lifecycle in support/feature-flags.js. All VUs share one target workspace (B), so
// every share-add serialises on B's row (design D4). The seeded list of C is measured at a fixed volume (SEED_FLAGS).
// The first ramp is discarded as warm-up (WARMUP_MS); thresholds read steady-state samples only.
//
// Spike and soak profiles are not written: config.yaml RUN POLICY excludes them (no performance environment).
//
// THRESHOLDS ARE PROPOSED AND NON-GATING until a baseline is agreed. Every threshold is still computed and printed in
// the k6 end-of-test summary, but each is declared with abortOnFail: false so a miss never aborts the run.
//
// Run locally against a packaged featurix-api on a disposable database:
//   BASE_URL=http://localhost:8080 VUS=10 HOLD=2m k6 run tests/performance/feature-flags-sustained.js
import { flagLifecycle, setupFixture, sliThresholds } from './support/feature-flags.js';

const VUS = Number(__ENV.VUS || 10);
const HOLD = __ENV.HOLD || '2m';
const SEED_FLAGS = Number(__ENV.SEED_FLAGS || 200);
const RAMP_UP = '30s';
const RAMP_DOWN = '15s';
// The discarded warm-up is the ramp-up, so every steady sample has the full VU count in flight.
const WARMUP_MS = Number(__ENV.WARMUP_MS || 30000);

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
    sustained: {
      executor: 'ramping-vus',
      startVUs: 0,
      stages: [
        { duration: RAMP_UP, target: VUS },
        { duration: HOLD, target: VUS },
        { duration: RAMP_DOWN, target: 0 },
      ],
      gracefulRampDown: RAMP_DOWN,
    },
  },
  setupTimeout: '180s',
  thresholds: reportOnly(sliThresholds(['create', 'get', 'update', 'update_share', 'list_seeded'])),
};

export function setup() {
  return setupFixture({ seedCount: SEED_FLAGS, warmupMs: WARMUP_MS });
}

export default function (data) {
  flagLifecycle(data);
}
