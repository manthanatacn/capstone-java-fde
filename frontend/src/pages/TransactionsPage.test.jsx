import { screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { getAccountOverview, getAccountPayments } from '../api/account';
import { OVERVIEW, PAYMENTS } from '../test/accountFixtures';
import { CUSTOMER, renderPage, signInAs } from '../test/helpers';
import TransactionsPage from './TransactionsPage';

vi.mock('../api/account', () => ({ getAccountOverview: vi.fn(), getAccountPayments: vi.fn() }));

describe('TransactionsPage', () => {
  beforeEach(() => {
    signInAs(CUSTOMER);
    getAccountOverview.mockResolvedValue(OVERVIEW);
    getAccountPayments.mockResolvedValue(PAYMENTS);
  });

  it('lists every payment across policies with totals', async () => {
    renderPage(<TransactionsPage />, { route: '/transactions' });

    const table = await screen.findByRole('table', { name: 'All payments' });
    const rows = within(table).getAllByRole('row');
    expect(rows).toHaveLength(3);
    expect(rows[1]).toHaveTextContent('01 Feb 2026');
    expect(rows[1]).toHaveTextContent('Health Plus Plan');
    expect(rows[1]).toHaveTextContent('#2 · Feb 2026');
    expect(rows[1]).toHaveTextContent('TXN-1002');
    expect(screen.getByText('Total paid').nextElementSibling).toHaveTextContent('₹2,400.00');
  });

  it('narrows the list to one policy and shows its next due payment', async () => {
    const user = userEvent.setup();
    renderPage(<TransactionsPage />, { route: '/transactions' });

    await user.click(await screen.findByRole('button', { name: /Two-Wheeler Secure/ }));

    expect(screen.getByRole('button', { name: /Two-Wheeler Secure/ })).toHaveAttribute('aria-pressed', 'true');
    expect(screen.getByRole('heading', { name: 'Payments on this policy' })).toBeInTheDocument();
    expect(screen.getByText('No payments have been made yet.')).toBeInTheDocument();
    expect(screen.getByText(/01 Dec 2026/)).toBeInTheDocument();
    expect(screen.getByRole('link', { name: 'Pay premiums' })).toHaveAttribute(
      'href',
      '/payments?policy=HDK-2026-1005',
    );
  });

  it('opens on the policy named in the address', async () => {
    renderPage(<TransactionsPage />, { route: '/transactions?policy=hdk-2026-1001' });

    const table = await screen.findByRole('table', { name: 'Payments on HDK-2026-1001' });
    expect(within(table).getAllByRole('row')).toHaveLength(3);
    // the policy column is dropped when only one policy is shown
    expect(within(table).queryByRole('columnheader', { name: 'Policy' })).not.toBeInTheDocument();
  });
});
