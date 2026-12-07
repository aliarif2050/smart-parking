export type Role = 'DRIVER' | 'GUARD' | 'ADMIN';

export type SlotStatus = 'FREE' | 'RESERVED' | 'OCCUPIED' | 'OUT_OF_SERVICE';

export type SessionStatus = 'ACTIVE' | 'AWAITING_PAYMENT' | 'CLOSED' | 'CANCELLED';

export type BookingStatus = 'CONFIRMED' | 'CHECKED_IN' | 'COMPLETED' | 'CANCELLED' | 'EXPIRED';

export type TariffType = 'HOURLY' | 'FLAT' | 'PEAK';

export type PlateFormat = 'PAKISTAN' | 'BRAZIL' | 'POLAND' | 'ANY';

export type AlertType =
  | 'LOT_FULL'
  | 'OVERSTAY'
  | 'FLAGGED_PLATE'
  | 'MISREAD_PLATE'
  | 'WRONG_SLOT'
  | 'UNKNOWN_VEHICLE';

export type AlertSeverity = 'LOW' | 'MEDIUM' | 'HIGH';

export type ReplayState = 'IDLE' | 'RUNNING' | 'PAUSED' | 'COMPLETED' | 'STOPPED';

export type PaymentMethod = 'CARD_SIM' | 'WALLET_SIM' | 'CASH_GUARD';
export type PaymentOutcome = 'APPROVE' | 'DECLINE' | 'TIMEOUT';

export interface ProblemDetail {
  type?: string;
  title?: string;
  status: number;
  detail?: string;
  instance?: string;
  errors?: Record<string, string>;
}

export interface UserResponse {
  id: number;
  fullName: string;
  email: string;
  role: Role;
}

export interface HealthResponse {
  status: string;
  assertionsEnabled: boolean;
  visionMode: string;
  activeProfiles: string[];
}

export interface TariffSummary {
  id: number;
  type: TariffType;
  ratePaisa: number;
  peakRatePaisa: number | null;
  peakStart: string | null;
  peakEnd: string | null;
  graceMinutes: number;
}

export interface LotSummary {
  id: number;
  name: string;
  address: string;
  latitude: number;
  longitude: number;
  plateFormat: PlateFormat;
  active: boolean;
  totalSlots: number;
  freeSlots: number;
  reservedSlots: number;
  occupiedSlots: number;
  outOfServiceSlots: number;
  tariff: TariffSummary | null;
}

export interface PublicSlotAvailability {
  slotId: number;
  sectionCode: string;
  number: number;
  label: string;
  distanceRank: number;
  status: SlotStatus;
  bookable: boolean;
}

export interface LotAvailabilityResponse {
  lotId: number;
  name: string;
  plateFormat: PlateFormat;
  totalSlots: number;
  freeSlots: number;
  slots: PublicSlotAvailability[];
}

export interface SlotActiveSession {
  id: number;
  plate: string | null;
  ticketCode: string;
  status: SessionStatus;
  assignedSlotId: number;
  actualSlotId: number | null;
  entryAt: string;
  parkedAt: string | null;
  source: string;
}

export interface GuardSlot {
  id: number;
  sectionCode: string;
  number: number;
  label: string;
  distanceRank: number;
  status: SlotStatus;
  version: number;
  activeSession: SlotActiveSession | null;
}

export interface GuardSection {
  id: number;
  code: string;
  slots: GuardSlot[];
}

export interface LotSlotsResponse {
  lotId: number;
  lotName: string;
  totalSlots: number;
  freeCount: number;
  reservedCount: number;
  occupiedCount: number;
  outOfServiceCount: number;
  sections: GuardSection[];
}

export interface GateEntrySession {
  id: number;
  lotId: number;
  plate: string | null;
  ticketCode: string;
  assignedSlotId: number;
  assignedSlotLabel: string;
  bookingId: number | null;
  entryAt: string;
  status: SessionStatus;
  source: string;
}

export interface GateEntryResponse {
  outcome: 'ACCEPTED' | 'MANUAL_REQUIRED' | string;
  rawText: string | null;
  normalisedPlate: string | null;
  confidence: number;
  flagged: boolean;
  alertId: number | null;
  eventId: number | null;
  session: GateEntrySession | null;
}

export interface ManualEntryResponse extends GateEntrySession {
  eventId: number | null;
}

export interface GateExitCandidate {
  sessionId: number;
  plate: string | null;
  assignedSlotLabel: string;
  entryAt: string;
}

export interface GateExitSession {
  id: number;
  plate: string | null;
  ticketCode: string;
  entryAt: string;
  exitAt: string;
  durationMinutes: number;
  tariffType: TariffType;
  feePaisa: number;
  status: SessionStatus;
  barrierOpen: boolean;
}

