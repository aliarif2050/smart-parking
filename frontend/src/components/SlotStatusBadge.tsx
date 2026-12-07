import { Ban, Car, CheckCircle2, Clock } from 'lucide-react';
import type { SlotStatus } from '../types/api';

interface SlotStatusBadgeProps {
  status: SlotStatus;
  compact?: boolean;
}

const STATUS_META: Record<
  SlotStatus,
  { label: string; Icon: typeof CheckCircle2 }
> = {
  FREE: { label: 'Free', Icon: CheckCircle2 },
  RESERVED: { label: 'Reserved', Icon: Clock },
  OCCUPIED: { label: 'Occupied', Icon: Car },
  OUT_OF_SERVICE: { label: 'Closed', Icon: Ban },
};

export function SlotStatusBadge({ status, compact = false }: SlotStatusBadgeProps) {
  const meta = STATUS_META[status] ?? { label: status, Icon: Ban };
  const Icon = meta.Icon;

  return (
    <span
      className={`slot-badge slot-badge-${status}`}
      aria-label={`Slot status: ${meta.label}`}
      style={compact ? { padding: '2px 8px', fontSize: '13px' } : undefined}
    >
      <Icon size={compact ? 14 : 16} aria-hidden="true" />
      <span>{meta.label}</span>
    </span>
  );
}
