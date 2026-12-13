package de.dienstplan.planner;

import java.time.Duration;
import java.time.YearMonth;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import com.fasterxml.jackson.annotation.JsonInclude;

import de.dienstplan.tenant.TenantContext;
import de.dienstplan.web.FieldProblemException;

import jakarta.annotation.PreDestroy;

/**
 * "Plan vorschlagen" as a background job: the PDL starts it, the request returns at once, and the page asks for the
 * progress (run 1-3 of the solver, percent from the time each run may take) until the result or an error is there.
 * One job per home and month: starting again while it runs gives the running job. Jobs live in memory only (the
 * latest per home and month); after a restart there is none, the saved suggestions stay in the database.
 */
@Component
class PlannerJobs {

    private static final Logger LOG = LoggerFactory.getLogger(PlannerJobs.class);

    enum Status { RUNNING, DONE, FAILED }

    /** What GET returns: progress while running, the generate answer when DONE, the error when FAILED. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record View(UUID jobId, String month, Status status, int run, int runs, int percent, GenerateResponse result,
                Problem error) {
    }

    /** Why the job failed: the HTTP status the old direct call would have given, and the German text. */
    record Problem(int status, String detail) {
    }

    /** A start: the job, and whether this call started it (false = it was already running). */
    record Start(View job, boolean started) {
    }

    private record Key(UUID home, YearMonth month) {
    }

    private final class Job {
        final UUID id = UUID.randomUUID();
        final YearMonth month;
        volatile Status status = Status.RUNNING;
        volatile int run;
        volatile long runStartedNanos = System.nanoTime();
        volatile GenerateResponse result;
        volatile Problem error;

        Job(YearMonth month) {
            this.month = month;
        }

        View view() {
            int runs = PlannerService.VARIANTS;
            int percent;
            if (status != Status.RUNNING) {
                percent = 100;
            } else if (run == 0) {
                percent = 0; // still loading the month
            } else {
                double inRun = Math.min(1.0, (System.nanoTime() - runStartedNanos) / (double) perVariant.toNanos());
                percent = Math.min(99, (int) (((run - 1) + inRun) / runs * 100));
            }
            return new View(id, month.toString(), status, run, runs, percent, result, error);
        }
    }

    private final PlannerService service;
    private final Duration perVariant;
    private final Map<Key, Job> jobs = new ConcurrentHashMap<>();
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();

    PlannerJobs(PlannerService service) {
        this.service = service;
        this.perVariant = service.perVariant().isZero() ? Duration.ofMillis(1) : service.perVariant();
    }

    /** Starts a job for the caller's home and the month, or gives the one that is still running. */
    synchronized Start start(YearMonth month) {
        UUID home = home();
        Key key = new Key(home, month);
        Job running = jobs.get(key);
        if (running != null && running.status == Status.RUNNING) {
            return new Start(running.view(), false);
        }
        Job job = new Job(month);
        jobs.put(key, job);
        Authentication user = SecurityContextHolder.getContext().getAuthentication();
        executor.submit(() -> run(job, home, user));
        return new Start(job.view(), true);
    }

    /** The latest job of the caller's home for the month, if there is one since the last start of the app. */
    Optional<View> latest(YearMonth month) {
        return Optional.ofNullable(jobs.get(new Key(home(), month))).map(Job::view);
    }

    private void run(Job job, UUID home, Authentication user) {
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(user); // the audit log names the PDL who started it
        SecurityContextHolder.setContext(context);
        try {
            job.result = TenantContext.callAs(home, () -> service.generate(job.month, run -> {
                job.runStartedNanos = System.nanoTime();
                job.run = run;
            }));
            job.status = Status.DONE;
        } catch (ResponseStatusException e) {
            job.error = new Problem(e.getStatusCode().value(), e.getReason());
            job.status = Status.FAILED;
        } catch (FieldProblemException e) {
            job.error = new Problem(HttpStatus.BAD_REQUEST.value(), e.getMessage());
            job.status = Status.FAILED;
        } catch (RuntimeException e) {
            LOG.error("Plan suggestion for {} failed", job.month, e);
            job.error = new Problem(HttpStatus.INTERNAL_SERVER_ERROR.value(),
                    "Der Vorschlag konnte nicht berechnet werden – bitte noch einmal versuchen");
            job.status = Status.FAILED;
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    private static UUID home() {
        return TenantContext.currentHome()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.FORBIDDEN, "Ihrem Login ist kein Haus zugeordnet"));
    }

    @PreDestroy
    void stop() {
        executor.shutdownNow();
    }
}