export interface GateExitResponse {
  outcome: string;
  matchType: string | null;
  rawText: string | null;
  normalisedPlate: string | null;
  confidence: number;
  eventId: number | null;
  session: GateExitSession | null;
  candidates: GateExitCandidate[];
}

export interface ManualExitResponse {
  sessionId: number;
  plate: string | null;
  ticketCode: string;
  entryAt: string;
  exitAt: string;
  durationMinutes: number;
  tariffType: TariffType;
  feePaisa: number;
  status: SessionStatus;
  barrierOpen: boolean;
  eventId: number | null;
}

export interface ObservationResponse {
  slotId: number;
  label: string;
  rawOccupied: boolean;
  debouncedStatus: SlotStatus;
  stateChanged: boolean;
  resolution:
    | 'NONE'
    | 'CONFIRMED_ASSIGNED'
    | 'REMAPPED_WRONG_SLOT'
    | 'GUARD_DECISION_REQUIRED'
    | 'UNKNOWN_VEHICLE'
    | 'VACATED'
    | string;
  sessionId: number | null;
  alertId: number | null;
  eventId: number | null;
}

export interface RelocateResponse {
  sessionId: number;
  plate: string | null;
  previousAssignedSlotId: number;
  actualSlotId: number;
  actualSlotLabel: string;
  parkedAt: string;
  status: SessionStatus;
  eventId: number | null;
}

export interface AlertItem {
  id: number;
  lotId: number;
  lotName: string;
  type: AlertType;
  severity: AlertSeverity;
  message: string;
  sessionId: number | null;
  createdAt: string;
  acknowledgedAt: string | null;
  acknowledgedBy: number | null;
}

export interface ExplanationRawRead {
  clip: string | null;
  tMs: number;
  raw: string;
  normalised: string | null;
  confidence: number;
  cropUrl: string | null;
}

export interface ExplanationPlateVoting {
  electedPlate: string | null;
  averageConfidence: number;
  accepted: boolean;
}

export interface ExplanationReidCandidate {
  sessionId: number;
  plate: string | null;
  cosineScore: number;
}

export interface ExplanationReidDecision {
  outcome: string;
  selectedSessionId: number | null;
  selectedScore: number | null;
  candidates: ExplanationReidCandidate[];
}

export interface EventExplanation {
  eventId: number;
  eventType: string;
  occurredAt: string;
  lotId: number;
  sessionId: number | null;
  summary: string;
  ruleApplied: string;
  rawReads: ExplanationRawRead[];
  plateVoting: ExplanationPlateVoting | null;
  fuzzyMatch: Record<string, unknown> | null;
  reidDecision: ExplanationReidDecision | null;
}

export interface PaymentResponse {
  paymentId: number;
  sessionId: number;
  amountPaisa: number;
  method: PaymentMethod;
  status: string;
  gatewayRef: string | null;
  idempotencyKey: string;
  paidAt: string | null;
  sessionStatus: SessionStatus;
  barrierOpen: boolean;
  receiptNo: string | null;
  message: string;
}

export interface BookingDto {
  id: number;
  userId: number;
  lotId: number;
  lotName: string;
  slotId: number;
  slotLabel: string;
  plate: string;
  startAt: string;
  endAt: string;
  status: BookingStatus;
  createdAt: string;
}

export interface CreateBookingRequest {
  slotId: number;
  plate: string;
  startAt: string;
  endAt: string;
}

export interface DriverSessionDto {
  id: number;
  lotId: number;
  lotName: string;
  plate: string | null;
  ticketCode: string;
  assignedSlotLabel: string;
  actualSlotLabel: string | null;
  entryAt: string;
  parkedAt: string | null;
  exitAt: string | null;
  status: SessionStatus;
  feePaisa: number | null;
  tariffType: TariffType | null;
  receiptNo: string | null;
}

export interface ReceiptDto {
  receiptNo: string;
  issuedAt: string;
  paymentId: number;
  sessionId: number;
  plate: string | null;
  ticketCode: string;
  lotName: string;
  slotLabel: string;
  entryAt: string;
  exitAt: string;
  durationMinutes: number;
  tariffType: TariffType;
  amountPaisa: number;
  method: PaymentMethod;
  gatewayRef: string | null;
}

export interface HeatmapCell {
  dayOfWeek: number;
  hour: number;
  avgOccupancyPct: number;
  sampleCount: number;
}

export interface HeatmapResponse {
  lotId: number;
  timezone: string;
  simulatedHistory: boolean;
  cells: HeatmapCell[];
}

export interface SectionUtilisation {
  sectionCode: string;
  totalSlots: number;
  occupiedSlots: number;
  utilisationPct: number;
  sessionCount: number;
}

export interface UtilisationResponse {
  lotId: number;
  simulatedHistory: boolean;
  sections: SectionUtilisation[];
}

