import { useCallback, useEffect, useMemo, useState, type FormEvent } from 'react';
import { Link, useLocation, useParams } from 'react-router-dom';
import {
  AlertCircle,
  CalendarClock,
  CheckCircle2,
  RefreshCw,
  ShieldAlert,
} from 'lucide-react';
import { ApiError, bookingsApi, lotsApi } from '../api/client';
import { SlotStatusBadge } from '../components/SlotStatusBadge';
import { useApp } from '../context/AppContext';
import type { BookingDto, LotAvailabilityResponse, PublicSlotAvailability } from '../types/api';
import {
  formatKarachiDateTime,
  karachiInputToUtcIso,
  toKarachiDateTimeInput,
} from '../utils/format';

function defaultStartAndEnd(): { start: string; end: string } {
  const now = new Date();
  const startDate = new Date(now.getTime() + 60 * 60 * 1000);
  startDate.setSeconds(0, 0);
  const endDate = new Date(startDate.getTime() + 60 * 60 * 1000);
  return {
    start: toKarachiDateTimeInput(startDate),
    end: toKarachiDateTimeInput(endDate),
  };
}

export function BookSlotPage() {
  const { lotId: lotParam = '1' } = useParams();
  const lotId = Number(lotParam) || 1;
  const location = useLocation();
  const { user, setSelectedLotId, refreshLots } = useApp();

  const initialWindow = useMemo(() => defaultStartAndEnd(), []);
  const [startInput, setStartInput] = useState(initialWindow.start);
  const [endInput, setEndInput] = useState(initialWindow.end);
  const [plate, setPlate] = useState('');
  const [selectedSlotId, setSelectedSlotId] = useState<number | null>(null);

  const [availability, setAvailability] = useState<LotAvailabilityResponse | null>(null);
  const [availLoading, setAvailLoading] = useState(true);
  const [availError, setAvailError] = useState<string | null>(null);

  const [submitting, setSubmitting] = useState(false);
  const [submitError, setSubmitError] = useState<string | null>(null);
  const [fieldErrors, setFieldErrors] = useState<Record<string, string>>({});
  const [createdBooking, setCreatedBooking] = useState<BookingDto | null>(null);

  useEffect(() => {
    setSelectedLotId(lotId);
  }, [lotId, setSelectedLotId]);

  const loadAvailability = useCallback(async () => {
    setAvailLoading(true);
    setAvailError(null);
    const startIso = karachiInputToUtcIso(startInput);
    const endIso = karachiInputToUtcIso(endInput);
    try {
      const data = await lotsApi.availability(
        lotId,
        startIso ?? undefined,
        endIso ?? undefined
      );
      setAvailability(data);
      setSelectedSlotId((prev) => {
        if (prev !== null && data.slots.some((s) => s.slotId === prev && s.bookable)) {
          return prev;
        }
        const firstBookable = data.slots.find((s) => s.bookable);
        return firstBookable ? firstBookable.slotId : null;
      });
    } catch (err) {
      setAvailError(
        err instanceof ApiError ? err.detail : 'Unable to load slot availability'
      );
      setAvailability(null);
    } finally {
      setAvailLoading(false);
    }
  }, [lotId, startInput, endInput]);

  useEffect(() => {
    void loadAvailability();
  }, [loadAvailability]);

  const sections = useMemo(() => {
    if (!availability) return [];
    const grouped = new Map<string, PublicSlotAvailability[]>();
    for (const slot of availability.slots) {
      const list = grouped.get(slot.sectionCode) ?? [];
      list.push(slot);
      grouped.set(slot.sectionCode, list);
    }
    return Array.from(grouped.entries());
  }, [availability]);

  const applyDurationHours = (hours: number) => {
    const startIso = karachiInputToUtcIso(startInput);
    if (!startIso) return;
    const end = new Date(new Date(startIso).getTime() + hours * 60 * 60 * 1000);
    setEndInput(toKarachiDateTimeInput(end));
  };

  const handleSubmit = async (e: FormEvent) => {
    e.preventDefault();
    setSubmitError(null);
    setFieldErrors({});
    setCreatedBooking(null);

    if (selectedSlotId === null) {
      setSubmitError('Select an available slot before submitting your booking.');
      return;
    }

    const startAt = karachiInputToUtcIso(startInput);
    const endAt = karachiInputToUtcIso(endInput);
    if (!startAt || !endAt) {
      setSubmitError('Please provide valid start and end timestamps.');
      return;
    }

    setSubmitting(true);
    try {
      const created = await bookingsApi.create({
        slotId: selectedSlotId,
        plate: plate.trim(),
        startAt,
        endAt,
      });
      setCreatedBooking(created);
      await Promise.all([loadAvailability(), refreshLots()]);
    } catch (err) {
      if (err instanceof ApiError) {
        setSubmitError(err.detail);
        setFieldErrors(err.errors);
      } else {
        setSubmitError('Booking submission failed. Please try again.');
      }
    } finally {
      setSubmitting(false);
    }
  };

  const isDriver = user?.role === 'DRIVER';

  return (
    <div className="stack-3">
      <div className="page-header">
        <div>
          <h1 className="page-title">
            Book a Slot — {availability?.name ?? `Lot #${lotId}`}
          </h1>
          <p className="page-subtitle">
            Half-open window <code>[start, end)</code> in Asia/Karachi (PKT). Java
            locks the chosen slot to prevent double-booking.
          </p>
        </div>
        <div className="row-wrap">
          {isDriver && (
            <Link to="/my/bookings" className="btn btn-secondary">
              My Bookings
            </Link>
          )}
          <button
            type="button"
            className="btn btn-secondary"
            onClick={() => void loadAvailability()}
            disabled={availLoading}
          >
            <RefreshCw size={16} aria-hidden="true" />
            <span>Check Availability</span>
          </button>
        </div>
      </div>

      {!isDriver && (
        <div className="banner-info" role="status">
          <ShieldAlert size={20} aria-hidden="true" />
          <div className="row-wrap" style={{ justifyContent: 'space-between', width: '100%' }}>
            <span>
              You are viewing public availability. Sign in with a{' '}
              <strong>DRIVER</strong> account to submit a booking.
            </span>
            <Link
              to="/login"
              state={{ from: location.pathname }}
              className="btn btn-primary btn-sm"
            >
              Sign In as Driver
            </Link>
          </div>
        </div>
      )}

      {createdBooking && (
        <div className="banner-success" role="status">
          <CheckCircle2 size={20} aria-hidden="true" />
          <div className="stack-2" style={{ width: '100%' }}>
            <div>
              <strong>Booking #{createdBooking.id} Confirmed</strong> — Slot{' '}
              <strong>{createdBooking.slotLabel}</strong> at{' '}
              <strong>{createdBooking.lotName}</strong> for plate{' '}
              <strong>{createdBooking.plate}</strong>
            </div>
            <div className="field-hint">
              Window: {formatKarachiDateTime(createdBooking.startAt)} to{' '}
              {formatKarachiDateTime(createdBooking.endAt)}
            </div>
            <div className="row-wrap">
              <Link to="/my/bookings" className="btn btn-primary btn-sm">
                View My Bookings
              </Link>
              <Link to="/" className="btn btn-secondary btn-sm">
                Back to Lots Overview
              </Link>
            </div>
          </div>
        </div>
      )}

      <div className="grid-2">
        <section className="card stack-2" aria-label="Booking details form">
          <div className="card-header" style={{ marginBottom: 0 }}>
            <div className="row-wrap">
              <CalendarClock size={20} color="#1d4ed8" aria-hidden="true" />
              <h2 className="card-title">Window &amp; Vehicle Plate</h2>
            </div>
            {availability && (
              <span className="pill pill-ws-disconnected">
                Format: {availability.plateFormat}
              </span>
            )}
          </div>

          {submitError && (
            <div className="banner-error" role="alert">
              <AlertCircle size={18} aria-hidden="true" />
              <span>{submitError}</span>
            </div>
          )}

          <form onSubmit={(e) => void handleSubmit(e)} className="form-grid" noValidate>
            <div className="field">
              <label htmlFor="book-start">Start Time (PKT, UTC+05:00)</label>
              <input
                id="book-start"
                type="datetime-local"
                className="input"
                value={startInput}
                onChange={(e) => setStartInput(e.target.value)}
                aria-invalid={Boolean(fieldErrors.startAt)}
              />
              {fieldErrors.startAt && (
                <span className="field-error" role="alert">
                  {fieldErrors.startAt}
                </span>
              )}
            </div>

            <div className="field">
              <label htmlFor="book-end">End Time (PKT, UTC+05:00)</label>
              <input
                id="book-end"
                type="datetime-local"
                className="input"
                value={endInput}
                onChange={(e) => setEndInput(e.target.value)}
                aria-invalid={Boolean(fieldErrors.endAt)}
              />
              {fieldErrors.endAt && (
                <span className="field-error" role="alert">
                  {fieldErrors.endAt}
                </span>
              )}
              <div className="row-wrap">
                <button
                  type="button"
                  className="btn btn-secondary btn-sm"
                  onClick={() => applyDurationHours(1)}
                >
                  +1 hour
                </button>
                <button
                  type="button"
                  className="btn btn-secondary btn-sm"
                  onClick={() => applyDurationHours(2)}
                >
                  +2 hours
                </button>
                <button
                  type="button"
                  className="btn btn-secondary btn-sm"
                  onClick={() => applyDurationHours(4)}
                >
                  +4 hours
                </button>
              </div>
            </div>

            <div className="field">
              <label htmlFor="book-plate">Vehicle Plate</label>
              <input
                id="book-plate"
                type="text"
                className="input"
                value={plate}
                onChange={(e) => setPlate(e.target.value)}
                placeholder="ABC-123"
                aria-invalid={Boolean(fieldErrors.plate)}
              />
              {fieldErrors.plate && (
                <span className="field-error" role="alert">
                  {fieldErrors.plate}
                </span>
              )}
            </div>

            <div className="field">
              <label htmlFor="book-slot-select">Selected Slot</label>
              <select
                id="book-slot-select"
                className="select"
                value={selectedSlotId ?? ''}
                onChange={(e) =>
                  setSelectedSlotId(e.target.value ? Number(e.target.value) : null)
                }
                aria-invalid={Boolean(fieldErrors.slotId)}
              >
                <option value="">Choose a slot from availability grid</option>
                {availability?.slots.map((slot) => (
                  <option key={slot.slotId} value={slot.slotId}>
                    {slot.label} (Rank {slot.distanceRank}) —{' '}
                    {slot.bookable ? 'Bookable' : 'Unavailable for window'}
                  </option>
                ))}
              </select>
              {fieldErrors.slotId && (
                <span className="field-error" role="alert">
                  {fieldErrors.slotId}
                </span>
              )}
            </div>

            <button
              type="submit"
              className="btn btn-primary"
              disabled={!isDriver || submitting}
            >
              <CalendarClock size={18} aria-hidden="true" />
              <span>{submitting ? 'Confirming Booking...' : 'Confirm Booking'}</span>
            </button>
          </form>
        </section>

        <section className="card stack-2" aria-label="Window slot availability grid">
          <div className="card-header" style={{ marginBottom: 0 }}>
            <h2 className="card-title">Slot Availability for Window</h2>
            {availability && (
              <span className="field-hint">
                {availability.slots.filter((s) => s.bookable).length} of{' '}
                {availability.totalSlots} bookable
              </span>
            )}
          </div>

          {availError && (
            <div className="banner-error" role="alert">
              <AlertCircle size={18} aria-hidden="true" />
              <span>{availError}</span>
            </div>
          )}

          {availLoading ? (
            <p>Checking window availability...</p>
          ) : !availability || availability.slots.length === 0 ? (
            <p className="field-hint" style={{ margin: 0 }}>
              No slots returned for this lot.
            </p>
          ) : (
            <div className="stack-2" style={{ maxHeight: '540px', overflowY: 'auto' }}>
              {sections.map(([sectionCode, slots]) => (
                <div key={sectionCode} className="stack-2">
                  <strong style={{ color: 'var(--ink-secondary)' }}>
                    Section {sectionCode}
                  </strong>
                  <div className="slots-grid">
                    {slots.map((slot) => {
                      const isSelected = selectedSlotId === slot.slotId;
                      return (
                        <button
                          key={slot.slotId}
                          type="button"
                          className={`slot-tile${
                            isSelected ? ' slot-tile-selected' : ''
                          }`}
                          style={{
                            textAlign: 'left',
                            cursor: 'pointer',
                            opacity: slot.bookable ? 1 : 0.65,
                          }}
                          onClick={() => setSelectedSlotId(slot.slotId)}
                        >
                          <div className="slot-tile-head">
                            <span className="tabular">{slot.label}</span>
                            <span className="field-hint">R{slot.distanceRank}</span>
                          </div>
                          <SlotStatusBadge status={slot.status} compact />
                          <span
                            className="field-hint"
                            style={{
                              fontSize: '13px',
                              fontWeight: 600,
                              color: slot.bookable
                                ? 'var(--free-ink)'
                                : 'var(--occupied-ink)',
                            }}
                          >
                            {slot.bookable ? 'Bookable in window' : 'Conflict / Closed'}
                          </span>
                        </button>
                      );
                    })}
                  </div>
                </div>
              ))}
            </div>
          )}
        </section>
      </div>
    </div>
  );
}
