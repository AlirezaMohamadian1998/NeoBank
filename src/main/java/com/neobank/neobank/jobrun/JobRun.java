package com.neobank.neobank.jobrun;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Duration;
import java.time.Instant;

@Entity
@Getter
@Table(name = "job_runs")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class JobRun {

    static final int MAX_ERROR_LENGTH = 500;

    // As long as a job's lock is held at most, so a run still unfinished by then has died with its instance
    static final Duration INTERRUPTED_AFTER = Duration.ofMinutes(30);

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false, length = 64)
    private ScheduledJob job;

    @Column(nullable = false, updatable = false)
    private Instant startedAt;

    private Instant finishedAt;

    private Integer failedItems;

    @Column(length = MAX_ERROR_LENGTH)
    private String error;

    static JobRun start(ScheduledJob job, Instant now) {
        JobRun run = new JobRun();
        run.job = job;
        run.startedAt = now;
        return run;
    }

    void complete(int failedItems, Instant now) {
        this.failedItems = failedItems;
        this.finishedAt = now;
    }

    void fail(RuntimeException exception, Instant now) {
        String text = exception.toString();
        this.error = text.length() <= MAX_ERROR_LENGTH ? text : text.substring(0, MAX_ERROR_LENGTH);
        this.finishedAt = now;
    }

    public JobRunOutcome getOutcome(Instant now) {
        if (finishedAt == null) {
            return now.isBefore(startedAt.plus(INTERRUPTED_AFTER)) ? JobRunOutcome.RUNNING : JobRunOutcome.INTERRUPTED;
        }
        if (error != null) {
            return JobRunOutcome.FAILED;
        }
        return failedItems > 0 ? JobRunOutcome.COMPLETED_WITH_FAILURES : JobRunOutcome.SUCCEEDED;
    }
}
