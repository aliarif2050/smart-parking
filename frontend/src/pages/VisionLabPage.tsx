import {
  useCallback,
  useEffect,
  useMemo,
  useRef,
  useState,
  type FormEvent,
  type MouseEvent,
} from 'react';
import { Link, useNavigate, useSearchParams } from 'react-router-dom';
import {
  AlertCircle,
  CheckCircle2,
  Download,
  Film,
  Play,
  Plus,
  RefreshCw,
  ShieldAlert,
  Trash2,
  Upload,
  Video,
} from 'lucide-react';
import { ApiError, lotsApi, replayApi, visionApi } from '../api/client';
import { useApp } from '../context/AppContext';
import type {
  ClipKind,
  ClipSlotDto,
  GuardSlot,
  VisionImportReportDto,
  VisionJobDto,
} from '../types/api';
import {
  formatKarachiDateTime,
  karachiInputToUtcIso,
  toKarachiDateTimeInput,
} from '../utils/format';

type WizardStep = 1 | 2 | 3 | 4;

function polygonArea(points: Array<[number, number]>): number {
  let sum = 0;
  for (let i = 0; i < points.length; i++) {
    const [x1, y1] = points[i];
    const [x2, y2] = points[(i + 1) % points.length];
    sum += x1 * y2 - x2 * y1;
  }
  return Math.abs(sum) / 2;
}

function isConvexPositivePolygon(points: Array<[number, number]>): boolean {
  if (points.length < 3) return false;
  if (polygonArea(points) <= 1e-6) return false;
  let sign = 0;
  for (let i = 0; i < points.length; i++) {
    const [x1, y1] = points[i];
    const [x2, y2] = points[(i + 1) % points.length];
    const [x3, y3] = points[(i + 2) % points.length];
    const cross = (x2 - x1) * (y3 - y2) - (y2 - y1) * (x3 - x2);
    if (Math.abs(cross) < 1e-9) return false;
    const curSign = cross > 0 ? 1 : -1;
    if (sign === 0) {
      sign = curSign;
    } else if (sign !== curSign) {
      return false;
    }
  }
  return true;
}

function roundCoord(v: number): number {
  return Math.round(Math.min(1, Math.max(0, v)) * 10000) / 10000;
}

