import { useState, type FormEvent } from 'react';
import { Link, useLocation, useNavigate } from 'react-router-dom';
import { AlertCircle, Info, LogIn } from 'lucide-react';
import { ApiError } from '../api/client';
import { useApp } from '../context/AppContext';
import type { Role } from '../types/api';

const DEMO_ACCOUNTS: Array<{
  role: Role;
  label: string;
  email: string;
  password: string;
}> = [
  {
    role: 'DRIVER',
    label: 'Driver',
    email: 'driver@smartparking.local',
    password: 'Driver123!',
  },
  {
    role: 'GUARD',
    label: 'Guard',
    email: 'guard@smartparking.local',
    password: 'Guard123!',
  },
  {
    role: 'ADMIN',
    label: 'Admin',
    email: 'admin@smartparking.local',
    password: 'Admin123!',
  },
];

export function LoginPage() {
  const { login, health, selectedLotId } = useApp();
  const navigate = useNavigate();
  const location = useLocation();
  const state = location.state as { from?: string; registered?: boolean } | null;

  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [submitting, setSubmitting] = useState(false);
  const [errorDetail, setErrorDetail] = useState<string | null>(null);
  const [fieldErrors, setFieldErrors] = useState<Record<string, string>>({});

  const redirectAfterLogin = (role: Role) => {
    if (state?.from) {
      navigate(state.from, { replace: true });
      return;
    }
    if (role === 'GUARD') {
      navigate('/guard', { replace: true });
    } else if (role === 'ADMIN') {
      navigate(`/monitor/${selectedLotId}`, { replace: true });
    } else {
      navigate('/', { replace: true });
    }
  };

  const submitCredentials = async (targetEmail: string, targetPassword: string) => {
    setSubmitting(true);
    setErrorDetail(null);
    setFieldErrors({});
    try {
      const loggedIn = await login(targetEmail, targetPassword);
      redirectAfterLogin(loggedIn.role);
    } catch (err) {
      if (err instanceof ApiError) {
        setErrorDetail(err.detail);
        setFieldErrors(err.errors);
      } else {
        setErrorDetail('Unable to sign in right now. Please try again.');
      }
    } finally {
      setSubmitting(false);
    }
  };

  const handleSubmit = (e: FormEvent) => {
    e.preventDefault();
    void submitCredentials(email, password);
  };

  const demoProfileActive = health?.activeProfiles?.includes('demo') ?? false;

  return (
    <div style={{ maxWidth: '520px', margin: '16px auto' }} className="stack-3">
      <div className="card">
        <div className="page-header" style={{ marginBottom: '16px' }}>
          <div>
            <h1 className="page-title">Sign In</h1>
            <p className="page-subtitle">
              Session-cookie authentication managed by Spring Security.
            </p>
          </div>
        </div>

        {state?.registered && (
          <div className="banner-success" role="status" style={{ marginBottom: '16px' }}>
            <Info size={18} aria-hidden="true" />
            <span>Account created. Sign in with your registered email and password.</span>
          </div>
        )}

        {errorDetail && (
          <div className="banner-error" role="alert" style={{ marginBottom: '16px' }}>
            <AlertCircle size={18} aria-hidden="true" />
            <span>{errorDetail}</span>
          </div>
        )}

        <form onSubmit={handleSubmit} className="form-grid" noValidate>
          <div className="field">
            <label htmlFor="login-email">Email</label>
            <input
              id="login-email"
              name="email"
              type="email"
              autoComplete="email"
              className="input"
              value={email}
              onChange={(e) => setEmail(e.target.value)}
              placeholder="name@smartparking.local"
              aria-invalid={Boolean(fieldErrors.email)}
            />
            {fieldErrors.email && (
              <span className="field-error" role="alert">
                {fieldErrors.email}
              </span>
            )}
          </div>

          <div className="field">
            <label htmlFor="login-password">Password</label>
            <input
              id="login-password"
              name="password"
              type="password"
              autoComplete="current-password"
              className="input"
              value={password}
              onChange={(e) => setPassword(e.target.value)}
              aria-invalid={Boolean(fieldErrors.password)}
            />
            {fieldErrors.password && (
              <span className="field-error" role="alert">
                {fieldErrors.password}
              </span>
            )}
          </div>

          <button
            type="submit"
            className="btn btn-primary"
            disabled={submitting}
          >
            <LogIn size={18} aria-hidden="true" />
            <span>{submitting ? 'Signing in...' : 'Sign In'}</span>
          </button>
        </form>

        <p style={{ marginTop: '16px', marginBottom: 0 }}>
          New driver? <Link to="/register">Create a driver account</Link>
        </p>
      </div>

      <section className="card" aria-label="Demo accounts">
        <div className="card-header">
          <h2 className="card-title" style={{ fontSize: '18px' }}>
            Quick Demo Switcher (Demo Only)
          </h2>
          <span className="pill pill-mode-simulated">
            {demoProfileActive ? 'DEMO PROFILE ACTIVE' : 'DEMO ONLY'}
          </span>
        </div>
        <p className="field-hint" style={{ marginTop: 0 }}>
          Seeded accounts work only when the backend runs with{' '}
          <code>--spring.profiles.active=demo</code>. Never used in production.
        </p>
        <div className="stack-2">
          {DEMO_ACCOUNTS.map((acct) => (
            <div
              key={acct.role}
              className="feed-item"
              style={{ background: 'var(--surface-subtle)' }}
            >
              <div>
                <strong>{acct.label}</strong>{' '}
                <span className="pill pill-ws-disconnected">{acct.role}</span>
                <div className="field-hint">
                  <code>{acct.email}</code> / <code>{acct.password}</code>
                </div>
              </div>
              <div className="row-wrap">
                <button
                  type="button"
                  className="btn btn-secondary btn-sm"
                  onClick={() => {
                    setEmail(acct.email);
                    setPassword(acct.password);
                    setErrorDetail(null);
                    setFieldErrors({});
                  }}
                >
                  Fill
                </button>
                <button
                  type="button"
                  className="btn btn-primary btn-sm"
                  disabled={submitting}
                  onClick={() => {
                    setEmail(acct.email);
                    setPassword(acct.password);
                    void submitCredentials(acct.email, acct.password);
                  }}
                >
                  Sign in as {acct.label}
                </button>
              </div>
            </div>
          ))}
        </div>
      </section>
    </div>
  );
}
