import DateText from './DateText';
import Money from './Money';
import StatusBadge from './StatusBadge';

/** "01 Mar 2026 · ₹1,200.00" with the installment's status, or a plain note when nothing is owed. */
export default function NextPaymentText({ payment, showStatus = true }) {
  if (!payment) return <span className="muted">Nothing due, every premium is paid</span>;
  return (
    <span className="next-payment">
      <span className="next-payment__when">
        <DateText value={payment.dueDate} /> · <Money value={payment.amount} />
      </span>
      {showStatus && payment.status !== 'PENDING' && <StatusBadge status={payment.status} />}
    </span>
  );
}
