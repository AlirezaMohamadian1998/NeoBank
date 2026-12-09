package com.neobank.neobank.customer;

import com.neobank.neobank.auth.LoginLockoutService;
import com.neobank.neobank.customer.dto.ChangePasswordRequest;
import com.neobank.neobank.customer.dto.CompleteSignupRequest;
import com.neobank.neobank.customer.dto.CustomerResponse;
import com.neobank.neobank.mail.MailService;
import com.neobank.neobank.shared.persistence.ConstraintViolations;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;

@Service
@RequiredArgsConstructor
public class CustomerService {
    private static final String EMAIL_CONSTRAINT = "uk_customers_email";
    private static final SecureRandom RANDOM = new SecureRandom();

    private final CustomerRepository customerRepository;
    private final PasswordEncoder passwordEncoder;
    private final LoginLockoutService loginLockoutService;
    private final StringRedisTemplate redisTemplate;
    private final MailService mailService;
    private final SignupProperties signupProperties;

    // Answers the same way for every email, so signup can't be used to find out who is a customer
    public void startSignup(String email) {
        String normalizedEmail = Customer.normalizeEmail(email);
        if (customerRepository.existsByEmail(normalizedEmail)) {
            mailService.sendSignupAttempt(normalizedEmail);
            return;
        }

        byte[] tokenBytes = new byte[32];
        RANDOM.nextBytes(tokenBytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(tokenBytes);

        redisTemplate.opsForValue().set(signupTokenKey(token), normalizedEmail, signupProperties.linkTtl());
        mailService.sendSignupLink(normalizedEmail, token);
    }

    // The email comes from the link, never the request, so only the inbox's owner can sign up with it
    @Transactional
    public CustomerResponse completeSignup(CompleteSignupRequest request) {
        String email = redisTemplate.opsForValue().getAndDelete(signupTokenKey(request.token()));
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
    @Transactional
    public void changePassword(String email, ChangePasswordRequest request) {
        Customer customer = customerRepository.findByEmail(email)
                .orElseThrow(() -> new CustomerNotFoundException("Customer not found"));

        if (!loginLockoutService.tryReserveAttempt(email)) {
            throw new TooManyPasswordAttemptsException("Too many failed password attempts, try again later");
        }
        if (!passwordEncoder.matches(request.currentPassword(), customer.getPasswordHash())) {
            throw new IncorrectCurrentPasswordException("Current password is incorrect");
        }
        loginLockoutService.clearAttempts(email);

        if (request.newPassword().equals(request.currentPassword())) {
            throw new SamePasswordException("New password must differ from the current password");
        }
        customer.changePassword(passwordEncoder.encode(request.newPassword()));
    }

    @Transactional(readOnly = true)
    public CustomerResponse getCurrentCustomer(String email) {
        Customer customer = customerRepository.findByEmail(email)
                .orElseThrow(() -> new CustomerNotFoundException("Customer not found"));

        return CustomerMapper.toResponse(customer);
    }

    // Only a hash is stored, so reading Redis doesn't hand out working links
    private static String signupTokenKey(String token) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8));
            return "signup-token:" + Base64.getUrlEncoder().withoutPadding().encodeToString(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
