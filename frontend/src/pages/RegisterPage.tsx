import { useState, type FormEvent } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import { AlertCircle, UserPlus } from 'lucide-react';
import { ApiError } from '../api/client';
import { useApp } from '../context/AppContext';

export function RegisterPage() {
  const { register } = useApp();
  const navigate = useNavigate();

  const [fullName, setFullName] = useState('');
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [submitting, setSubmitting] = useState(false);
  const [errorDetail, setErrorDetail] = useState<string | null>(null);
  const [fieldErrors, setFieldErrors] = useState<Record<string, string>>({});

  const handleSubmit = async (e: FormEvent) => {
    e.preventDefault();
    setSubmitting(true);
    setErrorDetail(null);
    setFieldErrors({});
    try {
      await register(fullName, email, password);
      navigate('/login', { state: { registered: true } });
    } catch (err) {
      if (err instanceof ApiError) {
        setErrorDetail(err.detail);
        setFieldErrors(err.errors);
      } else {
        setErrorDetail('Unable to register right now. Please try again.');
      }
    } finally {
      setSubmitting(false);
    }
  };

  return (
    <div style={{ maxWidth: '520px', margin: '16px auto' }}>
      <div className="card">
        <div className="page-header" style={{ marginBottom: '16px' }}>
          <div>
            <h1 className="page-title">Register Driver Account</h1>
            <p className="page-subtitle">
              All self-registered accounts are created with the DRIVER role.
            </p>
          </div>
        </div>

        {errorDetail && (
          <div className="banner-error" role="alert" style={{ marginBottom: '16px' }}>
            <AlertCircle size={18} aria-hidden="true" />
            <span>{errorDetail}</span>
          </div>
        )}

        <form onSubmit={(e) => void handleSubmit(e)} className="form-grid" noValidate>
          <div className="field">
            <label htmlFor="reg-fullname">Full Name</label>
            <input
              id="reg-fullname"
              name="fullName"
              type="text"
              autoComplete="name"
              className="input"
              value={fullName}
              onChange={(e) => setFullName(e.target.value)}
              placeholder="Ayesha Khan"
              aria-invalid={Boolean(fieldErrors.fullName)}
            />
            {fieldErrors.fullName && (
              <span className="field-error" role="alert">
                {fieldErrors.fullName}
              </span>
            )}
          </div>

          <div className="field">
            <label htmlFor="reg-email">Email</label>
            <input
              id="reg-email"
              name="email"
              type="email"
              autoComplete="email"
              className="input"
              value={email}
              onChange={(e) => setEmail(e.target.value)}
              placeholder="driver@nust.edu.pk"
              aria-invalid={Boolean(fieldErrors.email)}
            />
            {fieldErrors.email && (
              <span className="field-error" role="alert">
                {fieldErrors.email}
              </span>
            )}
          </div>

          <div className="field">
            <label htmlFor="reg-password">Password</label>
            <input
              id="reg-password"
              name="password"
              type="password"
              autoComplete="new-password"
              className="input"
              value={password}
              onChange={(e) => setPassword(e.target.value)}
              placeholder="8 to 100 characters"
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
            <UserPlus size={18} aria-hidden="true" />
            <span>{submitting ? 'Creating account...' : 'Register'}</span>
          </button>
        </form>

        <p style={{ marginTop: '16px', marginBottom: 0 }}>
          Already registered? <Link to="/login">Sign in here</Link>
        </p>
      </div>
    </div>
  );
}
