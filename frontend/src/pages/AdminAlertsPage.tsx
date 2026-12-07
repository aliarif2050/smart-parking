import { useCallback, useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import { AlertCircle, CheckCircle2, RefreshCw, ShieldAlert } from 'lucide-react';
import { alertsApi, ApiError } from '../api/client';
import { wsClient } from '../api/ws';
import { useApp } from '../context/AppContext';
import type { AlertItem, AlertTopicEvent } from '../types/api';
import { formatKarachiDateTime } from '../utils/format';

export function AdminAlertsPage() {
  const { user, selectedLotId } = useApp();
  const [alerts, setAlerts] = useState<AlertItem[]>([]);
  const [onlyOpen, setOnlyOpen] = useState(true);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  const loadAlerts = useCallback(async () => {
    if (!user || (user.role !== 'ADMIN' && user.role !== 'GUARD')) return;
    setLoading(true);
    setError(null);
    try {
      const data = await alertsApi.list({
        lotId: selectedLotId,
        acknowledged: onlyOpen ? false : undefined,
      });
      setAlerts(data);
    } catch (err) {
      setError(err instanceof ApiError ? err.detail : 'Failed to load alerts');
    } finally {
      setLoading(false);
    }
  }, [onlyOpen, selectedLotId, user]);

  useEffect(() => {
    void loadAlerts();
  }, [loadAlerts]);

  useEffect(() => {
    if (!user || (user.role !== 'ADMIN' && user.role !== 'GUARD')) return;
    return wsClient.subscribe<AlertTopicEvent>('/topic/alerts', () => {
      void loadAlerts();
    });
  }, [loadAlerts, user]);

  if (!user || (user.role !== 'ADMIN' && user.role !== 'GUARD')) {
    return (
      <div className="card stack-2" style={{ maxWidth: '560px', margin: '24px auto' }}>
        <div className="row-wrap">
          <ShieldAlert size={24} color="#991b1b" aria-hidden="true" />
          <h1 className="card-title">Admin or Guard Role Required</h1>
        </div>
        <Link to="/login" className="btn btn-primary" style={{ width: 'fit-content' }}>
          Sign In
        </Link>
      </div>
    );
  }

  const ackAlert = async (id: number) => {
    try {
      await alertsApi.acknowledge(id);
      await loadAlerts();
    } catch (err) {
      setError(err instanceof ApiError ? err.detail : 'Unable to acknowledge alert');
    }
  };

  return (
    <div className="stack-3">
      <div className="page-header">
        <div>
          <h1 className="page-title">Alerts Queue</h1>
          <p className="page-subtitle">
            Deduplicated operational alerts raised by Java services for Lot #{selectedLotId}.
          </p>
        </div>
        <div className="row-wrap">
          <button
            type="button"
            className={`btn btn-sm ${onlyOpen ? 'btn-primary' : 'btn-secondary'}`}
            onClick={() => setOnlyOpen(true)}
          >
            Unacknowledged
          </button>
          <button
            type="button"
            className={`btn btn-sm ${!onlyOpen ? 'btn-primary' : 'btn-secondary'}`}
            onClick={() => setOnlyOpen(false)}
          >
            All Alerts
          </button>
          <button
            type="button"
            className="btn btn-secondary btn-sm"
            onClick={() => void loadAlerts()}
          >
            <RefreshCw size={15} aria-hidden="true" />
            <span>Refresh</span>
          </button>
        </div>
      </div>

      {error && (
        <div className="banner-error" role="alert">
          <AlertCircle size={18} aria-hidden="true" />
          <span>{error}</span>
        </div>
      )}

      {loading ? (
        <div className="card">Loading alerts...</div>
      ) : alerts.length === 0 ? (
        <div className="card">No matching alerts for this lot.</div>
      ) : (
        <div className="feed-list">
          {alerts.map((alert) => (
            <div key={alert.id} className="feed-item">
              <div style={{ flex: 1 }}>
                <div className="row-wrap">
                  <span className={`pill severity-${alert.severity}`}>
                    {alert.severity}
                  </span>
                  <strong>{alert.type}</strong>
                  <span className="field-hint">
                    {alert.lotName} • {formatKarachiDateTime(alert.createdAt)}
                  </span>
                </div>
                <p style={{ margin: '6px 0 0' }}>{alert.message}</p>
              </div>
              {alert.acknowledgedAt ? (
                <span className="pill pill-ws-connected">
                  <CheckCircle2 size={14} aria-hidden="true" />
                  <span>Acknowledged</span>
                </span>
              ) : (
                <button
                  type="button"
                  className="btn btn-secondary btn-sm"
                  onClick={() => void ackAlert(alert.id)}
                >
                  Acknowledge
                </button>
              )}
            </div>
          ))}
        </div>
      )}
    </div>
  );
}
