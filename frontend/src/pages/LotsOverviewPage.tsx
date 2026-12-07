import { useEffect, useState } from 'react';
import { Link } from 'react-router-dom';
import {
  AlertCircle,
  CalendarClock,
  MapPin,
  Monitor,
  RefreshCw,
  Tv,
} from 'lucide-react';
import { ApiError, lotsApi } from '../api/client';
import { SlotStatusBadge } from '../components/SlotStatusBadge';
import { useApp } from '../context/AppContext';
import type { LotAvailabilityResponse, TariffSummary } from '../types/api';
import { formatPaisa } from '../utils/format';

function describeTariff(tariff: TariffSummary | null): string {
  if (!tariff) return 'Tariff unavailable';
  if (tariff.type === 'FLAT') {
    return `Flat ${formatPaisa(tariff.ratePaisa)} per stay (${tariff.graceMinutes} min grace)`;
  }
  if (tariff.type === 'PEAK') {
    return `${formatPaisa(tariff.ratePaisa)}/hr off-peak, ${formatPaisa(
      tariff.peakRatePaisa
    )}/hr peak (${tariff.peakStart ?? '--'}–${tariff.peakEnd ?? '--'} PKT, ${
      tariff.graceMinutes
    } min grace)`;
  }
  return `Hourly ${formatPaisa(tariff.ratePaisa)}/hr (${tariff.graceMinutes} min grace)`;
}

