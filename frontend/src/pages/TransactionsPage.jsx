import { useEffect, useMemo, useState } from 'react';
import { Link, useSearchParams } from 'react-router-dom';
import { getAccountOverview, getAccountPayments } from '../api/account';
import DataTable from '../components/DataTable';
import DateText from '../components/DateText';
import ErrorAlert from '../components/ErrorAlert';
import Money from '../components/Money';
import NextPaymentText from '../components/NextPaymentText';
import Spinner from '../components/Spinner';
import { parseApiError } from '../utils/errors';
import { formatPeriod, humanize } from '../utils/format';

const POLICY_COLUMN = {
  key: 'policy',
  header: 'Policy',
  render: (p) => (
    <span className="cell-stack">
      <span className="cell-stack__main">{p.policyName}</span>
      <span className="cell-stack__sub">{p.policyNumber}</span>
    </span>
  ),
};

const COLUMNS = [
  { key: 'paymentDate', header: 'Date', render: (p) => <DateText value={p.paymentDate} /> },
  POLICY_COLUMN,
  {
    key: 'installment',
    header: 'Installment',
    render: (p) => `#${p.installmentNumber} · ${formatPeriod(p.premiumPeriod)}`,
  },
  { key: 'paymentMethod', header: 'Method', render: (p) => humanize(p.paymentMethod) },
  { key: 'penaltyAmount', header: 'Late Penalty', numeric: true, render: (p) => <Money value={p.penaltyAmount} /> },
  { key: 'amountPaid', header: 'Amount Paid', numeric: true, render: (p) => <Money value={p.amountPaid} /> },
  { key: 'transactionReference', header: 'Reference', render: (p) => <code>{p.transactionReference}</code> },
];

const sum = (rows, key) => rows.reduce((total, row) => total + Number(row[key] ?? 0), 0);

export default function TransactionsPage() {
  const [searchParams, setSearchParams] = useSearchParams();
  const selected = (searchParams.get('policy') ?? '').trim().toUpperCase();
  const [overview, setOverview] = useState(null);
  const [payments, setPayments] = useState(null);
  const [error, setError] = useState(null);

  useEffect(() => {
    let active = true;
    Promise.all([getAccountOverview(), getAccountPayments()])
      .then(([account, all]) => {
        if (!active) return;
        setOverview(account);
        setPayments(all);
      })
      .catch((err) => active && setError(parseApiError(err)));
    return () => {
      active = false;
    };
  }, []);

  const policy = overview?.policies.find((p) => p.policyNumber === selected) ?? null;
  const rows = useMemo(
    () => (payments ?? []).filter((p) => !policy || p.policyNumber === policy.policyNumber),
    [payments, policy],
  );
  const loading = !error && (overview === null || payments === null);

  function choose(policyNumber) {
    setSearchParams(policyNumber ? { policy: policyNumber } : {});
  }

  return (
    <>
      <div className="page-header">
        <h1>Transactions</h1>
        <p className="muted">Every premium payment you have made, across all your policies.</p>
      </div>

      <ErrorAlert error={error} />
      {loading && <Spinner label="Loading your transactions" />}

      {!loading && !error && (
        <>
          {overview.policies.length > 1 && (
            <div className="chips" role="group" aria-label="Show transactions for">
              <button
                type="button"
                className={`chip${policy ? '' : ' chip--active'}`}
                aria-pressed={!policy}
                onClick={() => choose(null)}
              >
                All policies <span className="chip__count">{payments.length}</span>
              </button>
              {overview.policies.map((p) => (
                <button
                  key={p.policyNumber}
                  type="button"
                  className={`chip${policy?.policyNumber === p.policyNumber ? ' chip--active' : ''}`}
                  aria-pressed={policy?.policyNumber === p.policyNumber}
                  onClick={() => choose(p.policyNumber)}
                >
                  {p.policyName} <span className="chip__count">{p.paymentCount}</span>
                </button>
              ))}
            </div>
          )}

          {policy && (
            <section className="panel panel--inline policy-strip" aria-label={`${policy.policyName} summary`}>
              <div>
                <h2 className="policy-strip__name">{policy.policyName}</h2>
                <p className="muted">
                  {policy.policyNumber} · {policy.installmentsPaid} of {policy.installmentsTotal} installments paid
                </p>
              </div>
              <div className="policy-strip__next">
                <span className="policy-strip__label">Next due</span>
                <NextPaymentText payment={policy.nextPayment} />
              </div>
              <Link
                className="button button--primary button--small"
                to={`/payments?policy=${encodeURIComponent(policy.policyNumber)}`}
              >
                {policy.nextPayment?.payableNow ? 'Pay premiums' : 'View schedule'}
              </Link>
            </section>
          )}

          <section className="panel" aria-labelledby="transactions-heading">
            <div className="panel__header">
              <h2 id="transactions-heading">{policy ? 'Payments on this policy' : 'All payments'}</h2>
              <dl className="totals totals--inline">
                <div>
                  <dt>Payments</dt>
                  <dd>{rows.length}</dd>
                </div>
                <div>
                  <dt>Total paid</dt>
                  <dd>
                    <Money value={sum(rows, 'amountPaid')} />
                  </dd>
                </div>
                <div>
                  <dt>Late penalties</dt>
                  <dd>
                    <Money value={sum(rows, 'penaltyAmount')} />
                  </dd>
                </div>
              </dl>
            </div>
            <DataTable
              caption={policy ? `Payments on ${policy.policyNumber}` : 'All payments'}
              columns={policy ? COLUMNS.filter((c) => c !== POLICY_COLUMN) : COLUMNS}
              rows={rows}
              rowKey={(p) => p.transactionReference}
              emptyMessage={
                overview.policies.length === 0 ? (
                  <>
                    You have no policies yet. <Link to="/dashboard">Find a product</Link> to get started.
                  </>
                ) : (
                  'No payments have been made yet.'
                )
              }
            />
          </section>
        </>
      )}
    </>
  );
}
