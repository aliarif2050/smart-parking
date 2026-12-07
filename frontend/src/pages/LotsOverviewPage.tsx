import { useCallback, useEffect, useRef, useState } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import L from 'leaflet';
import 'leaflet/dist/leaflet.css';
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
  const navigate = useNavigate();

  const [selectedAvailabilityLotId, setSelectedAvailabilityLotId] = useState<number | null>(
    null
  );
  const [availability, setAvailability] = useState<LotAvailabilityResponse | null>(null);
  const [availLoading, setAvailLoading] = useState(false);
  const [availError, setAvailError] = useState<string | null>(null);

  const mapContainerRef = useRef<HTMLDivElement | null>(null);
  const mapInstanceRef = useRef<L.Map | null>(null);
  const markersLayerRef = useRef<L.LayerGroup | null>(null);

  useEffect(() => {
    const interval = window.setInterval(() => {
      void refreshLots();
    }, 15000);
    return () => window.clearInterval(interval);
  }, [refreshLots]);

  const loadAvailability = useCallback(async (lotId: number) => {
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
  }, []);

  // Initialize Leaflet map once
  useEffect(() => {
    const container = mapContainerRef.current;
    if (!container || mapInstanceRef.current) return;

    try {
      const map = L.map(container, {
        center: [33.66, 73.055],
        zoom: 12,
      });

      L.tileLayer('https://{s}.tile.openstreetmap.org/{z}/{x}/{y}.png', {
        attribution:
          '&copy; <a href="https://www.openstreetmap.org/copyright">OpenStreetMap</a> contributors',
        maxZoom: 19,
      }).addTo(map);

      markersLayerRef.current = L.layerGroup().addTo(map);
      mapInstanceRef.current = map;
    } catch {
      // Headless/jsdom test environments without full layout engine
    }

    return () => {
      if (mapInstanceRef.current) {
        mapInstanceRef.current.remove();
        mapInstanceRef.current = null;
        markersLayerRef.current = null;
      }
    };
  }, []);

  // Sync lot markers & popup actions whenever lots update
  useEffect(() => {
    const map = mapInstanceRef.current;
    const layer = markersLayerRef.current;
    if (!map || !layer) return;

    layer.clearLayers();
    if (lots.length === 0) return;

    const bounds: L.LatLngTuple[] = [];
    for (const lot of lots) {
      const pos: L.LatLngTuple = [lot.latitude, lot.longitude];
      bounds.push(pos);

      const pill = document.createElement('span');
      pill.className = `leaflet-lot-pill${
        lot.freeSlots === 0 ? ' leaflet-lot-pill-full' : ''
      }`;
      pill.textContent = `${lot.name}: ${lot.freeSlots} free`;

      const icon = L.divIcon({
        className: 'leaflet-lot-marker',
        html: pill.outerHTML,
        iconSize: [140, 32],
        iconAnchor: [70, 16],
      });

      const popupEl = document.createElement('div');
      popupEl.style.minWidth = '200px';

      const title = document.createElement('strong');
      title.textContent = lot.name;
      popupEl.appendChild(title);

      const addr = document.createElement('div');
      addr.style.fontSize = '13px';
      addr.style.margin = '4px 0';
      addr.textContent = lot.address;
      popupEl.appendChild(addr);

      const counts = document.createElement('div');
      counts.style.fontSize = '13px';
      counts.style.marginBottom = '8px';
      counts.textContent = `Free: ${lot.freeSlots} / ${lot.totalSlots} • ${describeTariff(lot.tariff)}`;
      popupEl.appendChild(counts);

      const actions = document.createElement('div');
      actions.style.display = 'flex';
      actions.style.gap = '8px';

      const bookBtn = document.createElement('button');
      bookBtn.type = 'button';
      bookBtn.className = 'btn btn-primary btn-sm';
      bookBtn.textContent = 'Book Slot';
      bookBtn.onclick = () => navigate(`/book/${lot.id}`);
      actions.appendChild(bookBtn);

      const inspectBtn = document.createElement('button');
      inspectBtn.type = 'button';
      inspectBtn.className = 'btn btn-secondary btn-sm';
      inspectBtn.textContent = 'Slots';
      inspectBtn.onclick = () => void loadAvailability(lot.id);
      actions.appendChild(inspectBtn);

      popupEl.appendChild(actions);

      L.marker(pos, { icon }).bindPopup(popupEl).addTo(layer);
    }

    try {
      if (bounds.length === 1) {
        map.setView(bounds[0], 14);
      } else {
        map.fitBounds(bounds, { padding: [36, 36], maxZoom: 14 });
      }
    } catch {
      // ignore if container has zero size in test environment
    }
  }, [lots, loadAvailability, navigate]);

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

      <section className="card stack-2" aria-label="Interactive city parking map">
        <div className="card-header" style={{ marginBottom: 0 }}>
          <h2 className="card-title">City Map</h2>
          <span className="field-hint">
            Map data &copy; OpenStreetMap contributors • Click any marker to book
          </span>
        </div>
        <div ref={mapContainerRef} className="lot-map-container" />
      </section>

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
    </div>
  );
}
