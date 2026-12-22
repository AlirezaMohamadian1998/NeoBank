package com.neobank.neobank.jobrun;

import com.neobank.neobank.jobrun.dto.JobRunResponse;
import com.neobank.neobank.jobrun.dto.ScheduledJobResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.data.web.PagedModel;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@Tag(name = "Admin operations", description = "For Admins only: whether the bank's background work is healthy. Reading it isn't recorded in the Audit Log.")
@RestController
@RequestMapping("/api/admin/jobs")
@RequiredArgsConstructor
public class AdminJobController {

    private final JobRunService jobRunService;

    @Operation(
            summary = "List the scheduled jobs",
            description = "Every scheduled job with its latest run, when it runs next, and whether it is overdue. "
                    + "Runs at the app's startup count as well as those on the job's schedule."
    )
    @ApiResponse(responseCode = "200", description = "The jobs, always in the same order.")
    @GetMapping
    public ResponseEntity<List<ScheduledJobResponse>> getJobs() {
        return ResponseEntity.ok(jobRunService.getJobs());
    }

    @Operation(
            summary = "List a job's runs",
            description = "A page of the job's runs, newest first, 20 per page unless `size` says otherwise; a `sort` parameter "
                    + "is ignored. Runs are kept for ${job-runs.retention}."
    )
    @ApiResponse(responseCode = "200", description = "A page of runs.")
    @ApiResponse(responseCode = "400", description = "An unknown job.")
    @GetMapping("/{job}/runs")
    public ResponseEntity<PagedModel<JobRunResponse>> getRuns(
            @Parameter(description = "The job.", example = "LOAN_COLLECTIONS")
            @PathVariable
            ScheduledJob job,

            @PageableDefault(size = 20)
            Pageable pageable
    ) {
        return ResponseEntity.ok(new PagedModel<>(jobRunService.getRuns(job, pageable)));
    }
}
