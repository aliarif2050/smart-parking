package pk.edu.nust.mcs.parking.application.replay;

import jakarta.annotation.PreDestroy;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import pk.edu.nust.mcs.parking.application.EntryService;
import pk.edu.nust.mcs.parking.application.EntryService.EntryCameraOutcome;
import pk.edu.nust.mcs.parking.application.ExitService;
import pk.edu.nust.mcs.parking.application.SlotService;
import pk.edu.nust.mcs.parking.application.port.CapturedFrame;
import pk.edu.nust.mcs.parking.application.port.EventPublisher;
import pk.edu.nust.mcs.parking.application.port.EventPublisher.ReplayTickUpdate;
import pk.edu.nust.mcs.parking.domain.error.IllegalTransitionException;
import pk.edu.nust.mcs.parking.domain.error.PlateRecognitionException;
import pk.edu.nust.mcs.parking.domain.error.ResourceNotFoundException;
import pk.edu.nust.mcs.parking.domain.session.SessionStatus;
import pk.edu.nust.mcs.parking.domain.slot.SlotStatus;
import pk.edu.nust.mcs.parking.domain.vision.VehicleFingerprint;
import pk.edu.nust.mcs.parking.infrastructure.inference.ReplayPlateRecognizer;
import pk.edu.nust.mcs.parking.infrastructure.persistence.AlertRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.DecisionEventRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.OccupancyReadEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.OccupancyReadRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.ParkingSessionEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.ParkingSessionRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.PaymentEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.PaymentRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.PersistenceMapper;
import pk.edu.nust.mcs.parking.infrastructure.persistence.PlateReadEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.PlateReadRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.ReceiptRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.ReplayRunEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.ReplayRunEntity.State;
import pk.edu.nust.mcs.parking.infrastructure.persistence.ReplayRunRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.SlotEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.SlotRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.VehicleFingerprintEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.VehicleFingerprintRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.VisionClipEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.VisionClipEntity.ClipKind;
import pk.edu.nust.mcs.parking.infrastructure.persistence.VisionClipRepository;
import pk.edu.nust.mcs.parking.infrastructure.persistence.VisionJobEntity;
import pk.edu.nust.mcs.parking.infrastructure.persistence.VisionJobEntity.Status;
import pk.edu.nust.mcs.parking.infrastructure.persistence.VisionJobRepository;

/**
 * Orchestrates synchronized replay of an imported {@code READY} {@link VisionJobEntity}:
 * drives a dedicated {@link ScenarioClock}, invokes {@link EntryService}, {@link SlotService},
 * and {@link ExitService}, publishes 500ms STOMP replay ticks on {@code /topic/replay/{runId}},
 * and supports thread-safe {@code pause}, {@code resume}, {@code stop}, and {@code restart}.
 */
@Service
public class ReplayEngine {

    private static final Logger log = LoggerFactory.getLogger(ReplayEngine.class);
    private static final long TICK_INTERVAL_MS = 500L;
    private static final double MIN_SPEED = 0.25;
    private static final double MAX_SPEED = 10_000.0;

    private final VisionJobRepository jobs;
    private final VisionClipRepository clips;
    private final PlateReadRepository plateReads;
    private final VehicleFingerprintRepository fingerprints;
    private final OccupancyReadRepository occupancyReads;
    private final ReplayRunRepository replayRuns;
    private final ParkingSessionRepository sessions;
    private final PaymentRepository payments;
    private final ReceiptRepository receipts;
    private final AlertRepository alerts;
    private final DecisionEventRepository decisionEvents;
    private final SlotRepository slots;
    private final EntryService entryService;
    private final SlotService slotService;
    private final ExitService exitService;
    private final EventPublisher eventPublisher;
    private final TransactionTemplate transactionTemplate;
    private final Clock clock;

    private final ConcurrentMap<Long, RunCoordinator> activeCoordinators = new ConcurrentHashMap<>();