export function LotsOverviewPage() {
  const { user, lots, lotsLoading, lotsError, refreshLots } = useApp();
  const [selectedAvailabilityLotId, setSelectedAvailabilityLotId] = useState<number | null>(
    null
  );
  const [availability, setAvailability] = useState<LotAvailabilityResponse | null>(null);
  const [availLoading, setAvailLoading] = useState(false);
  const [availError, setAvailError] = useState<string | null>(null);

  useEffect(() => {
    const interval = window.setInterval(() => {
      void refreshLots();
    }, 15000);
    return () => window.clearInterval(interval);
  }, [refreshLots]);

  const loadAvailability = async (lotId: number) => {
    setSelectedAvailabilityLotId(lotId);
    setAvailLoading(true);
    setAvailError(null);
    try {
      const data = await lotsApi.availability(lotId);
      setAvailability(data);
    } catch (err) {
      setAvailError(
        err instanceof ApiError ? err.detail : 'Unable to load slot availability'
      );
      setAvailability(null);
    } finally {
      setAvailLoading(false);
    }
  };

  const totalFree = lots.reduce((acc, l) => acc + l.freeSlots, 0);
  const totalSlots = lots.reduce((acc, l) => acc + l.totalSlots, 0);
  const totalOccupied = lots.reduce((acc, l) => acc + l.occupiedSlots, 0);
  const totalReserved = lots.reduce((acc, l) => acc + l.reservedSlots, 0);

  const isStaff = user?.role === 'GUARD' || user?.role === 'ADMIN';

  return (
    <div className="stack-3">
      <div className="page-header">
        <div>
          <h1 className="page-title">City-Wide Parking Availability</h1>
          <p className="page-subtitle">
            Live lot capacity and tariff schedules across Islamabad &amp; Rawalpindi.
          </p>
        </div>
        <button
          type="button"
          className="btn btn-secondary"
          onClick={() => {
            void refreshLots();
            if (selectedAvailabilityLotId !== null) {
              void loadAvailability(selectedAvailabilityLotId);
            }
          }}
          disabled={lotsLoading}
        >
          <RefreshCw size={16} aria-hidden="true" />
          <span>Refresh Counts</span>
        </button>
      </div>

      {lotsError && (
        <div className="banner-error" role="alert">
          <AlertCircle size={18} aria-hidden="true" />
          <span>{lotsError}</span>
        </div>
      )}

      <div className="grid-4">
        <div className="stat-card">
          <div className="stat-label">Active Lots</div>
          <div className="stat-value">{lots.length}</div>
        </div>
        <div className="stat-card">
          <div className="stat-label">Free Slots</div>
          <div className="stat-value" style={{ color: 'var(--free-ink)' }}>
            {totalFree} / {totalSlots}
          </div>
        </div>
        <div className="stat-card">
          <div className="stat-label">Reserved</div>
          <div className="stat-value" style={{ color: 'var(--reserved-ink)' }}>
            {totalReserved}
          </div>
        </div>
        <div className="stat-card">
          <div className="stat-label">Occupied</div>
          <div className="stat-value" style={{ color: 'var(--occupied-ink)' }}>
            {totalOccupied}
          </div>
        </div>
      </div>

      {lotsLoading && lots.length === 0 ? (
        <div className="card">Loading parking lots...</div>
      ) : lots.length === 0 ? (
        <div className="card">No active parking lots returned by the server.</div>
      ) : (
        <div className="grid-3">
          {lots.map((lot) => (
            <article key={lot.id} className="card stack-2">
              <div className="card-header" style={{ marginBottom: 0 }}>
                <div>
                  <h2 className="card-title">{lot.name}</h2>
                  <div className="field-hint">{lot.address}</div>
                </div>
                <span className="pill pill-ws-disconnected">{lot.plateFormat}</span>
              </div>

              <div className="row-wrap">
                <span className="slot-badge slot-badge-FREE">
                  Free: {lot.freeSlots}
                </span>
                <span className="slot-badge slot-badge-RESERVED">
                  Reserved: {lot.reservedSlots}
                </span>
                <span className="slot-badge slot-badge-OCCUPIED">
                  Occupied: {lot.occupiedSlots}
                </span>
                {lot.outOfServiceSlots > 0 && (
                  <span className="slot-badge slot-badge-OUT_OF_SERVICE">
                    Closed: {lot.outOfServiceSlots}
                  </span>
                )}
              </div>

              <div
                style={{
                  background: 'var(--surface-subtle)',
                  padding: '10px 12px',
                  borderRadius: '6px',
                  fontSize: '15px',
                }}
              >
                <strong>Tariff:</strong> {describeTariff(lot.tariff)}
              </div>

              <div className="field-hint row-wrap">
                <MapPin size={15} aria-hidden="true" />
                <span className="tabular">
                  {lot.latitude.toFixed(4)}, {lot.longitude.toFixed(4)}
                </span>
              </div>

              <div className="row-wrap" style={{ marginTop: 'auto' }}>
                <button
                  type="button"
                  className="btn btn-secondary btn-sm"
                  onClick={() => void loadAvailability(lot.id)}
                >
                  Inspect Slots
                </button>
                <Link to={`/book/${lot.id}`} className="btn btn-primary btn-sm">
                  <CalendarClock size={15} aria-hidden="true" />
                  <span>Book Slot</span>
                </Link>
                {isStaff && (
                  <>
                    <Link
                      to={`/monitor/${lot.id}`}
                      className="btn btn-secondary btn-sm"
                    >
                      <Monitor size={15} aria-hidden="true" />
                      <span>Monitor</span>
                    </Link>
                    <Link
                      to={`/display/${lot.id}`}
                      className="btn btn-secondary btn-sm"
                    >
                      <Tv size={15} aria-hidden="true" />
                      <span>Display</span>
                    </Link>
                  </>
                )}
              </div>
            </article>
          ))}
        </div>
      )}

      {selectedAvailabilityLotId !== null && (
        <section className="card stack-2" aria-label="Lot slot availability">
          <div className="card-header" style={{ marginBottom: 0 }}>
            <h2 className="card-title">
              Public Slot Availability —{' '}
              {availability?.name ?? `Lot #${selectedAvailabilityLotId}`}
            </h2>
            <span className="field-hint">
              Anonymous view (no plates or driver details exposed)
            </span>
          </div>

          {availLoading && <p>Loading slot availability...</p>}
          {availError && (
            <div className="banner-error" role="alert">
              <AlertCircle size={18} aria-hidden="true" />
              <span>{availError}</span>
            </div>
          )}

          {!availLoading && !availError && availability && (
            <div className="slots-grid">
              {availability.slots.map((slot) => (
                <div key={slot.slotId} className="slot-tile">
                  <div className="slot-tile-head">
                    <span className="tabular">{slot.label}</span>
                    <span className="field-hint">Rank {slot.distanceRank}</span>
                  </div>
                  <SlotStatusBadge status={slot.status} compact />
                </div>
              ))}
            </div>
          )}
        </section>
      )}

      <section className="card" aria-label="Map integration container">
        <div className="card-header" style={{ marginBottom: '8px' }}>
          <h2 className="card-title" style={{ fontSize: '18px' }}>
            City Map View (Leaflet Ready for M4)
          </h2>
          <span className="pill pill-ws-disconnected">Offline-safe list active</span>
        </div>
        <p className="field-hint" style={{ margin: 0 }}>
          Leaflet dependencies are installed; interactive map pins with OpenStreetMap
          attribution mount here in Milestone M4 alongside advance booking filters.
        </p>
      </section>
    </div>
  );
}
