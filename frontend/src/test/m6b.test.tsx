import { act, fireEvent, render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { MemoryRouter } from 'react-router-dom';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { AppRoutes } from '../App';
import { AppProvider } from '../context/AppContext';
import { syncVideoElement } from '../pages/LiveMonitorPage';
import { wsClient } from '../api/ws';
import type { ReplayTickMessage } from '../types/api';

function mockAdminWs() {
  vi.spyOn(wsClient, 'connect').mockImplementation(() => {});
  vi.spyOn(wsClient, 'disconnect').mockImplementation(() => {});
  vi.spyOn(wsClient, 'onStatusChange').mockImplementation((cb) => {
    cb('Connected');
    return () => {};
  });
}

describe('Milestone M6b (Vision Lab 4-step wizard + Synchronized Live Monitor)', () => {
  beforeEach(() => {
    document.cookie = 'XSRF-TOKEN=test-xsrf; path=/';
    vi.restoreAllMocks();
  });

  it('syncVideoElement seeks only when drift exceeds 400 ms and respects RUNNING/PAUSED', () => {
    const playSpy = vi.fn().mockResolvedValue(undefined);
    const pauseSpy = vi.fn();
    let currentTimeVal = 4.2;
    let pausedVal = true;
    let playbackRateVal = 1;

    const fakeVideo = {
      get currentTime() {
        return currentTimeVal;
      },
      set currentTime(v: number) {
        currentTimeVal = v;
      },
      get paused() {
        return pausedVal;
      },
      get playbackRate() {
        return playbackRateVal;
      },
      set playbackRate(v: number) {
        playbackRateVal = v;
      },
      play: () => {
        pausedVal = false;
        return playSpy();
      },
      pause: () => {
        pausedVal = true;
        pauseSpy();
      },
    } as unknown as HTMLVideoElement;

    const smallDriftTick: ReplayTickMessage = {
      runId: 3,
      jobId: 1,
      clip: 'lot_01',
      clipKind: 'LOT',
      positionMs: 4400, // drift = 200ms <= 400ms -> should NOT seek
      durationMs: 12000,
      speed: 2.0,
      state: 'RUNNING',
      scenarioTime: '2026-11-15T11:31:20Z',
    };

    syncVideoElement(fakeVideo, smallDriftTick, true);
    expect(currentTimeVal).toBe(4.2);
    expect(playbackRateVal).toBe(2.0);
    expect(playSpy).toHaveBeenCalledTimes(1);

    const largeDriftTick: ReplayTickMessage = {
      ...smallDriftTick,
      positionMs: 6000, // drift = 1800ms > 400ms -> MUST seek to 6.0s
    };
    syncVideoElement(fakeVideo, largeDriftTick, true);
    expect(currentTimeVal).toBe(6);

    const pausedTick: ReplayTickMessage = {
      ...largeDriftTick,
      state: 'PAUSED',
    };
    syncVideoElement(fakeVideo, pausedTick, true);
    expect(pauseSpy).toHaveBeenCalled();
  });

  it('VisionLabPage completes polygon annotation and results import across steps', async () => {
    const user = userEvent.setup();
    mockAdminWs();
    vi.spyOn(wsClient, 'subscribe').mockImplementation(() => () => {});
    let savedSlotsBody: unknown = null;

    const sampleJob = {
      id: 1,
      jobKey: '7f3c2a',
      lotId: 1,
      status: 'EXPORTED',
      createdAt: '2026-11-15T10:00:00Z',
      resultsSha256: null,
      failureReason: null,
      versions: null,
      clips: [
        {
          id: 10,
          clipKey: 'lot_01',
          kind: 'LOT',
          scenarioStart: '2026-11-15T11:31:00Z',
          previewUrl: '/media/7f3c2a/clips/lot_01.mp4',
          slots: [],
        },
      ],
    };

    let currentStatus = 'EXPORTED';
    vi.stubGlobal(
      'fetch',
      vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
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
        if (url === '/api/vision/jobs') {
          return new Response(
            JSON.stringify([{ ...sampleJob, status: currentStatus }]),
            { status: 200, headers: { 'Content-Type': 'application/json' } }
          );
        }
        if (url === '/api/vision/jobs/1') {
          return new Response(
            JSON.stringify({ ...sampleJob, status: currentStatus }),
            { status: 200, headers: { 'Content-Type': 'application/json' } }
          );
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
        if (url === '/api/vision/jobs/1/clips/lot_01/slots' && init?.method === 'PUT') {
          savedSlotsBody = JSON.parse(String(init.body));
          return new Response(JSON.stringify([]), {
            status: 200,
            headers: { 'Content-Type': 'application/json' },
          });
        }
        if (url === '/api/vision/jobs/1/results' && init?.method === 'POST') {
          currentStatus = 'READY';
          return new Response(
            JSON.stringify({
              jobId: 1,
              jobKey: '7f3c2a',
              status: 'READY',
              idempotent: false,
              resultsSha256: 'abc123def',
              counts: { plateReads: 5, fingerprints: 2, occupancy: 10 },
              versions: { rfdetr: '1.13.0', paddleocr: '3.8.0' },
            }),
            { status: 200, headers: { 'Content-Type': 'application/json' } }
          );
        }
        return new Response('[]', { status: 200, headers: { 'Content-Type': 'application/json' } });
      })
    );

    render(
      <MemoryRouter initialEntries={['/vision']}>
        <AppProvider>
          <AppRoutes />
        </AppProvider>
      </MemoryRouter>
    );

    expect(await screen.findByText(/Clips in 7f3c2a/i)).toBeInTheDocument();

    // Step 2: Polygon annotation
    await user.click(screen.getByRole('tab', { name: /2\. Slots/i }));
    const stage = await screen.findByTestId('slot-polygon-stage');
    vi.spyOn(stage, 'getBoundingClientRect').mockReturnValue({
      left: 0,
      top: 0,
      width: 1000,
      height: 500,
      right: 1000,
      bottom: 500,
      x: 0,
      y: 0,
      toJSON: () => {},
    });

    fireEvent.click(stage, { clientX: 100, clientY: 100 });
    fireEvent.click(stage, { clientX: 300, clientY: 100 });
    fireEvent.click(stage, { clientX: 300, clientY: 300 });
    fireEvent.click(stage, { clientX: 100, clientY: 300 });

    await user.click(screen.getByRole('button', { name: /Save S1-07 Polygon/i }));
    await waitFor(() => {
      expect(savedSlotsBody).toEqual({
        slots: [
          {
            slot: 'S1-07',
            polygon: [
              [0.1, 0.2],
              [0.3, 0.2],
              [0.3, 0.6],
              [0.1, 0.6],
            ],
          },
        ],
      });
    });

    // Step 3: Colab package
    await user.click(screen.getByRole('tab', { name: /3\. Process in Colab/i }));
    expect(screen.getByText(/inference\/colab\/vision_batch\.ipynb/i)).toBeInTheDocument();

    // Step 4: Upload results zip
    await user.click(screen.getByRole('tab', { name: /4\. Import & Play/i }));
    const fileInput = screen.getByLabelText(/Upload/i);
    const zipFile = new File(['zip'], 'results_7f3c2a.zip', { type: 'application/zip' });
    await user.upload(fileInput, zipFile);
    await user.click(screen.getByRole('button', { name: /Import Results Zip/i }));

    expect(await screen.findByText(/Validation Report — 7f3c2a \(READY\)/i)).toBeInTheDocument();
    expect(screen.getByRole('button', { name: /Open in Live Monitor/i })).toBeInTheDocument();
  });

  it('LiveMonitorPage handles replay controls, video src sync, and live slot polygon colors', async () => {
    const user = userEvent.setup();
    mockAdminWs();
    const subs: Record<string, (msg: unknown) => void> = {};
    vi.spyOn(wsClient, 'subscribe').mockImplementation((dest, cb) => {
      subs[dest] = cb as (msg: unknown) => void;
      return () => {};
    });

    let pausedCalled = false;
    vi.stubGlobal(
      'fetch',
      vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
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
        if (url === '/api/vision/jobs') {
          return new Response(JSON.stringify([]), {
            status: 200,
            headers: { 'Content-Type': 'application/json' },
          });
        }
        if (url === '/api/vision/jobs/1') {
          return new Response(
            JSON.stringify({
              id: 1,
              jobKey: '7f3c2a',
              lotId: 1,
              status: 'READY',
              createdAt: '2026-11-15T10:00:00Z',
              resultsSha256: 'abc',
              failureReason: null,
              versions: {},
              clips: [
                {
                  id: 10,
                  clipKey: 'lot_01',
                  kind: 'LOT',
                  scenarioStart: '2026-11-15T11:31:00Z',
                  previewUrl: '/media/7f3c2a/clips/lot_01.mp4',
                  slots: [
                    {
                      slot: 'S1-07',
                      polygon: [
                        [0.1, 0.45],
                        [0.38, 0.45],
                        [0.38, 0.72],
                        [0.1, 0.72],
                      ],
                    },
                  ],
                },
              ],
            }),
            { status: 200, headers: { 'Content-Type': 'application/json' } }
          );
        }
        if (url === '/api/replay-runs/3') {
          return new Response(
            JSON.stringify({
              id: 3,
              jobId: 1,
              state: 'RUNNING',
              speed: 1,
              startedAt: '2026-11-15T11:30:00Z',
              finishedAt: null,
            }),
            { status: 200, headers: { 'Content-Type': 'application/json' } }
          );
        }
        if (url === '/api/replay-runs/3/pause' && init?.method === 'POST') {
          pausedCalled = true;
          return new Response(
            JSON.stringify({
              id: 3,
              jobId: 1,
              state: 'PAUSED',
              speed: 1,
              startedAt: '2026-11-15T11:30:00Z',
              finishedAt: null,
            }),
            { status: 200, headers: { 'Content-Type': 'application/json' } }
          );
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
        return new Response('[]', { status: 200, headers: { 'Content-Type': 'application/json' } });
      })
    );

    render(
      <MemoryRouter initialEntries={['/monitor/1?runId=3&jobId=1']}>
        <AppProvider>
          <AppRoutes />
        </AppProvider>
      </MemoryRouter>
    );

    const poly = await screen.findByTestId('slot-poly-S1-07');
    expect(poly).toHaveAttribute('data-slot-status', 'FREE');

    act(() => {
      subs['/topic/lots/1/slots']?.({
        lotId: 1,
        freeCount: 0,
        reservedCount: 0,
        occupiedCount: 1,
        outOfServiceCount: 0,
        updatedAt: '2026-11-15T11:31:20Z',
        changedSlots: [
          {
            slotId: 7,
            label: 'S1-07',
            status: 'OCCUPIED',
            sessionId: 101,
            plate: 'ABC123',
          },
        ],
      });
    });

    await waitFor(() => {
      expect(screen.getByTestId('slot-poly-S1-07')).toHaveAttribute(
        'data-slot-status',
        'OCCUPIED'
      );
    });

    act(() => {
      subs['/topic/replay/3']?.({
        runId: 3,
        jobId: 1,
        clip: 'entry_01',
        clipKind: 'ENTRY',
        positionMs: 1200,
        durationMs: 5000,
        speed: 1,
        state: 'RUNNING',
        scenarioTime: '2026-11-15T11:30:01Z',
      });
    });

    const gateVideo = await screen.findByTestId('gate-replay-video');
    expect(gateVideo).toHaveAttribute('src', '/media/7f3c2a/video/entry_01.mp4');

    await user.click(screen.getByRole('button', { name: /Pause/i }));
    expect(pausedCalled).toBe(true);
  });
});