    public ReplayEngine(
            VisionJobRepository jobs,
            VisionClipRepository clips,
            PlateReadRepository plateReads,
            VehicleFingerprintRepository fingerprints,
            OccupancyReadRepository occupancyReads,
            ReplayRunRepository replayRuns,
            ParkingSessionRepository sessions,
            PaymentRepository payments,
            ReceiptRepository receipts,
            AlertRepository alerts,
            DecisionEventRepository decisionEvents,
            SlotRepository slots,
            EntryService entryService,
            SlotService slotService,
            ExitService exitService,
            EventPublisher eventPublisher,
            TransactionTemplate transactionTemplate,
            Clock clock) {
        this.jobs = jobs;
        this.clips = clips;
        this.plateReads = plateReads;
        this.fingerprints = fingerprints;
        this.occupancyReads = occupancyReads;
        this.replayRuns = replayRuns;
        this.sessions = sessions;
        this.payments = payments;
        this.receipts = receipts;
        this.alerts = alerts;
        this.decisionEvents = decisionEvents;
        this.slots = slots;
        this.entryService = entryService;
        this.slotService = slotService;
        this.exitService = exitService;
        this.eventPublisher = eventPublisher;
        this.transactionTemplate = transactionTemplate;
        this.clock = clock;
    }

    public record ReplayRunView(
            long id,
            long jobId,
            State state,
            double speed,
            Instant startedAt,
            Instant finishedAt,
            String currentClip,
            String currentClipKind,
            long positionMs,
            long durationMs,
            Instant scenarioTime) {
    }

    public ReplayRunView start(long jobId, Double requestedSpeed) {
        double speed = validateSpeed(requestedSpeed != null ? requestedSpeed : 1.0);
        VisionJobEntity job = transactionTemplate.execute(status -> {
            VisionJobEntity entity = jobs.findById(jobId)
                    .orElseThrow(() -> new ResourceNotFoundException("Vision job not found: " + jobId));
            if (entity.getStatus() != Status.READY) {
                throw new IllegalTransitionException("Vision job must be READY before starting replay");
            }
            return entity;
        });

        ReplayPlan plan = buildReplayPlan(job);
        Instant wallStart = Instant.now(clock);
        ReplayRunEntity savedRun = transactionTemplate.execute(status -> replayRuns.save(
                new ReplayRunEntity(jobId, State.RUNNING, wallStart, null)
        ));

        RunCoordinator coordinator = new RunCoordinator(savedRun.getId(), jobId, speed, plan);
        activeCoordinators.put(savedRun.getId(), coordinator);
        coordinator.startThread();
        return coordinator.snapshot(savedRun.getStartedAt(), savedRun.getFinishedAt());
    }

    public ReplayRunView getRun(long runId) {
        ReplayRunEntity entity = replayRuns.findById(runId)
                .orElseThrow(() -> new ResourceNotFoundException("Replay run not found: " + runId));
        RunCoordinator coordinator = activeCoordinators.get(runId);
        if (coordinator != null) {
            return coordinator.snapshot(entity.getStartedAt(), entity.getFinishedAt());
        }
        return new ReplayRunView(
                entity.getId(),
                entity.getJobId(),
                entity.getState(),
                1.0,
                entity.getStartedAt(),
                entity.getFinishedAt(),
                null,
                null,
                0L,
                0L,
                entity.getFinishedAt() != null ? entity.getFinishedAt() : entity.getStartedAt()
        );
    }

    public ReplayRunView pause(long runId) {
        ReplayRunEntity entity = replayRuns.findById(runId)
                .orElseThrow(() -> new ResourceNotFoundException("Replay run not found: " + runId));
        RunCoordinator coordinator = activeCoordinators.get(runId);
        if (coordinator == null) {
            throw new IllegalTransitionException("Replay run " + runId + " is not currently active");
        }
        coordinator.requestPause();
        return coordinator.snapshot(entity.getStartedAt(), null);
    }

    public ReplayRunView resume(long runId) {
        ReplayRunEntity entity = replayRuns.findById(runId)
                .orElseThrow(() -> new ResourceNotFoundException("Replay run not found: " + runId));
        RunCoordinator coordinator = activeCoordinators.get(runId);
        if (coordinator == null) {
            throw new IllegalTransitionException("Replay run " + runId + " is not currently active");
        }
        coordinator.requestResume();
        return coordinator.snapshot(entity.getStartedAt(), null);
    }

    public ReplayRunView stop(long runId) {
        ReplayRunEntity entity = replayRuns.findById(runId)
                .orElseThrow(() -> new ResourceNotFoundException("Replay run not found: " + runId));
        RunCoordinator coordinator = activeCoordinators.get(runId);
        if (coordinator == null) {
            if (entity.getState() == State.COMPLETED || entity.getState() == State.STOPPED) {
                throw new IllegalTransitionException("Replay run " + runId + " is already " + entity.getState());
            }
            Instant now = Instant.now(clock);
            updateRunState(runId, State.STOPPED, null, now);
            return getRun(runId);
        }
        coordinator.requestStop();
        coordinator.awaitWorkerExit(3_000L);
        return getRun(runId);
    }

