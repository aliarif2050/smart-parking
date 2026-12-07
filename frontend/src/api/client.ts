import type {
  AdminFlaggedPlateDto,
  AdminLotDto,
  AdminSectionDto,
  AdminSlotDto,
  AdminTariffDto,
  AdminUserDto,
  AlertItem,
  BookingDto,
  ClipKind,
  ClipSlotDto,
  CreateBookingRequest,
  DemoResetResponse,
  DriverSessionDto,
  DwellResponse,
  EventExplanation,
  ForecastResponse,
  GateEntryResponse,
  GateExitResponse,
  HealthResponse,
  HeatmapResponse,
  LotAvailabilityResponse,
  LotSlotsResponse,
  LotSummary,
  ManualEntryResponse,
  ManualExitResponse,
  ObservationResponse,
  PaymentMethod,
  PaymentOutcome,
  PaymentResponse,
  PlateFormat,
  ProblemDetail,
  ReceiptDto,
  RelocateResponse,
  RepeatVisitorResponse,
  ReplayRunDto,
  RevenueResponse,
  Role,
  SlotStatus,
  TariffType,
  UserResponse,
  UtilisationResponse,
  VisionClipDto,
  VisionImportReportDto,
  VisionJobDto,
} from '../types/api';

const MUTATING_METHODS = new Set(['POST', 'PUT', 'PATCH', 'DELETE']);

export class ApiError extends Error {
  readonly status: number;
  readonly title: string;
  readonly detail: string;
  readonly type?: string;
  readonly instance?: string;
  readonly errors: Record<string, string>;

  constructor(problem: ProblemDetail) {
    super(problem.detail || problem.title || `HTTP ${problem.status}`);
    this.name = 'ApiError';
    this.status = problem.status;
    this.title = problem.title || 'Request Failed';
    this.detail = problem.detail || this.message;
    this.type = problem.type;
    this.instance = problem.instance;
    this.errors = problem.errors ?? {};
  }
}

export function readCookie(name: string): string | null {
  if (typeof document === 'undefined') return null;
  const cookies = document.cookie ? document.cookie.split('; ') : [];
  for (const cookie of cookies) {
    const eqIndex = cookie.indexOf('=');
    if (eqIndex === -1) continue;
    const key = cookie.slice(0, eqIndex);
    if (key === name) {
      return decodeURIComponent(cookie.slice(eqIndex + 1));
    }
  }
  return null;
}

export async function ensureCsrfToken(forceRefresh = false): Promise<string | null> {
  if (!forceRefresh) {
    const existing = readCookie('XSRF-TOKEN');
    if (existing) return existing;
  }
  const res = await fetch('/api/auth/csrf', {
    method: 'GET',
    credentials: 'include',
  });
  if (!res.ok) {
    return readCookie('XSRF-TOKEN');
  }
  return readCookie('XSRF-TOKEN');
}

async function parseProblem(response: Response): Promise<ProblemDetail> {
  const status = response.status;
  const fallback: ProblemDetail = {
    status,
    title: response.statusText || 'Error',
    detail: `Request failed with status ${status}`,
    errors: {},
  };
  const contentType = response.headers.get('content-type') || '';
  if (!contentType.includes('json')) {
    try {
      const text = await response.text();
      if (text) {
        fallback.detail = text;
      }
    } catch {
      // ignore body read error
    }
    return fallback;
  }

  try {
    const data = (await response.json()) as Partial<ProblemDetail>;
    return {
      status: data.status ?? status,
      title: data.title ?? fallback.title,
      detail: data.detail ?? fallback.detail,
      type: data.type,
      instance: data.instance,
      errors: data.errors && typeof data.errors === 'object' ? data.errors : {},
    };
  } catch {
    return fallback;
  }
}

export interface RequestOptions {
  method?: 'GET' | 'POST' | 'PUT' | 'PATCH' | 'DELETE';
  body?: unknown;
  headers?: Record<string, string>;
}