export interface DwellResponse {
  lotId: number;
  simulatedHistory: boolean;
  avgDwellMinutes: number;
  medianDwellMinutes: number;
  minDwellMinutes: number;
  maxDwellMinutes: number;
  sessionCount: number;
}

export interface DailyRevenuePoint {
  date: string;
  revenuePaisa: number;
  sessionCount: number;
}

export interface RevenueResponse {
  lotId: number;
  simulatedHistory: boolean;
  totalRevenuePaisa: number;
  daily: DailyRevenuePoint[];
}

export interface TopVisitor {
  plate: string;
  visitCount: number;
}

export interface RepeatVisitorResponse {
  lotId: number;
  simulatedHistory: boolean;
  totalDistinctPlates: number;
  repeatPlates: number;
  repeatSharePct: number;
  topVisitors: TopVisitor[];
}

export interface ForecastPoint {
  targetAt: string;
  dayOfWeek: number;
  hour: number;
  predictedOccupancyPct: number;
}

export interface ForecastResponse {
  lotId: number;
  simulatedHistory: boolean;
  model: string;
  maePct: number;
  points: ForecastPoint[];
}

export interface AdminLotDto {
  id: number;
  name: string;
  address: string;
  latitude: number;
  longitude: number;
  plateFormat: PlateFormat;
  active: boolean;
}

export interface AdminSectionDto {
  id: number;
  lotId: number;
  code: string;
}

export interface AdminSlotDto {
  id: number;
  sectionId: number;
  sectionCode?: string;
  label?: string;
  number: number;
  distanceRank: number;
  status: SlotStatus;
}

export interface AdminTariffDto {
  id: number;
  lotId: number;
  type: TariffType;
  ratePaisa: number;
  peakRatePaisa: number | null;
  peakStart: string | null;
  peakEnd: string | null;
  graceMinutes: number;
}

export interface AdminUserDto {
  id: number;
  fullName: string;
  email: string;
  role: Role;
  enabled: boolean;
  createdAt: string;
}

export interface AdminFlaggedPlateDto {
  id: number;
  plate: string;
  reason: string;
  active: boolean;
}

export interface DemoResetResponse {
  reset: boolean;
  message: string;
}

export type VisionJobStatus = 'DRAFT' | 'EXPORTED' | 'READY' | 'FAILED';
export type ClipKind = 'ENTRY' | 'EXIT' | 'LOT';

export interface ClipSlotDto {
  slot: string;
  polygon: Array<[number, number]>;
}

export interface VisionClipDto {
  id: number;
  clipKey: string;
  kind: ClipKind;
  scenarioStart: string;
  previewUrl: string;
  slots: ClipSlotDto[];
}

export interface VisionJobDto {
  id: number;
  jobKey: string;
  lotId: number;
  status: VisionJobStatus;
  createdAt: string;
  resultsSha256: string | null;
  failureReason: string | null;
  versions: Record<string, string> | null;
  clips: VisionClipDto[];
}

export interface VisionImportReportDto {
  jobId: number;
  jobKey: string;
  status: VisionJobStatus;
  idempotent: boolean;
  resultsSha256: string | null;
  counts: {
    plateReads: number;
    fingerprints: number;
    occupancy: number;
  };
  versions: Record<string, string> | null;
}

export interface ReplayRunDto {
  id: number;
  jobId: number;
  state: ReplayState;
  speed: number;
  startedAt: string | null;
  finishedAt: string | null;
}

export type ReplayTickMessage = ReplayTopicEvent;

export interface SlotTopicChange {
  slotId: number;
  label: string;
  status: SlotStatus;
  sessionId: number | null;
  plate: string | null;
}

export interface SlotTopicEvent {
  lotId: number;
  freeCount: number;
  reservedCount: number;
  occupiedCount: number;
  outOfServiceCount: number;
  updatedAt: string;
  changedSlots: SlotTopicChange[];
}

export interface GateDisplayEvent {
  gateId: string;
  lotId: number;
  status: string;
  slotLabel: string | null;
  sectionCode: string | null;
  slotNumber: number | null;
  maskedPlate: string | null;
  ticketCode: string | null;
  feePaisa: number | null;
  message: string;
  scenarioTime: string;
  eventId: number | null;
}

export interface AlertTopicEvent {
  id: number;
  lotId: number;
  lotName: string;
  type: AlertType;
  severity: AlertSeverity;
  message: string;
  sessionId: number | null;
  createdAt: string;
  acknowledgedAt: string | null;
  eventId: number | null;
}

export interface ReplayTopicEvent {
  runId: number;
  jobId: number;
  clip: string;
  clipKind: string;
  positionMs: number;
  durationMs: number;
  speed: number;
  state: ReplayState;
  scenarioTime: string;
}
