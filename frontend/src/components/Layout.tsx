import { useEffect, useState } from 'react';
import { Link, NavLink, Outlet, useLocation, useNavigate } from 'react-router-dom';
import {
  AlertTriangle,
  BarChart3,
  CalendarClock,
  Car,
  Clock,
  FileSpreadsheet,
  LayoutGrid,
  LogIn,
  LogOut,
  MapPin,
  Menu,
  Monitor,
  Settings,
  Shield,
  Tv,
  UserPlus,
  Video,
  Wifi,
  WifiOff,
  X,
} from 'lucide-react';
import { useApp } from '../context/AppContext';
import { formatKarachiTime } from '../utils/format';

export function Layout() {
  const {
    user,
    lots,
    selectedLotId,
    setSelectedLotId,
    wsStatus,
    connectionLost,
    scenarioTime,
    isReplayMode,
    logout,
  } = useApp();

  const [mobileNavOpen, setMobileNavOpen] = useState(false);
  const [liveNowIso, setLiveNowIso] = useState(() => new Date().toISOString());
  const navigate = useNavigate();
  const location = useLocation();

  useEffect(() => {
    const timer = window.setInterval(() => {
      setLiveNowIso(new Date().toISOString());
    }, 1000);
    return () => window.clearInterval(timer);
  }, []);

  useEffect(() => {
    setMobileNavOpen(false);
  }, [location.pathname]);

  const handleLotChange = (nextId: number) => {
    setSelectedLotId(nextId);
    if (location.pathname.startsWith('/monitor/')) {
      navigate(`/monitor/${nextId}`);
    } else if (location.pathname.startsWith('/display/')) {
      navigate(`/display/${nextId}`);
    } else if (location.pathname.startsWith('/book/')) {
      navigate(`/book/${nextId}`);
    }
  };

  const handleLogout = async () => {
    await logout();
    navigate('/login');
  };

  const displayTime = formatKarachiTime(scenarioTime ?? liveNowIso);
  const role = user?.role;

  return (
    <div className="app-shell">
      {mobileNavOpen && (
        <div
          className="sidebar-backdrop"
          aria-hidden="true"
          onClick={() => setMobileNavOpen(false)}
        />
      )}

      <aside
        className={`sidebar${mobileNavOpen ? ' open' : ''}`}
        aria-label="Primary navigation"
      >
        <div className="sidebar-brand">
          <Car size={24} color="#1d4ed8" aria-hidden="true" />
          <span>Smart Parking</span>
          <button
            type="button"
            className="mobile-menu-btn"
            style={{ marginLeft: 'auto' }}
            onClick={() => setMobileNavOpen(false)}
            aria-label="Close navigation menu"
          >
            <X size={18} aria-hidden="true" />
          </button>
        </div>

        <nav className="sidebar-nav">
          <div className="nav-section-label">Public</div>
          <NavLink
            to="/"
            end
            className={({ isActive }) => `nav-link${isActive ? ' active' : ''}`}
          >
            <MapPin size={18} aria-hidden="true" />
            <span>Lots Overview</span>
          </NavLink>

          {!user && (
            <>
              <NavLink
                to="/login"
                className={({ isActive }) => `nav-link${isActive ? ' active' : ''}`}
              >
                <LogIn size={18} aria-hidden="true" />
                <span>Sign In</span>
              </NavLink>
              <NavLink
                to="/register"
                className={({ isActive }) => `nav-link${isActive ? ' active' : ''}`}
              >
                <UserPlus size={18} aria-hidden="true" />
                <span>Register</span>
              </NavLink>
            </>
          )}

          {role === 'DRIVER' && (
            <>
              <div className="nav-section-label">Driver</div>
              <NavLink
                to={`/book/${selectedLotId}`}
                className={({ isActive }) => `nav-link${isActive ? ' active' : ''}`}
              >
                <CalendarClock size={18} aria-hidden="true" />
                <span>Book Slot</span>
              </NavLink>
              <NavLink
                to="/my/bookings"
                className={({ isActive }) => `nav-link${isActive ? ' active' : ''}`}
              >
                <LayoutGrid size={18} aria-hidden="true" />
                <span>My Bookings</span>
              </NavLink>
              <NavLink
                to="/my/sessions"
                className={({ isActive }) => `nav-link${isActive ? ' active' : ''}`}
              >
                <Car size={18} aria-hidden="true" />
                <span>My Sessions</span>
              </NavLink>
            </>
          )}

          {role === 'GUARD' && (
            <>
              <div className="nav-section-label">Gate &amp; Guard</div>
              <NavLink
                to="/guard"
                className={({ isActive }) => `nav-link${isActive ? ' active' : ''}`}
              >
                <Shield size={18} aria-hidden="true" />
                <span>Guard Queue</span>
              </NavLink>
              <NavLink
                to={`/monitor/${selectedLotId}`}
                className={({ isActive }) => `nav-link${isActive ? ' active' : ''}`}
              >
                <Monitor size={18} aria-hidden="true" />
                <span>Live Monitor</span>
              </NavLink>
              <NavLink
                to={`/display/${selectedLotId}`}
                className={({ isActive }) => `nav-link${isActive ? ' active' : ''}`}
              >
                <Tv size={18} aria-hidden="true" />
                <span>Entrance Display</span>
              </NavLink>
            </>
          )}

          {role === 'ADMIN' && (
            <>
              <div className="nav-section-label">Operations</div>
              <NavLink
                to={`/monitor/${selectedLotId}`}
                className={({ isActive }) => `nav-link${isActive ? ' active' : ''}`}
              >
                <Monitor size={18} aria-hidden="true" />
                <span>Live Monitor</span>
              </NavLink>
              <NavLink
                to={`/display/${selectedLotId}`}
                className={({ isActive }) => `nav-link${isActive ? ' active' : ''}`}
              >
                <Tv size={18} aria-hidden="true" />
                <span>Entrance Display</span>
              </NavLink>
              <NavLink
                to="/vision"
                className={({ isActive }) => `nav-link${isActive ? ' active' : ''}`}
              >
                <Video size={18} aria-hidden="true" />
                <span>Vision Lab</span>
              </NavLink>

              <div className="nav-section-label">Admin</div>
              <NavLink
                to="/admin"
                end
                className={({ isActive }) => `nav-link${isActive ? ' active' : ''}`}
              >
                <BarChart3 size={18} aria-hidden="true" />
                <span>Dashboard</span>
              </NavLink>
              <NavLink
                to="/admin/alerts"
                className={({ isActive }) => `nav-link${isActive ? ' active' : ''}`}
              >
                <AlertTriangle size={18} aria-hidden="true" />
                <span>Alerts</span>
              </NavLink>
              <NavLink
                to="/admin/reports"
                className={({ isActive }) => `nav-link${isActive ? ' active' : ''}`}
              >
                <FileSpreadsheet size={18} aria-hidden="true" />
                <span>Reports</span>
              </NavLink>
              <NavLink
                to="/admin/setup"
                className={({ isActive }) => `nav-link${isActive ? ' active' : ''}`}
              >
                <Settings size={18} aria-hidden="true" />
                <span>Setup</span>
              </NavLink>
            </>
          )}
        </nav>

        <div className="sidebar-footer">
          <a href="/classic" className="classic-link">
            Java UI (/classic)
          </a>
        </div>
      </aside>

      <div className="main-column">
        <header className="topbar">
          <div className="topbar-left">
            <button
              type="button"
              className="mobile-menu-btn"
              onClick={() => setMobileNavOpen(true)}
              aria-label="Open navigation menu"
            >
              <Menu size={20} aria-hidden="true" />
            </button>

            <label
              htmlFor="topbar-lot-select"
              style={{ fontWeight: 600, fontSize: '14px', color: 'var(--ink-secondary)' }}
            >
              Lot
            </label>
            <select
              id="topbar-lot-select"
              className="select input-inline"
              value={selectedLotId}
              onChange={(e) => handleLotChange(Number(e.target.value))}
            >
              {lots.length === 0 ? (
                <option value={1}>Lot #1</option>
              ) : (
                lots.map((lot) => (
                  <option key={lot.id} value={lot.id}>
                    {lot.name} ({lot.freeSlots}/{lot.totalSlots} free)
                  </option>
                ))
              )}
            </select>

            <span className="pill pill-clock" title="Scenario / Asia-Karachi clock">
              <Clock size={14} aria-hidden="true" />
              <span>
                {scenarioTime ? 'Scenario' : 'Clock'} {displayTime} PKT
              </span>
            </span>

            <span
              className={`pill ${
                isReplayMode ? 'pill-mode-replay' : 'pill-mode-simulated'
              }`}
              title="Data is simulated or replayed, not a live street camera"
            >
              {isReplayMode ? 'REPLAY' : 'SIMULATED'}
            </span>
          </div>

          <div className="topbar-right">
            <span
              className={`pill ${
                wsStatus === 'Connected'
                  ? 'pill-ws-connected'
                  : wsStatus === 'Reconnecting'
                    ? 'pill-ws-reconnecting'
                    : 'pill-ws-disconnected'
              }`}
              aria-label={`WebSocket status: ${wsStatus}`}
            >
              {wsStatus === 'Connected' ? (
                <Wifi size={14} aria-hidden="true" />
              ) : (
                <WifiOff size={14} aria-hidden="true" />
              )}
              <span>{wsStatus}</span>
            </span>

            {user ? (
              <div className="row-wrap">
                <span style={{ fontSize: '15px', fontWeight: 600 }}>
                  {user.fullName}
                </span>
                <span className="pill pill-ws-disconnected">{user.role}</span>
                <button
                  type="button"
                  className="btn btn-secondary btn-sm"
                  onClick={() => void handleLogout()}
                >
                  <LogOut size={15} aria-hidden="true" />
                  <span>Logout</span>
                </button>
              </div>
            ) : (
              <Link to="/login" className="btn btn-primary btn-sm">
                <LogIn size={15} aria-hidden="true" />
                <span>Sign In</span>
              </Link>
            )}
          </div>
        </header>

        {connectionLost && (
          <div className="banner-reconnect" role="status" aria-live="polite">
            <AlertTriangle size={18} aria-hidden="true" />
            <span>Connection lost, reconnecting...</span>
          </div>
        )}

        <main className="page-content">
          <Outlet />
        </main>
      </div>
    </div>
  );
}
