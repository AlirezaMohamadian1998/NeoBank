package com.neobank.neobank.customer;

import com.neobank.neobank.audit.AuditLogService;
import com.neobank.neobank.auth.LoginLockoutService;
import com.neobank.neobank.auth.PasswordResetProperties;
import com.neobank.neobank.auth.PasswordVersionService;
import com.neobank.neobank.customer.dto.CompleteSignupRequest;
import com.neobank.neobank.customer.dto.CustomerResponse;
import com.neobank.neobank.mail.MailService;
import com.neobank.neobank.outbox.OutboxService;
import com.neobank.neobank.mail.OutgoingMailProperties;
import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.sql.SQLException;
import java.time.Duration;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class CustomerServiceTest {

    @Mock
    private CustomerRepository customerRepository;

    @Mock
    private PasswordEncoder passwordEncoder;

    @Mock
    private LoginLockoutService loginLockoutService;

    @Mock
    private StringRedisTemplate redisTemplate;

    @Mock
    private ValueOperations<String, String> valueOperations;

    @Mock
    private MailService mailService;

    @Mock
    private OutboxService outboxService;

    @Mock
    private PasswordVersionService passwordVersionService;

    @Mock
    private AuditLogService auditLogService;

    private CustomerService customerService;

    @BeforeEach
    void setUp() {
        lenient().when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        customerService = new CustomerService(
                customerRepository,
                passwordEncoder,
                loginLockoutService,
                redisTemplate,
                mailService,
                new SignupProperties(Duration.ofHours(24)),
                passwordVersionService,
                new PasswordResetProperties(Duration.ofMinutes(30)),
                new OutgoingMailProperties("no-reply@neobank.example", "http://localhost:5173", Duration.ofSeconds(60)),
                outboxService,
                auditLogService
        );
    }

    @Test
    void completingSignupSavesACustomerWithTheLinksEmailAndAnEncodedPassword() {
        CompleteSignupRequest request = new CompleteSignupRequest("link-token", "raw-password-123", " Ada Lovelace ");
        String encodedPassword = "{bcrypt}encoded-password";

        given(valueOperations.getAndDelete(anyString())).willReturn("customer@example.com");
        given(passwordEncoder.encode(request.password())).willReturn(encodedPassword);
        given(customerRepository.saveAndFlush(any(Customer.class)))
                .willAnswer(invocation -> invocation.getArgument(0));

        CustomerResponse response = customerService.completeSignup(request);

        ArgumentCaptor<Customer> customerCaptor = ArgumentCaptor.forClass(Customer.class);
        verify(customerRepository).saveAndFlush(customerCaptor.capture());

        Customer savedCustomer = customerCaptor.getValue();
        assertThat(savedCustomer.getEmail()).isEqualTo("customer@example.com");
        assertThat(savedCustomer.getFullName()).isEqualTo("Ada Lovelace");
        assertThat(savedCustomer.getPasswordHash())
                .isEqualTo(encodedPassword)
                .isNotEqualTo(request.password());

        assertThat(response.email()).isEqualTo("customer@example.com");
        assertThat(response.fullName()).isEqualTo("Ada Lovelace");
    }

    @Test
    void anUnknownSignupLinkIsRejectedWithoutEncodingOrSaving() {
        given(valueOperations.getAndDelete(anyString())).willReturn(null);

        assertThatThrownBy(() -> customerService.completeSignup(
                new CompleteSignupRequest("unknown-token", "raw-password-123", "Ada Lovelace")))
                .isInstanceOf(InvalidSignupLinkException.class)
                .hasMessage("Signup link is invalid or expired");

        verify(passwordEncoder, never()).encode(any());
        verify(customerRepository, never()).saveAndFlush(any(Customer.class));
    }

    @Test
    void completingSignupRejectsAnEmailRegisteredInParallel() {
        given(valueOperations.getAndDelete(anyString())).willReturn("customer@example.com");
        given(passwordEncoder.encode(any())).willReturn("{bcrypt}encoded-password");
        given(customerRepository.saveAndFlush(any(Customer.class)))
                .willThrow(violationOf("uk_customers_email"));

        assertThatThrownBy(() -> customerService.completeSignup(
                new CompleteSignupRequest("link-token", "raw-password-123", "Ada Lovelace")))
                .isInstanceOf(EmailAlreadyRegisteredException.class)
                .hasMessage("Email already registered");
    }

    @Test
    void completingSignupRethrowsOtherConstraintViolations() {
        given(valueOperations.getAndDelete(anyString())).willReturn("customer@example.com");
        given(passwordEncoder.encode(any())).willReturn("{bcrypt}encoded-password");
        given(customerRepository.saveAndFlush(any(Customer.class)))
                .willThrow(violationOf("chk_customers_full_name_not_blank"));

        assertThatThrownBy(() -> customerService.completeSignup(
                new CompleteSignupRequest("link-token", "raw-password-123", "Ada Lovelace")))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void getCurrentCustomerReturnsMappedCustomerWhenEmailExists() {
        String email = "customer@example.com";
        Customer customer = Customer.createNew(email, "{bcrypt}encoded-password", "Ada Lovelace");

        given(customerRepository.findByEmail(email))
                .willReturn(Optional.of(customer));

        CustomerResponse response = customerService.getCurrentCustomer(email);

        assertThat(response.email()).isEqualTo(email);
        assertThat(response.fullName()).isEqualTo("Ada Lovelace");

        verify(customerRepository).findByEmail(email);
        verifyNoInteractions(passwordEncoder);
    }

    @Test
    void getCurrentCustomerThrowsCustomerNotFoundExceptionWhenEmailDoesNotExist() {
        String email = "customer@example.com";
        given(customerRepository.findByEmail(email))
                .willReturn(Optional.empty());

        assertThatThrownBy(() -> customerService.getCurrentCustomer(email))
                .isExactlyInstanceOf(CustomerNotFoundException.class)
                .hasMessage("Customer not found");

        verify(customerRepository).findByEmail(email);
        verifyNoInteractions(passwordEncoder);
    }

    private static DataIntegrityViolationException violationOf(String constraintName) {
        return new DataIntegrityViolationException(
                "constraint violated",
                new ConstraintViolationException("constraint violated", new SQLException("duplicate"), constraintName)
        );
    }
}
