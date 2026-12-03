import client from './client';

/** Every policy of the signed-in customer with its next due installment, plus account totals. */
export async function getAccountOverview() {
  const { data } = await client.get('/customers/me/overview');
  return data;
}

/** All payments across the customer's policies, newest first; pass a policy number to get one policy's. */
export async function getAccountPayments(policyNumber) {
  const { data } = await client.get('/customers/me/payments', {
    params: policyNumber ? { policy: policyNumber } : undefined,
  });
  return data;
}
