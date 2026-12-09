package com.neobank.neobank.customer;

import com.neobank.neobank.auth.PasswordVersionService;
import com.neobank.neobank.auth.SessionService;
import com.neobank.neobank.customer.dto.ChangePasswordRequest;
import com.neobank.neobank.customer.dto.CompleteSignupRequest;
import com.neobank.neobank.customer.dto.CustomerResponse;
import com.neobank.neobank.customer.dto.StartSignupRequest;
import com.neobank.neobank.mail.MailService;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.security.Principal;

@Tag(name = "Customers")
@RestController
@RequestMapping("/api/customers")
@RequiredArgsConstructor
public class CustomerController {
    private final CustomerService customerService;
    private final SessionService sessionService;
    private final PasswordVersionService passwordVersionService;
    private final MailService mailService;

    @SecurityRequirements
    @PostMapping
    public ResponseEntity<Void> startSignup(@RequestBody @Valid StartSignupRequest request) {
        customerService.startSignup(request.email());
        return ResponseEntity.accepted().build();
    }

    @SecurityRequirements
    @PostMapping("/signup-completion")
    public ResponseEntity<CustomerResponse> completeSignup(@RequestBody @Valid CompleteSignupRequest request) {
        return ResponseEntity.status(201).body(customerService.completeSignup(request));
    }

    @GetMapping("/me")
    public ResponseEntity<CustomerResponse> getCurrentCustomer(Principal principal) {
        return ResponseEntity.ok(customerService.getCurrentCustomer(principal.getName()));
    }

    @PutMapping("/me/password")
    public ResponseEntity<Void> changePassword(
            @RequestBody @Valid ChangePasswordRequest request,
            Principal principal,
            HttpServletRequest httpRequest
    ) {
        HttpSession session = httpRequest.getSession(false);
        String currentSessionId = session == null ? null : session.getId();

        customerService.changePassword(principal.getName(), request);
        // Bump only after the commit: bumping earlier lets a login with the old password read the new version and survive
        long passwordVersion = passwordVersionService.increment(principal.getName());
        if (session != null) {
            session.setAttribute(PasswordVersionService.SESSION_ATTRIBUTE, passwordVersion);
        }
        sessionService.revokeOtherSessions(principal.getName(), currentSessionId);
        mailService.sendPasswordChanged(principal.getName());
        // Rotate last: until the response is sent, the store still has this session under its old id
        if (session != null) {
            httpRequest.changeSessionId();
        }

        return ResponseEntity.noContent().build();
    }
}
