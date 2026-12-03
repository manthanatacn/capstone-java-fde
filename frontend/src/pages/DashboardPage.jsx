import { useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { getAccountOverview } from '../api/account';
import { getMyPolicies } from '../api/policies';
import { getAvailableProducts } from '../api/products';
import { useAuth } from '../auth/AuthContext';
import DataTable from '../components/DataTable';
import DateText from '../components/DateText';
import ErrorAlert from '../components/ErrorAlert';
import Money from '../components/Money';
import NextPaymentText from '../components/NextPaymentText';
import Spinner from '../components/Spinner';
import StatusBadge from '../components/StatusBadge';
import { parseApiError } from '../utils/errors';
import { formatMoney, formatTerm, humanize } from '../utils/format';

const paymentsLink = (policyNumber) => `/payments?policy=${encodeURIComponent(policyNumber)}`;
const transactionsLink = (policyNumber) => `/transactions?policy=${encodeURIComponent(policyNumber)}`;

const POLICY_COLUMNS = [
  {
    key: 'policyNumber',
    header: 'Policy Identifier',
    render: (p) => <Link to={paymentsLink(p.policyNumber)}>{p.policyNumber}</Link>,
  },
  { key: 'policyName', header: 'Policy Name' },
  { key: 'policyType', header: 'Policy Type', render: (p) => humanize(p.policyType) },
  { key: 'termMonths', header: 'Policy Term', render: (p) => formatTerm(p.termMonths) },
  { key: 'startDate', header: 'Policy Start Date', render: (p) => <DateText value={p.startDate} /> },
  { key: 'maturityDate', header: 'Policy Maturity Date', render: (p) => <DateText value={p.maturityDate} /> },
  { key: 'premiumFrequency', header: 'Premium Frequency', render: (p) => humanize(p.premiumFrequency) },
  { key: 'premiumAmount', header: 'Premium Amount', numeric: true, render: (p) => <Money value={p.premiumAmount} /> },
  { key: 'sumInsured', header: 'Sum Insured', numeric: true, render: (p) => <Money value={p.sumInsured} /> },
  { key: 'status', header: 'Policy Status', render: (p) => <StatusBadge status={p.status} /> },
];

const PRODUCT_COLUMNS = [
  { key: 'productCode', header: 'Product Code' },
  { key: 'policyName', header: 'Policy Name' },
  { key: 'policyType', header: 'Policy Type', render: (p) => humanize(p.policyType) },
  { key: 'termMonths', header: 'Policy Term', render: (p) => formatTerm(p.termMonths) },
  { key: 'sumInsured', header: 'Sum Insured', numeric: true, render: (p) => <Money value={p.sumInsured} /> },
  { key: 'premiumFrequency', header: 'Premium Frequency', render: (p) => humanize(p.premiumFrequency) },
  { key: 'premiumAmount', header: 'Premium Amount', numeric: true, render: (p) => <Money value={p.premiumAmount} /> },
  {
    key: 'register',
    header: 'Action',
    render: (p) => (
      <Link
        className="button button--primary button--small"
        to={`/register/${encodeURIComponent(p.productCode)}`}
        aria-label={`Register for ${p.policyName}`}
      >
        Register
      </Link>
    ),
  },
];

function greeting(hour) {
  if (hour < 12) return 'Good morning';
  if (hour < 17) return 'Good afternoon';
  return 'Good evening';
}

const plural = (count, one, many) => `${count} ${count === 1 ? one : many}`;

export default function DashboardPage() {
  const { user } = useAuth();
  const firstName = user.fullName.split(' ')[0];
  const [overview, setOverview] = useState(null);
  const [policies, setPolicies] = useState(null);
  const [products, setProducts] = useState(null);
  const [error, setError] = useState(null);

  useEffect(() => {
    let active = true;
    Promise.all([getAccountOverview(), getMyPolicies(), getAvailableProducts()])
      .then(([account, myPolicies, available]) => {
        if (!active) return;
        setOverview(account);
        setPolicies(myPolicies);
        setProducts(available);
      })
      .catch((err) => active && setError(parseApiError(err)));
    return () => {
      active = false;
    };
  }, []);

  const loading = !error && (overview === null || policies === null || products === null);

  return (
    <>
      <div className="page-header">
        <h1>
          {greeting(new Date().getHours())}, {firstName}
        </h1>
        {overview && (
          <p className="muted">
            {overview.policyCount === 0
              ? 'You have no policies with us yet.'
              : `You hold ${plural(overview.policyCount, 'policy', 'policies')} with HealthDekho.`}
          </p>
        )}
      </div>

      <ErrorAlert error={error} />
      {loading && <Spinner label="Loading your policies and products" />}

      {!loading && !error && (
        <>
          {overview.policyCount > 0 && <AccountStats overview={overview} availableCount={products.length} />}

          {overview.policyCount > 0 && (
            <section className="panel" aria-labelledby="my-policies-heading">
              <div className="panel__header">
                <h2 id="my-policies-heading">My policies</h2>
                <Link to="/transactions">All transactions</Link>
              </div>
              <ul className="policy-tiles">
                {overview.policies.map((policy) => (
                  <PolicyTile key={policy.policyNumber} policy={policy} />
                ))}
              </ul>
              <details className="disclosure">
                <summary>Full policy details</summary>
                <DataTable
                  caption="My policies"
                  columns={POLICY_COLUMNS}
                  rows={policies}
                  rowKey={(p) => p.policyNumber}
                  emptyMessage="You don't hold any policies yet."
                />
              </details>
            </section>
          )}

          {overview.policyCount === 0 && (
            <section className="panel" aria-labelledby="my-policies-heading">
              <h2 id="my-policies-heading">My policies</h2>
              <p className="empty">
                You don&rsquo;t hold any policies yet. Choose a product from{' '}
                <a href="#available-products-heading">Available products</a> to register.
              </p>
            </section>
          )}

          <section className="panel panel--inline panel--invite" aria-labelledby="recommendations-heading">
            <div>
              <h2 id="recommendations-heading">Not sure which product suits you?</h2>
              <p className="muted">
                Get up to three suggestions based on your age, goals, preferred term and policy type.
              </p>
            </div>
            <Link className="button button--light" to="/recommendations">
              Get recommendations
            </Link>
          </section>

          <section className="panel" aria-labelledby="available-products-heading">
            <div className="panel__header">
              <h2 id="available-products-heading">
                Available products <span className="count-pill">{products.length}</span>
              </h2>
              <p className="muted">
                {products.length === 0
                  ? 'Nothing new to register right now.'
                  : `${plural(products.length, 'product', 'products')} you can register for today.`}
              </p>
            </div>
            <DataTable
              caption="Available products"
              columns={PRODUCT_COLUMNS}
              rows={products}
              rowKey={(p) => p.productCode}
              emptyMessage="You already hold every product we currently offer."
            />
          </section>
        </>
      )}
    </>
  );
}

function AccountStats({ overview, availableCount }) {
  const next = overview.nextPayment;
  const dueNow = Number(overview.dueNowAmount) > 0;
  return (
    <section className="stats" aria-label="Account summary">
      <div className="stat">
        <p className="stat__label">Policies</p>
        <p className="stat__value">{overview.policyCount}</p>
        <p className="stat__note">
          {overview.activePolicyCount} active · {plural(availableCount, 'product', 'products')} available
        </p>
        {availableCount > 0 && (
          <a className="stat__link" href="#available-products-heading">
            Browse products
          </a>
        )}
      </div>

      <div className="stat stat--accent">
        <p className="stat__label">Next payment</p>
        {next ? (
          <>
            <p className="stat__value">
              <DateText value={next.dueDate} />
            </p>
            <p className="stat__note">
              <Money value={next.amount} /> · {next.policyName}
            </p>
            <Link className="stat__link" to={paymentsLink(next.policyNumber)}>
              {next.payableNow ? 'Pay now' : 'View schedule'}
            </Link>
          </>
        ) : (
          <>
            <p className="stat__value">Nothing due</p>
            <p className="stat__note">Every premium is paid.</p>
          </>
        )}
      </div>

      <div className={`stat${overview.overdueInstallments > 0 ? ' stat--alert' : ''}`}>
        <p className="stat__label">Due now</p>
        <p className="stat__value">
          <Money value={overview.dueNowAmount} />
        </p>
        <p className="stat__note">
          {!dueNow && 'You are up to date.'}
          {dueNow && overview.overdueInstallments === 0 && 'Due within the next month.'}
          {overview.overdueInstallments > 0 &&
            `${plural(overview.overdueInstallments, 'installment', 'installments')} overdue` +
              (Number(overview.dueNowPenalty) > 0 ? `, +${formatMoney(overview.dueNowPenalty)} late penalty if paid today` : '')}
        </p>
      </div>

      <div className="stat">
        <p className="stat__label">Paid to date</p>
        <p className="stat__value">
          <Money value={overview.totalPaid} />
        </p>
        <p className="stat__note">{plural(overview.paymentCount, 'payment', 'payments')}</p>
        <Link className="stat__link" to="/transactions">
          See transactions
        </Link>
      </div>
    </section>
  );
}

function PolicyTile({ policy }) {
  const share = policy.installmentsTotal > 0 ? policy.installmentsPaid / policy.installmentsTotal : 0;
  return (
    <li className="policy-tile">
      <div className="policy-tile__top">
        <span className="policy-tile__type">{humanize(policy.policyType)}</span>
        <StatusBadge status={policy.premiumPaymentStatus} />
      </div>
      <h3 className="policy-tile__name">{policy.policyName}</h3>
      <p className="policy-tile__number">{policy.policyNumber}</p>

      <dl className="policy-tile__facts">
        <div>
          <dt>Next due</dt>
          <dd>
            <NextPaymentText payment={policy.nextPayment} showStatus={false} />
          </dd>
        </div>
        <div>
          <dt>Premium</dt>
          <dd>
            <Money value={policy.premiumAmount} /> {humanize(policy.premiumFrequency).toLowerCase()}
          </dd>
        </div>
        {policy.overdueInstallments > 0 && (
          <div>
            <dt>Overdue</dt>
            <dd className="policy-tile__overdue">
              {plural(policy.overdueInstallments, 'installment', 'installments')}
            </dd>
          </div>
        )}
      </dl>

      <div className="tile-meter">
        <div
          className="tile-meter__track"
          role="meter"
          aria-label={`Installments paid on ${policy.policyNumber}`}
          aria-valuemin={0}
          aria-valuemax={policy.installmentsTotal}
          aria-valuenow={policy.installmentsPaid}
        >
          <span className="tile-meter__fill" style={{ width: `${share * 100}%` }} />
        </div>
        <p className="tile-meter__caption">
          {policy.installmentsPaid} of {policy.installmentsTotal} installments paid
        </p>
      </div>

      <div className="policy-tile__actions">
        <Link className="button button--primary button--small" to={paymentsLink(policy.policyNumber)}>
          {policy.nextPayment?.payableNow ? 'Pay premiums' : 'View schedule'}
        </Link>
        <Link className="button button--secondary button--small" to={transactionsLink(policy.policyNumber)}>
          Transactions
        </Link>
      </div>
    </li>
  );
}
