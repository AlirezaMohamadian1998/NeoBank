package com.neobank.neobank.customer;

import com.neobank.neobank.auth.PasswordVersionService;
import com.neobank.neobank.auth.SessionService;
import com.neobank.neobank.customer.dto.ChangePasswordRequest;
import com.neobank.neobank.customer.dto.CompleteSignupRequest;
import com.neobank.neobank.customer.dto.CustomerResponse;
import com.neobank.neobank.customer.dto.StartSignupRequest;
import com.neobank.neobank.mail.MailService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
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

    @Operation(
            summary = "Start Signup",
            description = "Mails a Signup Link, valid for ${signup.link-ttl}, to the email. If the email already belongs to a "
                    + "customer, it mails them a note instead. The answer is the same for every email, so it doesn't tell "
                    + "whether someone is a customer. While a mail to the same address is younger than ${mail.cooldown}, "
                    + "no new one is sent."
    )
    @ApiResponse(responseCode = "202", description = "Accepted; a mail is on its way to the email.")
    @ApiResponse(responseCode = "429", description = "Too many signup requests from this IP address. `Retry-After` gives the seconds to wait.",
            headers = @Header(name = "Retry-After", description = "Seconds to wait before retrying.", schema = @Schema(type = "integer")))
    @SecurityRequirements
    @PostMapping
    public ResponseEntity<Void> startSignup(@RequestBody @Valid StartSignupRequest request) {
        customerService.startSignup(request.email());
        return ResponseEntity.accepted().build();
    }

    @Operation(
            summary = "Finish Signup with a Signup Link",
            description = "Creates the customer with the token from a Signup Link, a name and a password. The email is the "
                    + "one the link was mailed to. The link works once. Sign in afterwards with `POST /api/auth/login` "
                    + "or `POST /api/auth/token`."
    )
    @ApiResponse(responseCode = "201", description = "The customer is created.")
    @ApiResponse(responseCode = "400", description = "Invalid body, or the Signup Link is invalid, used or expired.")
    @ApiResponse(responseCode = "409", description = "A customer with this email already exists.")
    @ApiResponse(responseCode = "429", description = "Too many signup requests from this IP address. `Retry-After` gives the seconds to wait.",
            headers = @Header(name = "Retry-After", description = "Seconds to wait before retrying.", schema = @Schema(type = "integer")))
    @SecurityRequirements
    @PostMapping("/signup-completion")
    public ResponseEntity<CustomerResponse> completeSignup(@RequestBody @Valid CompleteSignupRequest request) {
        return ResponseEntity.status(201).body(customerService.completeSignup(request));
    }

    @Operation(summary = "Get the signed-in customer", description = "The profile of the customer making the request.")
    @ApiResponse(responseCode = "200", description = "The customer.")
    @GetMapping("/me")
    public ResponseEntity<CustomerResponse> getCurrentCustomer(Principal principal) {
        return ResponseEntity.ok(customerService.getCurrentCustomer(principal.getName()));
    }

    @Operation(
            summary = "Change the password",
            description = "Changes the password after checking the current one. Every other session and every bearer token "
                    + "of the customer stops working, including a token that made this request; a session that made it "
                    + "stays signed in. A password-changed email is sent. Wrong current passwords count toward the "
                    + "Login Lockout, like wrong passwords at sign-in."
    )
    @ApiResponse(responseCode = "204", description = "Password changed.")
    @ApiResponse(responseCode = "400", description = "Invalid body, the current password is wrong, or the new password is the same as the current one.")
    @ApiResponse(responseCode = "429", description = "The customer is in a Login Lockout after too many wrong passwords. No `Retry-After` header.")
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
