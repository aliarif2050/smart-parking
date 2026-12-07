import { useCallback, useEffect, useMemo, useState } from 'react';
import { Link } from 'react-router-dom';
import {
  AlertCircle,
  BarChart3,
  CheckCircle2,
  RefreshCw,
  RotateCcw,
  ShieldAlert,
} from 'lucide-react';
import {
  Area,
  AreaChart,
  Bar,
  BarChart,
  CartesianGrid,
  Line,
  LineChart,
  ResponsiveContainer,
  Tooltip,
  XAxis,
  YAxis,
} from 'recharts';
import { analyticsApi, ApiError, demoApi } from '../api/client';
import { useApp } from '../context/AppContext';
import type {
  DwellResponse,
  ForecastResponse,
  HeatmapResponse,
  RepeatVisitorResponse,
  RevenueResponse,
  UtilisationResponse,
} from '../types/api';
import { formatKarachiTime, formatPaisa } from '../utils/format';

const DAY_LABELS: Record<number, string> = {
  1: 'Mon',
  2: 'Tue',
  3: 'Wed',
  4: 'Thu',
  5: 'Fri',
  6: 'Sat',
  7: 'Sun',
};

function heatColors(pct: number): { background: string; color: string } {
  if (pct >= 80) return { background: '#1e3a8a', color: '#ffffff' };
  if (pct >= 60) return { background: '#1d4ed8', color: '#ffffff' };
  if (pct >= 40) return { background: '#93c5fd', color: '#0f172a' };
  if (pct >= 20) return { background: '#dbeafe', color: '#0f172a' };
  return { background: '#f8fafc', color: '#334155' };
}

