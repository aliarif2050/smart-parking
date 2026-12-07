import { useEffect, useState } from 'react';
import { Link, useParams } from 'react-router-dom';
import { AlertCircle, ArrowLeft, Printer, ShieldAlert } from 'lucide-react';
import { ApiError, receiptsApi } from '../api/client';
import { useApp } from '../context/AppContext';
import type { ReceiptDto } from '../types/api';
import { formatKarachiDateTime, formatPaisa } from '../utils/format';

export function ReceiptPage() {
  const { no = '' } = useParams();
  const { user } = useApp();

  const [receipt, setReceipt] = useState<ReceiptDto | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    if (!user || (user.role !== 'DRIVER' && user.role !== 'GUARD')) return;
    let cancelled = false;
    setLoading(true);
    setError(null);
    receiptsApi
      .get(no)
      .then((data) => {
        if (!cancelled) setReceipt(data);
      })
      .catch((err) => {
        if (!cancelled) {
          setError(err instanceof ApiError ? err.detail : 'Unable to load receipt');
        }
      })
      .finally(() => {
        if (!cancelled) setLoading(false);
      });
    return () => {
      cancelled = true;
    };
  }, [no, user]);

  if (!user || (user.role !== 'DRIVER' && user.role !== 'GUARD')) {
    return (
      <div className="card stack-2" style={{ maxWidth: '560px', margin: '24px auto' }}>
        <div className="row-wrap">
          <ShieldAlert size={24} color="#991b1b" aria-hidden="true" />
          <h1 className="card-title">Driver or Guard Sign-In Required</h1>
        </div>
        <p style={{ margin: 0 }}>
          Receipts contain vehicle plate and stay details and are accessible only to
          the session owner or a GUARD.
        </p>
        <Link to="/login" className="btn btn-primary" style={{ width: 'fit-content' }}>
          Sign In
        </Link>
      </div>
    );
  }

  const backTarget = user.role === 'GUARD' ? '/guard' : '/my/sessions';

  return (
    <div className="stack-3">
      <div className="row-wrap no-print" style={{ justifyContent: 'space-between' }}>
        <Link to={backTarget} className="btn btn-secondary">
          <ArrowLeft size={16} aria-hidden="true" />
          <span>Back</span>
        </Link>
        {receipt && (
          <button
            type="button"
            className="btn btn-primary"
            onClick={() => window.print()}
          >
            <Printer size={16} aria-hidden="true" />
            <span>Print Receipt</span>
          </button>
        )}
      </div>

      {loading && <div className="card">Loading receipt {no}...</div>}

      {error && (
        <div className="banner-error" role="alert">
          <AlertCircle size={18} aria-hidden="true" />
          <span>{error}</span>
        </div>
      )}

      {!loading && !error && receipt && (
        <article className="receipt-sheet stack-3" aria-label="Parking payment receipt">
          <div className="row-wrap" style={{ justifyContent: 'space-between', borderBottom: '2px solid var(--border)', paddingBottom: '16px' }}>
            <div>
              <h1 style={{ margin: 0, fontSize: '24px' }}>Smart City Parking</h1>
              <div className="field-hint">Official Simulated Payment Receipt</div>
            </div>
            <div style={{ textAlign: 'right' }}>
              <strong className="tabular" style={{ fontSize: '18px' }}>
                {receipt.receiptNo}
              </strong>
              <div className="field-hint">
                Issued: {formatKarachiDateTime(receipt.issuedAt)}
              </div>
            </div>
          </div>

          <div className="table-wrap">
            <table>
              <tbody>
                <tr>
                  <th>Parking Lot</th>
                  <td>{receipt.lotName}</td>
                </tr>
                <tr>
                  <th>Slot</th>
                  <td>{receipt.slotLabel}</td>
                </tr>
                <tr>
                  <th>Plate</th>
                  <td>
                    <strong>{receipt.plate ?? 'Anonymous QR Ticket'}</strong>
                  </td>
                </tr>
                <tr>
                  <th>Ticket Code</th>
                  <td>
                    <code>{receipt.ticketCode}</code>
                  </td>
                </tr>
                <tr>
                  <th>Entry Time</th>
                  <td className="tabular">{formatKarachiDateTime(receipt.entryAt)}</td>
                </tr>
                <tr>
                  <th>Exit Time</th>
                  <td className="tabular">{formatKarachiDateTime(receipt.exitAt)}</td>
                </tr>
                <tr>
                  <th>Duration</th>
                  <td className="tabular">{receipt.durationMinutes} minutes</td>
                </tr>
                <tr>
                  <th>Tariff Policy</th>
                  <td>{receipt.tariffType}</td>
                </tr>
                <tr>
                  <th>Payment Method</th>
                  <td>{receipt.method}</td>
                </tr>
                <tr>
                  <th>Gateway Reference</th>
                  <td>
                    <code>{receipt.gatewayRef ?? '--'}</code>
                  </td>
                </tr>
                <tr>
                  <th>Session / Payment ID</th>
                  <td className="tabular">
                    Session #{receipt.sessionId} • Payment #{receipt.paymentId}
                  </td>
                </tr>
              </tbody>
            </table>
          </div>

          <div
            style={{
              display: 'flex',
              justifyContent: 'space-between',
              alignItems: 'center',
              background: 'var(--surface-subtle)',
              padding: '16px',
              borderRadius: 'var(--radius)',
              border: '1px solid var(--border-subtle)',
            }}
          >
            <strong style={{ fontSize: '18px' }}>Total Amount Paid</strong>
            <strong
              className="tabular"
              style={{ fontSize: '28px', color: 'var(--free-ink)' }}
            >
              {formatPaisa(receipt.amountPaisa)}
            </strong>
          </div>
        </article>
      )}
    </div>
  );
}
