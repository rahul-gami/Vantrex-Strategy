import { render, screen, waitFor } from '@testing-library/react';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { BuildStrategyPanel } from './BuildStrategyPanel';

describe('BuildStrategyPanel', () => {
  beforeEach(() => {
    vi.restoreAllMocks();
  });

  it('renders 1X/3X/9X/27X breakdown and edit-lock explanation when locked', async () => {
    vi.spyOn(globalThis, 'fetch').mockResolvedValueOnce(
      new Response(
        JSON.stringify({
          id: '00000000-0000-0000-0000-000000000001',
          versionNumber: 1,
          level1AmountUsdt: '100',
          level2AmountUsdt: '300',
          level3AmountUsdt: '900',
          level4AmountUsdt: '2700',
          totalPrincipal40xUsdt: '4000',
          estimatedCycleFeesUsdt: '8',
          feeReserve3xUsdt: '24',
          totalRequiredReservationUsdt: '4024',
          profitTargetBasis: 'UNCONFIRMED',
          editAllowed: false,
          editBlockedReason: 'Cannot edit Build Strategy: Bot is currently ON. Turn Bot OFF first.',
          createdAt: '2026-12-16T05:00:00Z',
        }),
        { status: 200, headers: { 'Content-Type': 'application/json' } }
      )
    );

    render(<BuildStrategyPanel />);

    await waitFor(() => {
      expect(screen.getByText(/Cannot edit Build Strategy: Bot is currently ON/i)).toBeInTheDocument();
    });
    expect(screen.getByText(/4,024 USDT/i)).toBeInTheDocument();
    expect(screen.getByRole('button', { name: /Save Strategy/i })).toBeDisabled();
  });
});
