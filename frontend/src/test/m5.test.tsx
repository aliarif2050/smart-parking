import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { AppRoutes } from '../App';
import { AppProvider } from '../context/AppContext';
import { wsClient } from '../api/ws';

function mockAdminWs() {
  vi.spyOn(wsClient, 'connect').mockImplementation(() => {});
  vi.spyOn(wsClient, 'disconnect').mockImplementation(() => {});
  vi.spyOn(wsClient, 'subscribe').mockImplementation(() => () => {});
  vi.spyOn(wsClient, 'onStatusChange').mockImplementation((cb) => {
    cb('Connected');
    return () => {};
  });
}

function adminBaseFetch(overrides?: (url: string, init?: RequestInit) => Response | null) {
  return vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
    const url = String(input);
    const custom = overrides?.(url, init);
    if (custom) return custom;

    if (url === '/api/auth/me') {
      return new Response(
        JSON.stringify({
          id: 3,
          fullName: 'Demo Admin',
          email: 'admin@smartparking.local',
          role: 'ADMIN',
        }),
        { status: 200, headers: { 'Content-Type': 'application/json' } }
      );
    }
    if (url === '/api/health') {
      return new Response(
        JSON.stringify({
          status: 'UP',
          assertionsEnabled: true,
          visionMode: 'simulated',
          activeProfiles: ['demo'],
        }),
        { status: 200, headers: { 'Content-Type': 'application/json' } }
      );
    }
    if (url === '/api/lots') {
      return new Response(
        JSON.stringify([
          {
            id: 1,
            name: 'Saddar',
            address: 'Bank Road, Saddar',
            latitude: 33.5973,
            longitude: 73.0515,
            plateFormat: 'PAKISTAN',
            active: true,
            totalSlots: 40,
            freeSlots: 28,
            reservedSlots: 4,
            occupiedSlots: 8,
            outOfServiceSlots: 0,
            tariff: null,
          },
        ]),
        { status: 200, headers: { 'Content-Type': 'application/json' } }
      );
    }
    return new Response('[]', { status: 200, headers: { 'Content-Type': 'application/json' } });
  });
}