    public ReplayRunView restart(long runId) {
        ReplayRunEntity existing = replayRuns.findById(runId)
                .orElseThrow(() -> new ResourceNotFoundException("Replay run not found: " + runId));

        double speed = 1.0;
        RunCoordinator oldCoordinator = activeCoordinators.get(runId);
        if (oldCoordinator != null) {
            speed = oldCoordinator.speed;
            oldCoordinator.requestAbort();
            oldCoordinator.awaitWorkerExit(5_000L);
        }

        VisionJobEntity job = jobs.findById(existing.getJobId())
                .orElseThrow(() -> new ResourceNotFoundException("Vision job not found: " + existing.getJobId()));
        if (job.getStatus() != Status.READY) {
            throw new IllegalTransitionException("Vision job must be READY to restart replay");
        }

        resetRunArtifacts(runId, job.getLotId());

        ReplayPlan plan = buildReplayPlan(job);
        Instant restartedAt = Instant.now(clock);
        ReplayRunEntity updated = updateRunState(runId, State.RUNNING, restartedAt, null);

        RunCoordinator next = new RunCoordinator(runId, job.getId(), speed, plan);
        activeCoordinators.put(runId, next);
        next.startThread();
        return next.snapshot(updated.getStartedAt(), updated.getFinishedAt());
    }

    @PreDestroy
    public void shutdown() {
        for (RunCoordinator coordinator : activeCoordinators.values()) {
            coordinator.requestAbort();
        }
        for (RunCoordinator coordinator : activeCoordinators.values()) {
            coordinator.awaitWorkerExit(2_000L);
        }
    }

    private void resetRunArtifacts(long runId, long lotId) {
        List<Long> affectedSlotIds = transactionTemplate.execute(status -> {
            List<ParkingSessionEntity> runSessions = sessions.findByReplayRunIdOrderByIdAsc(runId);
            List<Long> runSessionIds = runSessions.stream().map(ParkingSessionEntity::getId).toList();

            Set<Long> activeNonReplaySlotIds = new HashSet<>();
            for (ParkingSessionEntity active : sessions.findByLotIdAndStatusOrderByEntryAtAscIdAsc(lotId, SessionStatus.ACTIVE)) {
                if (!Objects.equals(active.getReplayRunId(), runId)) {
                    activeNonReplaySlotIds.add(active.getAssignedSlotId());
                    if (active.getActualSlotId() != null) {
                        activeNonReplaySlotIds.add(active.getActualSlotId());
                    }
                }
            }

            List<SlotEntity> lotSlots = slots.findWithSectionByLotId(lotId);
            List<Long> resetIds = new ArrayList<>();
            for (SlotEntity slot : lotSlots) {
                resetIds.add(slot.getId());
                if (slot.getStatus() != SlotStatus.OUT_OF_SERVICE && !activeNonReplaySlotIds.contains(slot.getId())) {
                    slot.setStatus(SlotStatus.FREE);
                    slots.save(slot);
                }
            }

            if (!runSessionIds.isEmpty()) {
                List<Long> paymentIds = payments.findBySessionIdIn(runSessionIds).stream()
                        .map(PaymentEntity::getId)
                        .toList();
                if (!paymentIds.isEmpty()) {
                    receipts.deleteByPaymentIdIn(paymentIds);
                }
                payments.deleteBySessionIdIn(runSessionIds);
                decisionEvents.deleteBySessionIdIn(runSessionIds);
                alerts.deleteBySessionIdIn(runSessionIds);
                fingerprints.deleteBySessionIdIn(runSessionIds);
                sessions.deleteByReplayRunId(runId);
            }
            return resetIds;
        });
        slotService.clearDebouncersForSlots(affectedSlotIds);
    }

