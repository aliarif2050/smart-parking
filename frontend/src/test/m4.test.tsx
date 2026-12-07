import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { AppRoutes } from '../App';
import { AppProvider } from '../context/AppContext';
import { wsClient } from '../api/ws';

function mockDriverSession() {
  vi.spyOn(wsClient, 'connect').mockImplementation(() => {});
  vi.spyOn(wsClient, 'disconnect').mockImplementation(() => {});
  vi.spyOn(wsClient, 'subscribe').mockImplementation(() => () => {});
  vi.spyOn(wsClient, 'onStatusChange').mockImplementation((cb) => {
    cb('Connected');
    return () => {};
  });
}

describe('Milestone M4 screens (F3 Booking + F4 Payments & Receipts)', () => {
  beforeEach(() => {
    document.cookie = 'XSRF-TOKEN=test-xsrf; path=/';
    vi.restoreAllMocks();
  });

  it('LotsOverviewPage renders Leaflet map with OpenStreetMap attribution and lot cards', async () => {
    mockDriverSession();
    vi.stubGlobal(
      'fetch',
      vi.fn(async (input: RequestInfo | URL) => {
        const url = String(input);
        if (url === '/api/auth/me') {
          return new Response(JSON.stringify({ status: 401 }), {
            status: 401,
            headers: { 'Content-Type': 'application/problem+json' },
          });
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
                tariff: {
                  id: 1,
                  type: 'PEAK',
                  ratePaisa: 5000,
                  peakRatePaisa: 8000,
                  peakStart: '17:00:00',
                  peakEnd: '21:00:00',
                  graceMinutes: 10,
                },
              },
            ]),
            { status: 200, headers: { 'Content-Type': 'application/json' } }
          );
        }
        return new Response('[]', { status: 200, headers: { 'Content-Type': 'application/json' } });
      })
    );

    render(
      <MemoryRouter initialEntries={['/']}>
        <AppProvider>
          <AppRoutes />
        </AppProvider>
      </MemoryRouter>
    );

    expect(await screen.findByText('Saddar')).toBeInTheDocument();
    expect(screen.getByRole('region', { name: /Interactive city parking map/i })).toBeInTheDocument();
    expect(screen.getByText(/OpenStreetMap contributors/i)).toBeInTheDocument();
    expect(screen.getByText('Free: 28')).toBeInTheDocument();
  });

  it('BookSlotPage loads window availability and surfaces 409 overlap conflict cleanly', async () => {
    const user = userEvent.setup();
    mockDriverSession();

    vi.stubGlobal(
      'fetch',
      vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
        const url = String(input);
        if (url === '/api/auth/me') {
          return new Response(
            JSON.stringify({
              id: 1,
              fullName: 'Demo Driver',
              email: 'driver@smartparking.local',
              role: 'DRIVER',
            }),
            { status: 200, headers: { 'Content-Type': 'application/json' } }
          );
        }
        if (url === '/api/lots') {
          return new Response(JSON.stringify([]), {
            status: 200,
            headers: { 'Content-Type': 'application/json' },
          });
        }
        if (url.startsWith('/api/lots/1/availability')) {
          expect(url).toContain('startAt=');
          expect(url).toContain('endAt=');
          return new Response(
            JSON.stringify({
              lotId: 1,
              name: 'Saddar',
              plateFormat: 'PAKISTAN',
              totalSlots: 1,
              freeSlots: 1,
              slots: [
                {
                  slotId: 7,
                  sectionCode: 'S1',
                  number: 7,
                  label: 'S1-07',
                  distanceRank: 7,
                  status: 'FREE',
                  bookable: true,
                },
              ],
            }),
            { status: 200, headers: { 'Content-Type': 'application/json' } }
          );
        }
        if (url === '/api/bookings' && init?.method === 'POST') {
          return new Response(
            JSON.stringify({
              status: 409,
              title: 'Conflict',
              detail: 'Slot S1-07 already has an overlapping booking',
            }),
            { status: 409, headers: { 'Content-Type': 'application/problem+json' } }
          );
        }
        return new Response('[]', { status: 200, headers: { 'Content-Type': 'application/json' } });
      })
    );

    render(
      <MemoryRouter initialEntries={['/book/1']}>
        <AppProvider>
          <AppRoutes />
        </AppProvider>
      </MemoryRouter>
    );

    expect(await screen.findByText(/Book a Slot — Saddar/i)).toBeInTheDocument();
    expect(await screen.findByText('Bookable in window')).toBeInTheDocument();

    await user.type(screen.getByLabelText('Vehicle Plate'), 'ABC-123');
    await user.click(screen.getByRole('button', { name: /Confirm Booking/i }));

    expect(
      await screen.findByText('Slot S1-07 already has an overlapping booking')
    ).toBeInTheDocument();
  });

  it('MyBookingsPage confirms before deleting CONFIRMED booking', async () => {
    const user = userEvent.setup();
    mockDriverSession();
    let deleted = false;

    vi.stubGlobal(
      'fetch',
      vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
        const url = String(input);
        if (url === '/api/auth/me') {
          return new Response(
            JSON.stringify({
              id: 1,
              fullName: 'Demo Driver',
              email: 'driver@smartparking.local',
              role: 'DRIVER',
            }),
            { status: 200, headers: { 'Content-Type': 'application/json' } }
          );
        }
        if (url === '/api/lots') {
          return new Response('[]', { status: 200, headers: { 'Content-Type': 'application/json' } });
        }
        if (url === '/api/bookings/mine') {
          return new Response(
            JSON.stringify(
              deleted
                ? []
                : [
                    {
                      id: 21,
                      userId: 1,
                      lotId: 1,
                      lotName: 'Saddar',
                      slotId: 7,
                      slotLabel: 'S1-07',
                      plate: 'ABC123',
                      startAt: '2026-11-16T05:00:00Z',
                      endAt: '2026-11-16T06:00:00Z',
                      status: 'CONFIRMED',
                      createdAt: '2026-11-15T12:00:00Z',
                    },
                  ]
            ),
            { status: 200, headers: { 'Content-Type': 'application/json' } }
          );
        }
        if (url === '/api/bookings/21' && init?.method === 'DELETE') {
          deleted = true;
          return new Response(null, { status: 204 });
        }
        return new Response('[]', { status: 200, headers: { 'Content-Type': 'application/json' } });
      })
    );

    render(
      <MemoryRouter initialEntries={['/my/bookings']}>
        <AppProvider>
          <AppRoutes />
        </AppProvider>
      </MemoryRouter>
    );

    expect(await screen.findByText(/Saddar — S1-07/i)).toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: /Cancel Booking/i }));
    expect(screen.getByText(/Cancel booking #21 for S1-07\?/i)).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: /Confirm Cancel/i }));
    await waitFor(() => {
      expect(screen.getByText(/You have no advance bookings yet/i)).toBeInTheDocument();
    });
  });

  it('MySessionsPage supports Approve/Decline/Timeout with stable idempotencyKey and no card fields', async () => {
    const user = userEvent.setup();
    mockDriverSession();
    let paid = false;
    const seenKeys: string[] = [];

    vi.stubGlobal(
      'fetch',
      vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
        const url = String(input);
        if (url === '/api/auth/me') {
          return new Response(
            JSON.stringify({
              id: 1,
              fullName: 'Demo Driver',
              email: 'driver@smartparking.local',
              role: 'DRIVER',
            }),
            { status: 200, headers: { 'Content-Type': 'application/json' } }
          );
        }
        if (url === '/api/lots') {
          return new Response('[]', { status: 200, headers: { 'Content-Type': 'application/json' } });
        }
        if (url === '/api/sessions/mine') {
          return new Response(
            JSON.stringify([
              {
                id: 101,
                lotId: 1,
                lotName: 'Saddar',
                plate: 'ABC123',
                ticketCode: 'TKT-0101',
                assignedSlotLabel: 'S1-07',
                actualSlotLabel: 'S1-02',
                entryAt: '2026-11-15T11:30:00Z',
                parkedAt: '2026-11-15T11:31:20Z',
                exitAt: '2026-11-15T13:30:00Z',
                status: paid ? 'CLOSED' : 'AWAITING_PAYMENT',
                feePaisa: 13000,
                tariffType: 'PEAK',
                receiptNo: paid ? 'RCP-20261115-000101' : null,
              },
            ]),
            { status: 200, headers: { 'Content-Type': 'application/json' } }
          );
        }
        if (url === '/api/sessions/101/payments' && init?.method === 'POST') {
          const body = JSON.parse(String(init.body)) as {
            method: string;
            outcome: string;
            idempotencyKey: string;
          };
          seenKeys.push(body.idempotencyKey);
          if (body.outcome === 'DECLINE') {
            return new Response(
              JSON.stringify({
                paymentId: 54,
                sessionId: 101,
                amountPaisa: 13000,
                method: body.method,
                status: 'DECLINED',
                gatewayRef: 'SIM-GW-DECLINED',
                idempotencyKey: body.idempotencyKey,
                paidAt: null,
                sessionStatus: 'AWAITING_PAYMENT',
                barrierOpen: false,
                receiptNo: null,
                message: 'Payment declined by simulated gateway',
              }),
              { status: 200, headers: { 'Content-Type': 'application/json' } }
            );
          }
          paid = true;
          return new Response(
            JSON.stringify({
              paymentId: 55,
              sessionId: 101,
              amountPaisa: 13000,
              method: body.method,
              status: 'SUCCEEDED',
              gatewayRef: 'SIM-GW-8F12A4',
              idempotencyKey: body.idempotencyKey,
              paidAt: '2026-11-15T13:30:10Z',
              sessionStatus: 'CLOSED',
              barrierOpen: true,
              receiptNo: 'RCP-20261115-000101',
              message: 'Payment approved',
            }),
            { status: 200, headers: { 'Content-Type': 'application/json' } }
          );
        }
        return new Response('[]', { status: 200, headers: { 'Content-Type': 'application/json' } });
      })
    );

    render(
      <MemoryRouter initialEntries={['/my/sessions']}>
        <AppProvider>
          <AppRoutes />
        </AppProvider>
      </MemoryRouter>
    );

    expect(await screen.findByText('Rs 130.00')).toBeInTheDocument();
    // Ensure zero card number inputs exist anywhere
    expect(screen.queryByLabelText(/card number/i)).not.toBeInTheDocument();

    expect(screen.getByRole('button', { name: 'Approve' })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Decline' })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Timeout' })).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: 'Decline' }));
    expect(
      await screen.findByText(/DECLINED: Payment declined by simulated gateway/i)
    ).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: 'Approve' }));
    expect(
      await screen.findByRole('link', { name: /View Receipt \(RCP-20261115-000101\)/i })
    ).toBeInTheDocument();

    expect(seenKeys).toHaveLength(2);
    expect(seenKeys[0]).not.toBe('');
    expect(seenKeys[1]).not.toBe(seenKeys[0]);
  });

  it('ReceiptPage renders full printable receipt details from GET /api/receipts/{no}', async () => {
    mockDriverSession();
    vi.stubGlobal(
      'fetch',
      vi.fn(async (input: RequestInfo | URL) => {
        const url = String(input);
        if (url === '/api/auth/me') {
          return new Response(
            JSON.stringify({
              id: 1,
              fullName: 'Demo Driver',
              email: 'driver@smartparking.local',
              role: 'DRIVER',
            }),
            { status: 200, headers: { 'Content-Type': 'application/json' } }
          );
        }
        if (url === '/api/lots') {
          return new Response('[]', { status: 200, headers: { 'Content-Type': 'application/json' } });
        }
        if (url === '/api/receipts/RCP-20261115-000101') {
          return new Response(
            JSON.stringify({
              receiptNo: 'RCP-20261115-000101',
              issuedAt: '2026-11-15T13:30:10Z',
              paymentId: 55,
              sessionId: 101,
              plate: 'ABC123',
              ticketCode: 'TKT-7F3C2A-0101',
              lotName: 'Saddar',
              slotLabel: 'S1-02',
              entryAt: '2026-11-15T11:30:00Z',
              exitAt: '2026-11-15T13:30:00Z',
              durationMinutes: 120,
              tariffType: 'PEAK',
              amountPaisa: 13000,
              method: 'CARD_SIM',
              gatewayRef: 'SIM-GW-8F12A4',
            }),
            { status: 200, headers: { 'Content-Type': 'application/json' } }
          );
        }
        return new Response('[]', { status: 200, headers: { 'Content-Type': 'application/json' } });
      })
    );

    render(
      <MemoryRouter initialEntries={['/receipt/RCP-20261115-000101']}>
        <AppProvider>
          <AppRoutes />
        </AppProvider>
      </MemoryRouter>
    );

    expect(await screen.findByText('RCP-20261115-000101')).toBeInTheDocument();
    expect(screen.getByText('ABC123')).toBeInTheDocument();
    expect(screen.getByText('S1-02')).toBeInTheDocument();
    expect(screen.getByText('120 minutes')).toBeInTheDocument();
    expect(screen.getByText('Rs 130.00')).toBeInTheDocument();
    expect(screen.getByText('SIM-GW-8F12A4')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: /Print Receipt/i })).toBeInTheDocument();
  });
});
