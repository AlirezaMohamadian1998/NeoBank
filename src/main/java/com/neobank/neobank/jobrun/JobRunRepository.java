package com.neobank.neobank.jobrun;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Repository
public interface JobRunRepository extends JpaRepository<JobRun, Long> {

    Optional<JobRun> findFirstByJobOrderByStartedAtDescIdDesc(ScheduledJob job);

    Page<JobRun> findByJob(ScheduledJob job, Pageable pageable);

    @Query("""
            select r.id from JobRun r
            where r.startedAt < :cutoff
            order by r.startedAt
            """)
    List<Long> findIdsStartedBefore(@Param("cutoff") Instant cutoff, Pageable pageable);

    // Only earlier runs count: when two instances fail at once, a second mail is better than none
    @Query("""
            select count(r) > 0 from JobRun r
            where r.job = :job
              and r.id < :runId
              and r.startedAt > :since
              and (r.error is not null or r.failedItems > 0)
            """)
    boolean hasFailedRunBefore(@Param("job") ScheduledJob job, @Param("runId") Long runId, @Param("since") Instant since);
}
