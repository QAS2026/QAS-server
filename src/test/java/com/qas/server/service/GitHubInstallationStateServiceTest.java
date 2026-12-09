package com.qas.server.service;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpSession;
import static org.junit.jupiter.api.Assertions.*;

class GitHubInstallationStateServiceTest {
    @Test void stateIsBoundToSessionAndSingleUse() {
        GitHubInstallationStateService service = new GitHubInstallationStateService();
        MockHttpSession session = new MockHttpSession();
        String state = service.issue(session);
        assertFalse(service.consume(new MockHttpSession(), state));
        assertTrue(service.consume(session, state));
        assertFalse(service.consume(session, state));
    }
    @Test void expiredStateFailsClosed() {
        GitHubInstallationStateService service = new GitHubInstallationStateService();
        MockHttpSession session = new MockHttpSession();
        session.setAttribute(GitHubInstallationStateService.class.getName(),
                new GitHubInstallationStateService.Pending("expired", java.time.Instant.now().minusSeconds(601)));
        assertFalse(service.consume(session, "expired"));
    }
    @Test void missingAndMismatchedStateFailClosed() {
        GitHubInstallationStateService service = new GitHubInstallationStateService();
        MockHttpSession session = new MockHttpSession();
        service.issue(session);
        assertFalse(service.consume(session, null));
        assertFalse(service.consume(null, "anything"));
    }
}
