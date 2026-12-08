package com.neobank.neobank.customer;

import com.neobank.neobank.auth.LoginLockoutService;
import com.neobank.neobank.customer.dto.ChangePasswordRequest;
import com.neobank.neobank.customer.dto.CustomerResponse;
import com.neobank.neobank.customer.dto.RegisterCustomerRequest;
import com.neobank.neobank.shared.persistence.ConstraintViolations;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class CustomerService {
    private static final String EMAIL_CONSTRAINT = "uk_customers_email";

    private final CustomerRepository customerRepository;
    private final PasswordEncoder passwordEncoder;
    private final LoginLockoutService loginLockoutService;

    @Transactional
    public CustomerResponse register(RegisterCustomerRequest request) {
        var exists = customerRepository.existsByEmail(request.email().trim());
        if (exists) {
            throw new EmailAlreadyRegisteredException("Email already registered");
        }

        var passwordHash = passwordEncoder.encode(request.password());
        var customer = CustomerMapper.toCustomerEntity(request, passwordHash);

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
}