export function AdminDashboardPage() {
  const { user, selectedLotId, health, refreshLots } = useApp();

  const [heatmap, setHeatmap] = useState<HeatmapResponse | null>(null);
  const [utilisation, setUtilisation] = useState<UtilisationResponse | null>(null);
  const [dwell, setDwell] = useState<DwellResponse | null>(null);
  const [revenue, setRevenue] = useState<RevenueResponse | null>(null);
  const [repeat, setRepeat] = useState<RepeatVisitorResponse | null>(null);
  const [forecast, setForecast] = useState<ForecastResponse | null>(null);

  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  const [confirmReset, setConfirmReset] = useState(false);
  const [resetting, setResetting] = useState(false);
  const [resetMessage, setResetMessage] = useState<string | null>(null);

  const loadAnalytics = useCallback(async () => {
    if (!user || user.role !== 'ADMIN') return;
    setLoading(true);
    setError(null);
    try {
      const [hm, ut, dw, rv, rp, fc] = await Promise.all([
        analyticsApi.heatmap({ lotId: selectedLotId }),
        analyticsApi.utilisation(selectedLotId),
        analyticsApi.dwell({ lotId: selectedLotId }),
        analyticsApi.revenue({ lotId: selectedLotId, days: 30 }),
        analyticsApi.repeat(selectedLotId),
        analyticsApi.forecast({ lotId: selectedLotId, horizonHours: 24 }),
      ]);
      setHeatmap(hm);
      setUtilisation(ut);
      setDwell(dw);
      setRevenue(rv);
      setRepeat(rp);
      setForecast(fc);
    } catch (err) {
      setError(
        err instanceof ApiError ? err.detail : 'Unable to load analytics dashboard'
      );
    } finally {
      setLoading(false);
    }
  }, [selectedLotId, user]);

  useEffect(() => {
    void loadAnalytics();
  }, [loadAnalytics]);

  const heatmapGrid = useMemo(() => {
    const map = new Map<string, { pct: number; samples: number }>();
    if (heatmap) {
      for (const c of heatmap.cells) {
        map.set(`${c.dayOfWeek}-${c.hour}`, {
          pct: c.avgOccupancyPct,
          samples: c.sampleCount,
        });
      }
    }
    return map;
  }, [heatmap]);

  const revenueChartData = useMemo(() => {
    if (!revenue) return [];
    return revenue.daily.map((d) => ({
      date: d.date.slice(5),
      fullDate: d.date,
      revenueRupees: Math.trunc(d.revenuePaisa / 100),
      revenuePaisa: d.revenuePaisa,
      sessionCount: d.sessionCount,
    }));
  }, [revenue]);

  const forecastChartData = useMemo(() => {
    if (!forecast) return [];
    return forecast.points.map((p) => ({
      hourLabel: `${String(p.hour).padStart(2, '0')}:00`,
      dayLabel: `${DAY_LABELS[p.dayOfWeek] ?? p.dayOfWeek} ${formatKarachiTime(p.targetAt).slice(0, 5)}`,
      predictedOccupancyPct: p.predictedOccupancyPct,
    }));
  }, [forecast]);

  if (!user || user.role !== 'ADMIN') {
    return (
      <div className="card stack-2" style={{ maxWidth: '560px', margin: '24px auto' }}>
        <div className="row-wrap">
          <ShieldAlert size={24} color="#991b1b" aria-hidden="true" />
          <h1 className="card-title">Admin Role Required</h1>
        </div>
        <p style={{ margin: 0 }}>
          Analytics dashboards, occupancy forecasts, and demo reset controls require
          an <strong>ADMIN</strong> account.
        </p>
        <div className="row-wrap">
          <Link to="/login" className="btn btn-primary">
            Sign In as Admin
          </Link>
          <Link to="/" className="btn btn-secondary">
            Lots Overview
          </Link>
        </div>
      </div>
    );
  }

  const hasSimulatedHistory = Boolean(
    heatmap?.simulatedHistory ||
      utilisation?.simulatedHistory ||
      dwell?.simulatedHistory ||
      revenue?.simulatedHistory ||
      repeat?.simulatedHistory ||
      forecast?.simulatedHistory
  );

  const demoProfileActive = health?.activeProfiles?.includes('demo') ?? true;

  const handleDemoReset = async () => {
    setResetting(true);
    setResetMessage(null);
    setError(null);
    try {
      const res = await demoApi.reset();
      setResetMessage(res.message);
      setConfirmReset(false);
      await Promise.all([loadAnalytics(), refreshLots()]);
    } catch (err) {
      setError(
        err instanceof ApiError ? err.detail : 'Unable to reset demo data'
      );
      setConfirmReset(false);
    } finally {
      setResetting(false);
    }
  };

  return (
    <div className="stack-3">
      <div className="page-header">
        <div>
          <div className="row-wrap">
            <h1 className="page-title">Admin Analytics Dashboard</h1>
            {hasSimulatedHistory && (
              <span className="pill pill-mode-simulated">Simulated history</span>
            )}
          </div>
          <p className="page-subtitle">
            Lot #{selectedLotId} occupancy heatmap, utilisation, dwell time, revenue,
            repeat visitors, and Java weighted forecast.
          </p>
        </div>

        <div className="row-wrap">
          {demoProfileActive && (
            <button
              type="button"
              className="btn btn-secondary"
              onClick={() => setConfirmReset(true)}
              disabled={resetting}
            >
              <RotateCcw size={16} aria-hidden="true" />
              <span>Reset Demo Data</span>
            </button>
          )}
          <button
            type="button"
            className="btn btn-primary"
            onClick={() => void loadAnalytics()}
            disabled={loading}
          >
            <RefreshCw size={16} aria-hidden="true" />
            <span>Refresh Analytics</span>
          </button>
        </div>
      </div>

      {confirmReset && (
        <div
          className="banner-error row-wrap"
          role="alertdialog"
          aria-label="Confirm demo data reset"
          style={{ justifyContent: 'space-between' }}
        >
          <span>
            Reset demo data? This restores the 60-day seeded history and clears manual
            test sessions, bookings, and alerts.
          </span>
          <div className="row-wrap">
            <button
              type="button"
              className="btn btn-danger btn-sm"
              disabled={resetting}
              onClick={() => void handleDemoReset()}
            >
              {resetting ? 'Resetting...' : 'Confirm Reset'}
            </button>
            <button
              type="button"
              className="btn btn-secondary btn-sm"
              onClick={() => setConfirmReset(false)}
            >
              Cancel
            </button>
          </div>
        </div>
      )}

      {resetMessage && (
        <div className="banner-success" role="status">
          <CheckCircle2 size={18} aria-hidden="true" />
          <span>{resetMessage}</span>
        </div>
      )}

      {error && (
        <div className="banner-error" role="alert">
          <AlertCircle size={18} aria-hidden="true" />
          <span>{error}</span>
        </div>
      )}

      {/* KPI Summary Cards */}
      <div className="grid-4">
        <div className="stat-card">
          <div className="stat-label">30-Day Revenue</div>
          <div className="stat-value">
            {revenue ? formatPaisa(revenue.totalRevenuePaisa) : '--'}
          </div>
          <div className="field-hint">
            {dwell ? `${dwell.sessionCount} closed sessions` : 'Loading...'}
          </div>
        </div>

        <div className="stat-card">
          <div className="stat-label">Average / Median Dwell</div>
          <div className="stat-value">
            {dwell ? `${Math.round(dwell.avgDwellMinutes)} min` : '--'}
          </div>
          <div className="field-hint">
            {dwell
              ? `Median ${Math.round(dwell.medianDwellMinutes)}m • Range ${dwell.minDwellMinutes}–${dwell.maxDwellMinutes}m`
              : 'Loading...'}
          </div>
        </div>

        <div className="stat-card">
          <div className="stat-label">Repeat Visitor Share</div>
          <div className="stat-value">
            {repeat ? `${repeat.repeatSharePct}%` : '--'}
          </div>
          <div className="field-hint">
            {repeat
              ? `${repeat.repeatPlates} of ${repeat.totalDistinctPlates} distinct plates`
              : 'Loading...'}
          </div>
        </div>

        <div className="stat-card">
          <div className="stat-label">Forecast Accuracy (MAE)</div>
          <div className="stat-value">
            {forecast ? `${forecast.maePct.toFixed(1)}%` : '--'}
          </div>
          <div className="field-hint">
            {forecast ? forecast.model : 'WeightedWeekdayHourMean8W'}
          </div>
        </div>
      </div>

      {/* Charts Row: Section Utilisation & Daily Revenue */}
      <div className="grid-2">
        <section className="card stack-2" aria-label="Per-section utilisation chart">
          <div className="card-header" style={{ marginBottom: 0 }}>
            <div className="row-wrap">
              <BarChart3 size={20} color="#1d4ed8" aria-hidden="true" />
              <h2 className="card-title">Per-Section Utilisation (%)</h2>
            </div>
            {utilisation?.simulatedHistory && (
              <span className="pill pill-mode-simulated">Simulated history</span>
            )}
          </div>

          {!utilisation || utilisation.sections.length === 0 ? (
            <p className="field-hint" style={{ margin: 0 }}>
              {loading ? 'Loading section utilisation...' : 'No section data available.'}
            </p>
          ) : (
            <>
              <div style={{ width: '100%', height: 240 }}>
                <ResponsiveContainer width="100%" height={240} minWidth={240}>
                  <BarChart data={utilisation.sections}>
                    <CartesianGrid strokeDasharray="3 3" stroke="#e2e8f0" />
                    <XAxis dataKey="sectionCode" />
                    <YAxis domain={[0, 100]} unit="%" />
                    <Tooltip />
                    <Bar dataKey="utilisationPct" name="Utilisation %" fill="#1d4ed8" radius={[4, 4, 0, 0]} />
                  </BarChart>
                </ResponsiveContainer>
              </div>
              <div className="row-wrap" style={{ gap: '16px' }}>
                {utilisation.sections.map((s) => (
                  <span key={s.sectionCode} className="field-hint tabular">
                    <strong>{s.sectionCode}:</strong> {s.occupiedSlots}/{s.totalSlots}{' '}
                    occupied ({s.sessionCount} sessions)
                  </span>
                ))}
              </div>
            </>
          )}
        </section>

        <section className="card stack-2" aria-label="Daily revenue trend chart">
          <div className="card-header" style={{ marginBottom: 0 }}>
            <h2 className="card-title">Daily Revenue Trend (Rs)</h2>
            {revenue?.simulatedHistory && (
              <span className="pill pill-mode-simulated">Simulated history</span>
            )}
          </div>

          {revenueChartData.length === 0 ? (
            <p className="field-hint" style={{ margin: 0 }}>
              {loading ? 'Loading daily revenue...' : 'No revenue history yet.'}
            </p>
          ) : (
            <div style={{ width: '100%', height: 260 }}>
              <ResponsiveContainer width="100%" height={260} minWidth={240}>
                <AreaChart data={revenueChartData}>
                  <CartesianGrid strokeDasharray="3 3" stroke="#e2e8f0" />
                  <XAxis dataKey="date" />
                  <YAxis />
                  <Tooltip
                    formatter={(val) => [`Rs ${String(val ?? 0)}`, 'Revenue']}
                  />
                  <Area
                    type="monotone"
                    dataKey="revenueRupees"
                    stroke="#1d4ed8"
                    fill="#dbeafe"
                    strokeWidth={2}
                  />
                </AreaChart>
              </ResponsiveContainer>
            </div>
          )}
        </section>
      </div>

      {/* 8-Week Weighted Occupancy Forecast */}
      <section className="card stack-2" aria-label="Occupancy forecast chart">
        <div className="card-header" style={{ marginBottom: 0 }}>
          <div>
            <h2 className="card-title">24-Hour Occupancy Forecast (Java 8-Week Weighted Mean)</h2>
            <div className="field-hint">
              Model: <code>{forecast?.model ?? 'WeightedWeekdayHourMean8W'}</code> •
              Held-out MAE: <strong>{forecast ? `${forecast.maePct.toFixed(1)}%` : '--'}</strong>
            </div>
          </div>
          {forecast?.simulatedHistory && (
            <span className="pill pill-mode-simulated">Simulated history</span>
          )}
        </div>

        {forecastChartData.length === 0 ? (
          <p className="field-hint" style={{ margin: 0 }}>
            {loading ? 'Loading forecast...' : 'No forecast points returned.'}
          </p>
        ) : (
          <div style={{ width: '100%', height: 240 }}>
            <ResponsiveContainer width="100%" height={240} minWidth={240}>
              <LineChart data={forecastChartData}>
                <CartesianGrid strokeDasharray="3 3" stroke="#e2e8f0" />
                <XAxis dataKey="dayLabel" interval={2} />
                <YAxis domain={[0, 100]} unit="%" />
                <Tooltip />
                <Line
                  type="monotone"
                  dataKey="predictedOccupancyPct"
                  name="Predicted Occupancy %"
                  stroke="#1d4ed8"
                  strokeWidth={2}
                  dot={false}
                />
              </LineChart>
            </ResponsiveContainer>
          </div>
        )}
      </section>

      {/* 7x24 Day-by-Hour Occupancy Heatmap */}
      <section className="card stack-2" aria-label="Day by hour occupancy heatmap">
        <div className="card-header" style={{ marginBottom: 0 }}>
          <div>
            <h2 className="card-title">7×24 Occupancy Heatmap ({heatmap?.timezone ?? 'Asia/Karachi'})</h2>
            <div className="field-hint">
              Average occupancy percentage by local weekday and hour.
            </div>
          </div>
          {heatmap?.simulatedHistory && (
            <span className="pill pill-mode-simulated">Simulated history</span>
          )}
        </div>

        <div className="table-wrap">
          <table className="heatmap-table">
            <thead>
              <tr>
                <th>Day / Hour</th>
                {Array.from({ length: 24 }, (_, hour) => (
                  <th key={hour}>{String(hour).padStart(2, '0')}</th>
                ))}
              </tr>
            </thead>
            <tbody>
              {[1, 2, 3, 4, 5, 6, 7].map((day) => (
                <tr key={day}>
                  <th scope="row" style={{ textAlign: 'left' }}>
                    {DAY_LABELS[day]}
                  </th>
                  {Array.from({ length: 24 }, (_, hour) => {
                    const cell = heatmapGrid.get(`${day}-${hour}`);
                    const pct = cell?.pct ?? 0;
                    const style = heatColors(pct);
                    return (
                      <td
                        key={hour}
                        className="heatmap-cell"
                        style={style}
                        title={`${DAY_LABELS[day]} ${String(hour).padStart(2, '0')}:00 — ${pct}% (${cell?.samples ?? 0} samples)`}
                      >
                        {pct}
                      </td>
                    );
                  })}
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      </section>

      {/* Top Repeat Visitors */}
      <section className="card stack-2" aria-label="Repeat visitors table">
        <div className="card-header" style={{ marginBottom: 0 }}>
          <h2 className="card-title">Top Repeat Visitors</h2>
          <span className="field-hint">
            {repeat ? `${repeat.repeatPlates} repeat plates (${repeat.repeatSharePct}%)` : ''}
          </span>
        </div>
        {!repeat || repeat.topVisitors.length === 0 ? (
          <p className="field-hint" style={{ margin: 0 }}>
            No repeat visitor records yet.
          </p>
        ) : (
          <div className="table-wrap">
            <table>
              <thead>
                <tr>
                  <th>Plate</th>
                  <th>Visits</th>
                </tr>
              </thead>
              <tbody>
                {repeat.topVisitors.map((v) => (
                  <tr key={v.plate}>
                    <td>
                      <strong>{v.plate}</strong>
                    </td>
                    <td className="tabular">{v.visitCount}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </section>
    </div>
  );
}
