import { render, screen, waitFor } from '@testing-library/react';
import { describe, expect, it, vi, beforeEach } from 'vitest';
import { ApiConnectionPanel } from './ApiConnectionPanel';

describe('ApiConnectionPanel', () => {
  beforeEach(() => {
    vi.restoreAllMocks();
  });

  it('renders USDT balance overview, connection status, and blocked-update explanation', async () => {
    vi.spyOn(globalThis, 'fetch').mockImplementation(async (input) => {
      const url = typeof input === 'string' ? input : input.toString();
      if (url.endsWith('/api/v1/connections')) {
        return new Response(
          JSON.stringify({
            liveEnabled: false,
            connections: [
              {
                environment: 'SPOT_TESTNET',
                authMethod: 'ED25519',
                apiKeyMasked: 'abcd...wxyz',
                status: 'CONNECTED',
                permissions: ['SPOT'],
                canReadAccount: true,
                canTrade: true,
                withdrawalsDisabledSafe: true,
                lastHealthCheckAt: '2026-12-16T05:00:00Z',
                lastAccountSyncAt: '2026-12-16T05:00:00Z',
                lastErrorCode: null,
                lastErrorMessage: null,
                credentialUpdateAllowed: false,
                credentialUpdateBlockedReason: 'Cannot update API credentials: Slot 2 is ACTIVE (must be EMPTY).',
              },
            ],
          }),
          { status: 200, headers: { 'Content-Type': 'application/json' } }
        );
      }
      if (url.includes('/balance')) {
        return new Response(
          JSON.stringify({
            environment: 'SPOT_TESTNET',
            totalUsdt: '10000.00',
            availableFreeUsdt: '6000.00',
            lockedUsdt: '0.00',
            reservedUsdt: '3900.00',
            activeTradeInvestmentUsdt: '100.00',
            unallocatedUsdt: '2100.00',
            externalDiscrepancy: false,
            discrepancyMessage: null,
            observedAt: '2026-12-16T05:00:00Z',
          }),
          { status: 200, headers: { 'Content-Type': 'application/json' } }
        );
      }
      return new Response('{}', { status: 404 });
    });

    render(<ApiConnectionPanel defaultEnvironment="SPOT_TESTNET" />);

    await waitFor(() => {
      expect(screen.getByText(/Cannot update API credentials: Slot 2 is ACTIVE/i)).toBeInTheDocument();
    });

    expect(screen.getByText(/Account Overview — SPOT_TESTNET \(USDT\)/i)).toBeInTheDocument();
    expect(screen.getByText(/CONNECTED/i)).toBeInTheDocument();
    expect(screen.getByText(/Key: abcd...wxyz \(ED25519\)/i)).toBeInTheDocument();
  });
});
