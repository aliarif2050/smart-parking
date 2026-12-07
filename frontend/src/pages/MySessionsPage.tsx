import { useCallback, useEffect, useRef, useState } from 'react';
import { Link } from 'react-router-dom';
import {
  AlertCircle,
  Car,
  CheckCircle2,
  CreditCard,
  FileText,
  RefreshCw,
  ShieldAlert,
} from 'lucide-react';
import { ApiError, paymentsApi, sessionsApi } from '../api/client';
import { useApp } from '../context/AppContext';
import type {
  DriverSessionDto,
  PaymentMethod,
  PaymentOutcome,
  PaymentResponse,
} from '../types/api';
import {
  createIdempotencyKey,
  formatKarachiDateTime,
  formatPaisa,
} from '../utils/format';

export function MySessionsPage() {
  const { user } = useApp();
  const [sessions, setSessions] = useState<DriverSessionDto[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  const [methodBySession, setMethodBySession] = useState<Record<number, PaymentMethod>>({});
  const [keysBySession, setKeysBySession] = useState<Record<number, string>>({});
  const [resultsBySession, setResultsBySession] = useState<Record<number, PaymentResponse>>({});
  const [payErrorBySession, setPayErrorBySession] = useState<Record<number, string>>({});
  const [payingSessionId, setPayingSessionId] = useState<number | null>(null);
  const inFlightRef = useRef<Set<number>>(new Set());

  const loadSessions = useCallback(async () => {
    if (!user || user.role !== 'DRIVER') return;
    setLoading(true);
    setError(null);
    try {
      const data = await sessionsApi.mine();
      setSessions(data);
      setKeysBySession((prev) => {
        const next = { ...prev };
        for (const s of data) {
          if (s.status === 'AWAITING_PAYMENT' && !next[s.id]) {
            next[s.id] = createIdempotencyKey();
          }
        }
        return next;
      });
    } catch (err) {
      setError(err instanceof ApiError ? err.detail : 'Unable to load your sessions');
    } finally {
      setLoading(false);
    }
  }, [user]);

  useEffect(() => {
    void loadSessions();
  }, [loadSessions]);

  if (!user || user.role !== 'DRIVER') {
    return (
      <div className="card stack-2" style={{ maxWidth: '560px', margin: '24px auto' }}>
        <div className="row-wrap">
          <ShieldAlert size={24} color="#991b1b" aria-hidden="true" />
          <h1 className="card-title">Driver Role Required</h1>
        </div>
        <p style={{ margin: 0 }}>
          Sign in with a <strong>DRIVER</strong> account to view parking sessions, pay
          fees, and download receipts.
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

  const handlePay = async (sessionId: number, outcome: PaymentOutcome) => {
    if (inFlightRef.current.has(sessionId)) return;
    inFlightRef.current.add(sessionId);
    setPayingSessionId(sessionId);
    setPayErrorBySession((prev) => {
      const next = { ...prev };
      delete next[sessionId];
      return next;
    });

    const method = methodBySession[sessionId] ?? 'CARD_SIM';
    const key = keysBySession[sessionId] ?? createIdempotencyKey();
    if (!keysBySession[sessionId]) {
      setKeysBySession((prev) => ({ ...prev, [sessionId]: key }));
    }

    try {
      const res = await paymentsApi.pay(sessionId, {
        method,
        outcome,
        idempotencyKey: key,
      });
      setResultsBySession((prev) => ({ ...prev, [sessionId]: res }));
      if (!res.barrierOpen) {
        // Failed / declined / timeout attempt -> rotate idempotencyKey for the next retry
        setKeysBySession((prev) => ({ ...prev, [sessionId]: createIdempotencyKey() }));
      }
      await loadSessions();
    } catch (err) {
      const msg = err instanceof ApiError ? err.detail : 'Payment request failed';
      setPayErrorBySession((prev) => ({ ...prev, [sessionId]: msg }));
    } finally {
      inFlightRef.current.delete(sessionId);
      setPayingSessionId(null);
    }
  };

  return (
    <div className="stack-3">
      <div className="page-header">
        <div>
          <h1 className="page-title">My Parking Sessions &amp; Payments</h1>
          <p className="page-subtitle">
            Active stays, simulated sandbox payment (no card numbers collected), and
            official receipts.
          </p>
        </div>
        <button
          type="button"
          className="btn btn-secondary"
          onClick={() => void loadSessions()}
          disabled={loading}
        >
          <RefreshCw size={16} aria-hidden="true" />
          <span>Refresh</span>
        </button>
      </div>

      {error && (
        <div className="banner-error" role="alert">
          <AlertCircle size={18} aria-hidden="true" />
          <span>{error}</span>
        </div>
      )}

      {loading ? (
        <div className="card">Loading your sessions...</div>
      ) : sessions.length === 0 ? (
        <div className="card stack-2">
          <p style={{ margin: 0 }}>No parking sessions found for your account yet.</p>
          <div>
            <Link to="/" className="btn btn-primary btn-sm">
              Explore Lots
            </Link>
          </div>
        </div>
      ) : (
        <div className="stack-2">
          {sessions.map((session) => {
            const payResult = resultsBySession[session.id];
            const payError = payErrorBySession[session.id];
            const activeMethod = methodBySession[session.id] ?? 'CARD_SIM';
            const idempotencyKey = keysBySession[session.id] ?? '';

            return (
              <article key={session.id} className="card stack-2">
                <div className="row-wrap" style={{ justifyContent: 'space-between' }}>
                  <div className="row-wrap">
                    <Car size={18} color="#1d4ed8" aria-hidden="true" />
                    <strong style={{ fontSize: '19px' }}>
                      {session.lotName} — {session.plate ?? session.ticketCode}
                    </strong>
                    <span
                      className={`pill ${
                        session.status === 'AWAITING_PAYMENT'
                          ? 'pill-ws-reconnecting'
                          : session.status === 'CLOSED'
                            ? 'pill-ws-connected'
                            : 'pill-ws-disconnected'
                      }`}
                    >
                      {session.status}
                    </span>
                  </div>
                  <span className="field-hint tabular">
                    Session #{session.id} • Ticket <code>{session.ticketCode}</code>
                  </span>
                </div>

                <div className="row-wrap" style={{ gap: '20px' }}>
                  <span>
                    Assigned Slot: <strong>{session.assignedSlotLabel}</strong>
                  </span>
                  {session.actualSlotLabel &&
                    session.actualSlotLabel !== session.assignedSlotLabel && (
                      <span>
                        Actual Slot: <strong>{session.actualSlotLabel}</strong>
                      </span>
                    )}
                  {session.tariffType && (
                    <span>
                      Tariff: <strong>{session.tariffType}</strong>
                    </span>
                  )}
                  {session.feePaisa !== null && (
                    <span>
                      Fee:{' '}
                      <strong className="tabular" style={{ fontSize: '18px' }}>
                        {formatPaisa(session.feePaisa)}
                      </strong>
                    </span>
                  )}
                </div>

                <div className="field-hint">
                  Entry: <strong>{formatKarachiDateTime(session.entryAt)}</strong>
                  {session.exitAt && (
                    <>
                      {' '}
                      • Exit: <strong>{formatKarachiDateTime(session.exitAt)}</strong>
                    </>
                  )}
                </div>

                {session.receiptNo && (
                  <div className="row-wrap">
                    <Link
                      to={`/receipt/${session.receiptNo}`}
                      className="btn btn-secondary btn-sm"
                    >
                      <FileText size={15} aria-hidden="true" />
                      <span>View Receipt ({session.receiptNo})</span>
                    </Link>
                  </div>
                )}

                {session.status === 'AWAITING_PAYMENT' && (
                  <div
                    className="card stack-2"
                    style={{ background: 'var(--surface-subtle)' }}
                  >
                    <div className="row-wrap" style={{ justifyContent: 'space-between' }}>
                      <div className="row-wrap">
                        <CreditCard size={18} color="#1d4ed8" aria-hidden="true" />
                        <strong>Simulated Payment Gateway</strong>
                      </div>
                      <span className="pill pill-mode-simulated">
                        SANDBOX ONLY — NO CARD NUMBER
                      </span>
                    </div>

                    {payError && (
                      <div className="banner-error" role="alert">
                        <AlertCircle size={18} aria-hidden="true" />
                        <span>{payError}</span>
                      </div>
                    )}

                    {payResult && (
                      <div
                        className={payResult.barrierOpen ? 'banner-success' : 'banner-error'}
                        role="status"
                      >
                        <CheckCircle2 size={18} aria-hidden="true" />
                        <div>
                          <strong>
                            {payResult.status}: {payResult.message}
                          </strong>
                          <div>
                            Barrier:{' '}
                            <strong>{payResult.barrierOpen ? 'OPEN' : 'CLOSED'}</strong>
                            {payResult.receiptNo && (
                              <>
                                {' '}
                                •{' '}
                                <Link to={`/receipt/${payResult.receiptNo}`}>
                                  Open Receipt {payResult.receiptNo}
                                </Link>
                              </>
                            )}
                          </div>
                        </div>
                      </div>
                    )}

                    <div className="row-wrap" style={{ justifyContent: 'space-between' }}>
                      <div className="field" style={{ minWidth: '220px' }}>
                        <label htmlFor={`pay-method-${session.id}`}>Payment Method</label>
                        <select
                          id={`pay-method-${session.id}`}
                          className="select"
                          value={activeMethod}
                          onChange={(e) =>
                            setMethodBySession((prev) => ({
                              ...prev,
                              [session.id]: e.target.value as PaymentMethod,
                            }))
                          }
                        >
                          <option value="CARD_SIM">Simulated Card (CARD_SIM)</option>
                          <option value="WALLET_SIM">Simulated Wallet (WALLET_SIM)</option>
                        </select>
                      </div>

                      <div className="row-wrap" style={{ alignSelf: 'flex-end' }}>
                        <button
                          type="button"
                          className="btn btn-primary"
                          disabled={payingSessionId === session.id}
                          onClick={() => void handlePay(session.id, 'APPROVE')}
                        >
                          Approve
                        </button>
                        <button
                          type="button"
                          className="btn btn-secondary"
                          disabled={payingSessionId === session.id}
                          onClick={() => void handlePay(session.id, 'DECLINE')}
                        >
                          Decline
                        </button>
                        <button
                          type="button"
                          className="btn btn-secondary"
                          disabled={payingSessionId === session.id}
                          onClick={() => void handlePay(session.id, 'TIMEOUT')}
                        >
                          Timeout
                        </button>
                      </div>
                    </div>

                    <div className="field-hint">
                      Idempotency Key: <code>{idempotencyKey}</code>
                    </div>
                  </div>
                )}
              </article>
            );
          })}
        </div>
      )}
    </div>
  );
}
