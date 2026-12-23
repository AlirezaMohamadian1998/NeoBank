// 50 clients deposit in parallel, each sending its next deposit as soon as the last one is answered.
// First each client has its own account (all post to one settlement account), then all of them share one account.
import { check, sleep } from 'k6';
import { md5 } from 'k6/crypto';
import http from 'k6/http';

const APP = __ENV.APP_URL || 'http://host.docker.internal:8080';
const MAILPIT = __ENV.MAILPIT_URL || 'http://host.docker.internal:8025';
const CLIENTS = 50;

const ownAccount = { 'http_req_duration{scenario:own_account}': [], 'http_reqs{scenario:own_account}': [], 'http_req_failed{scenario:own_account}': [] };
const sameAccount = { 'http_req_duration{scenario:same_account}': [], 'http_reqs{scenario:same_account}': [], 'http_req_failed{scenario:same_account}': [] };

export const options = {
    scenarios: {
        own_account: { executor: 'constant-vus', vus: CLIENTS, duration: '20s', exec: 'depositToOwnAccount' },
        same_account: { executor: 'constant-vus', vus: CLIENTS, duration: '20s', startTime: '22s', exec: 'depositToSameAccount' },
    },
    summaryTrendStats: ['med', 'p(95)', 'p(99)', 'max'],
    // Empty thresholds only make k6 print each scenario on its own
    thresholds: { ...ownAccount, ...sameAccount },
};

export function setup() {
    const email = `load-${Date.now()}@example.com`;
    const password = 'load-test-password-1';

    // Signup belongs to the web app's cookie chain, which checks CSRF. The cookie is sent by hand, because it is only for HTTPS
    const csrf = http.get(`${APP}/api/auth/csrf`).cookies['XSRF-TOKEN'][0].value;
    const csrfHeaders = { Cookie: `XSRF-TOKEN=${csrf}`, 'X-XSRF-TOKEN': csrf };

    post('/api/customers', { email }, csrfHeaders);
    post('/api/customers/signup-completion', { token: signupToken(email), password, fullName: 'Load Test' }, csrfHeaders);
    const token = post('/api/auth/token', { email, password }).json('accessToken');

    const accounts = [];
    for (let i = 0; i < CLIENTS; i++) {
        accounts.push(post('/api/accounts', { name: `Load ${i}`, accountType: 'CURRENT', currency: 'USD' }, { Authorization: `Bearer ${token}` }).json('accountNumber'));
    }

    return { token, accounts };
}

export function depositToOwnAccount({ token, accounts }) {
    deposit(token, accounts[__VU % CLIENTS]);
}

export function depositToSameAccount({ token, accounts }) {
    deposit(token, accounts[0]);
}

function deposit(token, accountNumber) {
    const response = http.post(`${APP}/api/accounts/${accountNumber}/deposits`, JSON.stringify({ amount: 1, requestedCurrency: 'USD' }), {
        headers: {
            'Content-Type': 'application/json',
            Authorization: `Bearer ${token}`,
            'Idempotency-Key': md5(`${Date.now()}-${__VU}-${__ITER}-${Math.random()}`, 'hex'),
        },
    });
    check(response, { '201': (r) => r.status === 201, '503': (r) => r.status === 503 });
}

function post(path, body, headers) {
    const response = http.post(APP + path, JSON.stringify(body), { headers: { 'Content-Type': 'application/json', ...headers } });
    if (response.status >= 300) {
        throw new Error(`${path} answered ${response.status}: ${response.body}`);
    }
    return response;
}

function signupToken(email) {
    for (let i = 0; i < 30; i++) {
        const message = http.get(`${MAILPIT}/api/v1/search?query=${encodeURIComponent(`to:${email}`)}`).json('messages.0.ID');
        if (message) {
            return http.get(`${MAILPIT}/api/v1/message/${message}`).json('Text').match(/token=(\S+)/)[1];
        }
        sleep(1);
    }
    throw new Error('No signup email arrived');
}
