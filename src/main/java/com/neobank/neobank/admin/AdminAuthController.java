package com.neobank.neobank.admin;

import com.neobank.neobank.auth.SessionService;
import com.neobank.neobank.auth.dto.LoginRequest;
import com.neobank.neobank.auth.dto.LoginResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Admin authentication", description = "Signing in as an Admin. Admins are set in config and are not "
        + "Customers: an Admin can only call `/api/admin/**`, and a Customer gets 403 there. Sign out with "
        + "`POST /api/auth/logout`, as Customers do.")
@RestController
@RequestMapping("/api/admin/auth")
@RequiredArgsConstructor
public class AdminAuthController {

    private final AdminAuthService adminAuthService;

    private final AdminCredentials adminCredentials;

    private final SessionService sessionService;

    @Operation(
            summary = "Get an Admin bearer token",
            description = "For API clients. Checks an Admin's email and password and returns a bearer token, valid for "
                    + "${security.jwt.access-token-ttl}, to send as `Authorization: Bearer <token>`. A new password in "
                    + "config ends the Admin's older tokens. Needs no CSRF header."
    )
    @ApiResponse(responseCode = "200", description = "Signed in.")
    @ApiResponse(responseCode = "401", description = "Wrong email or password, or the Admin is in a Login Lockout.")
    @ApiResponse(responseCode = "429", description = "Too many sign-in requests from this IP address. `Retry-After` gives the seconds to wait.",
            headers = @Header(name = "Retry-After", description = "Seconds to wait before retrying.", schema = @Schema(type = "integer")))
    @SecurityRequirements
    @PostMapping("/token")
    public ResponseEntity<LoginResponse> issueToken(@RequestBody @Valid LoginRequest request) {
        return new ResponseEntity<>(adminAuthService.issueToken(request), HttpStatus.OK);
    }

    @Operation(
            summary = "Sign in as an Admin with a session",
            description = "For the web app. Checks an Admin's email and password and starts a session: the response "
                    + "sets the `NEOBANK_SESSION` cookie and a new `XSRF-TOKEN` cookie. An Admin keeps at most "
                    + "${security.session.max-per-customer} sessions. After ${security.lockout.max-failed-attempts} "
                    + "wrong passwords, sign-in is refused for ${security.lockout.lock-duration} (a Login Lockout). "
                    + "A new password in config ends the Admin's older sessions."
    )
    @ApiResponse(responseCode = "204", description = "Signed in; the session cookie is set.")
    @ApiResponse(responseCode = "401", description = "Wrong email or password, or the Admin is in a Login Lockout.")
    @ApiResponse(responseCode = "429", description = "Too many sign-in requests from this IP address. `Retry-After` gives the seconds to wait.",
            headers = @Header(name = "Retry-After", description = "Seconds to wait before retrying.", schema = @Schema(type = "integer")))
    @SecurityRequirements
    @PostMapping("/login")
    public ResponseEntity<Void> login(
            @RequestBody @Valid LoginRequest request,
            HttpServletRequest httpRequest,
            HttpServletResponse httpResponse
    ) {
        long passwordVersion = adminCredentials.passwordVersion(AdminCredentials.principalName(request.email().trim()));
        sessionService.startSession(adminAuthService.authenticate(request), passwordVersion, httpRequest, httpResponse);

        return ResponseEntity.noContent().build();
    }
}
