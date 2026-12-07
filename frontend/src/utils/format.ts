/**
 * Presentation-only formatters. All business rules and pricing calculations live in Java.
 */

export function formatPaisa(paisa: number | null | undefined): string {
  if (paisa === null || paisa === undefined || !Number.isFinite(paisa)) {
    return 'Rs 0.00';
  }
  const intPaisa = Math.trunc(paisa);
  const sign = intPaisa < 0 ? '-' : '';
  const absPaisa = Math.abs(intPaisa);
  const rupees = Math.trunc(absPaisa / 100);
  const rem = absPaisa % 100;
  return `${sign}Rs ${rupees}.${String(rem).padStart(2, '0')}`;
}

const timeFormatter = new Intl.DateTimeFormat('en-GB', {
  timeZone: 'Asia/Karachi',
  hour: '2-digit',
  minute: '2-digit',
  second: '2-digit',
  hour12: false,
});

const dateTimeFormatter = new Intl.DateTimeFormat('en-GB', {
  timeZone: 'Asia/Karachi',
  year: 'numeric',
  month: 'short',
  day: '2-digit',
  hour: '2-digit',
  minute: '2-digit',
  second: '2-digit',
  hour12: false,
});

export function formatKarachiTime(iso: string | null | undefined): string {
  if (!iso) return '--:--:--';
  const d = new Date(iso);
  if (Number.isNaN(d.getTime())) return iso;
  return timeFormatter.format(d);
}

export function formatKarachiDateTime(iso: string | null | undefined): string {
  if (!iso) return '--';
  const d = new Date(iso);
  if (Number.isNaN(d.getTime())) return iso;
  return `${dateTimeFormatter.format(d)} PKT`;
}

export function formatConfidence(confidence: number | null | undefined): string {
  if (confidence === null || confidence === undefined || !Number.isFinite(confidence)) {
    return '--';
  }
  return `${Math.round(confidence * 100)}%`;
}

export function createIdempotencyKey(): string {
  if (typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function') {
    return crypto.randomUUID();
  }
  return `sim-${Date.now()}-${Math.random().toString(36).slice(2, 10)}`;
}