export async function apiRequest<T>(path: string, options: RequestOptions = {}, retriedCsrf = false): Promise<T> {
  const method = options.method ?? 'GET';
  const isMutation = MUTATING_METHODS.has(method);
  const headers = new Headers(options.headers);
  const isFormData = typeof FormData !== 'undefined' && options.body instanceof FormData;

  if (options.body !== undefined && !isFormData && !headers.has('Content-Type')) {
    headers.set('Content-Type', 'application/json');
  }
  if (!headers.has('Accept')) {
    headers.set('Accept', 'application/json, application/problem+json');
  }

  if (isMutation) {
    const token = await ensureCsrfToken(retriedCsrf);
    if (token) {
      headers.set('X-XSRF-TOKEN', token);
    }
  }

  const response = await fetch(path, {
    method,
    credentials: 'include',
    headers,
    body:
      options.body === undefined
        ? undefined
        : isFormData
          ? (options.body as FormData)
          : JSON.stringify(options.body),
  });

  if (!response.ok) {
    const problem = await parseProblem(response);
    // Retry once if a stale CSRF token caused a 403 (not an explicit RBAC forbidden problem)
    if (
      isMutation &&
      !retriedCsrf &&
      response.status === 403 &&
      problem.type !== 'urn:smart-parking:problem:forbidden'
    ) {
      return apiRequest<T>(path, options, true);
    }
    throw new ApiError(problem);
  }

  if (response.status === 204) {
    return undefined as T;
  }

  const text = await response.text();
  if (!text) {
    return undefined as T;
  }
  return JSON.parse(text) as T;
}

export const authApi = {
  health: () => apiRequest<HealthResponse>('/api/health'),
  csrf: () => ensureCsrfToken(true),
  me: () => apiRequest<UserResponse>('/api/auth/me'),
  login: (email: string, password: string) =>
    apiRequest<UserResponse>('/api/auth/login', {
      method: 'POST',
      body: { email, password },
    }),
  register: (fullName: string, email: string, password: string) =>
    apiRequest<UserResponse>('/api/auth/register', {
      method: 'POST',
      body: { fullName, email, password },
    }),
  logout: () =>
    apiRequest<void>('/api/auth/logout', {
      method: 'POST',
    }),
};

export const lotsApi = {
  list: () => apiRequest<LotSummary[]>('/api/lots'),
  availability: (lotId: number, startAt?: string, endAt?: string) => {
    const params = new URLSearchParams();
    if (startAt && endAt) {
      params.set('startAt', startAt);
      params.set('endAt', endAt);
    }
    const qs = params.toString();
    return apiRequest<LotAvailabilityResponse>(
      `/api/lots/${lotId}/availability${qs ? `?${qs}` : ''}`
    );
  },
  slots: (lotId: number) => apiRequest<LotSlotsResponse>(`/api/lots/${lotId}/slots`),
};

export const gatesApi = {
  cameraEntry: (
    gateId: string | number,
    payload: { image?: File | null; simulatedPlate?: string; simulatedConfidence?: number }
  ) => {
    const form = new FormData();
    if (payload.image) form.append('image', payload.image);
    if (payload.simulatedPlate !== undefined && payload.simulatedPlate.trim() !== '') {
      form.append('simulatedPlate', payload.simulatedPlate.trim());
    }
    if (payload.simulatedConfidence !== undefined && Number.isFinite(payload.simulatedConfidence)) {
      form.append('simulatedConfidence', String(payload.simulatedConfidence));
    }
    return apiRequest<GateEntryResponse>(`/api/gates/${encodeURIComponent(String(gateId))}/entry`, {
      method: 'POST',
      body: form,
    });
  },
  manualEntry: (
    gateId: string | number,
    payload: { plate: string | null; issueTicket: boolean }
  ) =>
    apiRequest<ManualEntryResponse>(`/api/gates/${encodeURIComponent(String(gateId))}/entry/manual`, {
      method: 'POST',
      body: payload,
    }),
  cameraExit: (
    gateId: string | number,
    payload: { image?: File | null; simulatedPlate?: string; simulatedConfidence?: number }
  ) => {
    const form = new FormData();
    if (payload.image) form.append('image', payload.image);
    if (payload.simulatedPlate !== undefined && payload.simulatedPlate.trim() !== '') {
      form.append('simulatedPlate', payload.simulatedPlate.trim());
    }
    if (payload.simulatedConfidence !== undefined && Number.isFinite(payload.simulatedConfidence)) {
      form.append('simulatedConfidence', String(payload.simulatedConfidence));
    }
    return apiRequest<GateExitResponse>(`/api/gates/${encodeURIComponent(String(gateId))}/exit`, {
      method: 'POST',
      body: form,
    });
  },
  manualExit: (
    gateId: string | number,
    payload: { plate?: string | null; ticketCode?: string | null; sessionId?: number | null }
  ) =>
    apiRequest<ManualExitResponse>(`/api/gates/${encodeURIComponent(String(gateId))}/exit/manual`, {
      method: 'POST',
      body: payload,
    }),
};

