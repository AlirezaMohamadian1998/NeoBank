package com.neobank.neobank.auth;

import com.neobank.neobank.auth.dto.ForgotPasswordRequest;
import com.neobank.neobank.auth.dto.LoginRequest;
import com.neobank.neobank.auth.dto.LoginResponse;
import com.neobank.neobank.auth.dto.ResetPasswordRequest;
import com.neobank.neobank.auth.dto.SessionResponse;
import com.neobank.neobank.customer.CustomerService;
import com.neobank.neobank.mail.MailService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.security.web.csrf.CsrfTokenRepository;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.security.Principal;
import java.util.List;

@Tag(name = "Authentication")
@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {

    private static final int MAX_USER_AGENT_LENGTH = 255;

    private final AuthService authService;

    private final SessionService sessionService;

    private final PasswordVersionService passwordVersionService;

    private final SecurityContextRepository securityContextRepository;

    private final CsrfTokenRepository csrfTokenRepository;

    private final CustomerService customerService;

    private final LoginLockoutService loginLockoutService;

    private final MailService mailService;

    @Operation(
            summary = "Request a Reset Link",
            description = "Mails a Reset Link, valid for ${password-reset.link-ttl}, if a customer has this email. "
                    + "The answer is the same for every email, so it doesn't tell whether someone is a customer. "
                    + "While a link mailed to the same address is younger than ${mail.cooldown}, no new one is sent."
    )
    @ApiResponse(responseCode = "202", description = "Accepted; a Reset Link is mailed if the email belongs to a customer.")
    @ApiResponse(responseCode = "429", description = "Too many reset requests from this IP address. `Retry-After` gives the seconds to wait.",
            headers = @Header(name = "Retry-After", description = "Seconds to wait before retrying.", schema = @Schema(type = "integer")))
    @SecurityRequirements
    @PostMapping("/password-reset-requests")
    public ResponseEntity<Void> requestPasswordReset(@RequestBody @Valid ForgotPasswordRequest request) {
        customerService.requestPasswordReset(request.email());
        return ResponseEntity.accepted().build();
    }

    @Operation(
            summary = "Reset the password with a Reset Link",
            description = "Sets a new password with the token from a Reset Link. The link works once. Afterwards every "
                    + "session and bearer token of the customer stops working, any Login Lockout ends, and a "
                    + "password-changed email is sent."
    )
    @ApiResponse(responseCode = "204", description = "Password changed.")
    @ApiResponse(responseCode = "400", description = "Invalid body, or the Reset Link is invalid, used or expired, "
            + "or the password changed after it was sent.")
    @ApiResponse(responseCode = "429", description = "Too many reset attempts from this IP address. `Retry-After` gives the seconds to wait.",
            headers = @Header(name = "Retry-After", description = "Seconds to wait before retrying.", schema = @Schema(type = "integer")))
    @SecurityRequirements
    @PostMapping("/password-reset")
    public ResponseEntity<Void> resetPassword(@RequestBody @Valid ResetPasswordRequest request) {
        String email = customerService.resetPassword(request);
        // Bump only after the commit, like a password change: bumping earlier lets a login with the old password survive
        passwordVersionService.increment(email);
        sessionService.revokeOtherSessions(email, null);
        loginLockoutService.clearAttempts(email);
        mailService.sendPasswordChanged(email);

        return ResponseEntity.noContent().build();
    }

    @Operation(
            summary = "Get a bearer token",
            description = "For API clients. Checks the email and password and returns a bearer token, valid for "
                    + "${security.jwt.access-token-ttl}, to send as `Authorization: Bearer <token>`. There is no refresh "
                    + "token: ask for a new one when it expires. Changing or resetting the password ends every token. "
                    + "Needs no CSRF header."
    )
    @ApiResponse(responseCode = "200", description = "Signed in.")
    @ApiResponse(responseCode = "401", description = "Wrong email or password, or the customer is in a Login Lockout.")
    @ApiResponse(responseCode = "429", description = "Too many sign-in requests from this IP address. `Retry-After` gives the seconds to wait.",
            headers = @Header(name = "Retry-After", description = "Seconds to wait before retrying.", schema = @Schema(type = "integer")))
    @SecurityRequirements
    @PostMapping("/token")
    public ResponseEntity<LoginResponse> issueToken(@RequestBody @Valid LoginRequest request) {
        return new ResponseEntity<>(authService.issueToken(request), HttpStatus.OK);
    }

    @Operation(
            summary = "Sign in with a session",
            description = "For the web app. Checks the email and password and starts a session: the response sets the "
                    + "`NEOBANK_SESSION` cookie and a new `XSRF-TOKEN` cookie. A customer keeps at most "
                    + "${security.session.max-per-customer} sessions; signing in ends the least recently used one past that. "
                    + "After ${security.lockout.max-failed-attempts} wrong passwords, sign-in is refused for "
                    + "${security.lockout.lock-duration} (a Login Lockout)."
    )
    @ApiResponse(responseCode = "204", description = "Signed in; the session cookie is set.")
    @ApiResponse(responseCode = "401", description = "Wrong email or password, or the customer is in a Login Lockout.")
    @ApiResponse(responseCode = "429", description = "Too many sign-in requests from this IP address. `Retry-After` gives the seconds to wait.",
            headers = @Header(name = "Retry-After", description = "Seconds to wait before retrying.", schema = @Schema(type = "integer")))
    @SecurityRequirements
    @PostMapping("/login")
    public ResponseEntity<Void> login(
            @RequestBody @Valid LoginRequest request,
            HttpServletRequest httpRequest,
            HttpServletResponse httpResponse
    ) {
        // Read before the password check: if the password changes in between, this session gets the old version and is ended
        long passwordVersion = passwordVersionService.currentVersionForLoginEmail(request.email());
        Authentication authentication = authService.authenticate(request);
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authentication);

        HttpSession existingSession = httpRequest.getSession(false);
        // Runs before the id rotates: the store keeps the session under its old id until the response is sent
        sessionService.enforceSessionLimit(authentication.getName(), existingSession == null ? null : existingSession.getId());

        // A session from before the login must not carry over (session fixation)
        if (existingSession != null) {
            httpRequest.changeSessionId();
        }
        securityContextRepository.saveContext(context, httpRequest, httpResponse);
        httpRequest.getSession().setAttribute(PasswordVersionService.SESSION_ATTRIBUTE, passwordVersion);
        // Setting null removes a user agent left from an earlier login on the same session
        String userAgent = httpRequest.getHeader(HttpHeaders.USER_AGENT);
        httpRequest.getSession().setAttribute(
                SessionService.USER_AGENT_ATTRIBUTE,
                userAgent == null || userAgent.length() <= MAX_USER_AGENT_LENGTH ? userAgent : userAgent.substring(0, MAX_USER_AGENT_LENGTH)
        );
        csrfTokenRepository.saveToken(csrfTokenRepository.generateToken(httpRequest), httpRequest, httpResponse);

        return ResponseEntity.noContent().build();
    }

    @Operation(
            summary = "List the customer's sessions",
            description = "The signed-in customer's sessions, the current one first, then the most recently active."
    )
    @ApiResponse(responseCode = "200", description = "The sessions.")
    @GetMapping("/sessions")
    public ResponseEntity<List<SessionResponse>> listSessions(Principal principal, HttpServletRequest httpRequest) {
        HttpSession session = httpRequest.getSession(false);
        return ResponseEntity.ok(sessionService.listSessions(principal.getName(), session == null ? null : session.getId()));
    }

    @Operation(
            summary = "End one session",
            description = "Ends one of the customer's sessions. Ending the current session signs this client out and clears its cookie."
    )
    @ApiResponse(responseCode = "204", description = "Session ended.")
    @ApiResponse(responseCode = "404", description = "The customer has no session with this id.")
    @DeleteMapping("/sessions/{id}")
    public ResponseEntity<Void> revokeSession(
            @Parameter(description = "The session id from the session list.") @PathVariable String id,
            Principal principal,
            HttpServletRequest httpRequest
    ) {
        HttpSession session = httpRequest.getSession(false);
        // Deleting the current session from the store would let the session filter save it again;
        // invalidating it ends it and clears the cookie
        if (session != null && SessionService.publicId(session.getId()).equals(id)) {
            session.invalidate();
        } else {
            sessionService.revokeSession(principal.getName(), id);
        }

        return ResponseEntity.noContent().build();
    }

    @Operation(
            summary = "End every other session",
            description = "Ends all of the customer's sessions except the one making this request. With a bearer token, ends them all."
    )
    @ApiResponse(responseCode = "204", description = "Other sessions ended.")
    @DeleteMapping("/sessions")
    public ResponseEntity<Void> revokeOtherSessions(Principal principal, HttpServletRequest httpRequest) {
        HttpSession session = httpRequest.getSession(false);
        sessionService.revokeOtherSessions(principal.getName(), session == null ? null : session.getId());

        return ResponseEntity.noContent().build();
    }

    @Operation(
            summary = "Get a CSRF token",
            description = "Sets the `XSRF-TOKEN` cookie. Requests with the session cookie that change data must send "
                    + "its value in the `X-XSRF-TOKEN` header. Call this before signing in."
    )
    @ApiResponse(responseCode = "204", description = "The `XSRF-TOKEN` cookie is set.")
    @SecurityRequirements
    @GetMapping("/csrf")
    public ResponseEntity<Void> csrf(@Parameter(hidden = true) CsrfToken csrfToken) {
        // The token is loaded lazily; reading it writes the XSRF-TOKEN cookie
        csrfToken.getToken();
        return ResponseEntity.noContent().build();
    }
}
