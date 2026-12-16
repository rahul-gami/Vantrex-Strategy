import { render, screen, waitFor } from '@testing-library/react';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { MarketScannerPanel } from './MarketScannerPanel';

describe('MarketScannerPanel', () => {
  beforeEach(() => {
    vi.restoreAllMocks();
  });

  it('renders Dynamic Top 3 and ranked eligible list', async () => {
    vi.spyOn(globalThis, 'fetch').mockResolvedValueOnce(
      new Response(
        JSON.stringify({
          environment: 'SPOT_TESTNET',
          totalScanned: 2,
          eligibleCount: 1,
          top3: [
            {
              symbol: 'SOLUSDT',
              lastPrice: '100.00',
              priceChange24hPct: '-12.50',
              quoteVolume24hUsdt: '25000000',
              bestBid: '99.95',
              bestAsk: '100.00',
              spreadPct: '0.050',
              executableDepthUsdt: '15000',
              volatilityMetric: '14.00',
              exchangeStatus: 'TRADING',
              all4LevelsFilterPass: true,
              eligible: true,
              exclusionReasons: [],
              priorityRank: 1,
              inTop3: true,
              receivedAt: '2026-12-16T05:30:00Z',
            },
          ],
          eligibleList: [
            {
              symbol: 'SOLUSDT',
              lastPrice: '100.00',
              priceChange24hPct: '-12.50',
              quoteVolume24hUsdt: '25000000',
              bestBid: '99.95',
              bestAsk: '100.00',
              spreadPct: '0.050',
              executableDepthUsdt: '15000',
              volatilityMetric: '14.00',
              exchangeStatus: 'TRADING',
              all4LevelsFilterPass: true,
              eligible: true,
              exclusionReasons: [],
              priorityRank: 1,
              inTop3: true,
              receivedAt: '2026-12-16T05:30:00Z',
            },
          ],
          excludedSample: [],
        }),
        { status: 200, headers: { 'Content-Type': 'application/json' } }
      )
    );

    render(<MarketScannerPanel environment="SPOT_TESTNET" />);

    await waitFor(() => {
      expect(screen.getAllByText(/SOLUSDT/i).length).toBeGreaterThan(0);
    });
    expect(screen.getByText(/TOP 1 \(Rank #1\)/i)).toBeInTheDocument();
  });
});