export const slotsApi = {
  recordObservation: (
    slotId: number,
    payload: {
      occupied: boolean;
      coverage: number;
      observedAt?: string;
      embedding?: number[] | null;
      source?: string;
    }
  ) =>
    apiRequest<ObservationResponse>(`/api/slots/${slotId}/observations`, {
      method: 'POST',
      body: payload,
    }),
  relocateSession: (
    sessionId: number,
    payload: { actualSlotId: number; reason: string }
  ) =>
    apiRequest<RelocateResponse>(`/api/sessions/${sessionId}/relocate`, {
      method: 'POST',
      body: payload,
    }),
};

export const alertsApi = {
  list: (filters?: { lotId?: number; acknowledged?: boolean; type?: string }) => {
    const params = new URLSearchParams();
    if (filters?.lotId !== undefined) params.set('lotId', String(filters.lotId));
    if (filters?.acknowledged !== undefined) params.set('acknowledged', String(filters.acknowledged));
    if (filters?.type) params.set('type', filters.type);
    const qs = params.toString();
    return apiRequest<AlertItem[]>(`/api/alerts${qs ? `?${qs}` : ''}`);
  },
  acknowledge: (alertId: number) =>
    apiRequest<AlertItem>(`/api/alerts/${alertId}/ack`, {
      method: 'POST',
    }),
};

export const eventsApi = {
  explanation: (eventId: number) =>
    apiRequest<EventExplanation>(`/api/events/${eventId}/explanation`),
};

export const paymentsApi = {
  pay: (
    sessionId: number,
    payload: { method: PaymentMethod; outcome?: PaymentOutcome; idempotencyKey: string }
  ) =>
    apiRequest<PaymentResponse>(`/api/sessions/${sessionId}/payments`, {
      method: 'POST',
      body: payload,
    }),
};

export const bookingsApi = {
  create: (payload: CreateBookingRequest) =>
    apiRequest<BookingDto>('/api/bookings', {
      method: 'POST',
      body: payload,
    }),
  mine: () => apiRequest<BookingDto[]>('/api/bookings/mine'),
  cancel: (bookingId: number) =>
    apiRequest<void>(`/api/bookings/${bookingId}`, {
      method: 'DELETE',
    }),
};

export const sessionsApi = {
  mine: () => apiRequest<DriverSessionDto[]>('/api/sessions/mine'),
};

export const receiptsApi = {
  get: (receiptNo: string) =>
    apiRequest<ReceiptDto>(`/api/receipts/${encodeURIComponent(receiptNo)}`),
};

function buildQuery(params: Record<string, string | number | undefined | null>): string {
  const sp = new URLSearchParams();
  for (const [k, v] of Object.entries(params)) {
    if (v !== undefined && v !== null && v !== '') {
      sp.set(k, String(v));
    }
  }
  const qs = sp.toString();
  return qs ? `?${qs}` : '';
}

export const analyticsApi = {
  heatmap: (filters?: { lotId?: number; from?: string; to?: string }) =>
    apiRequest<HeatmapResponse>(
      `/api/admin/analytics/heatmap${buildQuery({
        lotId: filters?.lotId,
        from: filters?.from,
        to: filters?.to,
      })}`
    ),
  utilisation: (lotId?: number) =>
    apiRequest<UtilisationResponse>(
      `/api/admin/analytics/utilisation${buildQuery({ lotId })}`
    ),
  dwell: (filters?: { lotId?: number; from?: string; to?: string }) =>
    apiRequest<DwellResponse>(
      `/api/admin/analytics/dwell${buildQuery({
        lotId: filters?.lotId,
        from: filters?.from,
        to: filters?.to,
      })}`
    ),
  revenue: (filters?: { lotId?: number; days?: number }) =>
    apiRequest<RevenueResponse>(
      `/api/admin/analytics/revenue${buildQuery({
        lotId: filters?.lotId,
        days: filters?.days,
      })}`
    ),
  repeat: (lotId?: number) =>
    apiRequest<RepeatVisitorResponse>(
      `/api/admin/analytics/repeat${buildQuery({ lotId })}`
    ),
  forecast: (filters?: { lotId?: number; horizonHours?: number }) =>
    apiRequest<ForecastResponse>(
      `/api/admin/analytics/forecast${buildQuery({
        lotId: filters?.lotId,
        horizonHours: filters?.horizonHours,
      })}`
    ),
};

