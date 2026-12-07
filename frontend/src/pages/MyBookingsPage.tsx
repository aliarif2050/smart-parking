import { useCallback, useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import {
  AlertCircle,
  CalendarClock,
  RefreshCw,
  ShieldAlert,
  Trash2,
} from 'lucide-react';
import { ApiError, bookingsApi } from '../api/client';
import { useApp } from '../context/AppContext';
import type { BookingDto } from '../types/api';
import { formatKarachiDateTime } from '../utils/format';

export function MyBookingsPage() {
  const { user, selectedLotId, refreshLots } = useApp();
  const [bookings, setBookings] = useState<BookingDto[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [confirmCancelId, setConfirmCancelId] = useState<number | null>(null);
  const [cancellingId, setCancellingId] = useState<number | null>(null);

  const loadBookings = useCallback(async () => {
    if (!user || user.role !== 'DRIVER') return;
    setLoading(true);
    setError(null);
    try {
      const data = await bookingsApi.mine();
      setBookings(data);
    } catch (err) {
      setError(err instanceof ApiError ? err.detail : 'Unable to load bookings');
    } finally {
      setLoading(false);
    }
  }, [user]);

  useEffect(() => {
    void loadBookings();
  }, [loadBookings]);

  if (!user || user.role !== 'DRIVER') {
    return (
      <div className="card stack-2" style={{ maxWidth: '560px', margin: '24px auto' }}>
        <div className="row-wrap">
          <ShieldAlert size={24} color="#991b1b" aria-hidden="true" />
          <h1 className="card-title">Driver Role Required</h1>
        </div>
        <p style={{ margin: 0 }}>
          Sign in with a <strong>DRIVER</strong> account to view or cancel your
          advance bookings.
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

  const handleConfirmCancel = async (id: number) => {
    setCancellingId(id);
    setError(null);
    try {
      await bookingsApi.cancel(id);
      setConfirmCancelId(null);
      await Promise.all([loadBookings(), refreshLots()]);
    } catch (err) {
      setError(err instanceof ApiError ? err.detail : 'Unable to cancel booking');
    } finally {
      setCancellingId(null);
    }
  };

  return (
    <div className="stack-3">
      <div className="page-header">
        <div>
          <h1 className="page-title">My Bookings</h1>
          <p className="page-subtitle">
            Confirmed bookings expire automatically 20 minutes after start if you do not
            arrive.
          </p>
        </div>
        <div className="row-wrap">
          <Link to={`/book/${selectedLotId}`} className="btn btn-primary">
            <CalendarClock size={16} aria-hidden="true" />
            <span>Book New Slot</span>
          </Link>
          <button
            type="button"
            className="btn btn-secondary"
            onClick={() => void loadBookings()}
            disabled={loading}
          >
            <RefreshCw size={16} aria-hidden="true" />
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
        <div className="card">Loading your bookings...</div>
      ) : bookings.length === 0 ? (
        <div className="card stack-2">
          <p style={{ margin: 0 }}>You have no advance bookings yet.</p>
          <div>
            <Link to={`/book/${selectedLotId}`} className="btn btn-primary btn-sm">
              Book a Slot
            </Link>
          </div>
        </div>
      ) : (
        <div className="stack-2">
          {bookings.map((booking) => (
            <article key={booking.id} className="card stack-2">
              <div className="row-wrap" style={{ justifyContent: 'space-between' }}>
                <div className="row-wrap">
                  <strong style={{ fontSize: '19px' }}>
                    {booking.lotName} — {booking.slotLabel}
                  </strong>
                  <span className="pill pill-ws-disconnected">
                    {booking.plate}
                  </span>
                  <span
                    className={`pill ${
                      booking.status === 'CONFIRMED'
                        ? 'pill-ws-connected'
                        : booking.status === 'CANCELLED' || booking.status === 'EXPIRED'
                          ? 'pill-ws-reconnecting'
                          : 'pill-ws-disconnected'
                    }`}
                  >
                    {booking.status}
                  </span>
                </div>
                <span className="field-hint tabular">Booking #{booking.id}</span>
              </div>

              <div className="field-hint">
                Window: <strong>{formatKarachiDateTime(booking.startAt)}</strong> →{' '}
                <strong>{formatKarachiDateTime(booking.endAt)}</strong>
              </div>

              {booking.status === 'CONFIRMED' && (
                <div>
                  {confirmCancelId === booking.id ? (
                    <div
                      className="banner-error row-wrap"
                      role="alertdialog"
                      aria-label={`Confirm cancel booking ${booking.id}`}
                      style={{ justifyContent: 'space-between' }}
                    >
                      <span>
                        Cancel booking #{booking.id} for {booking.slotLabel}?
                      </span>
                      <div className="row-wrap">
                        <button
                          type="button"
                          className="btn btn-danger btn-sm"
                          disabled={cancellingId === booking.id}
                          onClick={() => void handleConfirmCancel(booking.id)}
                        >
                          {cancellingId === booking.id
                            ? 'Cancelling...'
                            : 'Confirm Cancel'}
                        </button>
                        <button
                          type="button"
                          className="btn btn-secondary btn-sm"
                          onClick={() => setConfirmCancelId(null)}
                        >
                          Keep Booking
                        </button>
                      </div>
                    </div>
                  ) : (
                    <button
                      type="button"
                      className="btn btn-secondary btn-sm"
                      onClick={() => setConfirmCancelId(booking.id)}
                    >
                      <Trash2 size={15} aria-hidden="true" />
                      <span>Cancel Booking</span>
                    </button>
                  )}
                </div>
              )}
            </article>
          ))}
        </div>
      )}
    </div>
  );
}
