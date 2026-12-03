import { screen, within } from '@testing-library/react';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { getAccountOverview } from '../api/account';
import { getMyPolicies } from '../api/policies';
import { getAvailableProducts } from '../api/products';
import { OVERVIEW } from '../test/accountFixtures';
import { CUSTOMER, renderPage, signInAs } from '../test/helpers';
import DashboardPage from './DashboardPage';

vi.mock('../api/account', () => ({ getAccountOverview: vi.fn() }));
vi.mock('../api/policies', () => ({ getMyPolicies: vi.fn() }));
vi.mock('../api/products', () => ({ getAvailableProducts: vi.fn() }));

describe('DashboardPage', () => {
  beforeEach(() => {
    signInAs(CUSTOMER);
    getMyPolicies.mockResolvedValue([]);
    getAvailableProducts.mockResolvedValue([
      { productCode: 'LIFE002', policyName: 'Term Shield 20', policyType: 'LIFE', termMonths: 240,
        sumInsured: 2500000, premiumFrequency: 'YEARLY', premiumAmount: 9500 },
    ]);
  });

  it('summarises the account and shows each policy with its next due date', async () => {
    getAccountOverview.mockResolvedValue(OVERVIEW);
    renderPage(<DashboardPage />, { route: '/dashboard' });

    const summary = await screen.findByRole('region', { name: 'Account summary' });
    expect(summary).toHaveTextContent('Policies22 active · 1 product available');
    expect(screen.getByRole('heading', { name: 'Available products 1' })).toBeInTheDocument();
    expect(screen.getByText('1 product you can register for today.')).toBeInTheDocument();
    expect(summary).toHaveTextContent('Next payment01 Mar 2026');
    expect(summary).toHaveTextContent('8 installments overdue, +₹960.00 late penalty if paid today');
    expect(within(summary).getByRole('link', { name: 'Pay now' })).toHaveAttribute(
      'href',
      '/payments?policy=HDK-2026-1001',
    );

    const tiles = screen.getAllByRole('listitem');
    expect(tiles).toHaveLength(2);
    expect(tiles[0]).toHaveTextContent('Health Plus Plan');
    expect(tiles[0]).toHaveTextContent('2 of 60 installments paid');
    expect(within(tiles[1]).getByRole('link', { name: 'Transactions' })).toHaveAttribute(
      'href',
      '/transactions?policy=HDK-2026-1005',
    );
  });

  it('invites a customer without policies to pick a product', async () => {
    getAccountOverview.mockResolvedValue({ ...OVERVIEW, policyCount: 0, policies: [], nextPayment: null });
    renderPage(<DashboardPage />, { route: '/dashboard' });

    expect(await screen.findByText('You have no policies with us yet.')).toBeInTheDocument();
    expect(screen.queryByRole('region', { name: 'Account summary' })).not.toBeInTheDocument();
  });
});
