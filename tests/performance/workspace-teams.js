// Workspace-teams profile (workspace-teams): the cost of the team branch of the access query, the team-only flag update
// (placement read plus body buffering), workspace writes behind the new gate, and the team routes.
//
// One script, four named scenarios chosen with PROFILE (default smoke):
//   smoke      1 VU, 30 s, first 5 s discarded
//   sustained  ramp 0 -> VUS over 30 s, hold HOLD, ramp down 15 s; the ramp-up is discarded. Produces the baseline.
//   soak       VUS constant for SOAK_HOLD, first 60 s discarded; leak detection (buffers on the update path, connections)
//   spike      1 VU -> SPIKE_VUS in 10 s, hold 1 m, back to 1; burst tolerance, p95 ceilings x SPIKE_FACTOR
// RUN POLICY (openspec/config.yaml): no performance environment exists, so soak and spike are DEFINED but NOT RUN for now.
// Run smoke and sustained locally or in a dev session.
//
// Every threshold gates: a breach fails the run (exit code 99). Ceilings are PROPOSED, see performance-test.md section 1.
//
// Size knobs (they change the measured volume, so record them with any figure):
//   TEAM_FILLER_USERS       filler members of W's team, default 20  (the size of the unpaged team read)
//   TEAM_FILLER_WORKSPACES  extra workspaces where the team-only developer holds a role, default 10 (extra team rows per profile load)
//
// Prerequisites: a packaged (release) featurix-api on a DISPOSABLE database, the token variables described in
// support/workspace-teams.js, and k6 running on a machine other than the API host when a baseline is wanted.
//   BASE_URL=http://localhost:8080 TOKEN_DEVELOPER=... TOKEN_MANAGER=... TOKEN_STORED_ADMIN=... TOKEN_UNREGISTERED=... \
//   TOKEN_TEAM_DEVELOPER=... TOKEN_TEAM_MANAGER=... IDENTITY_DEVELOPER=... IDENTITY_MANAGER=... IDENTITY_ADMIN=... \
//   IDENTITY_TEAM_DEVELOPER=... IDENTITY_TEAM_MANAGER=... PROFILE=smoke k6 run tests/performance/workspace-teams.js
import { setupTeamFixture, teamIteration, teamThresholds } from './support/workspace-teams.js';

const PROFILE = __ENV.PROFILE || 'smoke';
const VUS = Number(__ENV.VUS || 10);
const HOLD = __ENV.HOLD || '2m';
const SOAK_HOLD = __ENV.SOAK_HOLD || '30m';
const SPIKE_VUS = Number(__ENV.SPIKE_VUS || 50);
const SPIKE_FACTOR = Number(__ENV.SPIKE_FACTOR || 3);
const FILLER_USERS = Number(__ENV.TEAM_FILLER_USERS || 20);
const FILLER_WORKSPACES = Number(__ENV.TEAM_FILLER_WORKSPACES || 10);

const PROFILES = {
  smoke: {
    warmupMs: 5000,
    peak: 1,
    factor: 1,
    scenario: { executor: 'constant-vus', vus: 1, duration: '30s' },
  },
  sustained: {
    warmupMs: 30000,
    peak: VUS,
    factor: 1,
    scenario: {
      executor: 'ramping-vus',
      startVUs: 0,
      stages: [
        { duration: '30s', target: VUS },
        { duration: HOLD, target: VUS },
        { duration: '15s', target: 0 },
      ],
      gracefulRampDown: '15s',
    },
  },
  soak: {
    warmupMs: 60000,
    peak: VUS,
    factor: 1,
    scenario: { executor: 'constant-vus', vus: VUS, duration: SOAK_HOLD },
  },
  spike: {
    warmupMs: 10000,
    peak: SPIKE_VUS,
    factor: SPIKE_FACTOR,
    scenario: {
      executor: 'ramping-vus',
      startVUs: 1,
      stages: [
        { duration: '10s', target: SPIKE_VUS },
        { duration: '1m', target: SPIKE_VUS },
        { duration: '10s', target: 1 },
      ],
      gracefulRampDown: '10s',
    },
  },
};

const profile = PROFILES[PROFILE];
if (!profile) {
  throw new Error(`unknown PROFILE ${PROFILE}; use smoke, sustained, soak or spike`);
}

export const options = {
  scenarios: { [PROFILE]: profile.scenario },
  setupTimeout: '300s',
  thresholds: teamThresholds(profile.factor),
};

export function setup() {
  // One throwaway user per VU, so team churn never contends on a user row.
  return setupTeamFixture({
    warmupMs: profile.warmupMs,
    churnUsers: profile.peak,
    fillerUsers: FILLER_USERS,
    fillerWorkspaces: FILLER_WORKSPACES,
  });
}

export default function (data) {
  teamIteration(data);
}