    private ReplayPlan buildReplayPlan(VisionJobEntity job) {
        return transactionTemplate.execute(status -> {
            List<VisionClipEntity> jobClips = clips.findByJobIdOrderByScenarioStartAscIdAsc(job.getId());
            if (jobClips.isEmpty()) {
                throw new IllegalTransitionException("Vision job has no clips to replay");
            }
            Map<Long, Long> clipDurationMs = new HashMap<>();
            List<ReplayStep> steps = new ArrayList<>();
            int order = 0;

            for (VisionClipEntity clip : jobClips) {
                if (clip.getKind() == ClipKind.ENTRY || clip.getKind() == ClipKind.EXIT) {
                    List<PlateReadEntity> clipReads = plateReads.findByClipIdOrderByTMsAscIdAsc(clip.getId());
                    long maxT = clipReads.stream().mapToLong(PlateReadEntity::getTMs).max().orElse(0L);
                    clipDurationMs.put(clip.getId(), maxT);
                    Instant eventTime = clip.getScenarioStart().plusMillis(maxT);
                    steps.add(new ReplayStep(
                            eventTime,
                            clip.getKind() == ClipKind.ENTRY ? 0 : 2,
                            order++,
                            clip,
                            maxT,
                            clipReads,
                            null
                    ));
                } else {
                    List<OccupancyReadEntity> occ = occupancyReads.findByClipIdOrderByTMsAscIdAsc(clip.getId());
                    long maxT = occ.stream().mapToLong(OccupancyReadEntity::getTMs).max().orElse(0L);
                    clipDurationMs.put(clip.getId(), maxT);
                    for (OccupancyReadEntity read : occ) {
                        Instant eventTime = clip.getScenarioStart().plusMillis(read.getTMs());
                        steps.add(new ReplayStep(
                                eventTime,
                                1,
                                order++,
                                clip,
                                read.getTMs(),
                                List.of(),
                                read
                        ));
                    }
                }
            }

            if (steps.isEmpty()) {
                throw new IllegalTransitionException("Vision job has no imported events to replay");
            }

            steps.sort(Comparator.comparing(ReplayStep::timestamp)
                    .thenComparingInt(ReplayStep::kindPriority)
                    .thenComparingInt(ReplayStep::originalOrder));
            return new ReplayPlan(job.getId(), job.getJobKey(), job.getLotId(), List.copyOf(steps), clipDurationMs);
        });
    }

    private ReplayRunEntity updateRunState(long runId, State state, Instant startedAt, Instant finishedAt) {
        return transactionTemplate.execute(status -> {
            ReplayRunEntity entity = replayRuns.findById(runId)
                    .orElseThrow(() -> new ResourceNotFoundException("Replay run not found: " + runId));
            entity.setState(state);
            if (startedAt != null) {
                entity.setStartedAt(startedAt);
            }
            if (finishedAt != null || state == State.RUNNING) {
                entity.setFinishedAt(finishedAt);
            }
            return replayRuns.save(entity);
        });
    }

    private static double validateSpeed(double speed) {
        if (!Double.isFinite(speed) || speed < MIN_SPEED || speed > MAX_SPEED) {
            throw new IllegalArgumentException("Replay speed must be in [" + MIN_SPEED + ", " + MAX_SPEED + "]");
        }
        return speed;
    }

    private record ReplayStep(
            Instant timestamp,
            int kindPriority,
            int originalOrder,
            VisionClipEntity clip,
            long tMs,
            List<PlateReadEntity> plateReads,
            OccupancyReadEntity occupancyRead) {
    }

    private record ReplayPlan(
            long jobId,
            String jobKey,
            long lotId,
            List<ReplayStep> steps,
            Map<Long, Long> clipDurationMs) {
    }

    // SC:CONCURRENCY - ReentrantLock + Condition coordinates pause/resume/stop cleanly per replay worker thread
    private final class RunCoordinator {
        private final long runId;
        private final long jobId;
        private final double speed;
        private final ReplayPlan plan;
        private final ScenarioClock scenarioClock;
        private final ReentrantLock lock = new ReentrantLock();
        private final Condition stateChanged = lock.newCondition();

        private volatile State state = State.RUNNING;
        private volatile boolean aborted;
        private volatile String currentClip;
        private volatile String currentClipKind;
        private volatile long positionMs;
        private volatile long durationMs;
        private Thread workerThread;

        private RunCoordinator(long runId, long jobId, double speed, ReplayPlan plan) {
            this.runId = runId;
            this.jobId = jobId;
            this.speed = speed;
            this.plan = plan;
            ReplayStep first = plan.steps().get(0);
            this.scenarioClock = new ScenarioClock(first.clip().getScenarioStart());
            this.currentClip = first.clip().getClipKey();
            this.currentClipKind = first.clip().getKind().name();
            this.durationMs = plan.clipDurationMs().getOrDefault(first.clip().getId(), 0L);
        }

