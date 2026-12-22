package com.neobank.neobank.jobrun;

import com.neobank.neobank.jobrun.dto.JobRunResponse;
import com.neobank.neobank.jobrun.dto.ScheduledJobResponse;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.core.env.Environment;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.support.CronExpression;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;

// Reading job runs isn't recorded in the Audit Log: they hold no customer or money data, and a status page reloads often
@Service
@RequiredArgsConstructor
public class JobRunService {

    // Jobs share one scheduler thread, so a run can start late behind another job
    private static final Duration OVERDUE_GRACE = Duration.ofMinutes(15);

    private final JobRunRepository jobRunRepository;

    private final Environment environment;

    private final Clock clock;

    public List<ScheduledJobResponse> getJobs() {
        Instant now = Instant.now(clock);

        return Arrays.stream(ScheduledJob.values())
                .map(job -> {
                    JobRun lastRun = jobRunRepository.findFirstByJobOrderByStartedAtDescIdDesc(job).orElse(null);
                    Instant expectedRunAt = lastRun == null ? null : nextScheduledTime(job, lastRun.getStartedAt());

                    return new ScheduledJobResponse(
                            job,
                            expectedRunAt != null && now.isAfter(expectedRunAt.plus(OVERDUE_GRACE)),
                            nextScheduledTime(job, now),
                            lastRun == null ? null : toJobRunResponse(lastRun, now)
                    );
                })
                .toList();
    }

    public Page<JobRunResponse> getRuns(ScheduledJob job, Pageable pageable) {
        Instant now = Instant.now(clock);

        // Only page and size are taken from the request, so a client's sort is ignored
        return jobRunRepository.findByJob(
                job,
                PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(), Sort.by(Sort.Direction.DESC, "startedAt", "id"))
        ).map(run -> toJobRunResponse(run, now));
    }

    // null when the job's schedule is turned off
    private @Nullable Instant nextScheduledTime(ScheduledJob job, Instant from) {
        String cron = environment.getRequiredProperty(job.getCronProperty());
        if (Scheduled.CRON_DISABLED.equals(cron)) {
            return null;
        }
        return CronExpression.parse(cron).next(from.atOffset(ZoneOffset.UTC)).toInstant();
    }

    private static JobRunResponse toJobRunResponse(JobRun run, Instant now) {
        return new JobRunResponse(run.getOutcome(now), run.getStartedAt(), run.getFinishedAt(), run.getFailedItems(), run.getError());
    }
}
