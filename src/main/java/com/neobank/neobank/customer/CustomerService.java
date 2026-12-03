package com.neobank.neobank.customer;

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

    @Transactional
    public CustomerResponse register(RegisterCustomerRequest request) {
        var exists = customerRepository.existsByEmailIgnoreCase(request.email().trim());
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

    @Transactional(readOnly = true)
    public CustomerResponse getCurrentCustomer(String email) {
        Customer customer = customerRepository.findByEmailIgnoreCase(email)
                .orElseThrow(() -> new CustomerNotFoundException("Customer not found"));

        return CustomerMapper.toResponse(customer);
    }
}
