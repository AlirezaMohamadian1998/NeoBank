package com.neobank.neobank.jobrun.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.neobank.neobank.jobrun.ScheduledJob;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;

@Schema(description = "A scheduled job and how it is doing.")
public record ScheduledJobResponse(
        @Schema(description = "The job.")
        ScheduledJob job,

        @Schema(description = "Whether a run should have started more than 15 minutes ago but didn't.", example = "false")
        boolean overdue,

        @Schema(description = "When the job runs next; left out when its schedule is turned off.", example = "2026-03-11T00:30:00Z")
        @JsonInclude(JsonInclude.Include.NON_NULL)
        Instant nextRunAt,

        @Schema(description = "The latest run; left out until the job has run, or when its runs are past the retention.")
        @JsonInclude(JsonInclude.Include.NON_NULL)
        JobRunResponse lastRun
) {
}
