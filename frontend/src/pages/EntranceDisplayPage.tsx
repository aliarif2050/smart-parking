import { useEffect, useState } from 'react';
import { Link, useNavigate, useParams } from 'react-router-dom';
import {
  AlertTriangle,
  ArrowLeft,
  Clock,
  Lock,
  Maximize2,
  ShieldAlert,
  Unlock,
  Wifi,
  WifiOff,
} from 'lucide-react';
import { wsClient } from '../api/ws';
import { useApp } from '../context/AppContext';
import type { GateDisplayEvent } from '../types/api';
import { formatKarachiTime, formatPaisa } from '../utils/format';

export function EntranceDisplayPage() {
  const { gateId = '1' } = useParams();
  const navigate = useNavigate();
  const {
    user,
    lots,
    wsStatus,
    connectionLost,
    scenarioTime,
    isReplayMode,
    updateScenarioTime,
  } = useApp();

  const [display, setDisplay] = useState<GateDisplayEvent | null>(null);
  const [liveNowIso, setLiveNowIso] = useState(() => new Date().toISOString());

  useEffect(() => {
    const timer = window.setInterval(() => {
      setLiveNowIso(new Date().toISOString());
    }, 1000);
    return () => window.clearInterval(timer);
  }, []);

  useEffect(() => {
    if (!user || (user.role !== 'GUARD' && user.role !== 'ADMIN')) {
      return;
    }
    const topic = `/topic/gates/${gateId}/display`;
    return wsClient.subscribe<GateDisplayEvent>(topic, (payload) => {
      setDisplay(payload);
      if (payload.scenarioTime) {
        updateScenarioTime(payload.scenarioTime);
      }
    });
  }, [gateId, user, updateScenarioTime]);

  if (!user || (user.role !== 'GUARD' && user.role !== 'ADMIN')) {
    return (
      <div className="page-content">
        <div className="card stack-2" style={{ maxWidth: '560px', margin: '32px auto' }}>
          <div className="row-wrap">
            <ShieldAlert size={24} color="#991b1b" aria-hidden="true" />
            <h1 className="card-title">Guard or Admin Sign-In Required</h1>
          </div>
          <p style={{ margin: 0 }}>
            Gate entrance guidance displays subscribe to protected plate events and
            require a GUARD or ADMIN account.
          </p>
          <div className="row-wrap">
            <Link to="/login" className="btn btn-primary">
              Sign In
            </Link>
            <Link to="/" className="btn btn-secondary">
              Back to Lots Overview
            </Link>
          </div>
        </div>
      </div>
    );
  }

  const matchedLot = lots.find((l) => String(l.id) === String(gateId));
  const lotLabel = matchedLot ? `${matchedLot.name} — Gate ${gateId}` : `Gate ${gateId}`;
  const clockLabel = formatKarachiTime(display?.scenarioTime ?? scenarioTime ?? liveNowIso);

  const heroSlot = display?.slotLabel
    ? display.slotLabel
    : display?.status === 'LOT_FULL'
      ? 'LOT FULL'
      : display?.status === 'MANUAL_REQUIRED'
        ? 'ASSISTANCE'
        : 'READY';

  const isBarrierOpen =
    display?.status === 'ASSIGNED' ||
    display?.status === 'EXIT_OPEN' ||
    display?.status === 'BARRIER_OPEN' ||
    display?.status === 'CLOSED';

  const toggleFullscreen = () => {
    if (!document.fullscreenElement) {
      void document.documentElement.requestFullscreen?.();
    } else {
      void document.exitFullscreen?.();
    }
  };

  return (
    <div className="display-screen">
      <header className="display-topbar">
        <div className="row-wrap">
          <Link
            to={user.role === 'GUARD' ? '/guard' : `/monitor/${gateId}`}
            className="btn btn-secondary btn-sm"
          >
            <ArrowLeft size={16} aria-hidden="true" />
            <span>Back</span>
          </Link>
          <strong style={{ fontSize: '22px' }}>{lotLabel}</strong>
          <span
            className={`pill ${
              isReplayMode ? 'pill-mode-replay' : 'pill-mode-simulated'
            }`}
          >
            {isReplayMode ? 'REPLAY' : 'SIMULATED'}
          </span>
        </div>

        <div className="row-wrap">
          <label htmlFor="display-gate-select" style={{ color: '#e2e8f0', fontSize: '14px' }}>
            Gate
          </label>
          <select
            id="display-gate-select"
            className="select input-inline"
            value={gateId}
            onChange={(e) => navigate(`/display/${e.target.value}`)}
          >
            {lots.length > 0 ? (
              lots.map((lot) => (
                <option key={lot.id} value={String(lot.id)}>
                  Gate {lot.id} ({lot.name})
                </option>
              ))
            ) : (
              <option value="1">Gate 1</option>
            )}
          </select>

          <span className="pill pill-clock">
            <Clock size={14} aria-hidden="true" />
            <span>{clockLabel} PKT</span>
          </span>

          <span
            className={`pill ${
              wsStatus === 'Connected'
                ? 'pill-ws-connected'
                : wsStatus === 'Reconnecting'
                  ? 'pill-ws-reconnecting'
                  : 'pill-ws-disconnected'
            }`}
          >
            {wsStatus === 'Connected' ? (
              <Wifi size={14} aria-hidden="true" />
            ) : (
              <WifiOff size={14} aria-hidden="true" />
            )}
            <span>{wsStatus}</span>
          </span>

          <button
            type="button"
            className="btn btn-secondary btn-sm"
            onClick={toggleFullscreen}
          >
            <Maximize2 size={15} aria-hidden="true" />
            <span>Fullscreen</span>
          </button>
        </div>
      </header>

      {connectionLost && (
        <div className="banner-reconnect" role="status" aria-live="polite">
          <AlertTriangle size={18} aria-hidden="true" />
          <span>Connection lost, reconnecting...</span>
        </div>
      )}

      <main className="display-stage" aria-live="polite">
        <div
          className="pill"
          style={{
            background: isBarrierOpen ? '#065f46' : '#334155',
            color: '#ffffff',
            fontSize: '18px',
            padding: '8px 18px',
          }}
        >
          {isBarrierOpen ? (
            <Unlock size={20} aria-hidden="true" />
          ) : (
            <Lock size={20} aria-hidden="true" />
          )}
          <span>
            {display
              ? `${display.status}${isBarrierOpen ? ' — BARRIER OPEN' : ''}`
              : 'AWAITING VEHICLE AT GATE'}
          </span>
        </div>

        <h1 className="display-slot-hero">{heroSlot}</h1>

        {(display?.maskedPlate || display?.ticketCode) && (
          <div className="display-plate">
            {display.maskedPlate ?? display.ticketCode}
          </div>
        )}

        <p className="display-message">
          {display?.message ??
            `Listening on STOMP /topic/gates/${gateId}/display for Java gate assignments.`}
        </p>

        {display?.feePaisa !== null && display?.feePaisa !== undefined && (
          <div
            style={{
              fontSize: '32px',
              fontWeight: 700,
              color: '#93c5fd',
              fontVariantNumeric: 'tabular-nums',
            }}
          >
            Fee: {formatPaisa(display.feePaisa)}
          </div>
        )}
      </main>
    </div>
  );
}
