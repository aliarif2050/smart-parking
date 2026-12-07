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

const PKT_INPUT_FORMATTER = new Intl.DateTimeFormat('en-CA', {
  timeZone: 'Asia/Karachi',
  year: 'numeric',
  month: '2-digit',
  day: '2-digit',
  hour: '2-digit',
  minute: '2-digit',
  hour12: false,
});

/** Formats a Date as YYYY-MM-DDTHH:mm in Asia/Karachi for datetime-local inputs. */
export function toKarachiDateTimeInput(date: Date): string {
  const parts = PKT_INPUT_FORMATTER.formatToParts(date);
  const get = (type: Intl.DateTimeFormatPartTypes) =>
    parts.find((p) => p.type === type)?.value ?? '00';
  const hour = get('hour') === '24' ? '00' : get('hour');
  return `${get('year')}-${get('month')}-${get('day')}T${hour}:${get('minute')}`;
}

/** Converts an Asia/Karachi YYYY-MM-DDTHH:mm value to a UTC ISO-8601 string. */
export function karachiInputToUtcIso(value: string): string | null {
  if (!value) return null;
  const normalized = value.length === 16 ? `${value}:00+05:00` : `${value}+05:00`;
  const parsed = new Date(normalized);
  if (Number.isNaN(parsed.getTime())) return null;
  return parsed.toISOString();
}
