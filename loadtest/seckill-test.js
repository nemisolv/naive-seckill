import http from 'k6/http';
import { check } from 'k6';
import { Counter } from 'k6/metrics';

const purchaseSuccess = new Counter('purchase_success');
const soldOut = new Counter('sold_out');
const serverErrors = new Counter('server_errors');

export const options = {
    scenarios: {
        flash_sale_burst: {
            executor: 'constant-vus',
            vus: 1000,        // weak hardware: lower to 300-500
            duration: '15s',
        },
    },
};

const MODE =  'mq';

const BASE_URL = __ENV.BASE_URL || 'http://localhost:8065';
export default function () {
    const userId = __VU * 1000000 + __ITER;

    const res = http.post(
        `${BASE_URL}/api/seckill/1?userId=${userId}&mode=${MODE}`,
        null,
        { tags: { name: 'seckill' } },
    );

    if (res.status === 200) {
        try {
            const body = JSON.parse(res.body);
            if (body.success) {
                purchaseSuccess.add(1);
            } else {
                soldOut.add(1);
            }
        } catch (e) {
            serverErrors.add(1);
        }
    } else {
        serverErrors.add(1);
    }

    check(res, {
        'HTTP 200': (r) => r.status === 200,
    });
}
