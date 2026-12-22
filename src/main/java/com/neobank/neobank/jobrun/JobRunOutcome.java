package com.neobank.neobank.jobrun;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(enumAsRef = true, description = "How a Job Run went:\n"
        + "- `RUNNING`: started and not finished yet.\n"
        + "- `INTERRUPTED`: not finished 30 minutes after it started, most likely because the app stopped.\n"
        + "- `SUCCEEDED`: finished with no failed items.\n"
        + "- `COMPLETED_WITH_FAILURES`: finished, but some items failed.\n"
        + "- `FAILED`: stopped by an error.")
public enum JobRunOutcome {
    RUNNING,
    INTERRUPTED,
    SUCCEEDED,
    COMPLETED_WITH_FAILURES,
    FAILED
}
