import { Link, useParams } from 'react-router-dom';
import { CalendarClock, Construction } from 'lucide-react';

interface PlaceholderPageProps {
  title: string;
  milestone: string;
  description: string;
}

export function PlaceholderPage({
  title,
  milestone,
  description,
}: PlaceholderPageProps) {
  const params = useParams();
  const paramEntries = Object.entries(params).filter(([, v]) => Boolean(v));

  return (
    <div className="card stack-2" style={{ maxWidth: '720px', margin: '16px auto' }}>
      <div className="row-wrap" style={{ justifyContent: 'space-between' }}>
        <div className="row-wrap">
          <Construction size={24} color="#1d4ed8" aria-hidden="true" />
          <h1 className="page-title" style={{ fontSize: '24px' }}>
            {title}
          </h1>
        </div>
        <span className="pill pill-mode-replay">
          <CalendarClock size={14} aria-hidden="true" />
          <span>{milestone}</span>
        </span>
      </div>

      <p style={{ margin: 0 }}>{description}</p>

      {paramEntries.length > 0 && (
        <div className="field-hint">
          Route context:{' '}
          {paramEntries.map(([k, v]) => (
            <code key={k} style={{ marginRight: '10px' }}>
              {k}={v}
            </code>
          ))}
        </div>
      )}

      <div className="row-wrap" style={{ paddingTop: '8px' }}>
        <Link to="/" className="btn btn-primary">
          Return to Lots Overview
        </Link>
        <Link to="/login" className="btn btn-secondary">
          Switch Account
        </Link>
      </div>
    </div>
  );
}
