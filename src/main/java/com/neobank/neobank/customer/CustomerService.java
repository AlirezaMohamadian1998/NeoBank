package com.neobank.neobank.customer;

import com.neobank.neobank.audit.AuditEventType;
import com.neobank.neobank.audit.AuditLogService;
import com.neobank.neobank.auth.InvalidResetLinkException;
import com.neobank.neobank.auth.LinkTokens;
import com.neobank.neobank.auth.LoginLockoutService;
import com.neobank.neobank.auth.PasswordResetProperties;
import com.neobank.neobank.auth.PasswordVersionService;
import com.neobank.neobank.auth.dto.ResetPasswordRequest;
import com.neobank.neobank.customer.dto.ChangePasswordRequest;
import com.neobank.neobank.customer.dto.CompleteSignupRequest;
import com.neobank.neobank.customer.dto.CustomerResponse;
import com.neobank.neobank.mail.MailService;
import com.neobank.neobank.mail.OutgoingMailProperties;
import com.neobank.neobank.outbox.AggregateType;
import com.neobank.neobank.outbox.OutboxService;
import com.neobank.neobank.shared.email.EmailAddresses;
import com.neobank.neobank.shared.persistence.ConstraintViolations;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class CustomerService {
    private static final String EMAIL_CONSTRAINT = "uk_customers_email";
    private static final String SIGNUP_TOKEN_PREFIX = "signup-token:";
    private static final String RESET_TOKEN_PREFIX = "reset-token:";

    private final CustomerRepository customerRepository;
    private final PasswordEncoder passwordEncoder;
    private final LoginLockoutService loginLockoutService;
    private final StringRedisTemplate redisTemplate;
    private final MailService mailService;
    private final SignupProperties signupProperties;
    private final PasswordVersionService passwordVersionService;
    private final PasswordResetProperties passwordResetProperties;
    private final OutgoingMailProperties mailProperties;
    private final OutboxService outboxService;
    private final AuditLogService auditLogService;

    // Only records the request, so neither the answer nor how long it takes tells who is a customer
    @Transactional
    public void startSignup(String email) {
        String normalizedEmail = EmailAddresses.normalize(email);
        // Keyed by the email's hash: one email's events stay in order without putting the address in Kafka keys
        outboxService.record(
                AggregateType.CUSTOMER,
                LinkTokens.hash(normalizedEmail),
                SignupRequested.TYPE,
                SignupRequested.VERSION,
                new SignupRequested(normalizedEmail)
        );
    }

    // For the notification consumer: a customer's email gets a warning, a new one a Signup Link
    public void sendSignupMail(String normalizedEmail) {
        if (customerRepository.existsByEmail(normalizedEmail)) {
            sendWithinCooldown("signup", normalizedEmail, () -> mailService.sendSignupAttempt(normalizedEmail));
            return;
        }

        sendWithinCooldown("signup", normalizedEmail, () -> {
            String token = LinkTokens.generate();
            redisTemplate.opsForValue().set(SIGNUP_TOKEN_PREFIX + LinkTokens.hash(token), normalizedEmail, signupProperties.linkTtl());
            mailService.sendSignupLink(normalizedEmail, token);
        });
    }

    // The email comes from the link, never the request, so only the inbox's owner can sign up with it
    @Transactional
    public CustomerResponse completeSignup(CompleteSignupRequest request) {
        String email = redisTemplate.opsForValue().getAndDelete(SIGNUP_TOKEN_PREFIX + LinkTokens.hash(request.token()));
        if (email == null) {
            throw new InvalidSignupLinkException("Signup link is invalid or expired");
        }

        var customer = Customer.createNew(email, passwordEncoder.encode(request.password()), request.fullName());

        try {
            return CustomerMapper.toResponse(customerRepository.saveAndFlush(customer));
        } catch (DataIntegrityViolationException e) {
            if (ConstraintViolations.isViolationOf(e, EMAIL_CONSTRAINT)) {
                throw new EmailAlreadyRegisteredException("Email already registered");
            }

            throw e;
        }
    }

    // Shares the login lockout count, so a stolen session can't be used to guess the password
    // Returns the new password version, for the caller's own session
    @Transactional
    public long changePassword(String email, ChangePasswordRequest request) {
        Customer customer = customerRepository.findByEmail(email)
                .orElseThrow(() -> new CustomerNotFoundException("Customer not found"));

        long secondsUntilAllowed = loginLockoutService.secondsUntilAllowed(email);
        if (secondsUntilAllowed > 0) {
            throw new TooManyPasswordAttemptsException("Too many failed password attempts, try again later", secondsUntilAllowed);
        }
        if (!passwordEncoder.matches(request.currentPassword(), customer.getPasswordHash())) {
            throw new IncorrectCurrentPasswordException("Current password is incorrect");
        }
        loginLockoutService.clearAttempts(email);

        if (request.newPassword().equals(request.currentPassword())) {
            throw new SamePasswordException("New password must differ from the current password");
        }
        customer.changePassword(passwordEncoder.encode(request.newPassword()));
        recordPasswordChanged(email);
        auditLogService.record(email, AuditEventType.PASSWORD_CHANGED, null, null);
        return passwordVersionService.increment(email);
    }

    // Only records the request, so neither the answer nor how long it takes tells who is a customer
    @Transactional
    public void startPasswordReset(String email) {
        String normalizedEmail = EmailAddresses.normalize(email);
        outboxService.record(
                AggregateType.CUSTOMER,
                LinkTokens.hash(normalizedEmail),
                PasswordResetRequested.TYPE,
                PasswordResetRequested.VERSION,
                new PasswordResetRequested(normalizedEmail)
        );
    }

    // For the notification consumer: a Reset Link goes only to a customer's email
    public void sendPasswordResetMail(String normalizedEmail) {
        if (!customerRepository.existsByEmail(normalizedEmail)) {
            return;
        }

        sendWithinCooldown("password-reset", normalizedEmail, () -> {
            String token = LinkTokens.generate();

            // The password version in the value makes any later password change or reset end this link
            String value = normalizedEmail + ":" + passwordVersionService.currentVersion(normalizedEmail);
            redisTemplate.opsForValue().set(RESET_TOKEN_PREFIX + LinkTokens.hash(token), value, passwordResetProperties.linkTtl());
            mailService.sendPasswordResetLink(normalizedEmail, token);
        });
    }

    // Returns the customer's email, for the caller's after-commit work
    @Transactional
    public String completePasswordReset(ResetPasswordRequest request) {
        String value = redisTemplate.opsForValue().getAndDelete(RESET_TOKEN_PREFIX + LinkTokens.hash(request.token()));
        if (value == null) {
            throw new InvalidResetLinkException("Reset link is invalid or expired");
        }

        int separator = value.lastIndexOf(':');
        String email = value.substring(0, separator);
        long linkVersion = Long.parseLong(value.substring(separator + 1));
        // The password changed since this link was sent, so an older, possibly leaked link can't undo that change
        if (linkVersion != passwordVersionService.currentVersion(email)) {
            throw new InvalidResetLinkException("Reset link is invalid or expired");
        }

        Customer customer = customerRepository.findByEmail(email)
                .orElseThrow(() -> new CustomerNotFoundException("Customer not found"));
        customer.changePassword(passwordEncoder.encode(request.newPassword()));
        recordPasswordChanged(email);
        auditLogService.record(email, AuditEventType.PASSWORD_RESET, null, null);
        passwordVersionService.increment(email);
        return email;
    }

    @Transactional(readOnly = true)
    public CustomerResponse getCurrentCustomer(String email) {
        Customer customer = customerRepository.findByEmail(email)
                .orElseThrow(() -> new CustomerNotFoundException("Customer not found"));

        return CustomerMapper.toResponse(customer);
    }

    private void recordPasswordChanged(String email) {
        outboxService.record(
                AggregateType.CUSTOMER,
                LinkTokens.hash(email),
                PasswordChanged.TYPE,
                PasswordChanged.VERSION,
                new PasswordChanged(email)
        );
    }

    // Sends nothing while the address is cooling down; a failed send frees the address again, so a retry works
    private void sendWithinCooldown(String purpose, String email, Runnable send) {
        String key = "mail-cooldown:" + purpose + ":" + email;
        if (!Boolean.TRUE.equals(redisTemplate.opsForValue().setIfAbsent(key, "1", mailProperties.cooldown()))) {
            return;
        }

        try {
            send.run();
        } catch (RuntimeException e) {
            redisTemplate.delete(key);
            throw e;
        }
    }
}