export function VisionLabPage() {
  const { user, lots, selectedLotId } = useApp();
  const navigate = useNavigate();
  const [searchParams, setSearchParams] = useSearchParams();

  const [step, setStep] = useState<WizardStep>(1);
  const [jobs, setJobs] = useState<VisionJobDto[]>([]);
  const [activeJob, setActiveJob] = useState<VisionJobDto | null>(null);
  const [lotSlots, setLotSlots] = useState<GuardSlot[]>([]);

  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);

  // Step 1: Create job & upload clip
  const [newJobLotId, setNewJobLotId] = useState<number>(selectedLotId);
  const [newJobKey, setNewJobKey] = useState('');
  const [clipKey, setClipKey] = useState('entry_01');
  const [clipKind, setClipKind] = useState<ClipKind>('ENTRY');
  const [scenarioStart, setScenarioStart] = useState(() =>
    toKarachiDateTimeInput(new Date('2026-11-15T11:30:00Z'))
  );
  const [clipFile, setClipFile] = useState<File | null>(null);
  const [busyStep1, setBusyStep1] = useState(false);

  // Step 2: Polygon annotation
  const [selectedLotClipKey, setSelectedLotClipKey] = useState<string>('');
  const [selectedSlotLabel, setSelectedSlotLabel] = useState<string>('');
  const [draftPoints, setDraftPoints] = useState<Array<[number, number]>>([]);
  const [busyStep2, setBusyStep2] = useState(false);
  const frameVideoRef = useRef<HTMLVideoElement | null>(null);
  const frameCanvasRef = useRef<HTMLCanvasElement | null>(null);

  // Step 3 & 4
  const [busyPackage, setBusyPackage] = useState(false);
  const [resultsFile, setResultsFile] = useState<File | null>(null);
  const [importing, setImporting] = useState(false);
  const [importReport, setImportReport] = useState<VisionImportReportDto | null>(null);
  const [replaySpeed, setReplaySpeed] = useState<number>(1);
  const [startingReplay, setStartingReplay] = useState(false);

  const selectJob = useCallback(
    (job: VisionJobDto | null) => {
      setActiveJob(job);
      if (job) {
        setSearchParams({ jobId: String(job.id) }, { replace: true });
      }
    },
    [setSearchParams]
  );

  const loadJobs = useCallback(async () => {
    if (!user || user.role !== 'ADMIN') return;
    setLoading(true);
    setError(null);
    try {
      const allJobs = await visionApi.listJobs();
      setJobs(allJobs);
      const requestedId = Number(searchParams.get('jobId'));
      if (Number.isFinite(requestedId) && requestedId > 0) {
        const matched = allJobs.find((j) => j.id === requestedId);
        if (matched) {
          setActiveJob(matched);
        } else {
          const fetched = await visionApi.getJob(requestedId);
          setActiveJob(fetched);
        }
      } else if (allJobs.length > 0) {
        setActiveJob((prev) => {
          if (prev && allJobs.some((j) => j.id === prev.id)) {
            return allJobs.find((j) => j.id === prev.id) ?? allJobs[0];
          }
          return allJobs[0];
        });
      }
    } catch (err) {
      setError(err instanceof ApiError ? err.detail : 'Unable to load Vision Lab jobs');
    } finally {
      setLoading(false);
    }
  }, [searchParams, user]);

  useEffect(() => {
    void loadJobs();
  }, [loadJobs]);

  useEffect(() => {
    if (!activeJob || !user || user.role !== 'ADMIN') return;
    lotsApi
      .slots(activeJob.lotId)
      .then((res) => {
        const flat = res.sections.flatMap((s) => s.slots);
        setLotSlots(flat);
        if (flat.length > 0 && !flat.some((s) => s.label === selectedSlotLabel)) {
          setSelectedSlotLabel(flat[0].label);
        }
      })
      .catch(() => {
        setLotSlots([]);
      });
  }, [activeJob, selectedSlotLabel, user]);

  const lotClips = useMemo(
    () => (activeJob ? activeJob.clips.filter((c) => c.kind === 'LOT') : []),
    [activeJob]
  );

  useEffect(() => {
    if (lotClips.length > 0 && !lotClips.some((c) => c.clipKey === selectedLotClipKey)) {
      setSelectedLotClipKey(lotClips[0].clipKey);
    }
  }, [lotClips, selectedLotClipKey]);

  const activeLotClip = useMemo(
    () => lotClips.find((c) => c.clipKey === selectedLotClipKey) ?? null,
    [lotClips, selectedLotClipKey]
  );

  const drawFrameToCanvas = () => {
    const video = frameVideoRef.current;
    const canvas = frameCanvasRef.current;
    if (!video || !canvas) return;
    try {
      const w = video.videoWidth || 1280;
      const h = video.videoHeight || 720;
      canvas.width = w;
      canvas.height = h;
      const ctx = canvas.getContext('2d');
      if (ctx) {
        ctx.drawImage(video, 0, 0, w, h);
      }
    } catch {
      // Ignore canvas draw failure in headless jsdom
    }
  };

  if (!user || user.role !== 'ADMIN') {
    return (
      <div className="card stack-2" style={{ maxWidth: '560px', margin: '24px auto' }}>
        <div className="row-wrap">
          <ShieldAlert size={24} color="#991b1b" aria-hidden="true" />
          <h1 className="card-title">Admin Role Required</h1>
        </div>
        <p style={{ margin: 0 }}>
          Vision Lab job creation, polygon annotation, Colab packaging, and archive
          imports require an <strong>ADMIN</strong> account.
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

  const refreshActiveJob = async (jobId: number) => {
    const updated = await visionApi.getJob(jobId);
    setActiveJob(updated);
    setJobs((prev) =>
      prev.some((j) => j.id === updated.id)
        ? prev.map((j) => (j.id === updated.id ? updated : j))
        : [updated, ...prev]
    );
    return updated;
  };

  const handleCreateJob = async (e: FormEvent) => {
    e.preventDefault();
    setBusyStep1(true);
    setError(null);
    setNotice(null);
    setImportReport(null);
    try {
      const created = await visionApi.createJob({
        lotId: newJobLotId,
        jobKey: newJobKey.trim() || undefined,
      });
      setNewJobKey('');
      selectJob(created);
      setJobs((prev) => [created, ...prev]);
      setNotice(`Created Vision Job #${created.id} (${created.jobKey}).`);
    } catch (err) {
      setError(err instanceof ApiError ? err.detail : 'Unable to create vision job');
    } finally {
      setBusyStep1(false);
    }
  };

  const handleUploadClip = async (e: FormEvent) => {
    e.preventDefault();
    if (!activeJob || !clipFile) {
      setError('Select a job and a video clip file first.');
      return;
    }
    const utcStart = karachiInputToUtcIso(scenarioStart);
    if (!utcStart) {
      setError('Enter a valid scenario start timestamp.');
      return;
    }
    setBusyStep1(true);
    setError(null);
    setNotice(null);
    try {
      await visionApi.uploadClip(activeJob.id, {
        clipKey: clipKey.trim(),
        kind: clipKind,
        scenarioStart: utcStart,
        file: clipFile,
      });
      setClipFile(null);
      await refreshActiveJob(activeJob.id);
      setNotice(`Uploaded clip "${clipKey.trim()}" (${clipKind}).`);
    } catch (err) {
      setError(err instanceof ApiError ? err.detail : 'Unable to upload clip');
    } finally {
      setBusyStep1(false);
    }
  };

  const handleStageClick = (e: MouseEvent<SVGSVGElement>) => {
    if (draftPoints.length >= 4) return;
    const rect = e.currentTarget.getBoundingClientRect();
    const width = rect.width || 1000;
    const height = rect.height || 562;
    const x = roundCoord((e.clientX - rect.left) / width);
    const y = roundCoord((e.clientY - rect.top) / height);
    setDraftPoints((prev) => [...prev, [x, y]]);
  };

  const handleSavePolygon = async () => {
    if (!activeJob || !activeLotClip || !selectedSlotLabel) return;
    if (!isConvexPositivePolygon(draftPoints)) {
      setError(
        'Polygon must have 3–4 corners forming a convex shape with positive area.'
      );
      return;
    }
    setBusyStep2(true);
    setError(null);
    setNotice(null);

    const remaining: ClipSlotDto[] = activeLotClip.slots.filter(
      (s) => s.slot !== selectedSlotLabel
    );
    const updatedSlots: ClipSlotDto[] = [
      ...remaining,
      { slot: selectedSlotLabel, polygon: draftPoints },
    ];

    try {
      await visionApi.saveClipSlots(activeJob.id, activeLotClip.clipKey, updatedSlots);
      setDraftPoints([]);
      await refreshActiveJob(activeJob.id);
      setNotice(
        `Saved slot polygon for ${selectedSlotLabel} on ${activeLotClip.clipKey}.`
      );
    } catch (err) {
      setError(err instanceof ApiError ? err.detail : 'Unable to save slot polygons');
    } finally {
      setBusyStep2(false);
    }
  };

  const handleRemoveSlotPolygon = async (slotCode: string) => {
    if (!activeJob || !activeLotClip) return;
    setBusyStep2(true);
    setError(null);
    const remaining = activeLotClip.slots.filter((s) => s.slot !== slotCode);
    try {
      await visionApi.saveClipSlots(activeJob.id, activeLotClip.clipKey, remaining);
      await refreshActiveJob(activeJob.id);
      setNotice(`Removed polygon for ${slotCode}.`);
    } catch (err) {
      setError(err instanceof ApiError ? err.detail : 'Unable to remove slot polygon');
    } finally {
      setBusyStep2(false);
    }
  };

  const handleDownloadPackage = async () => {
    if (!activeJob) return;
    setBusyPackage(true);
    setError(null);
    setNotice(null);
    try {
      await visionApi.downloadPackage(activeJob.id, activeJob.jobKey);
      await refreshActiveJob(activeJob.id);
      setNotice(`Downloaded job_${activeJob.jobKey}.zip for Google Colab.`);
    } catch (err) {
      setError(err instanceof ApiError ? err.detail : 'Unable to download job package');
    } finally {
      setBusyPackage(false);
    }
  };

  const handleUploadResults = async (e: FormEvent) => {
    e.preventDefault();
    if (!activeJob || !resultsFile) {
      setError('Choose a results_<jobKey>.zip file first.');
      return;
    }
    setImporting(true);
    setError(null);
    setNotice(null);
    try {
      const report = await visionApi.uploadResults(activeJob.id, resultsFile);
      setImportReport(report);
      await refreshActiveJob(activeJob.id);
      setNotice(
        report.idempotent
          ? `Job ${report.jobKey} was already READY (idempotent re-import).`
          : `Imported results for ${report.jobKey} — job is READY.`
      );
    } catch (err) {
      await refreshActiveJob(activeJob.id).catch(() => {});
      setError(err instanceof ApiError ? err.detail : 'Failed to import results zip');
    } finally {
      setImporting(false);
    }
  };

  const handleStartReplayInMonitor = async () => {
    if (!activeJob) return;
    setStartingReplay(true);
    setError(null);
    try {
      const run = await replayApi.start({ jobId: activeJob.id, speed: replaySpeed });
      navigate(`/monitor/${activeJob.lotId}?runId=${run.id}&jobId=${activeJob.id}`);
    } catch (err) {
      setError(err instanceof ApiError ? err.detail : 'Unable to start replay run');
    } finally {
      setStartingReplay(false);
    }
  };

  const draftValid = isConvexPositivePolygon(draftPoints);

  return (
    <div className="stack-3">
      <div className="page-header">
        <div>
          <div className="row-wrap">
            <Video size={24} color="#1d4ed8" aria-hidden="true" />
            <h1 className="page-title">Vision Lab</h1>
            {activeJob && (
              <span
                className={`pill ${
                  activeJob.status === 'READY'
                    ? 'pill-ws-connected'
                    : activeJob.status === 'FAILED'
                      ? 'severity-HIGH'
                      : 'pill-mode-replay'
                }`}
              >
                Job {activeJob.jobKey} • {activeJob.status}
              </span>
            )}
          </div>
          <p className="page-subtitle">
            4-step offline Colab workflow: upload footage, mark slot polygons, process
            in GPU notebook, import results &amp; replay.
          </p>
        </div>

        <button
          type="button"
          className="btn btn-secondary"
          onClick={() => void loadJobs()}
          disabled={loading}
        >
          <RefreshCw size={16} aria-hidden="true" />
          <span>Refresh Jobs</span>
        </button>
      </div>

      {/* Job Selector & Step Switcher */}
      <section className="card stack-2" aria-label="Active Vision Job and Wizard Steps">
        <div className="row-wrap" style={{ justifyContent: 'space-between' }}>
          <div className="row-wrap">
            <label htmlFor="vision-job-select" style={{ fontWeight: 600 }}>
              Active Job
            </label>
            <select
              id="vision-job-select"
              className="select input-inline"
              value={activeJob?.id ?? ''}
              onChange={(e) => {
                const chosen = jobs.find((j) => j.id === Number(e.target.value)) ?? null;
                selectJob(chosen);
                setImportReport(null);
                setDraftPoints([]);
              }}
            >
              {jobs.length === 0 ? (
                <option value="">No jobs yet — create one below</option>
              ) : (
                jobs.map((j) => (
                  <option key={j.id} value={j.id}>
                    #{j.id} ({j.jobKey}) — Lot #{j.lotId} — {j.status} ({j.clips.length}{' '}
                    clips)
                  </option>
                ))
              )}
            </select>
          </div>

          <div className="row-wrap" role="tablist" aria-label="Vision Lab wizard steps">
            {(
              [
                [1, '1. Footage'],
                [2, '2. Slots'],
                [3, '3. Process in Colab'],
                [4, '4. Import & Play'],
              ] as Array<[WizardStep, string]>
            ).map(([num, label]) => (
              <button
                key={num}
                type="button"
                role="tab"
                aria-selected={step === num}
                className={`btn btn-sm ${step === num ? 'btn-primary' : 'btn-secondary'}`}
                onClick={() => setStep(num)}
              >
                {label}
              </button>
            ))}
          </div>
        </div>

        {activeJob?.status === 'FAILED' && activeJob.failureReason && (
          <div className="banner-error" role="alert">
            <AlertCircle size={18} aria-hidden="true" />
            <span>
              <strong>Import Failed:</strong> {activeJob.failureReason}
            </span>
          </div>
        )}
      </section>

      {notice && (
        <div className="banner-success" role="status">
          <CheckCircle2 size={18} aria-hidden="true" />
          <span>{notice}</span>
        </div>
      )}

      {error && (
        <div className="banner-error" role="alert">
          <AlertCircle size={18} aria-hidden="true" />
          <span>{error}</span>
        </div>
      )}

      {/* STEP 1: FOOTAGE */}
      {step === 1 && (
        <div className="stack-3">
          <div className="grid-2">
            <section className="card stack-2" aria-label="Create Vision Job">
              <h2 className="card-title">Create New Vision Job</h2>
              <form onSubmit={(e) => void handleCreateJob(e)} className="form-grid">
                <div className="field">
                  <label htmlFor="vjob-lot">Parking Lot</label>
                  <select
                    id="vjob-lot"
                    className="select"
                    value={newJobLotId}
                    onChange={(e) => setNewJobLotId(Number(e.target.value))}
                  >
                    {lots.length > 0 ? (
                      lots.map((l) => (
                        <option key={l.id} value={l.id}>
                          {l.name} (Lot #{l.id})
                        </option>
                      ))
                    ) : (
                      <option value={1}>Lot #1</option>
                    )}
                  </select>
                </div>
                <div className="field">
                  <label htmlFor="vjob-key">Job Key (optional, e.g. 7f3c2a)</label>
                  <input
                    id="vjob-key"
                    className="input"
                    value={newJobKey}
                    onChange={(e) => setNewJobKey(e.target.value)}
                    placeholder="Auto-generated if left blank"
                  />
                </div>
                <button type="submit" className="btn btn-primary" disabled={busyStep1}>
                  <Plus size={16} aria-hidden="true" />
                  <span>Create Job</span>
                </button>
              </form>
            </section>

            <section className="card stack-2" aria-label="Upload Clip to Active Job">
              <h2 className="card-title">
                Add Footage Clip {activeJob ? `to ${activeJob.jobKey}` : ''}
              </h2>
              {!activeJob ? (
                <p className="field-hint" style={{ margin: 0 }}>
                  Create or select a Vision Job first.
                </p>
              ) : (
                <form onSubmit={(e) => void handleUploadClip(e)} className="form-grid">
                  <div className="grid-2">
                    <div className="field">
                      <label htmlFor="clip-key">Clip ID ([a-z0-9_])</label>
                      <input
                        id="clip-key"
                        className="input"
                        value={clipKey}
                        onChange={(e) => setClipKey(e.target.value)}
                        placeholder="entry_01"
                      />
                    </div>
                    <div className="field">
                      <label htmlFor="clip-kind">Clip Type</label>
                      <select
                        id="clip-kind"
                        className="select"
                        value={clipKind}
                        onChange={(e) => setClipKind(e.target.value as ClipKind)}
                      >
                        <option value="ENTRY">ENTRY</option>
                        <option value="LOT">LOT</option>
                        <option value="EXIT">EXIT</option>
                      </select>
                    </div>
                  </div>

                  <div className="field">
                    <label htmlFor="clip-start">Scenario Start Time (PKT)</label>
                    <input
                      id="clip-start"
                      type="datetime-local"
                      className="input"
                      value={scenarioStart}
                      onChange={(e) => setScenarioStart(e.target.value)}
                    />
                    <div className="row-wrap">
                      <button
                        type="button"
                        className="btn btn-secondary btn-sm"
                        onClick={() => {
                          setClipKey('entry_01');
                          setClipKind('ENTRY');
                          setScenarioStart('2026-11-15T16:30');
                        }}
                      >
                        16:30 Entry
                      </button>
                      <button
                        type="button"
                        className="btn btn-secondary btn-sm"
                        onClick={() => {
                          setClipKey('lot_01');
                          setClipKind('LOT');
                          setScenarioStart('2026-11-15T16:31');
                        }}
                      >
                        16:31 Lot
                      </button>
                      <button
                        type="button"
                        className="btn btn-secondary btn-sm"
                        onClick={() => {
                          setClipKey('exit_01');
                          setClipKind('EXIT');
                          setScenarioStart('2026-11-15T18:30');
                        }}
                      >
                        18:30 Exit (Peak Rs 130)
                      </button>
                    </div>
                  </div>

                  <div className="field">
                    <label htmlFor="clip-file">Video File (H.264 MP4 recommended)</label>
                    <input
                      id="clip-file"
                      type="file"
                      accept="video/*"
                      onChange={(e) => setClipFile(e.target.files?.[0] ?? null)}
                    />
                  </div>

                  <button type="submit" className="btn btn-primary" disabled={busyStep1}>
                    <Upload size={16} aria-hidden="true" />
                    <span>{busyStep1 ? 'Uploading...' : 'Upload Clip'}</span>
                  </button>
                </form>
              )}
            </section>
          </div>

          {activeJob && (
            <section className="card stack-2" aria-label="Uploaded job clips">
              <div className="card-header" style={{ marginBottom: 0 }}>
                <div className="row-wrap">
                  <Film size={20} color="#1d4ed8" aria-hidden="true" />
                  <h2 className="card-title">Clips in {activeJob.jobKey} ({activeJob.clips.length})</h2>
                </div>
                <button
                  type="button"
                  className="btn btn-primary btn-sm"
                  onClick={() => setStep(2)}
                >
                  Next: Annotate Slots
                </button>
              </div>

              {activeJob.clips.length === 0 ? (
                <p className="field-hint" style={{ margin: 0 }}>
                  No clips uploaded yet.
                </p>
              ) : (
                <div className="grid-3">
                  {activeJob.clips.map((clip) => (
                    <article key={clip.id} className="card stack-2">
                      <div className="row-wrap" style={{ justifyContent: 'space-between' }}>
                        <strong>{clip.clipKey}</strong>
                        <span className="pill pill-ws-disconnected">{clip.kind}</span>
                      </div>
                      <div className="field-hint">
                        Start: {formatKarachiDateTime(clip.scenarioStart)}
                      </div>
                      <video
                        src={clip.previewUrl}
                        controls
                        muted
                        playsInline
                        style={{
                          width: '100%',
                          maxHeight: '180px',
                          borderRadius: '6px',
                          background: '#0f172a',
                        }}
                      />
                    </article>
                  ))}
                </div>
              )}
            </section>
          )}
        </div>
      )}

      {/* STEP 2: SLOTS POLYGON ANNOTATION */}
      {step === 2 && (
        <section className="card stack-2" aria-label="Slot Polygon Annotation">
          <div className="card-header" style={{ marginBottom: 0 }}>
            <div>
              <h2 className="card-title">Step 2: Annotate Parking Slot Polygons</h2>
              <p className="field-hint" style={{ margin: 0 }}>
                Click 4 corners clockwise on the first frame for each slot. Coordinates
                are stored as normalized [0..1] fractions of frame width &amp; height.
              </p>
            </div>
            <button
              type="button"
              className="btn btn-primary btn-sm"
              onClick={() => setStep(3)}
            >
              Next: Colab Package
            </button>
          </div>

          {!activeJob || lotClips.length === 0 ? (
            <p className="field-hint" style={{ margin: 0 }}>
              Upload at least one <code>LOT</code> clip in Step 1 to annotate slot
              polygons.
            </p>
          ) : (
            <div className="grid-2">
              <div className="stack-2">
                <div className="row-wrap">
                  <div className="field" style={{ flex: 1 }}>
                    <label htmlFor="poly-clip">LOT Clip</label>
                    <select
                      id="poly-clip"
                      className="select"
                      value={selectedLotClipKey}
                      onChange={(e) => {
                        setSelectedLotClipKey(e.target.value);
                        setDraftPoints([]);
                      }}
                    >
                      {lotClips.map((c) => (
                        <option key={c.clipKey} value={c.clipKey}>
                          {c.clipKey} ({c.slots.length} slots annotated)
                        </option>
                      ))}
                    </select>
                  </div>

                  <div className="field" style={{ flex: 1 }}>
                    <label htmlFor="poly-slot">Target Slot</label>
                    <select
                      id="poly-slot"
                      className="select"
                      value={selectedSlotLabel}
                      onChange={(e) => setSelectedSlotLabel(e.target.value)}
                    >
                      {lotSlots.map((s) => (
                        <option key={s.id} value={s.label}>
                          {s.label} ({s.status})
                        </option>
                      ))}
                    </select>
                  </div>
                </div>

                {activeLotClip && (
                  <>
                    <video
                      ref={frameVideoRef}
                      src={activeLotClip.previewUrl}
                      muted
                      playsInline
                      preload="metadata"
                      onLoadedData={drawFrameToCanvas}
                      style={{ display: 'none' }}
                    />
                    <div className="video-stage">
                      <canvas ref={frameCanvasRef} aria-label="LOT clip first frame" />
                      <svg
                        className="video-overlay-svg"
                        viewBox="0 0 1000 562"
                        preserveAspectRatio="none"
                        data-testid="slot-polygon-stage"
                        style={{ cursor: 'crosshair' }}
                        onClick={handleStageClick}
                      >
                        {activeLotClip.slots.map((s) => (
                          <g key={s.slot}>
                            <polygon
                              points={s.polygon
                                .map(([x, y]) => `${x * 1000},${y * 562}`)
                                .join(' ')}
                              fill="rgba(29, 78, 216, 0.25)"
                              stroke="#60a5fa"
                              strokeWidth="3"
                            />
                            <text
                              x={s.polygon[0][0] * 1000 + 8}
                              y={s.polygon[0][1] * 562 + 24}
                              fill="#ffffff"
                              fontSize="18"
                              fontWeight="700"
                            >
                              {s.slot}
                            </text>
                          </g>
                        ))}

                        {draftPoints.length >= 2 && (
                          <polygon
                            points={draftPoints
                              .map(([x, y]) => `${x * 1000},${y * 562}`)
                              .join(' ')}
                            fill="rgba(16, 185, 129, 0.25)"
                            stroke="#34d399"
                            strokeWidth="3"
                            strokeDasharray="6 4"
                          />
                        )}

                        {draftPoints.map(([x, y], idx) => (
                          <circle
                            key={`${x}-${y}-${idx}`}
                            cx={x * 1000}
                            cy={y * 562}
                            r="7"
                            fill="#f59e0b"
                            stroke="#ffffff"
                            strokeWidth="2"
                          />
                        ))}
                      </svg>
                    </div>
                  </>
                )}
              </div>

              <div className="stack-2">
                <h3 className="card-title" style={{ fontSize: '18px' }}>
                  Current Draft Corners ({draftPoints.length}/4)
                </h3>
                <div className="field-hint">
                  {draftPoints.length === 0
                    ? 'Click 4 corners on the frame stage to trace a slot box.'
                    : draftPoints
                        .map(([x, y], i) => `P${i + 1}(${x.toFixed(3)}, ${y.toFixed(3)})`)
                        .join(' → ')}
                </div>

                <div className="row-wrap">
                  <button
                    type="button"
                    className="btn btn-secondary btn-sm"
                    disabled={draftPoints.length === 0}
                    onClick={() => setDraftPoints((prev) => prev.slice(0, -1))}
                  >
                    Undo Corner
                  </button>
                  <button
                    type="button"
                    className="btn btn-secondary btn-sm"
                    disabled={draftPoints.length === 0}
                    onClick={() => setDraftPoints([])}
                  >
                    Clear Points
                  </button>
                  <button
                    type="button"
                    className="btn btn-primary btn-sm"
                    disabled={busyStep2 || !draftValid || !selectedSlotLabel}
                    onClick={() => void handleSavePolygon()}
                  >
                    {busyStep2 ? 'Saving...' : `Save ${selectedSlotLabel} Polygon`}
                  </button>
                </div>

                {draftPoints.length >= 3 && !draftValid && (
                  <div className="banner-error" role="alert">
                    <AlertCircle size={16} aria-hidden="true" />
                    <span>
                      Corners must form a convex polygon with positive area (click
                      clockwise or counter-clockwise around the slot).
                    </span>
                  </div>
                )}

                <hr style={{ border: 0, borderTop: '1px solid var(--border-subtle)' }} />

                <h3 className="card-title" style={{ fontSize: '18px' }}>
                  Saved Polygons on {activeLotClip?.clipKey} ({activeLotClip?.slots.length ?? 0})
                </h3>
                {activeLotClip && activeLotClip.slots.length === 0 ? (
                  <p className="field-hint" style={{ margin: 0 }}>
                    No polygons saved on this clip yet.
                  </p>
                ) : (
                  <div className="feed-list">
                    {activeLotClip?.slots.map((s) => (
                      <div key={s.slot} className="feed-item">
                        <div>
                          <strong>{s.slot}</strong>
                          <div className="field-hint tabular">
                            {s.polygon.map(([x, y]) => `[${x}, ${y}]`).join(' ')}
                          </div>
                        </div>
                        <button
                          type="button"
                          className="btn btn-secondary btn-sm"
                          disabled={busyStep2}
                          onClick={() => void handleRemoveSlotPolygon(s.slot)}
                          aria-label={`Remove polygon for ${s.slot}`}
                        >
                          <Trash2 size={14} aria-hidden="true" />
                        </button>
                      </div>
                    ))}
                  </div>
                )}
              </div>
            </div>
          )}
        </section>
      )}

      {/* STEP 3: PROCESS IN COLAB */}
      {step === 3 && (
        <section className="card stack-2" aria-label="Process in Google Colab">
          <div className="card-header" style={{ marginBottom: 0 }}>
            <h2 className="card-title">Step 3: Export Job &amp; Process in Google Colab</h2>
            <button
              type="button"
              className="btn btn-primary btn-sm"
              onClick={() => setStep(4)}
            >
              Next: Import Results
            </button>
          </div>

          {!activeJob ? (
            <p className="field-hint">Select or create a Vision Job in Step 1.</p>
          ) : (
            <div className="stack-2">
              <p style={{ margin: 0 }}>
                Download the self-contained job archive (<code>job.json</code> + clips,
                no scenario times or PII) and run it on a GPU in{' '}
                <code>inference/colab/vision_batch.ipynb</code>:
              </p>
              <ol style={{ margin: 0, paddingLeft: '24px' }}>
                <li>
                  Upload <code>job_{activeJob.jobKey}.zip</code> in Notebook Cell 3.
                </li>
                <li>
                  Select <strong>Runtime &rarr; Run all</strong> (RF-DETR + PaddleOCR +
                  vehicle-reid-0001).
                </li>
                <li>
                  Download <code>results_{activeJob.jobKey}.zip</code> and continue to
                  Step 4.
                </li>
              </ol>

              <div>
                <button
                  type="button"
                  className="btn btn-primary"
                  disabled={busyPackage}
                  onClick={() => void handleDownloadPackage()}
                >
                  <Download size={16} aria-hidden="true" />
                  <span>
                    {busyPackage
                      ? 'Packaging...'
                      : `Download job_${activeJob.jobKey}.zip`}
                  </span>
                </button>
              </div>
            </div>
          )}
        </section>
      )}

      {/* STEP 4: IMPORT AND PLAY */}
      {step === 4 && (
        <div className="grid-2">
          <section className="card stack-2" aria-label="Import Colab Results Archive">
            <h2 className="card-title">Step 4: Import Colab Results</h2>
            {!activeJob ? (
              <p className="field-hint">Select or create a Vision Job in Step 1.</p>
            ) : (
              <form onSubmit={(e) => void handleUploadResults(e)} className="form-grid">
                <div className="field">
                  <label htmlFor="results-zip">
                    Upload <code>results_{activeJob.jobKey}.zip</code> (max 500 MB)
                  </label>
                  <input
                    id="results-zip"
                    type="file"
                    accept=".zip,application/zip"
                    onChange={(e) => setResultsFile(e.target.files?.[0] ?? null)}
                  />
                </div>
                <button type="submit" className="btn btn-primary" disabled={importing}>
                  <Upload size={16} aria-hidden="true" />
                  <span>{importing ? 'Verifying Checksums & Importing...' : 'Import Results Zip'}</span>
                </button>
              </form>
            )}

            {importReport && (
              <div className="banner-success" role="status">
                <div className="stack-2" style={{ width: '100%' }}>
                  <strong>
                    Validation Report — {importReport.jobKey} ({importReport.status})
                    {importReport.idempotent ? ' [Idempotent Replay]' : ''}
                  </strong>
                  <div>
                    Plate Reads: <strong>{importReport.counts.plateReads}</strong> •
                    Fingerprints: <strong>{importReport.counts.fingerprints}</strong> •
                    Occupancy Rows: <strong>{importReport.counts.occupancy}</strong>
                  </div>
                  {importReport.resultsSha256 && (
                    <div className="field-hint">
                      Archive SHA-256: <code>{importReport.resultsSha256}</code>
                    </div>
                  )}
                </div>
              </div>
            )}
          </section>

          <section className="card stack-2" aria-label="Launch Replay in Live Monitor">
            <h2 className="card-title">Play Synchronized Replay</h2>
            {!activeJob || activeJob.status !== 'READY' ? (
              <p className="field-hint" style={{ margin: 0 }}>
                Import a verified <code>results_&lt;key&gt;.zip</code> so the job status
                becomes <strong>READY</strong> before launching replay.
              </p>
            ) : (
              <div className="stack-2">
                <p style={{ margin: 0 }}>
                  Job <strong>{activeJob.jobKey}</strong> is <strong>READY</strong> for
                  Lot #{activeJob.lotId}. Launch Java&apos;s <code>ReplayEngine</code> and
                  watch video + events together in Live Monitor.
                </p>

                <div className="field">
                  <label htmlFor="replay-speed">Playback Speed</label>
                  <select
                    id="replay-speed"
                    className="select"
                    value={replaySpeed}
                    onChange={(e) => setReplaySpeed(Number(e.target.value))}
                  >
                    <option value={0.5}>0.5x</option>
                    <option value={1}>1x (Real clip rate)</option>
                    <option value={2}>2x</option>
                  </select>
                </div>

                <button
                  type="button"
                  className="btn btn-primary"
                  disabled={startingReplay}
                  onClick={() => void handleStartReplayInMonitor()}
                >
                  <Play size={16} aria-hidden="true" />
                  <span>
                    {startingReplay ? 'Starting Replay...' : 'Open in Live Monitor'}
                  </span>
                </button>
              </div>
            )}
          </section>
        </div>
      )}
    </div>
  );
}
