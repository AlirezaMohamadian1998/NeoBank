package com.neobank.neobank.jobrun.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.neobank.neobank.jobrun.JobRunOutcome;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;

@Schema(description = "One Job Run.")
public record JobRunResponse(
        @Schema(description = "How the run went.")
        JobRunOutcome outcome,

        @Schema(description = "When the run started.", example = "2026-03-10T00:30:00Z")
        Instant startedAt,

        @Schema(description = "When the run finished; left out until it has.", example = "2026-03-10T00:31:10Z")
        @JsonInclude(JsonInclude.Include.NON_NULL)
        Instant finishedAt,

        @Schema(description = "How many items the run skipped because they failed, such as Loans it couldn't process, or the mismatches Reconciliation found. "
                + "The server's log names each one. Left out until the run finishes, and for a `FAILED` run.", example = "0")
        @JsonInclude(JsonInclude.Include.NON_NULL)
        Integer failedItems,

        @Schema(description = "The error that stopped the run; left out unless it `FAILED`.", example = "java.lang.IllegalStateException: Connection is closed")
        @JsonInclude(JsonInclude.Include.NON_NULL)
        String error
) {
}
