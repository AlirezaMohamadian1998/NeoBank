package com.neobank.neobank.auth;

import com.neobank.neobank.auth.dto.SessionResponse;
import lombok.RequiredArgsConstructor;
import org.jspecify.annotations.Nullable;
import org.springframework.session.FindByIndexNameSessionRepository;
import org.springframework.session.Session;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;
import java.util.Comparator;
import java.util.List;

@Service
@RequiredArgsConstructor
public class SessionService {

    static final String USER_AGENT_ATTRIBUTE = "userAgent";

    private final FindByIndexNameSessionRepository<? extends Session> sessionRepository;

    public List<SessionResponse> listSessions(String email, @Nullable String currentSessionId) {
        return sessionRepository.findByPrincipalName(email).values().stream()
                .map(session -> new SessionResponse(
                        publicId(session.getId()),
                        session.getAttribute(USER_AGENT_ATTRIBUTE),
                        session.getCreationTime(),
                        session.getLastAccessedTime(),
                        session.getId().equals(currentSessionId)
                ))
                .sorted(Comparator.comparing(SessionResponse::current, Comparator.reverseOrder())
                        .thenComparing(SessionResponse::lastActiveAt, Comparator.reverseOrder()))
                .toList();
    }

    // The raw id is the session cookie's value, so responses only ever carry its hash
    public static String publicId(String sessionId) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(sessionId.getBytes(StandardCharsets.UTF_8));

            return Base64.getUrlEncoder().withoutPadding().encodeToString(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
