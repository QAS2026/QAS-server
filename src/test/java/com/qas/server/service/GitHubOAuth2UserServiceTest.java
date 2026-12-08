package com.qas.server.service;

import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.userinfo.OAuth2UserRequest;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.OAuth2AccessToken;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

class GitHubOAuth2UserServiceTest {
    MemberService members;
    GitHubOAuth2UserService users;
    MockRestServiceServer github;

    @BeforeEach void setup() {
        members = mock(MemberService.class);
        users = new GitHubOAuth2UserService(members);
        RestTemplate rest = new RestTemplate();
        users.setRestOperations(rest);
        github = MockRestServiceServer.createServer(rest);
    }

    @ParameterizedTest
    @ValueSource(strings = {"{\"id\": -1, \"login\": \"octocat\"}", "{\"id\": 1, \"login\": \"\"}",
            "{\"id\": \"not-a-number\", \"login\": \"octocat\"}", "{\"id\": 1, \"login\": 123}"})
    void invalidProfileCannotCreateMember(String body) {
        expectProfile(body);
        OAuth2AuthenticationException error = assertThrows(OAuth2AuthenticationException.class, () -> users.loadUser(request()));
        assertEquals("invalid_user_info_response", error.getError().getErrorCode());
        verifyNoInteractions(members);
        github.verify();
    }

    @Test void databaseFailureRejectsAuthenticationWithoutLeakingDetails() {
        expectProfile("{\"id\": 1, \"login\": \"octocat\"}");
        when(members.saveGitHubMember(anyLong(), anyString(), anyString(), anyString()))
                .thenThrow(new DataAccessResourceFailureException("private-database-connection-details"));
        OAuth2AuthenticationException error = assertThrows(OAuth2AuthenticationException.class, () -> users.loadUser(request()));
        assertEquals("member_persistence_failed", error.getError().getErrorCode());
        assertFalse(error.getMessage().contains("private-database"));
        assertNull(error.getCause());
        github.verify();
    }

    @Test void conflictingMemberInsertRejectsAuthenticationWithoutLeakingDetails() {
        expectProfile("{\"id\": 1, \"login\": \"octocat\"}");
        when(members.saveGitHubMember(anyLong(), anyString(), anyString(), anyString()))
                .thenThrow(new DataIntegrityViolationException("private-unique-constraint-details"));
        OAuth2AuthenticationException error = assertThrows(OAuth2AuthenticationException.class, () -> users.loadUser(request()));
        assertEquals("member_persistence_failed", error.getError().getErrorCode());
        assertFalse(error.getMessage().contains("private-unique-constraint"));
        assertNull(error.getCause());
        verify(members, times(1)).saveGitHubMember(anyLong(), anyString(), anyString(), anyString());
        github.verify();
    }

    @Test void deniedGitHubRequestCannotCreateMember() {
        github.expect(requestTo("https://api.github.com/user")).andRespond(withUnauthorizedRequest());
        assertThrows(OAuth2AuthenticationException.class, () -> users.loadUser(request()));
        verifyNoInteractions(members);
        github.verify();
    }

    private void expectProfile(String body) {
        github.expect(requestTo("https://api.github.com/user")).andRespond(withSuccess(body, MediaType.APPLICATION_JSON));
    }

    private OAuth2UserRequest request() {
        ClientRegistration registration = ClientRegistration.withRegistrationId("github").clientId("test-client")
                .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                .redirectUri("http://localhost/login/oauth2/code/github")
                .authorizationUri("https://github.com/login/oauth/authorize")
                .tokenUri("https://github.com/login/oauth/access_token")
                .userInfoUri("https://api.github.com/user").userNameAttributeName("id").build();
        Instant now = Instant.now();
        return new OAuth2UserRequest(registration,
                new OAuth2AccessToken(OAuth2AccessToken.TokenType.BEARER, "test-access-token", now, now.plusSeconds(3600)));
    }
}