export const reportsApi = {
  sessionsCsvUrl: (filters?: { lotId?: number; from?: string; to?: string }) =>
    `/api/admin/reports/sessions.csv${buildQuery({
      lotId: filters?.lotId,
      from: filters?.from,
      to: filters?.to,
    })}`,
  fetchSessionsCsv: async (filters?: {
    lotId?: number;
    from?: string;
    to?: string;
  }): Promise<string> => {
    const url = reportsApi.sessionsCsvUrl(filters);
    const res = await fetch(url, {
      method: 'GET',
      credentials: 'include',
      headers: { Accept: 'text/csv, application/problem+json' },
    });
    if (!res.ok) {
      const problem = await parseProblem(res);
      throw new ApiError(problem);
    }
    return res.text();
  },
};

export const demoApi = {
  reset: () =>
    apiRequest<DemoResetResponse>('/api/demo/reset', {
      method: 'POST',
    }),
};

export const adminCrudApi = {
  listLots: () => apiRequest<AdminLotDto[]>('/api/admin/lots'),
  createLot: (payload: {
    name: string;
    address: string;
    latitude: number;
    longitude: number;
    plateFormat: PlateFormat;
    active: boolean;
  }) =>
    apiRequest<AdminLotDto>('/api/admin/lots', {
      method: 'POST',
      body: payload,
    }),
  updateLot: (
    id: number,
    payload: {
      name: string;
      address: string;
      latitude: number;
      longitude: number;
      plateFormat: PlateFormat;
      active: boolean;
    }
  ) =>
    apiRequest<AdminLotDto>(`/api/admin/lots/${id}`, {
      method: 'PUT',
      body: payload,
    }),

  listSections: (lotId?: number) =>
    apiRequest<AdminSectionDto[]>(
      `/api/admin/sections${buildQuery({ lotId })}`
    ),
  createSection: (payload: { lotId: number; code: string }) =>
    apiRequest<AdminSectionDto>('/api/admin/sections', {
      method: 'POST',
      body: payload,
    }),
  deleteSection: (id: number) =>
    apiRequest<void>(`/api/admin/sections/${id}`, {
      method: 'DELETE',
    }),

  listSlots: (lotId?: number) =>
    apiRequest<AdminSlotDto[]>(`/api/admin/slots${buildQuery({ lotId })}`),
  createSlot: (payload: {
    sectionId: number;
    number: number;
    distanceRank: number;
    status?: SlotStatus;
  }) =>
    apiRequest<AdminSlotDto>('/api/admin/slots', {
      method: 'POST',
      body: payload,
    }),
  patchSlot: (
    id: number,
    payload: { status?: SlotStatus; distanceRank?: number }
  ) =>
    apiRequest<AdminSlotDto>(`/api/admin/slots/${id}`, {
      method: 'PATCH',
      body: payload,
    }),

  listTariffs: (lotId?: number) =>
    apiRequest<AdminTariffDto[]>(
      `/api/admin/tariffs${buildQuery({ lotId })}`
    ),
  createTariff: (payload: {
    lotId: number;
    type: TariffType;
    ratePaisa: number;
    peakRatePaisa: number | null;
    peakStart: string | null;
    peakEnd: string | null;
    graceMinutes: number;
  }) =>
    apiRequest<AdminTariffDto>('/api/admin/tariffs', {
      method: 'POST',
      body: payload,
    }),
  updateTariff: (
    id: number,
    payload: {
      lotId: number;
      type: TariffType;
      ratePaisa: number;
      peakRatePaisa: number | null;
      peakStart: string | null;
      peakEnd: string | null;
      graceMinutes: number;
    }
  ) =>
    apiRequest<AdminTariffDto>(`/api/admin/tariffs/${id}`, {
      method: 'PUT',
      body: payload,
    }),

  listUsers: () => apiRequest<AdminUserDto[]>('/api/admin/users'),
  createUser: (payload: {
    fullName: string;
    email: string;
    password: string;
    role: Role;
    enabled: boolean;
  }) =>
    apiRequest<AdminUserDto>('/api/admin/users', {
      method: 'POST',
      body: payload,
    }),
  patchUser: (
    id: number,
    payload: {
      fullName?: string;
      role?: Role;
      enabled?: boolean;
      password?: string;
    }
  ) =>
    apiRequest<AdminUserDto>(`/api/admin/users/${id}`, {
      method: 'PATCH',
      body: payload,
    }),

  listFlaggedPlates: () =>
    apiRequest<AdminFlaggedPlateDto[]>('/api/admin/flagged-plates'),
  createFlaggedPlate: (payload: {
    plate: string;
    reason: string;
    active: boolean;
  }) =>
    apiRequest<AdminFlaggedPlateDto>('/api/admin/flagged-plates', {
      method: 'POST',
      body: payload,
    }),
  patchFlaggedPlate: (
    id: number,
    payload: { reason?: string; active?: boolean }
  ) =>
    apiRequest<AdminFlaggedPlateDto>(`/api/admin/flagged-plates/${id}`, {
      method: 'PATCH',
      body: payload,
    }),
  deleteFlaggedPlate: (id: number) =>
    apiRequest<void>(`/api/admin/flagged-plates/${id}`, {
      method: 'DELETE',
    }),
};

