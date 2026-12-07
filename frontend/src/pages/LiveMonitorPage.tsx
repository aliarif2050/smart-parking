import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { Link, useParams, useSearchParams } from 'react-router-dom';
import {
  AlertCircle,
  Camera,
  CheckCircle2,
  HelpCircle,
  Pause,
  Play,
  RefreshCw,
  RotateCcw,
  ShieldAlert,
  Square,
  Tv,
  Video,
} from 'lucide-react';
import {
  alertsApi,
  ApiError,
  eventsApi,
  lotsApi,
  replayApi,
  visionApi,
} from '../api/client';
import { wsClient } from '../api/ws';
import { ExplanationPanel } from '../components/ExplanationPanel';
import { SlotStatusBadge } from '../components/SlotStatusBadge';
import { useApp } from '../context/AppContext';
import type {
  AlertTopicEvent,
  ClipSlotDto,
  EventExplanation,
  GateDisplayEvent,
  LotSlotsResponse,
  ReplayRunDto,
  ReplayTickMessage,
  SlotStatus,
  SlotTopicEvent,
  VisionJobDto,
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

const SLOT_OVERLAY_COLORS: Record<SlotStatus, { fill: string; stroke: string }> = {
  FREE: { fill: 'rgba(16, 185, 129, 0.28)', stroke: '#10b981' },
  RESERVED: { fill: 'rgba(245, 158, 11, 0.32)', stroke: '#f59e0b' },
  OCCUPIED: { fill: 'rgba(239, 68, 68, 0.34)', stroke: '#ef4444' },
  OUT_OF_SERVICE: { fill: 'rgba(100, 116, 139, 0.35)', stroke: '#94a3b8' },
};

/**
 * Synchronizes a muted HTMLVideoElement against Java's ReplayTickMessage.
 * Seeks ONLY when drift exceeds 400 ms per IMPLEMENTATION_PLAN §7.5.
 */
export function syncVideoElement(
  video: HTMLVideoElement | null,
  tick: ReplayTickMessage | null,
  isMatchingPanel: boolean
): void {
  if (!video || !tick || !isMatchingPanel) {
    if (video && !video.paused) {
      video.pause();
    }
    return;
  }

  const targetSec = Math.max(0, tick.positionMs / 1000);
  const driftMs = Math.abs(video.currentTime * 1000 - tick.positionMs);
  if (driftMs > 400) {
    video.currentTime = targetSec;
  }

  const rate = Number.isFinite(tick.speed) ? Math.min(4, Math.max(0.25, tick.speed)) : 1;
  if (video.playbackRate !== rate) {
    video.playbackRate = rate;
  }

  if (tick.state === 'RUNNING') {
    if (video.paused) {
      void video.play()?.catch?.(() => {});
    }
  } else if (!video.paused) {
    video.pause();
  }
}

export function LiveMonitorPage() {
  const { lotId: lotParam = '1' } = useParams();
  const lotId = Number(lotParam) || 1;
  const gateId = String(lotId);
  const [searchParams, setSearchParams] = useSearchParams();

  const runIdParam = Number(searchParams.get('runId'));
  const jobIdParam = Number(searchParams.get('jobId'));

  const { user, setSelectedLotId, isReplayMode, scenarioTime, updateScenarioTime } = useApp();

  const [lotSlots, setLotSlots] = useState<LotSlotsResponse | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [latestGate, setLatestGate] = useState<GateDisplayEvent | null>(null);
  const [latestExplanation, setLatestExplanation] = useState<EventExplanation | null>(null);
  const [feed, setFeed] = useState<FeedEntry[]>([]);
  const [whyEventId, setWhyEventId] = useState<number | null>(null);

  // M6b Replay & Video State
  const [readyJobs, setReadyJobs] = useState<VisionJobDto[]>([]);
  const [selectedJobId, setSelectedJobId] = useState<number | null>(
    Number.isFinite(jobIdParam) && jobIdParam > 0 ? jobIdParam : null
  );
  const [activeJob, setActiveJob] = useState<VisionJobDto | null>(null);
  const [activeRunId, setActiveRunId] = useState<number | null>(
    Number.isFinite(runIdParam) && runIdParam > 0 ? runIdParam : null
  );
  const [replayRun, setReplayRun] = useState<ReplayRunDto | null>(null);
  const [replayTick, setReplayTick] = useState<ReplayTickMessage | null>(null);
  const [replaySpeed, setReplaySpeed] = useState<number>(1);
  const [replayBusy, setReplayBusy] = useState(false);

  const [gateClipSrc, setGateClipSrc] = useState<string | null>(null);
  const [gateClipFallbackUsed, setGateClipFallbackUsed] = useState(false);
  const [lotClipSrc, setLotClipSrc] = useState<string | null>(null);
  const [lotClipFallbackUsed, setLotClipFallbackUsed] = useState(false);

  const gateVideoRef = useRef<HTMLVideoElement | null>(null);
  const lotVideoRef = useRef<HTMLVideoElement | null>(null);

  useEffect(() => {
    setSelectedLotId(lotId);
  }, [lotId, setSelectedLotId]);

  useEffect(() => {
    if (Number.isFinite(runIdParam) && runIdParam > 0) {
      setActiveRunId(runIdParam);
    }
    if (Number.isFinite(jobIdParam) && jobIdParam > 0) {
      setSelectedJobId(jobIdParam);
    }
  }, [runIdParam, jobIdParam]);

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

  // Load READY jobs and active job metadata for ADMIN
  useEffect(() => {
    if (!user || user.role !== 'ADMIN') return;
    visionApi
      .listJobs()
      .then((all) => {
        const readyForLot = all.filter((j) => j.status === 'READY' && j.lotId === lotId);
        setReadyJobs(readyForLot);
        if (selectedJobId === null && readyForLot.length > 0) {
          setSelectedJobId(readyForLot[0].id);
        }
      })
      .catch(() => {});
  }, [lotId, selectedJobId, user]);

  useEffect(() => {
    const targetJobId = replayTick?.jobId ?? replayRun?.jobId ?? selectedJobId;
    if (!user || user.role !== 'ADMIN' || !targetJobId) return;
    let cancelled = false;
    visionApi
      .getJob(targetJobId)
      .then((job) => {
        if (!cancelled) setActiveJob(job);
      })
      .catch(() => {});
    return () => {
      cancelled = true;
    };
  }, [replayRun?.jobId, replayTick?.jobId, selectedJobId, user]);

  useEffect(() => {
    if (!user || user.role !== 'ADMIN' || !activeRunId) return;
    let cancelled = false;
    replayApi
      .get(activeRunId)
      .then((run) => {
        if (!cancelled) setReplayRun(run);
      })
      .catch(() => {});
    return () => {
      cancelled = true;
    };
  }, [activeRunId, user]);

  // Subscribe to lot slots, gate display, alerts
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

  // Subscribe to /topic/replay/{runId}
  useEffect(() => {
    if (!user || (user.role !== 'GUARD' && user.role !== 'ADMIN') || !activeRunId) {
      return;
    }
    return wsClient.subscribe<ReplayTickMessage>(
      `/topic/replay/${activeRunId}`,
      (tick) => {
        setReplayTick(tick);
        setReplayRun((prev) =>
          prev ? { ...prev, state: tick.state, speed: tick.speed } : prev
        );
        if (tick.scenarioTime) {
          updateScenarioTime(tick.scenarioTime, true);
        }
      }
    );
  }, [activeRunId, updateScenarioTime, user]);

  // Update active video src paths when clip changes
  const activeJobKey = activeJob?.jobKey ?? null;
  useEffect(() => {
    if (!replayTick || !activeJobKey) return;
    if (replayTick.clipKind === 'ENTRY' || replayTick.clipKind === 'EXIT') {
      const nextPrimary = `/media/${activeJobKey}/video/${replayTick.clip}.mp4`;
      setGateClipSrc((prev) => {
        if (prev && prev.includes(`/${replayTick.clip}.mp4`)) return prev;
        setGateClipFallbackUsed(false);
        return nextPrimary;
      });
    } else if (replayTick.clipKind === 'LOT') {
      const nextPrimary = `/media/${activeJobKey}/video/${replayTick.clip}.mp4`;
      setLotClipSrc((prev) => {
        if (prev && prev.includes(`/${replayTick.clip}.mp4`)) return prev;
        setLotClipFallbackUsed(false);
        return nextPrimary;
      });
    }
  }, [activeJobKey, replayTick]);

  // Keep default LOT preview loaded before LOT clip plays so polygon overlay stays visible
  useEffect(() => {
    if (lotClipSrc || !activeJob) return;
    const firstLotClip = activeJob.clips.find((c) => c.kind === 'LOT');
    if (firstLotClip) {
      setLotClipSrc(
        `/media/${activeJob.jobKey}/video/${firstLotClip.clipKey}.mp4`
      );
      setLotClipFallbackUsed(false);
    }
  }, [activeJob, lotClipSrc]);

  // Sync video currentTime/play/pause against Java ticks (> 400ms drift rule)
  useEffect(() => {
    const isGateActive =
      replayTick?.clipKind === 'ENTRY' || replayTick?.clipKind === 'EXIT';
    const isLotActive = replayTick?.clipKind === 'LOT';
    syncVideoElement(gateVideoRef.current, replayTick, Boolean(isGateActive));
    syncVideoElement(lotVideoRef.current, replayTick, Boolean(isLotActive));
  }, [replayTick, gateClipSrc, lotClipSrc]);

  const slotStatusByLabel = useMemo(() => {
    const map = new Map<string, SlotStatus>();
    if (lotSlots) {
      for (const sec of lotSlots.sections) {
        for (const s of sec.slots) {
          map.set(s.label, s.status);
        }
      }
    }
    return map;
  }, [lotSlots]);

  const activeLotPolygons: ClipSlotDto[] = useMemo(() => {
    if (!activeJob) return [];
    const clipMatch =
      replayTick?.clipKind === 'LOT'
        ? activeJob.clips.find((c) => c.clipKey === replayTick.clip)
        : activeJob.clips.find((c) => c.kind === 'LOT');
    return clipMatch?.slots ?? [];
  }, [activeJob, replayTick]);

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

  const handleStartReplay = async () => {
    if (!selectedJobId) return;
    setReplayBusy(true);
    setError(null);
    try {
      const run = await replayApi.start({ jobId: selectedJobId, speed: replaySpeed });
      setActiveRunId(run.id);
      setReplayRun(run);
      setReplayTick(null);
      setFeed([]);
      setLatestGate(null);
      setSearchParams({ runId: String(run.id), jobId: String(selectedJobId) }, { replace: true });
      await loadMonitorData();
    } catch (err) {
      setError(err instanceof ApiError ? err.detail : 'Unable to start replay');
    } finally {
      setReplayBusy(false);
    }
  };

  const handleReplayControl = async (action: 'pause' | 'resume' | 'restart' | 'stop') => {
    if (!activeRunId) return;
    setReplayBusy(true);
    setError(null);
    try {
      const updated =
        action === 'pause'
          ? await replayApi.pause(activeRunId)
          : action === 'resume'
            ? await replayApi.resume(activeRunId)
            : action === 'restart'
              ? await replayApi.restart(activeRunId)
              : await replayApi.stop(activeRunId);
      setReplayRun(updated);
      if (action === 'restart') {
        setFeed([]);
        setLatestGate(null);
        setLatestExplanation(null);
        setReplayTick(null);
        await loadMonitorData();
      }
    } catch (err) {
      setError(err instanceof ApiError ? err.detail : `Unable to ${action} replay`);
    } finally {
      setReplayBusy(false);
    }
  };

  const replayState = replayTick?.state ?? replayRun?.state ?? null;
  const showReplayBadge = Boolean(activeRunId || isReplayMode);

  return (
    <div className="stack-3">
      {/* Monitor Header Bar */}
      <div className="card stack-2">
        <div className="row-wrap" style={{ justifyContent: 'space-between' }}>
          <div className="row-wrap">
            <h1 className="page-title" style={{ fontSize: '24px' }}>
              {lotSlots?.lotName ?? `Lot #${lotId}`} — Live Monitor
            </h1>
            <span
              className={`pill ${
                showReplayBadge ? 'pill-mode-replay' : 'pill-mode-simulated'
              }`}
            >
              {showReplayBadge ? 'REPLAY' : 'SIMULATED'}
            </span>
            <span className="pill pill-clock">
              Scenario time {formatKarachiTime(replayTick?.scenarioTime ?? scenarioTime)} PKT
            </span>
            {replayState && (
              <span className="pill pill-ws-disconnected">
                {replayState}
                {replayTick ? ` • ${replayTick.clip}` : ''}
              </span>
            )}
          </div>

          <div className="row-wrap">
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

        {/* Replay Controls Row (ADMIN) */}
        {user.role === 'ADMIN' && (
          <div
            className="row-wrap"
            style={{
              justifyContent: 'space-between',
              paddingTop: '8px',
              borderTop: '1px solid var(--border-subtle)',
            }}
          >
            <div className="row-wrap">
              {readyJobs.length > 0 && (
                <>
                  <label htmlFor="mon-job" className="field-hint">
                    Vision Job:
                  </label>
                  <select
                    id="mon-job"
                    className="select input-inline"
                    value={selectedJobId ?? ''}
                    onChange={(e) => setSelectedJobId(Number(e.target.value))}
                  >
                    {readyJobs.map((j) => (
                      <option key={j.id} value={j.id}>
                        {j.jobKey} ({j.clips.length} clips)
                      </option>
                    ))}
                  </select>
                </>
              )}

              <label htmlFor="mon-speed" className="field-hint">
                Speed:
              </label>
              <select
                id="mon-speed"
                className="select input-inline"
                value={replaySpeed}
                onChange={(e) => setReplaySpeed(Number(e.target.value))}
              >
                <option value={0.5}>0.5x</option>
                <option value={1}>1x</option>
                <option value={2}>2x</option>
              </select>

              {selectedJobId && (
                <button
                  type="button"
                  className="btn btn-primary btn-sm"
                  disabled={replayBusy}
                  onClick={() => void handleStartReplay()}
                >
                  <Play size={14} aria-hidden="true" />
                  <span>Start Replay</span>
                </button>
              )}
            </div>

            {activeRunId && (
              <div className="row-wrap">
                <button
                  type="button"
                  className="btn btn-secondary btn-sm"
                  disabled={replayBusy || replayState === 'PAUSED'}
                  onClick={() => void handleReplayControl('pause')}
                >
                  <Pause size={14} aria-hidden="true" />
                  <span>Pause</span>
                </button>
                <button
                  type="button"
                  className="btn btn-secondary btn-sm"
                  disabled={replayBusy || replayState === 'RUNNING'}
                  onClick={() => void handleReplayControl('resume')}
                >
                  <Play size={14} aria-hidden="true" />
                  <span>Resume</span>
                </button>
                <button
                  type="button"
                  className="btn btn-secondary btn-sm"
                  disabled={replayBusy}
                  onClick={() => void handleReplayControl('restart')}
                >
                  <RotateCcw size={14} aria-hidden="true" />
                  <span>Restart</span>
                </button>
                <button
                  type="button"
                  className="btn btn-danger btn-sm"
                  disabled={replayBusy || replayState === 'STOPPED'}
                  onClick={() => void handleReplayControl('stop')}
                >
                  <Square size={14} aria-hidden="true" />
                  <span>Stop</span>
                </button>
              </div>
            )}
          </div>
        )}
      </div>

      {error && (
        <div className="banner-error" role="alert">
          <AlertCircle size={18} aria-hidden="true" />
          <span>{error}</span>
        </div>
      )}

      {/* Row 1: Gate Camera (Video) + Latest Plate Read Card */}
      <div className="grid-2">
        <section className="card stack-2" aria-label="Gate camera video">
          <div className="card-header" style={{ marginBottom: 0 }}>
            <div className="row-wrap">
              <Video size={20} color="#1d4ed8" aria-hidden="true" />
              <h2 className="card-title">Gate Camera</h2>
            </div>
            <span className="pill pill-ws-disconnected">
              {replayTick && (replayTick.clipKind === 'ENTRY' || replayTick.clipKind === 'EXIT')
                ? `${replayTick.clip} (${Math.round(replayTick.positionMs / 1000)}s)`
                : 'Simulated / Idle'}
            </span>
          </div>

          {gateClipSrc ? (
            <div className="video-stage">
              <video
                ref={gateVideoRef}
                src={gateClipSrc}
                muted
                playsInline
                data-testid="gate-replay-video"
                onError={() => {
                  if (!gateClipFallbackUsed && activeJobKey && replayTick) {
                    setGateClipFallbackUsed(true);
                    setGateClipSrc(
                      `/media/${activeJobKey}/clips/${replayTick.clip}.mp4`
                    );
                  }
                }}
              />
            </div>
          ) : (
            <div
              style={{
                minHeight: '210px',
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
              <strong>Gate Camera Waiting for Replay or Gate Read</strong>
              <span className="field-hint">
                Start a Vision Lab replay or trigger a gate event in Guard Queue.
              </span>
            </div>
          )}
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
                  Assigned Slot: <strong>{latestGate.slotLabel ?? 'None'}</strong>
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
                minHeight: '210px',
                display: 'flex',
                flexDirection: 'column',
                justifyContent: 'center',
                gap: '8px',
              }}
            >
              <strong>Waiting for gate event on Gate #{gateId}</strong>
              <p className="field-hint" style={{ margin: 0 }}>
                Trigger an entry/exit from Guard Queue or start a Vision Lab replay to
                inspect the plate crop, confidence, and Java decision here live.
              </p>
            </div>
          )}
        </section>
      </div>

      {/* Row 2: Parking Camera (Video + Slot Polygon Overlay) + Live Slot Grid */}
      <div className="grid-2">
        <section className="card stack-2" aria-label="Parking camera with slot polygon overlay">
          <div className="card-header" style={{ marginBottom: 0 }}>
            <h2 className="card-title">Parking Camera &amp; Slot Outlines</h2>
            <span className="pill pill-ws-disconnected">
              {activeLotPolygons.length} polygons
            </span>
          </div>

          {lotClipSrc || activeLotPolygons.length > 0 ? (
            <div className="video-stage">
              {lotClipSrc && (
                <video
                  ref={lotVideoRef}
                  src={lotClipSrc}
                  muted
                  playsInline
                  data-testid="lot-replay-video"
                  onError={() => {
                    if (!lotClipFallbackUsed && activeJobKey) {
                      const clipName =
                        replayTick?.clipKind === 'LOT'
                          ? replayTick.clip
                          : activeJob?.clips.find((c) => c.kind === 'LOT')?.clipKey;
                      if (clipName) {
                        setLotClipFallbackUsed(true);
                        setLotClipSrc(`/media/${activeJobKey}/clips/${clipName}.mp4`);
                      }
                    }
                  }}
                />
              )}
              <svg
                className="video-overlay-svg"
                viewBox="0 0 100 100"
                preserveAspectRatio="none"
                aria-label="Live slot polygon overlay"
              >
                {activeLotPolygons.map((poly) => {
                  const st = slotStatusByLabel.get(poly.slot) ?? 'FREE';
                  const colors = SLOT_OVERLAY_COLORS[st];
                  return (
                    <g key={poly.slot}>
                      <polygon
                        data-testid={`slot-poly-${poly.slot}`}
                        data-slot-status={st}
                        points={poly.polygon
                          .map(([x, y]) => `${x * 100},${y * 100}`)
                          .join(' ')}
                        fill={colors.fill}
                        stroke={colors.stroke}
                        strokeWidth="1.2"
                      />
                      <text
                        x={poly.polygon[0][0] * 100 + 1}
                        y={poly.polygon[0][1] * 100 + 4}
                        fill="#ffffff"
                        fontSize="3.4"
                        fontWeight="700"
                      >
                        {poly.slot} ({st})
                      </text>
                    </g>
                  );
                })}
              </svg>
            </div>
          ) : (
            <div
              style={{
                minHeight: '210px',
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
              <Video size={32} color="#475569" aria-hidden="true" />
              <strong>Parking Camera &amp; Slot Polygons</strong>
              <span className="field-hint">
                Annotate a <code>LOT</code> clip in Vision Lab and start replay to see
                slot outlines colored live from Java&apos;s slot status.
              </span>
            </div>
          )}
        </section>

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
            <div className="stack-2" style={{ maxHeight: '360px', overflowY: 'auto' }}>
              {lotSlots.sections.map((section) => (
                <div key={section.id} className="stack-2">
                  <h3
                    style={{
                      margin: 0,
                      fontSize: '15px',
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
      </div>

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
