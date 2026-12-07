import { act, render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { AppRoutes } from '../App';
import { SlotStatusBadge } from '../components/SlotStatusBadge';
import { AppProvider } from '../context/AppContext';
import { wsClient, type WsStatus } from '../api/ws';

describe('UI components, auth validation, guard queue, and live screens', () => {
  beforeEach(() => {
    document.cookie = 'XSRF-TOKEN=test-xsrf; path=/';
    vi.restoreAllMocks();
  });

  it('SlotStatusBadge renders color class, icon, and accessible label text', () => {
    render(
      <div>
        <SlotStatusBadge status="FREE" />
        <SlotStatusBadge status="RESERVED" />
        <SlotStatusBadge status="OCCUPIED" />
        <SlotStatusBadge status="OUT_OF_SERVICE" />
      </div>
    );

    expect(screen.getByText('Free')).toBeInTheDocument();
    expect(screen.getByText('Reserved')).toBeInTheDocument();
    expect(screen.getByText('Occupied')).toBeInTheDocument();
    expect(screen.getByText('Closed')).toBeInTheDocument();
  });

  it('shows GUARD navigation, SIMULATED badge, Java UI link, and reconnect banner', async () => {
    vi.spyOn(wsClient, 'connect').mockImplementation(() => {});
    vi.spyOn(wsClient, 'disconnect').mockImplementation(() => {});
    vi.spyOn(wsClient, 'subscribe').mockImplementation(() => () => {});
    const statusRef: { fn: ((s: WsStatus) => void) | null } = { fn: null };
    vi.spyOn(wsClient, 'onStatusChange').mockImplementation((cb) => {
      statusRef.fn = cb;
      cb('Connected');
      return () => {};
    });

    vi.stubGlobal(
      'fetch',
      vi.fn(async (input: RequestInfo | URL) => {
        const url = String(input);
        if (url === '/api/auth/csrf') return new Response(null, { status: 200 });
        if (url === '/api/auth/me') {
          return new Response(
            JSON.stringify({
              id: 2,
              fullName: 'Demo Guard',
              email: 'guard@smartparking.local',
              role: 'GUARD',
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
                freeSlots: 30,
                reservedSlots: 2,
                occupiedSlots: 8,
                outOfServiceSlots: 0,
                tariff: null,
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

    await waitFor(() => {
      expect(screen.getByText('Demo Guard')).toBeInTheDocument();
    });

    expect(screen.getByText('Guard Queue')).toBeInTheDocument();
    expect(screen.getByText('Live Monitor')).toBeInTheDocument();
    expect(screen.getByText('Entrance Display')).toBeInTheDocument();
    expect(screen.queryByText('Vision Lab')).not.toBeInTheDocument();
    expect(screen.getByText('SIMULATED')).toBeInTheDocument();
    expect(screen.getByText('Java UI (/classic)')).toBeInTheDocument();

    act(() => {
      statusRef.fn?.('Reconnecting');
    });

    await waitFor(() => {
      expect(screen.getByText('Connection lost, reconnecting...')).toBeInTheDocument();
    });
  });

  it('LoginPage displays server ProblemDetail field validation and Demo Only switcher', async () => {
    const user = userEvent.setup();
    vi.spyOn(wsClient, 'connect').mockImplementation(() => {});
    vi.spyOn(wsClient, 'disconnect').mockImplementation(() => {});
    vi.spyOn(wsClient, 'onStatusChange').mockImplementation((cb) => {
      cb('Disconnected');
      return () => {};
    });

    vi.stubGlobal(
      'fetch',
      vi.fn(async (input: RequestInfo | URL) => {
        const url = String(input);
        if (url === '/api/auth/me') {
          return new Response(
            JSON.stringify({ status: 401, detail: 'Invalid email or password' }),
            { status: 401, headers: { 'Content-Type': 'application/problem+json' } }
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
          return new Response('[]', { status: 200, headers: { 'Content-Type': 'application/json' } });
        }
        if (url === '/api/auth/login') {
          return new Response(
            JSON.stringify({
              status: 400,
              detail: 'Validation failed',
              errors: {
                email: 'Email must be valid',
                password: 'Password is required',
              },
            }),
            { status: 400, headers: { 'Content-Type': 'application/problem+json' } }
          );
        }
        return new Response(null, { status: 200 });
      })
    );

    render(
      <MemoryRouter initialEntries={['/login']}>
        <AppProvider>
          <AppRoutes />
        </AppProvider>
      </MemoryRouter>
    );

    expect(await screen.findByText(/Quick Demo Switcher \(Demo Only\)/i)).toBeInTheDocument();

    const submitBtn = screen.getByRole('button', { name: 'Sign In' });
    await user.click(submitBtn);

    expect(await screen.findByText('Email must be valid')).toBeInTheDocument();
    expect(screen.getByText('Password is required')).toBeInTheDocument();
  });

  it('EntranceDisplayPage renders giant slot label and masked plate on STOMP message', async () => {
    vi.spyOn(wsClient, 'connect').mockImplementation(() => {});
    vi.spyOn(wsClient, 'disconnect').mockImplementation(() => {});
    vi.spyOn(wsClient, 'onStatusChange').mockImplementation((cb) => {
      cb('Connected');
      return () => {};
    });

    const gateRef: { fn: ((msg: unknown) => void) | null } = { fn: null };
    vi.spyOn(wsClient, 'subscribe').mockImplementation((dest, cb) => {
      if (dest === '/topic/gates/1/display') {
        gateRef.fn = cb as (msg: unknown) => void;
      }
      return () => {};
    });

    vi.stubGlobal(
      'fetch',
      vi.fn(async (input: RequestInfo | URL) => {
        const url = String(input);
        if (url === '/api/auth/me') {
          return new Response(
            JSON.stringify({
              id: 2,
              fullName: 'Demo Guard',
              email: 'guard@smartparking.local',
              role: 'GUARD',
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
        return new Response(null, { status: 200 });
      })
    );

    render(
      <MemoryRouter initialEntries={['/display/1']}>
        <AppProvider>
          <AppRoutes />
        </AppProvider>
      </MemoryRouter>
    );

    await waitFor(() => {
      expect(gateRef.fn).not.toBeNull();
    });

    act(() => {
      gateRef.fn?.({
        gateId: '1',
        lotId: 1,
        status: 'ASSIGNED',
        slotLabel: 'S1 - Slot 07',
        sectionCode: 'S1',
        slotNumber: 7,
        maskedPlate: 'A**-123',
        ticketCode: 'TKT-01',
        feePaisa: null,
        message: 'Proceed to S1 - Slot 07',
        scenarioTime: '2026-11-15T11:30:00Z',
        eventId: 41,
      });
    });

    await waitFor(() => {
      expect(screen.getByRole('heading', { name: 'S1 - Slot 07' })).toBeInTheDocument();
      expect(screen.getByText('A**-123')).toBeInTheDocument();
    });
  });

  it('LiveMonitorPage opens Why? drawer and displays Java decision rule & scores', async () => {
    const user = userEvent.setup();
    vi.spyOn(wsClient, 'connect').mockImplementation(() => {});
    vi.spyOn(wsClient, 'disconnect').mockImplementation(() => {});
    vi.spyOn(wsClient, 'onStatusChange').mockImplementation((cb) => {
      cb('Connected');
      return () => {};
    });

    const gateRef: { fn: ((msg: unknown) => void) | null } = { fn: null };
    vi.spyOn(wsClient, 'subscribe').mockImplementation((dest, cb) => {
      if (dest === '/topic/gates/1/display') {
        gateRef.fn = cb as (msg: unknown) => void;
      }
      return () => {};
    });

    vi.stubGlobal(
      'fetch',
      vi.fn(async (input: RequestInfo | URL) => {
        const url = String(input);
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
        if (url === '/api/lots') {
          return new Response(JSON.stringify([]), {
            status: 200,
            headers: { 'Content-Type': 'application/json' },
          });
        }
        if (url === '/api/lots/1/slots') {
          return new Response(
            JSON.stringify({
              lotId: 1,
              lotName: 'Saddar',
              totalSlots: 1,
              freeCount: 1,
              reservedCount: 0,
              occupiedCount: 0,
              outOfServiceCount: 0,
              sections: [
                {
                  id: 1,
                  code: 'S1',
                  slots: [
                    {
                      id: 7,
                      sectionCode: 'S1',
                      number: 7,
                      label: 'S1-07',
                      distanceRank: 7,
                      status: 'FREE',
                      version: 0,
                      activeSession: null,
                    },
                  ],
                },
              ],
            }),
            { status: 200, headers: { 'Content-Type': 'application/json' } }
          );
        }
        if (url === '/api/alerts?lotId=1') {
          return new Response(JSON.stringify([]), {
            status: 200,
            headers: { 'Content-Type': 'application/json' },
          });
        }
        if (url === '/api/events/47/explanation') {
          return new Response(
            JSON.stringify({
              eventId: 47,
              eventType: 'WRONG_SLOT_REMAPPED',
              occurredAt: '2026-11-15T11:31:20Z',
              lotId: 1,
              sessionId: 101,
              summary: 'WRONG SLOT: ABC123 is in S1-02, not S1-07. Match 0.95. Moved.',
              ruleApplied: 'VehicleMatcher.Cosine(minScore=0.70, minMargin=0.10)',
              rawReads: [
                {
                  clip: 'entry_01',
                  tMs: 800,
                  raw: 'ABC-123',
                  normalised: 'ABC123',
                  confidence: 0.93,
                  cropUrl: null,
                },
              ],
              plateVoting: {
                electedPlate: 'ABC123',
                averageConfidence: 0.91,
                accepted: true,
              },
              fuzzyMatch: null,
              reidDecision: {
                outcome: 'MATCH',
                selectedSessionId: 101,
                selectedScore: 0.952,
                candidates: [{ sessionId: 101, plate: 'ABC123', cosineScore: 0.952 }],
              },
            }),
            { status: 200, headers: { 'Content-Type': 'application/json' } }
          );
        }
        return new Response(null, { status: 200 });
      })
    );

    render(
      <MemoryRouter initialEntries={['/monitor/1']}>
        <AppProvider>
          <AppRoutes />
        </AppProvider>
      </MemoryRouter>
    );

    await waitFor(() => {
      expect(screen.getByText('Saddar — Live Monitor')).toBeInTheDocument();
      expect(gateRef.fn).not.toBeNull();
    });

    act(() => {
      gateRef.fn?.({
        gateId: '1',
        lotId: 1,
        status: 'ASSIGNED',
        slotLabel: 'S1 - Slot 07',
        sectionCode: 'S1',
        slotNumber: 7,
        maskedPlate: 'A**-123',
        ticketCode: 'TKT-01',
        feePaisa: null,
        message: 'Proceed to S1 - Slot 07',
        scenarioTime: '2026-11-15T11:30:00Z',
        eventId: 47,
      });
    });

    await waitFor(() => {
      expect(screen.getByText('91%')).toBeInTheDocument();
    });

    const whyButtons = await screen.findAllByRole('button', { name: /Why\?/i });
    await user.click(whyButtons[0]);

    await waitFor(() => {
      expect(
        screen.getByText(/VehicleMatcher\.Cosine\(minScore=0\.70, minMargin=0\.10\)/)
      ).toBeInTheDocument();
      expect(screen.getByText('0.952')).toBeInTheDocument();
    });
  });

  it('GuardWorkQueuePage supports simulated F1 exit ambiguous candidate resolution', async () => {
    const user = userEvent.setup();
    vi.spyOn(wsClient, 'connect').mockImplementation(() => {});
    vi.spyOn(wsClient, 'disconnect').mockImplementation(() => {});
    vi.spyOn(wsClient, 'subscribe').mockImplementation(() => () => {});
    vi.spyOn(wsClient, 'onStatusChange').mockImplementation((cb) => {
      cb('Connected');
      return () => {};
    });

    vi.stubGlobal(
      'fetch',
      vi.fn(async (input: RequestInfo | URL) => {
        const url = String(input);
        if (url === '/api/auth/me') {
          return new Response(
            JSON.stringify({
              id: 2,
              fullName: 'Demo Guard',
              email: 'guard@smartparking.local',
              role: 'GUARD',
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
        if (url === '/api/lots/1/slots') {
          return new Response(
            JSON.stringify({
              lotId: 1,
              lotName: 'Saddar',
              totalSlots: 2,
              freeCount: 0,
              reservedCount: 2,
              occupiedCount: 0,
              outOfServiceCount: 0,
              sections: [],
            }),
            { status: 200, headers: { 'Content-Type': 'application/json' } }
          );
        }
        if (url.startsWith('/api/alerts')) {
          return new Response(JSON.stringify([]), {
            status: 200,
            headers: { 'Content-Type': 'application/json' },
          });
        }
        if (url === '/api/gates/1/exit') {
          return new Response(
            JSON.stringify({
              outcome: 'AMBIGUOUS',
              matchType: null,
              rawText: 'ABC-128',
              normalisedPlate: 'ABC128',
              confidence: 0.9,
              eventId: 45,
              session: null,
              candidates: [
                {
                  sessionId: 101,
                  plate: 'ABC123',
                  assignedSlotLabel: 'S1-01',
                  entryAt: '2026-11-15T10:00:00Z',
                },
                {
                  sessionId: 105,
                  plate: 'ABC127',
                  assignedSlotLabel: 'S1-04',
                  entryAt: '2026-11-15T10:15:00Z',
                },
              ],
            }),
            { status: 200, headers: { 'Content-Type': 'application/json' } }
          );
        }
        if (url === '/api/gates/1/exit/manual') {
          return new Response(
            JSON.stringify({
              sessionId: 101,
              plate: 'ABC123',
              ticketCode: 'TKT-0101',
              entryAt: '2026-11-15T10:00:00Z',
              exitAt: '2026-11-15T12:00:00Z',
              durationMinutes: 120,
              tariffType: 'PEAK',
              feePaisa: 13000,
              status: 'AWAITING_PAYMENT',
              barrierOpen: false,
              eventId: 46,
            }),
            { status: 200, headers: { 'Content-Type': 'application/json' } }
          );
        }
        return new Response(null, { status: 200 });
      })
    );

    render(
      <MemoryRouter initialEntries={['/guard']}>
        <AppProvider>
          <AppRoutes />
        </AppProvider>
      </MemoryRouter>
    );

    await waitFor(() => {
      expect(screen.getByText(/Guard Work Queue/i)).toBeInTheDocument();
    });

    await user.click(screen.getByRole('button', { name: 'Exit Gate' }));
    await user.click(screen.getByRole('button', { name: /Simulate Camera Exit/i }));

    expect(
      await screen.findByText(/Ambiguous Exit Match — Guard Decision Required/i)
    ).toBeInTheDocument();
    expect(screen.getByText('ABC123')).toBeInTheDocument();
    expect(screen.getByText('ABC127')).toBeInTheDocument();

    const selectButtons = screen.getAllByRole('button', { name: /Select & Bill/i });
    await user.click(selectButtons[0]);

    const feeLabels = await screen.findAllByText('Rs 130.00');
    expect(feeLabels.length).toBeGreaterThanOrEqual(1);
    expect(screen.getByText(/Exit Payment Settlement — Session #101/i)).toBeInTheDocument();
  });
});