describe('Milestone M5 screens (F5 Admin Analytics, Reports & Setup)', () => {
  beforeEach(() => {
    document.cookie = 'XSRF-TOKEN=test-xsrf; path=/';
    vi.restoreAllMocks();
  });

  it('AdminDashboardPage renders Simulated history badge, KPIs, heatmap, and demo reset confirmation', async () => {
    const user = userEvent.setup();
    mockAdminWs();
    let resetCalled = false;

    vi.stubGlobal(
      'fetch',
      adminBaseFetch((url, init) => {
        if (url.startsWith('/api/admin/analytics/heatmap')) {
          return new Response(
            JSON.stringify({
              lotId: 1,
              timezone: 'Asia/Karachi',
              simulatedHistory: true,
              cells: [{ dayOfWeek: 1, hour: 17, avgOccupancyPct: 85, sampleCount: 8 }],
            }),
            { status: 200, headers: { 'Content-Type': 'application/json' } }
          );
        }
        if (url.startsWith('/api/admin/analytics/utilisation')) {
          return new Response(
            JSON.stringify({
              lotId: 1,
              simulatedHistory: true,
              sections: [
                {
                  sectionCode: 'S1',
                  totalSlots: 10,
                  occupiedSlots: 6,
                  utilisationPct: 60,
                  sessionCount: 420,
                },
              ],
            }),
            { status: 200, headers: { 'Content-Type': 'application/json' } }
          );
        }
        if (url.startsWith('/api/admin/analytics/dwell')) {
          return new Response(
            JSON.stringify({
              lotId: 1,
              simulatedHistory: true,
              avgDwellMinutes: 94.5,
              medianDwellMinutes: 82.0,
              minDwellMinutes: 8,
              maxDwellMinutes: 480,
              sessionCount: 1240,
            }),
            { status: 200, headers: { 'Content-Type': 'application/json' } }
          );
        }
        if (url.startsWith('/api/admin/analytics/revenue')) {
          return new Response(
            JSON.stringify({
              lotId: 1,
              simulatedHistory: true,
              totalRevenuePaisa: 14500000,
              daily: [{ date: '2026-11-14', revenuePaisa: 480000, sessionCount: 48 }],
            }),
            { status: 200, headers: { 'Content-Type': 'application/json' } }
          );
        }
        if (url.startsWith('/api/admin/analytics/repeat')) {
          return new Response(
            JSON.stringify({
              lotId: 1,
              simulatedHistory: true,
              totalDistinctPlates: 310,
              repeatPlates: 118,
              repeatSharePct: 38,
              topVisitors: [{ plate: 'ABC123', visitCount: 19 }],
            }),
            { status: 200, headers: { 'Content-Type': 'application/json' } }
          );
        }
        if (url.startsWith('/api/admin/analytics/forecast')) {
          return new Response(
            JSON.stringify({
              lotId: 1,
              simulatedHistory: true,
              model: 'WeightedWeekdayHourMean8W',
              maePct: 6.4,
              points: [
                {
                  targetAt: '2026-11-16T12:00:00Z',
                  dayOfWeek: 1,
                  hour: 17,
                  predictedOccupancyPct: 84,
                },
              ],
            }),
            { status: 200, headers: { 'Content-Type': 'application/json' } }
          );
        }
        if (url === '/api/demo/reset' && init?.method === 'POST') {
          resetCalled = true;
          return new Response(
            JSON.stringify({ reset: true, message: 'Demo data restored' }),
            { status: 200, headers: { 'Content-Type': 'application/json' } }
          );
        }
        return null;
      })
    );

    render(
      <MemoryRouter initialEntries={['/admin']}>
        <AppProvider>
          <AppRoutes />
        </AppProvider>
      </MemoryRouter>
    );

    expect(await screen.findByText('Rs 145000.00')).toBeInTheDocument();
    expect(screen.getAllByText('Simulated history').length).toBeGreaterThanOrEqual(1);
    expect(screen.getByText('95 min')).toBeInTheDocument();
    expect(screen.getByText('38%')).toBeInTheDocument();
    expect(screen.getAllByText('6.4%').length).toBeGreaterThanOrEqual(1);
    expect(screen.getByText('ABC123')).toBeInTheDocument();
    expect(screen.getByText('85')).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: /Reset Demo Data/i }));
    expect(screen.getByRole('alertdialog', { name: /Confirm demo data reset/i })).toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: /Confirm Reset/i }));

    expect(await screen.findByText('Demo data restored')).toBeInTheDocument();
    expect(resetCalled).toBe(true);
  });

  it('AdminReportsPage previews formula-safe CSV rows from /api/admin/reports/sessions.csv', async () => {
    const user = userEvent.setup();
    mockAdminWs();

    vi.stubGlobal(
      'fetch',
      adminBaseFetch((url) => {
        if (url.startsWith('/api/admin/reports/sessions.csv')) {
          return new Response(
            "session_id,lot_name,plate,ticket_code,assigned_slot,actual_slot,entry_at,exit_at,status,fee_paisa,source\n101,Saddar,'=1+1,TKT-101,S1-01,,2026-11-15T10:00:00Z,2026-11-15T12:00:00Z,CLOSED,10000,SIMULATED\n",
            { status: 200, headers: { 'Content-Type': 'text/csv; charset=utf-8' } }
          );
        }
        return null;
      })
    );

    render(
      <MemoryRouter initialEntries={['/admin/reports']}>
        <AppProvider>
          <AppRoutes />
        </AppProvider>
      </MemoryRouter>
    );

    await user.click(await screen.findByRole('button', { name: /Preview Rows/i }));

    expect(await screen.findByText(/CSV Preview/i)).toBeInTheDocument();
    expect(screen.getByText(/'=1\+1/)).toBeInTheDocument();
  });

  it('AdminSetupPage manages slots and flagged plates across CRUD tabs', async () => {
    const user = userEvent.setup();
    mockAdminWs();
    let patchedSlotStatus = 'FREE';
    let createdPlate = false;

    vi.stubGlobal(
      'fetch',
      adminBaseFetch((url, init) => {
        if (url === '/api/admin/lots') {
          return new Response(
            JSON.stringify([
              {
                id: 1,
                name: 'Saddar',
                address: 'Bank Road',
                latitude: 33.5973,
                longitude: 73.0515,
                plateFormat: 'PAKISTAN',
                active: true,
              },
            ]),
            { status: 200, headers: { 'Content-Type': 'application/json' } }
          );
        }
        if (url.startsWith('/api/admin/sections')) {
          return new Response(
            JSON.stringify([{ id: 10, lotId: 1, code: 'S1' }]),
            { status: 200, headers: { 'Content-Type': 'application/json' } }
          );
        }
        if (url.startsWith('/api/admin/slots') && (!init?.method || init.method === 'GET')) {
          return new Response(
            JSON.stringify([
              {
                id: 7,
                sectionId: 10,
                sectionCode: 'S1',
                label: 'S1-07',
                number: 7,
                distanceRank: 7,
                status: patchedSlotStatus,
              },
            ]),
            { status: 200, headers: { 'Content-Type': 'application/json' } }
          );
        }
        if (url === '/api/admin/slots/7' && init?.method === 'PATCH') {
          patchedSlotStatus = 'OUT_OF_SERVICE';
          return new Response(
            JSON.stringify({
              id: 7,
              sectionId: 10,
              sectionCode: 'S1',
              label: 'S1-07',
              number: 7,
              distanceRank: 7,
              status: 'OUT_OF_SERVICE',
            }),
            { status: 200, headers: { 'Content-Type': 'application/json' } }
          );
        }
        if (url === '/api/admin/flagged-plates' && (!init?.method || init.method === 'GET')) {
          return new Response(
            JSON.stringify(
              createdPlate
                ? [{ id: 1, plate: 'BAD999', reason: 'Unpaid fine', active: true }]
                : []
            ),
            { status: 200, headers: { 'Content-Type': 'application/json' } }
          );
        }
        if (url === '/api/admin/flagged-plates' && init?.method === 'POST') {
          createdPlate = true;
          return new Response(
            JSON.stringify({ id: 1, plate: 'BAD999', reason: 'Unpaid fine', active: true }),
            { status: 201, headers: { 'Content-Type': 'application/json' } }
          );
        }
        return null;
      })
    );

    render(
      <MemoryRouter initialEntries={['/admin/setup']}>
        <AppProvider>
          <AppRoutes />
        </AppProvider>
      </MemoryRouter>
    );

    expect(await screen.findByText('Parking Lots (1)')).toBeInTheDocument();

    await user.click(screen.getByRole('tab', { name: /Slots/i }));
    expect(await screen.findByText('S1-07')).toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: /Close \(Out of Service\)/i }));

    await waitFor(() => {
      expect(screen.getByText('Closed')).toBeInTheDocument();
    });

    await user.click(screen.getByRole('tab', { name: /Flagged Plates/i }));
    await user.type(screen.getByLabelText('Plate'), 'BAD999');
    await user.type(screen.getByLabelText('Reason'), 'Unpaid fine');
    await user.click(screen.getByRole('button', { name: /Add Flagged Plate/i }));

    expect(await screen.findByText('BAD999')).toBeInTheDocument();
  });
});
