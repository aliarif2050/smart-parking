import { useEffect, useState } from 'react';
import { AlertCircle, CheckCircle2, HelpCircle, X } from 'lucide-react';
import { ApiError, eventsApi } from '../api/client';
import type { EventExplanation } from '../types/api';
import { formatConfidence, formatKarachiDateTime } from '../utils/format';

interface ExplanationPanelProps {
  eventId: number | null;
  onClose: () => void;
}

export function ExplanationPanel({ eventId, onClose }: ExplanationPanelProps) {
  const [data, setData] = useState<EventExplanation | null>(null);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    if (eventId === null) {
      setData(null);
      return;
    }
    let cancelled = false;
    setLoading(true);
    setError(null);
    eventsApi
      .explanation(eventId)
      .then((res) => {
        if (!cancelled) setData(res);
      })
      .catch((err) => {
        if (!cancelled) {
          setError(
            err instanceof ApiError
              ? err.detail
              : 'Unable to load Java decision explanation'
          );
        }
      })
      .finally(() => {
        if (!cancelled) setLoading(false);
      });
    return () => {
      cancelled = true;
    };
  }, [eventId]);

  if (eventId === null) return null;

  return (
    <div
      className="drawer-backdrop"
      role="dialog"
      aria-modal="true"
      aria-labelledby="why-panel-title"
      onClick={onClose}
    >
      <div className="drawer-panel" onClick={(e) => e.stopPropagation()}>
        <div className="card-header">
          <div className="row-wrap">
            <HelpCircle size={22} color="#1d4ed8" aria-hidden="true" />
            <h2 id="why-panel-title" className="card-title">
              Why? Java Decision Trace #{eventId}
            </h2>
          </div>
          <button
            type="button"
            className="btn btn-secondary btn-sm"
            onClick={onClose}
            aria-label="Close explanation panel"
          >
            <X size={16} aria-hidden="true" />
            Close
          </button>
        </div>

        {loading && <p>Loading decision explanation from Java...</p>}

        {error && (
          <div className="banner-error" role="alert">
            <AlertCircle size={18} aria-hidden="true" />
            <span>{error}</span>
          </div>
        )}

        {!loading && !error && data && (
          <div className="stack-2">
            <div className="card" style={{ background: 'var(--surface-subtle)' }}>
              <div className="stat-label">{data.eventType}</div>
              <p style={{ margin: '6px 0', fontWeight: 700, fontSize: '18px' }}>
                {data.summary}
              </p>
              <div className="field-hint">
                <strong>Deciding Java Rule:</strong> {data.ruleApplied}
              </div>
              <div className="field-hint">
                <strong>Occurred:</strong> {formatKarachiDateTime(data.occurredAt)}
                {data.sessionId !== null && ` • Session #${data.sessionId}`}
              </div>
            </div>

            {data.plateVoting && (
              <div className="card">
                <h3 className="card-title" style={{ fontSize: '17px', marginBottom: '8px' }}>
                  Plate Voting (PlateVoter)
                </h3>
                <div className="row-wrap" style={{ justifyContent: 'space-between' }}>
                  <div>
                    <div className="field-hint">Elected Plate</div>
                    <strong style={{ fontSize: '20px' }}>
                      {data.plateVoting.electedPlate ?? 'None'}
                    </strong>
                  </div>
                  <div>
                    <div className="field-hint">Average Confidence</div>
                    <strong>{formatConfidence(data.plateVoting.averageConfidence)}</strong>
                  </div>
                  <div>
                    <div className="field-hint">Java Gate</div>
                    <span
                      className={`pill ${
                        data.plateVoting.accepted
                          ? 'pill-ws-connected'
                          : 'pill-ws-reconnecting'
                      }`}
                    >
                      <CheckCircle2 size={14} aria-hidden="true" />
                      {data.plateVoting.accepted ? 'Accepted' : 'Manual Required'}
                    </span>
                  </div>
                </div>
              </div>
            )}

            <div className="card">
              <h3 className="card-title" style={{ fontSize: '17px', marginBottom: '8px' }}>
                Raw OCR Reads ({data.rawReads.length})
              </h3>
              {data.rawReads.length === 0 ? (
                <p className="field-hint" style={{ margin: 0 }}>
                  No frame OCR reads attached to this event.
                </p>
              ) : (
                <div className="table-wrap">
                  <table>
                    <thead>
                      <tr>
                        <th>Clip / t</th>
                        <th>Raw Text</th>
                        <th>Normalised</th>
                        <th>Confidence</th>
                        <th>Crop</th>
                      </tr>
                    </thead>
                    <tbody>
                      {data.rawReads.map((read, idx) => (
                        <tr key={`${read.clip ?? 'sim'}-${read.tMs}-${idx}`}>
                          <td className="tabular">
                            {read.clip ?? 'gate'} @ {read.tMs} ms
                          </td>
                          <td>{read.raw}</td>
                          <td>
                            <strong>{read.normalised ?? '--'}</strong>
                          </td>
                          <td className="tabular">{formatConfidence(read.confidence)}</td>
                          <td>
                            {read.cropUrl ? (
                              <img
                                src={read.cropUrl}
                                alt={`Plate crop ${read.raw}`}
                                style={{
                                  maxWidth: '96px',
                                  maxHeight: '36px',
                                  borderRadius: '4px',
                                  border: '1px solid var(--border)',
                                }}
                              />
                            ) : (
                              <span className="field-hint">--</span>
                            )}
                          </td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div>
              )}
            </div>

            {data.fuzzyMatch && (
              <div className="card">
                <h3 className="card-title" style={{ fontSize: '17px', marginBottom: '8px' }}>
                  Plate Matcher (Levenshtein Distance)
                </h3>
                <pre
                  style={{
                    margin: 0,
                    padding: '12px',
                    background: 'var(--surface-subtle)',
                    borderRadius: '6px',
                    overflowX: 'auto',
                    fontSize: '14px',
                  }}
                >
                  {JSON.stringify(data.fuzzyMatch, null, 2)}
                </pre>
              </div>
            )}

            {data.reidDecision && (
              <div className="card">
                <h3 className="card-title" style={{ fontSize: '17px', marginBottom: '8px' }}>
                  Re-ID Candidate Scores ({data.reidDecision.outcome})
                </h3>
                <p className="field-hint" style={{ marginTop: 0 }}>
                  Selected Session:{' '}
                  <strong>
                    {data.reidDecision.selectedSessionId !== null
                      ? `#${data.reidDecision.selectedSessionId}`
                      : 'Guard decision required'}
                  </strong>
                  {data.reidDecision.selectedScore !== null &&
                    ` (cosine ${data.reidDecision.selectedScore.toFixed(3)})`}
                </p>
                {data.reidDecision.candidates.length === 0 ? (
                  <p className="field-hint" style={{ margin: 0 }}>
                    No candidate vectors recorded.
                  </p>
                ) : (
                  <div className="table-wrap">
                    <table>
                      <thead>
                        <tr>
                          <th>Session</th>
                          <th>Plate</th>
                          <th>Cosine Score</th>
                        </tr>
                      </thead>
                      <tbody>
                        {data.reidDecision.candidates.map((cand) => (
                          <tr key={cand.sessionId}>
                            <td className="tabular">#{cand.sessionId}</td>
                            <td>
                              <strong>{cand.plate ?? 'Ticket'}</strong>
                            </td>
                            <td className="tabular">{cand.cosineScore.toFixed(3)}</td>
                          </tr>
                        ))}
                      </tbody>
                    </table>
                  </div>
                )}
              </div>
            )}
          </div>
        )}
      </div>
    </div>
  );
}
