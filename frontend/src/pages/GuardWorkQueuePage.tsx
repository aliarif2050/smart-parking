import { useCallback, useEffect, useMemo, useState, type FormEvent } from 'react';
import { Link } from 'react-router-dom';
import {
  AlertCircle,
  AlertTriangle,
  Camera,
  CheckCircle2,
  CreditCard,
  HelpCircle,
  Lock,
  QrCode,
  RefreshCw,
  ShieldAlert,
  Shuffle,
  Tv,
  Unlock,
} from 'lucide-react';
import {
  alertsApi,
  ApiError,
  gatesApi,
  lotsApi,
  paymentsApi,
  slotsApi,
} from '../api/client';
import { wsClient } from '../api/ws';
import { ExplanationPanel } from '../components/ExplanationPanel';
import { SlotStatusBadge } from '../components/SlotStatusBadge';
import { useApp } from '../context/AppContext';
import type {
  AlertItem,
  AlertTopicEvent,
  GateDisplayEvent,
  GateEntryResponse,
  GateExitCandidate,
  GateExitResponse,
  LotSlotsResponse,
  ManualEntryResponse,
  ManualExitResponse,
  ObservationResponse,
  PaymentMethod,
  PaymentOutcome,
  PaymentResponse,
  RelocateResponse,
  SlotTopicEvent,
} from '../types/api';
import {
  createIdempotencyKey,
  formatConfidence,
  formatKarachiDateTime,
  formatKarachiTime,
  formatPaisa,
} from '../utils/format';

interface PendingPaymentTarget {
  sessionId: number;
  plate: string | null;
  ticketCode: string;
  feePaisa: number;
  durationMinutes: number;
  tariffType: string;
  barrierOpen: boolean;
}