        private void startThread() {
            Thread thread = new Thread(this::runLoop, "replay-run-" + runId);
            thread.setDaemon(true);
            this.workerThread = thread;
            thread.start();
        }

        private void requestPause() {
            lock.lock();
            try {
                if (state != State.RUNNING) {
                    throw new IllegalTransitionException("Cannot pause replay run in state " + state);
                }
                state = State.PAUSED;
                updateRunState(runId, State.PAUSED, null, null);
                publishTick();
                stateChanged.signalAll();
            } finally {
                lock.unlock();
            }
        }

        private void requestResume() {
            lock.lock();
            try {
                if (state != State.PAUSED) {
                    throw new IllegalTransitionException("Cannot resume replay run in state " + state);
                }
                state = State.RUNNING;
                updateRunState(runId, State.RUNNING, null, null);
                publishTick();
                stateChanged.signalAll();
            } finally {
                lock.unlock();
            }
        }

        private void requestStop() {
            lock.lock();
            try {
                if (state == State.COMPLETED || state == State.STOPPED) {
                    throw new IllegalTransitionException("Replay run is already " + state);
                }
                state = State.STOPPED;
                stateChanged.signalAll();
            } finally {
                lock.unlock();
            }
        }

        private void requestAbort() {
            lock.lock();
            try {
                aborted = true;
                if (state == State.RUNNING || state == State.PAUSED) {
                    state = State.STOPPED;
                }
                stateChanged.signalAll();
            } finally {
                lock.unlock();
            }
        }

        private void awaitWorkerExit(long timeoutMs) {
            Thread thread = workerThread;
            if (thread != null && thread != Thread.currentThread()) {
                try {
                    thread.join(timeoutMs);
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                }
            }
        }

        private ReplayRunView snapshot(Instant startedAt, Instant finishedAt) {
            return new ReplayRunView(
                    runId,
                    jobId,
                    state,
                    speed,
                    startedAt,
                    finishedAt,
                    currentClip,
                    currentClipKind,
                    positionMs,
                    durationMs,
                    scenarioClock.instant()
            );
        }

        private void runLoop() {
            try (ScenarioClock.Scope ignored = ScenarioClock.bindCurrentThread(scenarioClock)) {
                publishTick();
                Long lastClipId = null;
                Instant lastEventTime = null;

                for (ReplayStep step : plan.steps()) {
                    if (!waitWhilePausedOrStopped()) {
                        finishStopped();
                        return;
                    }

                    boolean sameClip = Objects.equals(lastClipId, step.clip().getId());
                    if (!sameClip) {
                        currentClip = step.clip().getClipKey();
                        currentClipKind = step.clip().getKind().name();
                        durationMs = plan.clipDurationMs().getOrDefault(step.clip().getId(), step.tMs());
                        positionMs = 0L;
                        scenarioClock.advanceTo(step.clip().getScenarioStart());
                        publishTick();
                        lastClipId = step.clip().getId();
                        lastEventTime = step.clip().getScenarioStart();
                    }

                    long stepDeltaMs = Math.max(0L, Duration.between(lastEventTime, step.timestamp()).toMillis());
                    if (!sleepWithTicks(lastEventTime, stepDeltaMs, step.tMs())) {
                        finishStopped();
                        return;
                    }

                    scenarioClock.advanceTo(step.timestamp());
                    positionMs = step.tMs();
                    lastEventTime = step.timestamp();

                    executeStep(step);
                    publishTick();
                }

                if (!aborted && state == State.RUNNING) {
                    state = State.COMPLETED;
                    Instant wallFinished = Instant.now(clock);
                    updateRunState(runId, State.COMPLETED, null, wallFinished);
                    publishTick();
                } else {
                    finishStopped();
                }
            } catch (RuntimeException ex) {
                log.error("Replay run {} failed: {}", runId, ex.getMessage(), ex);
                if (!aborted) {
                    state = State.STOPPED;
                    updateRunState(runId, State.STOPPED, null, Instant.now(clock));
                    publishTick();
                }
            }
        }