export const visionApi = {
  listJobs: () => apiRequest<VisionJobDto[]>('/api/vision/jobs'),
  getJob: (jobId: number) => apiRequest<VisionJobDto>(`/api/vision/jobs/${jobId}`),
  createJob: (payload: { lotId: number; jobKey?: string }) =>
    apiRequest<VisionJobDto>('/api/vision/jobs', {
      method: 'POST',
      body: payload,
    }),
  uploadClip: (
    jobId: number,
    payload: { clipKey: string; kind: ClipKind; scenarioStart: string; file: File }
  ) => {
    const form = new FormData();
    form.append('clipKey', payload.clipKey);
    form.append('kind', payload.kind);
    form.append('scenarioStart', payload.scenarioStart);
    form.append('file', payload.file);
    return apiRequest<VisionClipDto>(`/api/vision/jobs/${jobId}/clips`, {
      method: 'POST',
      body: form,
    });
  },
  saveClipSlots: (jobId: number, clipKey: string, slots: ClipSlotDto[]) =>
    apiRequest<ClipSlotDto[]>(
      `/api/vision/jobs/${jobId}/clips/${encodeURIComponent(clipKey)}/slots`,
      {
        method: 'PUT',
        body: { slots },
      }
    ),
  packageUrl: (jobId: number) => `/api/vision/jobs/${jobId}/package`,
  downloadPackage: async (jobId: number, jobKey: string): Promise<void> => {
    const res = await fetch(`/api/vision/jobs/${jobId}/package`, {
      method: 'GET',
      credentials: 'include',
    });
    if (!res.ok) {
      const problem = await parseProblem(res);
      throw new ApiError(problem);
    }
    const blob = await res.blob();
    const url = URL.createObjectURL(blob);
    const link = document.createElement('a');
    link.href = url;
    link.download = `job_${jobKey}.zip`;
    document.body.appendChild(link);
    link.click();
    link.remove();
    URL.revokeObjectURL(url);
  },
  uploadResults: (jobId: number, file: File) => {
    const form = new FormData();
    form.append('file', file);
    return apiRequest<VisionImportReportDto>(`/api/vision/jobs/${jobId}/results`, {
      method: 'POST',
      body: form,
    });
  },
};

export const replayApi = {
  start: (payload: { jobId: number; speed: number }) =>
    apiRequest<ReplayRunDto>('/api/replay-runs', {
      method: 'POST',
      body: payload,
    }),
  get: (runId: number) => apiRequest<ReplayRunDto>(`/api/replay-runs/${runId}`),
  pause: (runId: number) =>
    apiRequest<ReplayRunDto>(`/api/replay-runs/${runId}/pause`, {
      method: 'POST',
    }),
  resume: (runId: number) =>
    apiRequest<ReplayRunDto>(`/api/replay-runs/${runId}/resume`, {
      method: 'POST',
    }),
  restart: (runId: number) =>
    apiRequest<ReplayRunDto>(`/api/replay-runs/${runId}/restart`, {
      method: 'POST',
    }),
  stop: (runId: number) =>
    apiRequest<ReplayRunDto>(`/api/replay-runs/${runId}/stop`, {
      method: 'POST',
    }),
};
