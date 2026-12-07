import { useCallback, useEffect, useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import {
  AlertCircle,
  Camera,
  CheckCircle2,
  HelpCircle,
  RefreshCw,
  ShieldAlert,
  Tv,
  Video,
} from 'lucide-react';
import { alertsApi, ApiError, eventsApi, lotsApi } from '../api/client';
import { wsClient } from '../api/ws';
import { ExplanationPanel } from '../components/ExplanationPanel';
import { SlotStatusBadge } from '../components/SlotStatusBadge';
import { useApp } from '../context/AppContext';
import type {
  AlertTopicEvent,
  EventExplanation,
  GateDisplayEvent,
  LotSlotsResponse,
  SlotTopicEvent,
} from '../types/api';
import { formatConfidence, formatKarachiTime, formatPaisa } from '../utils/format';

interface FeedEntry {
  key: string;
  time: string;
  tag: string;
  summary: string;
  eventId: number | null;
  severity?: string;
}

export function LiveMonitorPage() {
  const { lotId: lotParam = '1' } = useParams();
  const lotId = Number(lotParam) || 1;
  const gateId = String(lotId);

  const { user, setSelectedLotId, isReplayMode, scenarioTime, updateScenarioTime } = useApp();

  const [lotSlots, setLotSlots] = useState<LotSlotsResponse | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [latestGate, setLatestGate] = useState<GateDisplayEvent | null>(null);
  const [latestExplanation, setLatestExplanation] = useState<EventExplanation | null>(null);
  const [feed, setFeed] = useState<FeedEntry[]>([]);
  const [whyEventId, setWhyEventId] = useState<number | null>(null);

  useEffect(() => {
    const eid = latestGate?.eventId;
    if (!eid) {
      setLatestExplanation(null);
      return;
    }
    let cancelled = false;
    eventsApi
      .explanation(eid)
      .then((exp) => {
        if (!cancelled) setLatestExplanation(exp);
      })
      .catch(() => {
        if (!cancelled) setLatestExplanation(null);
      });
    return () => {
      cancelled = true;
    };
  }, [latestGate?.eventId]);

  useEffect(() => {
    setSelectedLotId(lotId);
  }, [lotId, setSelectedLotId]);

  const appendFeed = useCallback((entry: FeedEntry) => {
    setFeed((prev) => [entry, ...prev].slice(0, 40));
  }, []);

  const loadMonitorData = useCallback(async () => {
    if (!user || (user.role !== 'GUARD' && user.role !== 'ADMIN')) return;
    setLoading(true);
    setError(null);
    try {
      const [slotsData, alertsData] = await Promise.all([
        lotsApi.slots(lotId),
        alertsApi.list({ lotId }),
      ]);
      setLotSlots(slotsData);
      setFeed((prev) => {
        if (prev.length > 0) return prev;
        return alertsData.slice(0, 20).map((a) => ({
          key: `alert-init-${a.id}`,
          time: a.createdAt,
          tag: a.type,
          summary: a.message,
          eventId: null,
          severity: a.severity,
        }));
      });
    } catch (err) {
      setError(
        err instanceof ApiError ? err.detail : 'Unable to load Live Monitor data'
      );
    } finally {
      setLoading(false);
    }
  }, [lotId, user]);

  useEffect(() => {
    setFeed([]);
    setLatestGate(null);
    void loadMonitorData();
  }, [loadMonitorData]);

  useEffect(() => {
    if (!user || (user.role !== 'GUARD' && user.role !== 'ADMIN')) return;

    const unsubSlots = wsClient.subscribe<SlotTopicEvent>(
      `/topic/lots/${lotId}/slots`,
      (msg) => {
        if (msg.updatedAt) {
          updateScenarioTime(msg.updatedAt);
        }
        setLotSlots((prev) => {
          if (!prev) return prev;
          const byId = new Map(msg.changedSlots.map((c) => [c.slotId, c]));
          return {
            ...prev,
            freeCount: msg.freeCount,
            reservedCount: msg.reservedCount,
            occupiedCount: msg.occupiedCount,
            outOfServiceCount: msg.outOfServiceCount,
            sections: prev.sections.map((sec) => ({
              ...sec,
              slots: sec.slots.map((slot) => {
                const changed = byId.get(slot.id);
                if (!changed) return slot;
                return {
                  ...slot,
                  status: changed.status,
                  activeSession: changed.sessionId
                    ? {
                        id: changed.sessionId,
                        plate: changed.plate,
                        ticketCode: slot.activeSession?.ticketCode ?? '',
                        status: 'ACTIVE',
                        assignedSlotId: slot.id,
                        actualSlotId: changed.status === 'OCCUPIED' ? slot.id : null,
                        entryAt: slot.activeSession?.entryAt ?? msg.updatedAt,
                        parkedAt:
                          changed.status === 'OCCUPIED' ? msg.updatedAt : null,
                        source: slot.activeSession?.source ?? 'SIMULATED',
                      }
                    : null,
                };
              }),
            })),
          };
        });

        for (const ch of msg.changedSlots) {
          appendFeed({
            key: `slot-${ch.slotId}-${msg.updatedAt}-${Math.random()}`,
            time: msg.updatedAt,
            tag: `SLOT ${ch.label}`,
            summary: `${ch.label} is now ${ch.status}${
              ch.plate ? ` (${ch.plate})` : ''
            }`,
            eventId: null,
          });
        }
      }
    );

    const unsubDisplay = wsClient.subscribe<GateDisplayEvent>(
      `/topic/gates/${gateId}/display`,
      (msg) => {
        setLatestGate(msg);
        if (msg.scenarioTime) {
          updateScenarioTime(msg.scenarioTime);
        }
        appendFeed({
          key: `gate-${msg.gateId}-${msg.scenarioTime}-${msg.eventId ?? Math.random()}`,
          time: msg.scenarioTime,
          tag: `GATE ${msg.status}`,
          summary: `${msg.maskedPlate ?? msg.ticketCode ?? 'Vehicle'}: ${msg.message}${
            msg.feePaisa !== null ? ` (${formatPaisa(msg.feePaisa)})` : ''
          }`,
          eventId: msg.eventId,
        });
      }
    );

    const unsubAlerts = wsClient.subscribe<AlertTopicEvent>('/topic/alerts', (msg) => {
      if (msg.lotId !== lotId) return;
      appendFeed({
        key: `alert-${msg.id}-${msg.createdAt}`,
        time: msg.createdAt,
        tag: msg.type,
        summary: msg.message,
        eventId: msg.eventId,
        severity: msg.severity,
      });
    });

    return () => {
      unsubSlots();
      unsubDisplay();
      unsubAlerts();
    };
  }, [appendFeed, gateId, lotId, updateScenarioTime, user]);

  if (!user || (user.role !== 'GUARD' && user.role !== 'ADMIN')) {
    return (
      <div className="card stack-2" style={{ maxWidth: '560px', margin: '24px auto' }}>
        <div className="row-wrap">
          <ShieldAlert size={24} color="#991b1b" aria-hidden="true" />
          <h1 className="card-title">Guard or Admin Role Required</h1>
        </div>
        <p style={{ margin: 0 }}>
          Live Monitor exposes real-time slot occupancy and vehicle plate events for
          signed-in GUARD and ADMIN users.
        </p>
        <div className="row-wrap">
          <Link to="/login" className="btn btn-primary">
            Sign In
          </Link>
          <Link to="/" className="btn btn-secondary">
            Lots Overview
          </Link>
        </div>
      </div>
    );
  }

  return (
    <div className="stack-3">
      {/* Monitor Header Bar */}
      <div className="card">
        <div className="row-wrap" style={{ justifyContent: 'space-between' }}>
          <div className="row-wrap">
            <h1 className="page-title" style={{ fontSize: '24px' }}>
              {lotSlots?.lotName ?? `Lot #${lotId}`} — Live Monitor
            </h1>
            <span
              className={`pill ${
                isReplayMode ? 'pill-mode-replay' : 'pill-mode-simulated'
              }`}
            >
              {isReplayMode ? 'REPLAY' : 'SIMULATED'}
            </span>
            <span className="pill pill-clock">
              Scenario time {formatKarachiTime(scenarioTime)} PKT
            </span>
          </div>

          <div className="row-wrap">
            <span className="field-hint">
              Replay video controls enable in M6b
            </span>
            <Link to={`/display/${gateId}`} className="btn btn-secondary btn-sm">
              <Tv size={15} aria-hidden="true" />
              <span>Entrance Display</span>
            </Link>
            {user.role === 'GUARD' && (
              <Link to="/guard" className="btn btn-primary btn-sm">
                Guard Queue
              </Link>
            )}
            <button
              type="button"
              className="btn btn-secondary btn-sm"
              onClick={() => void loadMonitorData()}
              disabled={loading}
            >
              <RefreshCw size={15} aria-hidden="true" />
              <span>Refresh</span>
            </button>
          </div>
        </div>
      </div>

      {error && (
        <div className="banner-error" role="alert">
          <AlertCircle size={18} aria-hidden="true" />
          <span>{error}</span>
        </div>
      )}

      {/* Top Grid: Gate Camera Placeholder + Latest Plate Read Card */}
      <div className="grid-2">
        <section className="card stack-2" aria-label="Gate camera preview">
          <div className="card-header" style={{ marginBottom: 0 }}>
            <div className="row-wrap">
              <Video size={20} color="#1d4ed8" aria-hidden="true" />
              <h2 className="card-title">Gate Camera Feed</h2>
            </div>
            <span className="pill pill-ws-disconnected">M3 Live State</span>
          </div>
          <div
            style={{
              minHeight: '190px',
              background: 'var(--surface-subtle)',
              border: '1px dashed var(--border)',
              borderRadius: 'var(--radius)',
              display: 'flex',
              flexDirection: 'column',
              alignItems: 'center',
              justifyContent: 'center',
              padding: '24px',
              textAlign: 'center',
              gap: '8px',
            }}
          >
            <Camera size={32} color="#475569" aria-hidden="true" />
            <strong>Gate Video Player Reserved for M6b</strong>
            <span className="field-hint">
              In Milestone M3, gate reads arrive live from Java&apos;s{' '}
              <code>SimulatedPlateRecognizer</code> and manual overrides via STOMP.
            </span>
          </div>
        </section>

        <section className="card stack-2" aria-label="Latest plate read">
          <div className="card-header" style={{ marginBottom: 0 }}>
            <h2 className="card-title">Plate Read &amp; Java Decision</h2>
            {latestGate?.eventId !== null && latestGate?.eventId !== undefined && (
              <button
                type="button"
                className="btn btn-secondary btn-sm"
                onClick={() => setWhyEventId(latestGate.eventId)}
              >
                <HelpCircle size={15} aria-hidden="true" />
                <span>Why?</span>
              </button>
            )}
          </div>

          {latestGate ? (
            <div className="stack-2">
              <div
                style={{
                  display: 'flex',
                  alignItems: 'center',
                  justifyContent: 'space-between',
                  gap: '16px',
                  padding: '16px',
                  background: 'var(--surface-subtle)',
                  borderRadius: 'var(--radius)',
                  border: '1px solid var(--border-subtle)',
                }}
              >
                <div className="row-wrap" style={{ gap: '16px' }}>
                  {latestExplanation?.rawReads.find((r) => r.cropUrl)?.cropUrl ? (
                    <img
                      src={latestExplanation.rawReads.find((r) => r.cropUrl)!.cropUrl!}
                      alt="Latest plate crop"
                      style={{
                        width: '108px',
                        height: '44px',
                        objectFit: 'cover',
                        borderRadius: '6px',
                        border: '1px solid var(--border)',
                      }}
                    />
                  ) : (
                    <div
                      style={{
                        width: '108px',
                        height: '44px',
                        borderRadius: '6px',
                        border: '1px dashed var(--border)',
                        display: 'flex',
                        alignItems: 'center',
                        justifyContent: 'center',
                        fontSize: '12px',
                        color: 'var(--ink-muted)',
                      }}
                    >
                      No crop
                    </div>
                  )}
                  <div>
                    <div className="field-hint">Plate / Ticket</div>
                    <div style={{ fontSize: '26px', fontWeight: 800, letterSpacing: '0.06em' }}>
                      {latestGate.maskedPlate ?? latestGate.ticketCode ?? '--'}
                    </div>
                  </div>
                </div>
                <div className="stack-2" style={{ alignItems: 'flex-end', gap: '4px' }}>
                  <span className="pill pill-ws-connected">
                    <CheckCircle2 size={15} aria-hidden="true" />
                    <span>{latestGate.status}</span>
                  </span>
                  <span className="field-hint tabular">
                    Confidence:{' '}
                    <strong>
                      {formatConfidence(
                        latestExplanation?.plateVoting?.averageConfidence ??
                          latestExplanation?.rawReads[0]?.confidence
                      )}
                    </strong>
                  </span>
                </div>
              </div>

              <div>
                <strong>Java Decision:</strong> {latestGate.message}
              </div>
              <div className="row-wrap" style={{ justifyContent: 'space-between' }}>
                <span>
                  Assigned Slot:{' '}
                  <strong>{latestGate.slotLabel ?? 'None'}</strong>
                </span>
                {latestGate.feePaisa !== null && (
                  <span>
                    Fee: <strong>{formatPaisa(latestGate.feePaisa)}</strong>
                  </span>
                )}
              </div>
            </div>
          ) : (
            <div
              style={{
                minHeight: '190px',
                display: 'flex',
                flexDirection: 'column',
                justifyContent: 'center',
                gap: '8px',
              }}
            >
              <strong>Waiting for gate event on Gate #{gateId}</strong>
              <p className="field-hint" style={{ margin: 0 }}>
                Trigger an entry or exit from the Guard Queue to watch the plate read,
                confidence score, and slot assignment appear here live.
              </p>
            </div>
          )}
        </section>
      </div>

      {/* Live Slot Grid */}
      <section className="card stack-2" aria-label="Live slot grid">
        <div className="card-header" style={{ marginBottom: 0 }}>
          <h2 className="card-title">Live Slots</h2>
          {lotSlots && (
            <div className="row-wrap">
              <span className="slot-badge slot-badge-FREE">
                Free {lotSlots.freeCount} of {lotSlots.totalSlots}
              </span>
              <span className="slot-badge slot-badge-RESERVED">
                Reserved {lotSlots.reservedCount}
              </span>
              <span className="slot-badge slot-badge-OCCUPIED">
                Occupied {lotSlots.occupiedCount}
              </span>
              {lotSlots.outOfServiceCount > 0 && (
                <span className="slot-badge slot-badge-OUT_OF_SERVICE">
                  Closed {lotSlots.outOfServiceCount}
                </span>
              )}
            </div>
          )}
        </div>

        {loading && !lotSlots ? (
          <p>Loading live slots...</p>
        ) : !lotSlots ? (
          <p className="field-hint">No slot data available.</p>
        ) : (
          <div className="stack-3">
            {lotSlots.sections.map((section) => (
              <div key={section.id} className="stack-2">
                <h3
                  style={{
                    margin: 0,
                    fontSize: '16px',
                    color: 'var(--ink-secondary)',
                    borderBottom: '1px solid var(--border-subtle)',
                    paddingBottom: '4px',
                  }}
                >
                  Section {section.code}
                </h3>
                <div className="slots-grid">
                  {section.slots.map((slot) => (
                    <div key={slot.id} className="slot-tile">
                      <div className="slot-tile-head">
                        <span className="tabular">{slot.label}</span>
                        <span className="field-hint">R{slot.distanceRank}</span>
                      </div>
                      <SlotStatusBadge status={slot.status} compact />
                      {slot.activeSession && (
                        <div className="field-hint" style={{ fontSize: '13px' }}>
                          <strong>
                            {slot.activeSession.plate ?? slot.activeSession.ticketCode}
                          </strong>
                          <div>
                            {slot.activeSession.parkedAt ? 'Parked' : 'Assigned only'}
                          </div>
                        </div>
                      )}
                    </div>
                  ))}
                </div>
              </div>
            ))}
          </div>
        )}
      </section>

      {/* What just happened live feed */}
      <section className="card stack-2" aria-label="What just happened live feed">
        <div className="card-header" style={{ marginBottom: 0 }}>
          <h2 className="card-title">What just happened</h2>
          <span className="field-hint">
            Click &ldquo;Why?&rdquo; on any decision event to inspect Java&apos;s trace
          </span>
        </div>

        {feed.length === 0 ? (
          <p className="field-hint" style={{ margin: 0 }}>
            No events yet in this lot. Gate entries, slot observations, wrong-slot
            remappings, and exits appear here in real time.
          </p>
        ) : (
          <div className="feed-list">
            {feed.map((item) => (
              <div key={item.key} className="feed-item">
                <div className="row-wrap" style={{ flex: 1, minWidth: '240px' }}>
                  <span className="pill pill-clock tabular">
                    {formatKarachiTime(item.time)}
                  </span>
                  <span
                    className={`pill ${
                      item.severity
                        ? `severity-${item.severity}`
                        : 'pill-ws-disconnected'
                    }`}
                  >
                    {item.tag}
                  </span>
                  <span>{item.summary}</span>
                </div>
                {item.eventId !== null && (
                  <button
                    type="button"
                    className="btn btn-secondary btn-sm"
                    onClick={() => setWhyEventId(item.eventId)}
                  >
                    <HelpCircle size={15} aria-hidden="true" />
                    <span>Why?</span>
                  </button>
                )}
              </div>
            ))}
          </div>
        )}
      </section>

      <ExplanationPanel eventId={whyEventId} onClose={() => setWhyEventId(null)} />
    </div>
  );
}
