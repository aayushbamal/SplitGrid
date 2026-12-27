// SplitGrid T16 bounded k6 load test (optional P1)
// Supports two modes:
//   SCENARIO=hotkey_replay  -> replays one valid committed operation key across 20 VUs (max 1000 reqs)
//   SCENARIO=distinct_reads -> authenticated contract/wallet/transaction reads across 20 VUs
//
// Run example (WSL2 / local k6 with lab rate-limit override documented in TEST_RESULTS.md):
//   BASE_URL=http://127.0.0.1:3000/api/v1 EMAIL=client@example.test PASSWORD=... \
//     SCENARIO=distinct_reads k6 run benchmarks/load-test.js

import http from 'k6/http';
import { check, sleep } from 'k6';
import { Counter } from 'k6/metrics';

const BASE_URL = __ENV.BASE_URL || 'http://127.0.0.1:3000/api/v1';
const EMAIL = __ENV.EMAIL || 'client@example.test';
const PASSWORD = __ENV.PASSWORD || '';
const SCENARIO = __ENV.SCENARIO || 'distinct_reads';
const CONTRACT_ID = __ENV.CONTRACT_ID || '';
const REPLAY_KEY = __ENV.REPLAY_KEY || '';
const REPLAY_PATH = __ENV.REPLAY_PATH || '';
const REPLAY_BODY = __ENV.REPLAY_BODY || '{}';

const status429 = new Counter('http_429_total');
const status503 = new Counter('http_503_total');
const statusConflict = new Counter('http_409_total');
const replayedHits = new Counter('idempotency_replayed_total');

export const options = {
  scenarios: {
    bounded_load: {
      executor: 'shared-iterations',
      vus: 20,
      iterations: 1000,
      maxDuration: '2m',
    },
  },
  thresholds: {
    http_req_duration: ['p(95)<2000'],
  },
};

export function setup() {
  if (!PASSWORD) {
    throw new Error('PASSWORD environment variable is required.');
  }
  const loginRes = http.post(
    `${BASE_URL}/auth/login`,
    JSON.stringify({ email: EMAIL, password: PASSWORD }),
    { headers: { 'Content-Type': 'application/json' } }
  );
  if (loginRes.status !== 200) {
    throw new Error(`Login failed with status ${loginRes.status}`);
  }
  const session = loginRes.json();
  return { token: session.accessToken };
}

export default function (data) {
  const authHeaders = {
    Authorization: `Bearer ${data.token}`,
    'Content-Type': 'application/json',
  };

  let res;
  if (SCENARIO === 'hotkey_replay') {
    if (!REPLAY_KEY || !REPLAY_PATH) {
      throw new Error('REPLAY_KEY and REPLAY_PATH are required for hotkey_replay scenario.');
    }
    res = http.post(`${BASE_URL}${REPLAY_PATH}`, REPLAY_BODY, {
      headers: { ...authHeaders, 'Idempotency-Key': REPLAY_KEY },
    });
    if (res.headers['Idempotency-Replayed'] === 'true') {
      replayedHits.add(1);
    }
    check(res, {
      'replay status allowed': (r) => [200, 201, 429, 503].includes(r.status),
    });
  } else {
    const target = CONTRACT_ID ? `${BASE_URL}/contracts/${CONTRACT_ID}` : `${BASE_URL}/contracts?limit=20`;
    res = http.get(target, { headers: authHeaders });
    check(res, {
      'read status allowed': (r) => [200, 429, 503].includes(r.status),
    });
  }

  if (res.status === 429) status429.add(1);
  if (res.status === 503) status503.add(1);
  if (res.status === 409) statusConflict.add(1);
  sleep(0.05);
}