        private void executeStep(ReplayStep step) {
            VisionClipEntity clip = step.clip();
            String gateId = "gate-" + plan.lotId();
            if (clip.getKind() == ClipKind.ENTRY) {
                ReplayPlateRecognizer recognizer = new ReplayPlateRecognizer(plan.jobKey(), step.plateReads());
                try (ReplayContext.Scope ignored = ReplayContext.open(runId, jobId, plan.jobKey(), clip.getId(), recognizer)) {
                    EntryCameraOutcome outcome = entryService.enter(gateId, CapturedFrame.ofSimulated(gateId, null, null));
                    if (outcome.session() != null) {
                        Optional<VehicleFingerprintEntity> clipFp = fingerprints.findFirstByClipIdOrderByIdAsc(clip.getId());
                        clipFp.ifPresent(fp -> fingerprints.save(new VehicleFingerprintEntity(
                                outcome.session().id(),
                                null,
                                fp.getVector(),
                                fp.getModel()
                        )));
                    }
                } catch (PlateRecognitionException ex) {
                    log.warn("Replay ENTRY clip {} skipped plate recognition: {}", clip.getClipKey(), ex.getMessage());
                }
            } else if (clip.getKind() == ClipKind.EXIT) {
                ReplayPlateRecognizer recognizer = new ReplayPlateRecognizer(plan.jobKey(), step.plateReads());
                try (ReplayContext.Scope ignored = ReplayContext.open(runId, jobId, plan.jobKey(), clip.getId(), recognizer)) {
                    exitService.exitByCamera(gateId, CapturedFrame.ofSimulated(gateId, null, null));
                } catch (PlateRecognitionException ex) {
                    log.warn("Replay EXIT clip {} skipped plate recognition: {}", clip.getClipKey(), ex.getMessage());
                }
            } else if (step.occupancyRead() != null) {
                OccupancyReadEntity occ = step.occupancyRead();
                float[] embedding = null;
                if (occ.getFingerprint() != null && occ.getFingerprint().length > 0) {
                    double[] arr = PersistenceMapper.toFingerprint(occ.getFingerprint()).toArray();
                    embedding = new float[arr.length];
                    for (int i = 0; i < arr.length; i++) {
                        embedding[i] = (float) arr[i];
                    }
                }
                slotService.recordObservation(
                        occ.getSlotId(),
                        occ.isOccupied(),
                        occ.getCoverage(),
                        step.timestamp(),
                        embedding,
                        "REPLAY"
                );
            }
        }

        private boolean sleepWithTicks(Instant intervalStart, long simulatedDeltaMs, long targetPositionMs) {
            if (simulatedDeltaMs <= 0L) {
                return true;
            }
            long startPosition = positionMs;
            long realRemainingMs = Math.round(simulatedDeltaMs / speed);
            long elapsedReal = 0L;
            long totalReal = Math.max(1L, realRemainingMs);

            while (realRemainingMs > 0L) {
                if (!waitWhilePausedOrStopped()) {
                    return false;
                }
                long slice = Math.min(realRemainingMs, TICK_INTERVAL_MS);
                lock.lock();
                try {
                    if (state == State.RUNNING && !aborted) {
                        stateChanged.awaitNanos(slice * 1_000_000L);
                    }
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    return false;
                } finally {
                    lock.unlock();
                }
                if (aborted || state == State.STOPPED) {
                    return false;
                }
                if (state == State.PAUSED) {
                    continue;
                }
                elapsedReal += slice;
                realRemainingMs -= slice;
                double progress = Math.min(1.0, (double) elapsedReal / (double) totalReal);
                long simAdvance = Math.round(simulatedDeltaMs * progress);
                positionMs = Math.min(targetPositionMs, startPosition + simAdvance);
                scenarioClock.advanceTo(intervalStart.plusMillis(simAdvance));
                publishTick();
            }
            return waitWhilePausedOrStopped();
        }

        private boolean waitWhilePausedOrStopped() {
            lock.lock();
            try {
                while (state == State.PAUSED && !aborted) {
                    stateChanged.await();
                }
                return !aborted && state == State.RUNNING;
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                return false;
            } finally {
                lock.unlock();
            }
        }

        private void finishStopped() {
            if (!aborted) {
                updateRunState(runId, State.STOPPED, null, Instant.now(clock));
                publishTick();
            }
        }

        private void publishTick() {
            eventPublisher.publishReplayTick(new ReplayTickUpdate(
                    runId,
                    jobId,
                    currentClip,
                    currentClipKind,
                    positionMs,
                    durationMs,
                    speed,
                    state.name(),
                    scenarioClock.instant()
            ));
        }
    }
}
