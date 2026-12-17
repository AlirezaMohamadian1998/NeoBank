package com.neobank.neobank.application;

import com.neobank.neobank.account.Account;
import com.neobank.neobank.creditaccount.CreditAccount;
import com.neobank.neobank.customer.Customer;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface ApplicationRepository extends JpaRepository<Application, Long> {

    // The only query form of Application.getStatus(now): EXPIRED is never stored, so it's PENDING past expiresAt.
    // It gives the status's name, as Hibernate types an enum literal in a CASE as its ordinal.
    // Use with the alias "application" and a :now parameter.
    String STATUS = """
            case when application.status = com.neobank.neobank.application.ApplicationStatus.PENDING
                       and application.expiresAt <= :now
                 then 'EXPIRED'
                 else cast(application.status as String) end""";

    Optional<Application> findByApplicationReferenceAndCustomer_Email(String applicationReference, String email);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<Application> findAndLockByApplicationReferenceAndCustomer_Email(String applicationReference, String email);

    Optional<Application> findByApplicationReference(String applicationReference);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<Application> findAndLockByApplicationReference(String applicationReference);

    @Query("""
            select count(application) > 0 from Application application
            where application.customer = :customer
              and type(application) = :kind
              and 'PENDING' =\s""" + STATUS)
    boolean hasPendingApplication(Customer customer, Class<? extends Application> kind, Instant now);

    @Query("""
            select application from CreditLimitIncrease application
            where application.creditAccount = :creditAccount
              and 'PENDING' =\s""" + STATUS)
    List<CreditLimitIncrease> findPendingCreditLimitIncreases(CreditAccount creditAccount, Instant now);

    @Query("""
            select application.applicationReference from LoanApplication application
            where (application.disbursementAccount = :account or application.repaymentAccount = :account)
              and 'PENDING' =\s""" + STATUS)
    List<String> findPendingLoanApplicationReferences(Account account, Instant now);

    @Query("""
            select application from Application application
            where application.customer.email = :email
              and type(application) in :kinds
              and (""" + STATUS + """
            ) in :statuses
            order by application.submittedAt desc, application.id desc""")
    Page<Application> findCustomerApplications(
            String email,
            Collection<Class<? extends Application>> kinds,
            Collection<String> statuses,
            Instant now,
            Pageable pageable
    );

    @Query("""
            select application from Application application
            where (:customerId is null or application.customer.id = :customerId)
              and type(application) in :kinds
              and (""" + STATUS + """
            ) in :statuses
            order by application.submittedAt, application.id"""
    )
    Page<Application> findApplicationsForAdmin(
            Long customerId,
            Collection<Class<? extends Application>> kinds,
            Collection<String> statuses,
            Instant now,
            Pageable pageable
    );
}
