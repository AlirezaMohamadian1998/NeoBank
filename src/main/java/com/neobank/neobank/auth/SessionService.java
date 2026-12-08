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

    private final SessionProperties properties;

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

    public void revokeSession(String email, String publicId) {
        String sessionId = sessionRepository.findByPrincipalName(email).keySet().stream()
                .filter(id -> publicId(id).equals(publicId))
                .findFirst()
                .orElseThrow(() -> new SessionNotFoundException("Session not found"));

        sessionRepository.deleteById(sessionId);
    }

    public void revokeOtherSessions(String email, @Nullable String currentSessionId) {
        sessionRepository.findByPrincipalName(email).keySet().stream()
                .filter(id -> !id.equals(currentSessionId))
                .forEach(sessionRepository::deleteById);
    }

    // Keeps max - 1 sessions: the new login's session isn't saved yet and takes the last slot
    // shortcut: two logins at the same moment each leave one slot, so briefly there can be one session over the cap;
    // add a per-customer lock if the cap must be exact
    public void enforceSessionLimit(String email, @Nullable String currentSessionId) {
        sessionRepository.findByPrincipalName(email).values().stream()
                .filter(session -> !session.getId().equals(currentSessionId))
                .sorted(Comparator.comparing(Session::getLastAccessedTime, Comparator.reverseOrder()))
                .skip(properties.maxPerCustomer() - 1)
                .forEach(session -> sessionRepository.deleteById(session.getId()));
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