export function GuardWorkQueuePage() {
  const { user, selectedLotId, refreshLots, updateScenarioTime } = useApp();
  const gateId = String(selectedLotId);

  const [lotSlots, setLotSlots] = useState<LotSlotsResponse | null>(null);
  const [alerts, setAlerts] = useState<AlertItem[]>([]);
  const [loading, setLoading] = useState(true);
  const [loadError, setLoadError] = useState<string | null>(null);
  const [gateDisplay, setGateDisplay] = useState<GateDisplayEvent | null>(null);

  // Camera entry/exit simulator
  const [camTab, setCamTab] = useState<'entry' | 'exit'>('entry');
  const [simPlate, setSimPlate] = useState('abc-123');
  const [simConf, setSimConf] = useState('0.95');
  const [simImage, setSimImage] = useState<File | null>(null);
  const [camSubmitting, setCamSubmitting] = useState(false);
  const [camError, setCamError] = useState<string | null>(null);
  const [camEntryResult, setCamEntryResult] = useState<GateEntryResponse | null>(null);
  const [camExitResult, setCamExitResult] = useState<GateExitResponse | null>(null);
  const [ambiguousCandidates, setAmbiguousCandidates] = useState<GateExitCandidate[]>([]);

  // Manual entry & QR ticket
  const [manualPlate, setManualPlate] = useState('');
  const [manualEntrySubmitting, setManualEntrySubmitting] = useState(false);
  const [manualEntryError, setManualEntryError] = useState<string | null>(null);
  const [manualEntryFieldErrors, setManualEntryFieldErrors] = useState<Record<string, string>>({});
  const [manualEntryResult, setManualEntryResult] = useState<ManualEntryResponse | null>(null);

  // Manual exit
  const [exitPlate, setExitPlate] = useState('');
  const [exitTicketCode, setExitTicketCode] = useState('');
  const [manualExitSubmitting, setManualExitSubmitting] = useState(false);
  const [manualExitError, setManualExitError] = useState<string | null>(null);
  const [manualExitResult, setManualExitResult] = useState<ManualExitResponse | null>(null);

  // Payment for awaiting session
  const [paymentTarget, setPaymentTarget] = useState<PendingPaymentTarget | null>(null);
  const [payMethod, setPayMethod] = useState<PaymentMethod>('CASH_GUARD');
  const [idempotencyKey, setIdempotencyKey] = useState(() => createIdempotencyKey());
  const [paySubmitting, setPaySubmitting] = useState(false);
  const [payError, setPayError] = useState<string | null>(null);
  const [payResult, setPayResult] = useState<PaymentResponse | null>(null);

  // Relocation & slot observations
  const [relocateSessionId, setRelocateSessionId] = useState<string>('');
  const [relocateTargetSlotId, setRelocateTargetSlotId] = useState<string>('');
  const [relocateReason, setRelocateReason] = useState('Guard confirmed vehicle position');
  const [relocateSubmitting, setRelocateSubmitting] = useState(false);
  const [relocateError, setRelocateError] = useState<string | null>(null);
  const [relocateResult, setRelocateResult] = useState<RelocateResponse | null>(null);

  const [obsSlotId, setObsSlotId] = useState<string>('');
  const [obsOccupied, setObsOccupied] = useState(true);
  const [obsCoverage, setObsCoverage] = useState('0.88');
  const [obsSubmitting, setObsSubmitting] = useState(false);
  const [obsError, setObsError] = useState<string | null>(null);
  const [obsResult, setObsResult] = useState<ObservationResponse | null>(null);

  const [whyEventId, setWhyEventId] = useState<number | null>(null);

  const loadWorkQueue = useCallback(async () => {
    if (!user || user.role !== 'GUARD') return;
    setLoading(true);
    setLoadError(null);
    try {
      const [slotsData, alertsData] = await Promise.all([
        lotsApi.slots(selectedLotId),
        alertsApi.list({ lotId: selectedLotId, acknowledged: false }),
      ]);
      setLotSlots(slotsData);
      setAlerts(alertsData);
    } catch (err) {
      setLoadError(
        err instanceof ApiError ? err.detail : 'Unable to load guard work queue'
      );
    } finally {
      setLoading(false);
    }
  }, [selectedLotId, user]);

  useEffect(() => {
    void loadWorkQueue();
  }, [loadWorkQueue]);

  useEffect(() => {
    if (!user || user.role !== 'GUARD') return;
    const unsubSlots = wsClient.subscribe<SlotTopicEvent>(
      `/topic/lots/${selectedLotId}/slots`,
      () => {
        void loadWorkQueue();
        void refreshLots();
      }
    );
    const unsubDisplay = wsClient.subscribe<GateDisplayEvent>(
      `/topic/gates/${gateId}/display`,
      (payload) => {
        setGateDisplay(payload);
        if (payload.scenarioTime) {
          updateScenarioTime(payload.scenarioTime);
        }
      }
    );
    const unsubAlerts = wsClient.subscribe<AlertTopicEvent>('/topic/alerts', (alert) => {
      if (alert.lotId !== selectedLotId) return;
      setAlerts((prev) => {
        if (alert.acknowledgedAt) {
          return prev.filter((a) => a.id !== alert.id);
        }
        const exists = prev.some((a) => a.id === alert.id);
        if (exists) {
          return prev.map((a) => (a.id === alert.id ? { ...a, ...alert } : a));
        }
        return [
          {
            id: alert.id,
            lotId: alert.lotId,
            lotName: alert.lotName,
            type: alert.type,
            severity: alert.severity,
            message: alert.message,
            sessionId: alert.sessionId,
            createdAt: alert.createdAt,
            acknowledgedAt: alert.acknowledgedAt,
            acknowledgedBy: null,
          },
          ...prev,
        ];
      });
    });

    return () => {
      unsubSlots();
      unsubDisplay();
      unsubAlerts();
    };
  }, [gateId, loadWorkQueue, refreshLots, selectedLotId, updateScenarioTime, user]);

  const allSlots = useMemo(
    () => (lotSlots ? lotSlots.sections.flatMap((s) => s.slots) : []),
    [lotSlots]
  );

  const activeSessions = useMemo(
    () =>
      allSlots
        .filter((s) => s.activeSession !== null)
        .map((s) => ({ slot: s, session: s.activeSession! })),
    [allSlots]
  );

  useEffect(() => {
    if (allSlots.length > 0) {
      if (!obsSlotId || !allSlots.some((s) => String(s.id) === obsSlotId)) {
        setObsSlotId(String(allSlots[0].id));
      }
      if (
        !relocateTargetSlotId ||
        !allSlots.some((s) => String(s.id) === relocateTargetSlotId)
      ) {
        setRelocateTargetSlotId(String(allSlots[0].id));
      }
    }
  }, [allSlots, obsSlotId, relocateTargetSlotId]);

  useEffect(() => {
    if (
      activeSessions.length > 0 &&
      (!relocateSessionId ||
        !activeSessions.some((x) => String(x.session.id) === relocateSessionId))
    ) {
      const unparked = activeSessions.find((x) => x.session.actualSlotId === null);
      setRelocateSessionId(String((unparked ?? activeSessions[0]).session.id));
    }
  }, [activeSessions, relocateSessionId]);

  if (!user || user.role !== 'GUARD') {
    return (
      <div className="card stack-2" style={{ maxWidth: '560px', margin: '24px auto' }}>
        <div className="row-wrap">
          <ShieldAlert size={24} color="#991b1b" aria-hidden="true" />
          <h1 className="card-title">Guard Role Required</h1>
        </div>
        <p style={{ margin: 0 }}>
          Only signed-in users with the <strong>GUARD</strong> role can operate gates,
          issue tickets, resolve ambiguous exits, or relocate sessions.
        </p>
        <div className="row-wrap">
          <Link to="/login" className="btn btn-primary">
            Sign In as Guard
          </Link>
          <Link to="/" className="btn btn-secondary">
            Lots Overview
          </Link>
        </div>
      </div>
    );
  }

  const handleCameraSubmit = async (e: FormEvent) => {
    e.preventDefault();
    setCamSubmitting(true);
    setCamError(null);
    setCamEntryResult(null);
    setCamExitResult(null);
    setPayResult(null);
    const parsedConf = Number(simConf);
    const payload = {
      image: simImage,
      simulatedPlate: simPlate,
      simulatedConfidence: Number.isFinite(parsedConf) ? parsedConf : undefined,
    };

    try {
      if (camTab === 'entry') {
        const res = await gatesApi.cameraEntry(gateId, payload);
        setCamEntryResult(res);
        if (res.outcome === 'MANUAL_REQUIRED' && res.rawText) {
          setManualPlate(res.rawText);
        }
      } else {
        const res = await gatesApi.cameraExit(gateId, payload);
        setCamExitResult(res);
        if (res.outcome === 'AMBIGUOUS') {
          setAmbiguousCandidates(res.candidates ?? []);
        } else {
          setAmbiguousCandidates([]);
        }
        if (res.session && res.session.status === 'AWAITING_PAYMENT') {
          setPaymentTarget({
            sessionId: res.session.id,
            plate: res.session.plate,
            ticketCode: res.session.ticketCode,
            feePaisa: res.session.feePaisa,
            durationMinutes: res.session.durationMinutes,
            tariffType: res.session.tariffType,
            barrierOpen: res.session.barrierOpen,
          });
          setIdempotencyKey(createIdempotencyKey());
        } else if (res.session && res.session.status === 'CLOSED') {
          setPaymentTarget(null);
        }
      }
      await Promise.all([loadWorkQueue(), refreshLots()]);
    } catch (err) {
      setCamError(err instanceof ApiError ? err.detail : 'Camera gate request failed');
    } finally {
      setCamSubmitting(false);
    }
  };

  const handleManualEntry = async (issueTicket: boolean) => {
    setManualEntrySubmitting(true);
    setManualEntryError(null);
    setManualEntryFieldErrors({});
    setManualEntryResult(null);
    try {
      const res = await gatesApi.manualEntry(gateId, {
        plate: issueTicket ? null : manualPlate.trim(),
        issueTicket,
      });
      setManualEntryResult(res);
      if (!issueTicket) setManualPlate('');
      await Promise.all([loadWorkQueue(), refreshLots()]);
    } catch (err) {
      if (err instanceof ApiError) {
        setManualEntryError(err.detail);
        setManualEntryFieldErrors(err.errors);
      } else {
        setManualEntryError('Manual entry failed');
      }
    } finally {
      setManualEntrySubmitting(false);
    }
  };

  const handleManualExit = async (opts: {
    plate?: string | null;
    ticketCode?: string | null;
    sessionId?: number | null;
  }) => {
    setManualExitSubmitting(true);
    setManualExitError(null);
    setManualExitResult(null);
    setPayResult(null);
    try {
      const res = await gatesApi.manualExit(gateId, opts);
      setManualExitResult(res);
      setAmbiguousCandidates([]);
      if (res.status === 'AWAITING_PAYMENT') {
        setPaymentTarget({
          sessionId: res.sessionId,
          plate: res.plate,
          ticketCode: res.ticketCode,
          feePaisa: res.feePaisa,
          durationMinutes: res.durationMinutes,
          tariffType: res.tariffType,
          barrierOpen: res.barrierOpen,
        });
        setIdempotencyKey(createIdempotencyKey());
      } else {
        setPaymentTarget(null);
      }
      await Promise.all([loadWorkQueue(), refreshLots()]);
    } catch (err) {
      setManualExitError(err instanceof ApiError ? err.detail : 'Manual exit failed');
    } finally {
      setManualExitSubmitting(false);
    }
  };

  const handlePaySubmit = async (outcome: PaymentOutcome) => {
    if (!paymentTarget || paySubmitting) return;
    setPaySubmitting(true);
    setPayError(null);
    try {
      const res = await paymentsApi.pay(paymentTarget.sessionId, {
        method: payMethod,
        outcome,
        idempotencyKey,
      });
      setPayResult(res);
      if (res.barrierOpen) {
        setPaymentTarget((prev) => (prev ? { ...prev, barrierOpen: true } : null));
      } else {
        // Generate a fresh key for retry after simulated decline/timeout
        setIdempotencyKey(createIdempotencyKey());
      }
      await Promise.all([loadWorkQueue(), refreshLots()]);
    } catch (err) {
      setPayError(err instanceof ApiError ? err.detail : 'Payment request failed');
    } finally {
      setPaySubmitting(false);
    }
  };

  const handleAckAlert = async (alertId: number) => {
    try {
      await alertsApi.acknowledge(alertId);
      setAlerts((prev) => prev.filter((a) => a.id !== alertId));
    } catch (err) {
      setLoadError(
        err instanceof ApiError ? err.detail : 'Unable to acknowledge alert'
      );
    }
  };

  const handleRelocate = async (e: FormEvent) => {
    e.preventDefault();
    if (!relocateSessionId || !relocateTargetSlotId) return;
    setRelocateSubmitting(true);
    setRelocateError(null);
    setRelocateResult(null);
    try {
      const res = await slotsApi.relocateSession(Number(relocateSessionId), {
        actualSlotId: Number(relocateTargetSlotId),
        reason: relocateReason.trim() || 'Guard relocation',
      });
      setRelocateResult(res);
      await Promise.all([loadWorkQueue(), refreshLots()]);
    } catch (err) {
      setRelocateError(err instanceof ApiError ? err.detail : 'Relocation failed');
    } finally {
      setRelocateSubmitting(false);
    }
  };

  const handleSendObservations = async (count: number) => {
    if (!obsSlotId) return;
    setObsSubmitting(true);
    setObsError(null);
    setObsResult(null);
    try {
      const cov = Number(obsCoverage);
      let latest: ObservationResponse | null = null;
      const baseTime = Date.now();
      for (let i = 0; i < count; i++) {
        latest = await slotsApi.recordObservation(Number(obsSlotId), {
          occupied: obsOccupied,
          coverage: Number.isFinite(cov) ? cov : 0.88,
          observedAt: new Date(baseTime + i * 1000).toISOString(),
          embedding: null,
          source: 'SIMULATED',
        });
      }
      setObsResult(latest);
      await Promise.all([loadWorkQueue(), refreshLots()]);
    } catch (err) {
      setObsError(err instanceof ApiError ? err.detail : 'Observation request failed');
    } finally {
      setObsSubmitting(false);
    }
  };

  const barrierIsOpen =
    Boolean(
      gateDisplay &&
        (gateDisplay.status === 'ASSIGNED' ||
          gateDisplay.status === 'EXIT_OPEN' ||
          gateDisplay.status === 'BARRIER_OPEN' ||
          gateDisplay.status === 'CLOSED')
    ) ||
    Boolean(payResult?.barrierOpen) ||
    Boolean(manualExitResult?.barrierOpen) ||
    Boolean(camExitResult?.session?.barrierOpen);

  return (
    <div className="stack-3">
      <div className="page-header">
        <div>
          <h1 className="page-title">
            Guard Work Queue — {lotSlots?.lotName ?? `Lot #${selectedLotId}`}
          </h1>
          <p className="page-subtitle">
            Gate #{gateId} manual overrides, QR ticket issuance, simulated F1/F2 camera
            testing, and wrong-slot resolution.
          </p>
        </div>
        <div className="row-wrap">
          <Link to={`/display/${gateId}`} className="btn btn-secondary">
            <Tv size={16} aria-hidden="true" />
            <span>Entrance Display</span>
          </Link>
          <button
            type="button"
            className="btn btn-secondary"
            onClick={() => void loadWorkQueue()}
            disabled={loading}
          >
            <RefreshCw size={16} aria-hidden="true" />
            <span>Refresh</span>
          </button>
        </div>
      </div>

      {loadError && (
        <div className="banner-error" role="alert">
          <AlertCircle size={18} aria-hidden="true" />
          <span>{loadError}</span>
        </div>
      )}

      {/* Barrier & Gate Status Bar */}
      <section className="card" aria-label="Gate barrier status">
        <div className="row-wrap" style={{ justifyContent: 'space-between' }}>
          <div className="row-wrap">
            <span
              className={`pill ${
                barrierIsOpen ? 'pill-ws-connected' : 'pill-ws-disconnected'
              }`}
              style={{ fontSize: '15px', padding: '6px 14px' }}
            >
              {barrierIsOpen ? (
                <Unlock size={16} aria-hidden="true" />
              ) : (
                <Lock size={16} aria-hidden="true" />
              )}
              <span>Barrier {barrierIsOpen ? 'OPEN' : 'CLOSED'}</span>
            </span>
            {gateDisplay ? (
              <span>
                <strong>{gateDisplay.status}:</strong> {gateDisplay.message}
                {gateDisplay.slotLabel && ` (${gateDisplay.slotLabel})`}
                {gateDisplay.maskedPlate && ` • ${gateDisplay.maskedPlate}`}
              </span>
            ) : (
              <span className="field-hint">
                Listening on <code>/topic/gates/{gateId}/display</code>
              </span>
            )}
          </div>
          {lotSlots && (
            <div className="row-wrap">
              <span className="slot-badge slot-badge-FREE">
                Free: {lotSlots.freeCount}
              </span>
              <span className="slot-badge slot-badge-RESERVED">
                Reserved: {lotSlots.reservedCount}
              </span>
              <span className="slot-badge slot-badge-OCCUPIED">
                Occupied: {lotSlots.occupiedCount}
              </span>
            </div>
          )}
        </div>
      </section>

      <div className="grid-2">
        {/* F1 Simulated Camera Entry / Exit Tester */}
        <section className="card stack-2" aria-label="Simulated gate camera">
          <div className="card-header" style={{ marginBottom: 0 }}>
            <div className="row-wrap">
              <Camera size={20} color="#1d4ed8" aria-hidden="true" />
              <h2 className="card-title">Gate Camera Simulator (F1)</h2>
            </div>
            <div className="row-wrap">
              <button
                type="button"
                className={`btn btn-sm ${
                  camTab === 'entry' ? 'btn-primary' : 'btn-secondary'
                }`}
                onClick={() => setCamTab('entry')}
              >
                Entry Gate
              </button>
              <button
                type="button"
                className={`btn btn-sm ${
                  camTab === 'exit' ? 'btn-primary' : 'btn-secondary'
                }`}
                onClick={() => setCamTab('exit')}
              >
                Exit Gate
              </button>
            </div>
          </div>

          {camError && (
            <div className="banner-error" role="alert">
              <AlertCircle size={18} aria-hidden="true" />
              <span>{camError}</span>
            </div>
          )}

          <form onSubmit={(e) => void handleCameraSubmit(e)} className="form-grid">
            <div className="field">
              <label htmlFor="sim-plate">Simulated Plate Read</label>
              <input
                id="sim-plate"
                className="input"
                value={simPlate}
                onChange={(e) => setSimPlate(e.target.value)}
                placeholder="e.g. abc-123 or ABC128"
              />
            </div>

            <div className="field">
              <label htmlFor="sim-conf">
                Simulated Confidence ({formatConfidence(Number(simConf))})
              </label>
              <div className="row-wrap">
                <input
                  id="sim-conf"
                  type="range"
                  min="0"
                  max="1"
                  step="0.01"
                  value={simConf}
                  onChange={(e) => setSimConf(e.target.value)}
                  style={{ flex: 1, minWidth: '160px' }}
                />
                <input
                  aria-label="Confidence decimal"
                  type="number"
                  min="0"
                  max="1"
                  step="0.01"
                  className="input input-inline"
                  style={{ width: '100px' }}
                  value={simConf}
                  onChange={(e) => setSimConf(e.target.value)}
                />
              </div>
              <div className="row-wrap">
                <button
                  type="button"
                  className="btn btn-secondary btn-sm"
                  onClick={() => setSimConf('0.95')}
                >
                  0.95 Valid
                </button>
                <button
                  type="button"
                  className="btn btn-secondary btn-sm"
                  onClick={() => setSimConf('0.80')}
                >
                  0.80 Boundary (TC-03)
                </button>
                <button
                  type="button"
                  className="btn btn-secondary btn-sm"
                  onClick={() => setSimConf('0.79')}
                >
                  0.79 Misread (TC-02)
                </button>
              </div>
            </div>

            <div className="field">
              <label htmlFor="sim-image">Optional Frame Image (&lt;= 5 MB)</label>
              <input
                id="sim-image"
                type="file"
                accept="image/*"
                onChange={(e) => setSimImage(e.target.files?.[0] ?? null)}
              />
            </div>

            <button
              type="submit"
              className="btn btn-primary"
              disabled={camSubmitting}
            >
              <Camera size={17} aria-hidden="true" />
              <span>
                {camSubmitting
                  ? 'Sending to Java...'
                  : camTab === 'entry'
                    ? 'Simulate Camera Entry'
                    : 'Simulate Camera Exit'}
              </span>
            </button>
          </form>

          {camEntryResult && (
            <div
              className={
                camEntryResult.outcome === 'ACCEPTED' ? 'banner-success' : 'banner-info'
              }
              role="status"
            >
              <div className="stack-2" style={{ width: '100%' }}>
                <div className="row-wrap" style={{ justifyContent: 'space-between' }}>
                  <strong>
                    Entry Outcome: {camEntryResult.outcome}
                    {camEntryResult.flagged && ' (FLAGGED PLATE ALERT)'}
                  </strong>
                  {camEntryResult.eventId !== null && (
                    <button
                      type="button"
                      className="btn btn-secondary btn-sm"
                      onClick={() => setWhyEventId(camEntryResult.eventId)}
                    >
                      <HelpCircle size={15} aria-hidden="true" />
                      <span>Why?</span>
                    </button>
                  )}
                </div>
                <div>
                  Raw: <code>{camEntryResult.rawText ?? '--'}</code> • Normalised:{' '}
                  <strong>{camEntryResult.normalisedPlate ?? 'None'}</strong> • Confidence:{' '}
                  {formatConfidence(camEntryResult.confidence)}
                </div>
                {camEntryResult.session && (
                  <div>
                    Assigned Slot:{' '}
                    <strong>{camEntryResult.session.assignedSlotLabel}</strong> • Ticket:{' '}
                    <code>{camEntryResult.session.ticketCode}</code>
                  </div>
                )}
              </div>
            </div>
          )}

          {camExitResult && (
            <div className="banner-info" role="status">
              <div className="stack-2" style={{ width: '100%' }}>
                <div className="row-wrap" style={{ justifyContent: 'space-between' }}>
                  <strong>
                    Exit Outcome: {camExitResult.outcome}
                    {camExitResult.matchType && ` (${camExitResult.matchType})`}
                  </strong>
                  {camExitResult.eventId !== null && (
                    <button
                      type="button"
                      className="btn btn-secondary btn-sm"
                      onClick={() => setWhyEventId(camExitResult.eventId)}
                    >
                      <HelpCircle size={15} aria-hidden="true" />
                      <span>Why?</span>
                    </button>
                  )}
                </div>
                <div>
                  Read: <code>{camExitResult.rawText ?? '--'}</code> • Normalised:{' '}
                  <strong>{camExitResult.normalisedPlate ?? '--'}</strong> • Confidence:{' '}
                  {formatConfidence(camExitResult.confidence)}
                </div>
                {camExitResult.session && (
                  <div>
                    Matched: <strong>{camExitResult.session.plate ?? camExitResult.session.ticketCode}</strong>{' '}
                    • Stay: {camExitResult.session.durationMinutes} min ({camExitResult.session.tariffType}) • Fee:{' '}
                    <strong>{formatPaisa(camExitResult.session.feePaisa)}</strong> • Barrier:{' '}
                    <strong>{camExitResult.session.barrierOpen ? 'OPEN' : 'CLOSED'}</strong>
                  </div>
                )}
              </div>
            </div>
          )}
        </section>

        {/* Manual Entry, QR Ticket Issuer & Manual Exit */}
        <section className="card stack-3" aria-label="Manual entry and exit">
          <div className="stack-2">
            <h2 className="card-title">Manual Entry &amp; QR Ticket Issuer</h2>
            {manualEntryError && (
              <div className="banner-error" role="alert">
                <AlertCircle size={18} aria-hidden="true" />
                <span>{manualEntryError}</span>
              </div>
            )}

            <div className="field">
              <label htmlFor="manual-plate">Vehicle Plate (for misreads or manual entry)</label>
              <input
                id="manual-plate"
                className="input"
                value={manualPlate}
                onChange={(e) => setManualPlate(e.target.value)}
                placeholder="ABC-123"
                aria-invalid={Boolean(manualEntryFieldErrors.plate)}
              />
              {manualEntryFieldErrors.plate && (
                <span className="field-error" role="alert">
                  {manualEntryFieldErrors.plate}
                </span>
              )}
            </div>

            <div className="row-wrap">
              <button
                type="button"
                className="btn btn-primary"
                disabled={manualEntrySubmitting}
                onClick={() => void handleManualEntry(false)}
              >
                <CheckCircle2 size={17} aria-hidden="true" />
                <span>Admit Plate</span>
              </button>
              <button
                type="button"
                className="btn btn-secondary"
                disabled={manualEntrySubmitting}
                onClick={() => void handleManualEntry(true)}
              >
                <QrCode size={17} aria-hidden="true" />
                <span>Issue Anonymous QR Ticket</span>
              </button>
            </div>

            {manualEntryResult && (
              <div className="banner-success" role="status">
                <div style={{ width: '100%' }}>
                  <strong>Session #{manualEntryResult.id} Opened</strong>
                  <div>
                    Plate: <strong>{manualEntryResult.plate ?? 'Anonymous Ticket'}</strong> •
                    Slot: <strong>{manualEntryResult.assignedSlotLabel}</strong>
                  </div>
                  <div>
                    QR Ticket Code: <code>{manualEntryResult.ticketCode}</code>
                  </div>
                </div>
              </div>
            )}
          </div>

          <hr style={{ border: 0, borderTop: '1px solid var(--border-subtle)', margin: 0 }} />

          <div className="stack-2">
            <h2 className="card-title">Manual Exit (Plate or QR Ticket)</h2>
            {manualExitError && (
              <div className="banner-error" role="alert">
                <AlertCircle size={18} aria-hidden="true" />
                <span>{manualExitError}</span>
              </div>
            )}
            <div className="grid-2">
              <div className="field">
                <label htmlFor="exit-plate">Plate</label>
                <input
                  id="exit-plate"
                  className="input"
                  value={exitPlate}
                  onChange={(e) => setExitPlate(e.target.value)}
                  placeholder="ABC123"
                />
              </div>
              <div className="field">
                <label htmlFor="exit-ticket">QR Ticket Code (TC-07)</label>
                <input
                  id="exit-ticket"
                  className="input"
                  value={exitTicketCode}
                  onChange={(e) => setExitTicketCode(e.target.value)}
                  placeholder="TKT-..."
                />
              </div>
            </div>
            <button
              type="button"
              className="btn btn-secondary"
              disabled={manualExitSubmitting}
              onClick={() =>
                void handleManualExit({
                  plate: exitPlate.trim() || null,
                  ticketCode: exitTicketCode.trim() || null,
                })
              }
            >
              Process Manual Exit
            </button>

            {manualExitResult && (
              <div className="banner-info" role="status">
                <div>
                  <strong>
                    Exit Processed — {manualExitResult.plate ?? manualExitResult.ticketCode}
                  </strong>
                  <div>
                    Duration: {manualExitResult.durationMinutes} min ({manualExitResult.tariffType}) • Fee:{' '}
                    <strong>{formatPaisa(manualExitResult.feePaisa)}</strong> • Status:{' '}
                    {manualExitResult.status} • Barrier:{' '}
                    <strong>{manualExitResult.barrierOpen ? 'OPEN' : 'CLOSED'}</strong>
                  </div>
                </div>
              </div>
            )}
          </div>
        </section>
      </div>

      {/* Pending Ambiguous Exits (TC-06) */}
      {ambiguousCandidates.length > 0 && (
        <section
          className="card stack-2"
          style={{ borderColor: 'var(--warn-border)', background: 'var(--warn-bg)' }}
          aria-label="Pending ambiguous exits"
        >
          <div className="row-wrap">
            <AlertTriangle size={20} aria-hidden="true" />
            <h2 className="card-title">
              Ambiguous Exit Match — Guard Decision Required (Never Guessed)
            </h2>
          </div>
          <p style={{ margin: 0 }}>
            Multiple active vehicles matched within edit distance 1. Select the vehicle
            currently at Exit Gate #{gateId}:
          </p>
          <div className="grid-2">
            {ambiguousCandidates.map((cand) => (
              <div key={cand.sessionId} className="card row-wrap" style={{ justifyContent: 'space-between' }}>
                <div>
                  <strong style={{ fontSize: '18px' }}>
                    {cand.plate ?? `Session #${cand.sessionId}`}
                  </strong>
                  <div className="field-hint">
                    Slot {cand.assignedSlotLabel} • Entered {formatKarachiTime(cand.entryAt)}
                  </div>
                </div>
                <button
                  type="button"
                  className="btn btn-primary btn-sm"
                  disabled={manualExitSubmitting}
                  onClick={() => void handleManualExit({ sessionId: cand.sessionId })}
                >
                  Select &amp; Bill
                </button>
              </div>
            ))}
          </div>
        </section>
      )}

      {/* Sandbox Payment Terminal when exit awaits payment */}
      {paymentTarget && (
        <section className="card stack-2" aria-label="Gate payment settlement">
          <div className="card-header" style={{ marginBottom: 0 }}>
            <div className="row-wrap">
              <CreditCard size={20} color="#1d4ed8" aria-hidden="true" />
              <h2 className="card-title">
                Exit Payment Settlement — Session #{paymentTarget.sessionId}
              </h2>
            </div>
            <span className="pill pill-mode-simulated">SIMULATED GATEWAY (NO CARD DATA)</span>
          </div>

          <p style={{ margin: 0 }}>
            Vehicle: <strong>{paymentTarget.plate ?? paymentTarget.ticketCode}</strong> •{' '}
            Stay: {paymentTarget.durationMinutes} min ({paymentTarget.tariffType}) • Due:{' '}
            <strong style={{ fontSize: '20px' }}>
              {formatPaisa(paymentTarget.feePaisa)}
            </strong>
          </p>

          {payError && (
            <div className="banner-error" role="alert">
              <AlertCircle size={18} aria-hidden="true" />
              <span>{payError}</span>
            </div>
          )}

          <div className="row-wrap" style={{ justifyContent: 'space-between' }}>
            <div className="field" style={{ minWidth: '220px' }}>
              <label htmlFor="pay-method">Method</label>
              <select
                id="pay-method"
                className="select"
                value={payMethod}
                onChange={(e) => setPayMethod(e.target.value as PaymentMethod)}
              >
                <option value="CASH_GUARD">Cash at Gate (CASH_GUARD)</option>
                <option value="CARD_SIM">Simulated Card (CARD_SIM)</option>
                <option value="WALLET_SIM">Simulated Wallet (WALLET_SIM)</option>
              </select>
            </div>

            <div className="row-wrap" style={{ alignSelf: 'flex-end' }}>
              <button
                type="button"
                className="btn btn-primary"
                disabled={paySubmitting || paymentTarget.barrierOpen}
                onClick={() => void handlePaySubmit('APPROVE')}
              >
                Approve
              </button>
              <button
                type="button"
                className="btn btn-secondary"
                disabled={paySubmitting || paymentTarget.barrierOpen}
                onClick={() => void handlePaySubmit('DECLINE')}
              >
                Decline
              </button>
              <button
                type="button"
                className="btn btn-secondary"
                disabled={paySubmitting || paymentTarget.barrierOpen}
                onClick={() => void handlePaySubmit('TIMEOUT')}
              >
                Timeout
              </button>
            </div>
          </div>

          <div className="field-hint">
            Idempotency Key: <code>{idempotencyKey}</code>
          </div>

          {payResult && (
            <div
              className={payResult.barrierOpen ? 'banner-success' : 'banner-error'}
              role="status"
            >
              <div className="row-wrap" style={{ justifyContent: 'space-between', width: '100%' }}>
                <div>
                  <strong>
                    {payResult.status}: {payResult.message}
                  </strong>
                  <div>
                    Barrier: <strong>{payResult.barrierOpen ? 'OPEN' : 'CLOSED'}</strong>
                  </div>
                </div>
                {payResult.receiptNo && (
                  <Link
                    to={`/receipt/${payResult.receiptNo}`}
                    className="btn btn-secondary btn-sm"
                  >
                    Open Receipt ({payResult.receiptNo})
                  </Link>
                )}
              </div>
            </div>
          )}
        </section>
      )}

      <div className="grid-2">
        {/* Pending Alerts Queue */}
        <section className="card stack-2" aria-label="Pending alerts queue">
          <div className="card-header" style={{ marginBottom: 0 }}>
            <h2 className="card-title">Pending Alerts ({alerts.length})</h2>
            <span className="field-hint">Live via /topic/alerts</span>
          </div>

          {alerts.length === 0 ? (
            <p className="field-hint" style={{ margin: 0 }}>
              No unacknowledged alerts for this lot.
            </p>
          ) : (
            <div className="feed-list">
              {alerts.map((alert) => (
                <div key={alert.id} className="feed-item">
                  <div style={{ flex: 1, minWidth: '220px' }}>
                    <div className="row-wrap">
                      <span className={`pill severity-${alert.severity}`}>
                        {alert.severity}
                      </span>
                      <strong>{alert.type}</strong>
                      <span className="field-hint tabular">
                        {formatKarachiDateTime(alert.createdAt)}
                      </span>
                    </div>
                    <p style={{ margin: '6px 0 0' }}>{alert.message}</p>
                  </div>
                  <button
                    type="button"
                    className="btn btn-secondary btn-sm"
                    onClick={() => void handleAckAlert(alert.id)}
                  >
                    Acknowledge
                  </button>
                </div>
              ))}
            </div>
          )}
        </section>

        {/* Wrong-Slot Guard Relocation & Slot Observation Tester */}
        <section className="card stack-3" aria-label="Wrong-slot guard relocation">
          <div className="stack-2">
            <div className="row-wrap">
              <Shuffle size={20} color="#1d4ed8" aria-hidden="true" />
              <h2 className="card-title">Wrong-Slot Guard Relocation (F2)</h2>
            </div>

            {relocateError && (
              <div className="banner-error" role="alert">
                <AlertCircle size={18} aria-hidden="true" />
                <span>{relocateError}</span>
              </div>
            )}

            {activeSessions.length === 0 ? (
              <p className="field-hint" style={{ margin: 0 }}>
                No active sessions in this lot yet. Admit a vehicle at Gate Entry first.
              </p>
            ) : (
              <form onSubmit={(e) => void handleRelocate(e)} className="form-grid">
                <div className="field">
                  <label htmlFor="relocate-session">Active Session</label>
                  <select
                    id="relocate-session"
                    className="select"
                    value={relocateSessionId}
                    onChange={(e) => setRelocateSessionId(e.target.value)}
                  >
                    {activeSessions.map(({ slot, session }) => (
                      <option key={session.id} value={String(session.id)}>
                        #{session.id} — {session.plate ?? session.ticketCode} (Assigned{' '}
                        {slot.label}
                        {session.actualSlotId === null ? ', Unparked' : ''})
                      </option>
                    ))}
                  </select>
                </div>

                <div className="field">
                  <label htmlFor="relocate-slot">Actual Observed Slot</label>
                  <select
                    id="relocate-slot"
                    className="select"
                    value={relocateTargetSlotId}
                    onChange={(e) => setRelocateTargetSlotId(e.target.value)}
                  >
                    {allSlots.map((slot) => (
                      <option key={slot.id} value={String(slot.id)}>
                        {slot.label} ({slot.status})
                      </option>
                    ))}
                  </select>
                </div>

                <div className="field">
                  <label htmlFor="relocate-reason">Reason</label>
                  <input
                    id="relocate-reason"
                    className="input"
                    value={relocateReason}
                    onChange={(e) => setRelocateReason(e.target.value)}
                  />
                </div>

                <button
                  type="submit"
                  className="btn btn-primary"
                  disabled={relocateSubmitting}
                >
                  {relocateSubmitting ? 'Relocating...' : 'Confirm Relocation'}
                </button>
              </form>
            )}

            {relocateResult && (
              <div className="banner-success" role="status">
                <span>
                  Relocated <strong>{relocateResult.plate ?? `#${relocateResult.sessionId}`}</strong>{' '}
                  to <strong>{relocateResult.actualSlotLabel}</strong>.
                </span>
              </div>
            )}
          </div>

          <hr style={{ border: 0, borderTop: '1px solid var(--border-subtle)', margin: 0 }} />

          <div className="stack-2">
            <h3 className="card-title" style={{ fontSize: '18px' }}>
              Simulated Slot Sensor / Debouncer Tester
            </h3>
            {obsError && (
              <div className="banner-error" role="alert">
                <AlertCircle size={18} aria-hidden="true" />
                <span>{obsError}</span>
              </div>
            )}
            <div className="grid-2">
              <div className="field">
                <label htmlFor="obs-slot">Slot</label>
                <select
                  id="obs-slot"
                  className="select"
                  value={obsSlotId}
                  onChange={(e) => setObsSlotId(e.target.value)}
                >
                  {allSlots.map((slot) => (
                    <option key={slot.id} value={String(slot.id)}>
                      {slot.label} ({slot.status})
                    </option>
                  ))}
                </select>
              </div>
              <div className="field">
                <label htmlFor="obs-state">Observation</label>
                <select
                  id="obs-state"
                  className="select"
                  value={obsOccupied ? 'true' : 'false'}
                  onChange={(e) => setObsOccupied(e.target.value === 'true')}
                >
                  <option value="true">Occupied (coverage {obsCoverage})</option>
                  <option value="false">Empty</option>
                </select>
              </div>
            </div>
            <div className="field">
              <label htmlFor="obs-cov">Coverage (0.0 – 1.0)</label>
              <input
                id="obs-cov"
                type="number"
                min="0"
                max="1"
                step="0.05"
                className="input"
                value={obsCoverage}
                onChange={(e) => setObsCoverage(e.target.value)}
              />
            </div>
            <div className="row-wrap">
              <button
                type="button"
                className="btn btn-secondary btn-sm"
                disabled={obsSubmitting || !obsSlotId}
                onClick={() => void handleSendObservations(1)}
              >
                Send 1 Observation
              </button>
              <button
                type="button"
                className="btn btn-primary btn-sm"
                disabled={obsSubmitting || !obsSlotId}
                onClick={() => void handleSendObservations(3)}
              >
                Send 3 Consecutive (Confirm State)
              </button>
            </div>
            {obsResult && (
              <div className="banner-info" role="status">
                <div className="row-wrap" style={{ justifyContent: 'space-between', width: '100%' }}>
                  <span>
                    Slot <strong>{obsResult.label}</strong> →{' '}
                    <SlotStatusBadge status={obsResult.debouncedStatus} compact /> •
                    Resolution: <strong>{obsResult.resolution}</strong>
                  </span>
                  {obsResult.eventId !== null && (
                    <button
                      type="button"
                      className="btn btn-secondary btn-sm"
                      onClick={() => setWhyEventId(obsResult.eventId)}
                    >
                      <HelpCircle size={15} aria-hidden="true" />
                      <span>Why?</span>
                    </button>
                  )}
                </div>
              </div>
            )}
          </div>
        </section>
      </div>

      <ExplanationPanel eventId={whyEventId} onClose={() => setWhyEventId(null)} />
    </div>
  );
}
