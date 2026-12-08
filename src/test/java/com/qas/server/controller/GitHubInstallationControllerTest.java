package com.qas.server.controller;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import com.qas.server.entity.Member;
import com.qas.server.client.GitHubApiClient;
import com.qas.server.service.GitHubInstallationStateService;
import com.qas.server.service.MemberService;
import com.qas.server.repository.MemberRepository;
import com.qas.server.repository.GitHubInstallationRepository;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.hamcrest.Matchers.*;

@SpringBootTest(properties={"app.github.client-id=test-client", "app.github.client-secret=test-secret", "app.github.app-id=42", "app.github.slug=qa-test", "app.frontend.base-url=http://localhost:3000"})
@AutoConfigureMockMvc
@TestPropertySource(locations = "classpath:database-test.properties")
class GitHubInstallationControllerTest {
    @Autowired MockMvc mvc;
    @Autowired GitHubInstallationStateService states;
    @Autowired MemberService members;
    @Autowired MemberRepository memberRepository;
    @Autowired GitHubInstallationRepository gitHubInstallationRepository;
    @MockitoBean GitHubApiClient github;

    @BeforeEach void registerMember() {
        gitHubInstallationRepository.deleteAll();
        memberRepository.deleteAll();
        members.saveGitHubMember(1, "octocat", "Octocat", "");
    }

    @Test void configuredFrontendCanSendCredentialedApiRequests() throws Exception {
        mvc.perform(options("/api/github/installations/start")
                        .header("Origin", "http://localhost:3000")
                        .header("Access-Control-Request-Method", "POST")
                        .header("Access-Control-Request-Headers", "X-CSRF-TOKEN"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:3000"))
                .andExpect(header().string("Access-Control-Allow-Credentials", "true"));
    }

    @Test void untrustedFrontendCannotReadApiResponses() throws Exception {
        mvc.perform(get("/api/csrf").header("Origin", "https://untrusted.example"))
                .andExpect(status().isForbidden())
                .andExpect(header().doesNotExist("Access-Control-Allow-Origin"));
    }

    @Test void anonymousCanReadCsrfTokenButNotPrivateApis() throws Exception {
        mvc.perform(get("/api/csrf")).andExpect(status().isOk())
                .andExpect(jsonPath("$.token", not(emptyString())))
                .andExpect(jsonPath("$.headerName").value("X-CSRF-TOKEN"));
        mvc.perform(get("/api/me")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/github/installations")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/github/installations/start").with(csrf())).andExpect(status().isUnauthorized());
    }
    @Test void loginUsesAppClientAndPkce() throws Exception {
        mvc.perform(get("/api/auth/login"))
                .andExpect(status().isFound())
                .andExpect(redirectedUrl("/oauth2/authorization/github"));
        mvc.perform(get("/oauth2/authorization/github"))
                .andExpect(status().is3xxRedirection())
                .andExpect(header().string("Location", allOf(containsString("client_id=test-client"),
                        containsString("state="), containsString("code_challenge="), containsString("code_challenge_method=S256"),
                        containsString("redirect_uri=http://localhost/login/oauth2/code/github"))));
    }
    @Test void installAndLogoutRequireCsrf() throws Exception {
        mvc.perform(post("/api/github/installations/start").with(oauth2Login())).andExpect(status().isForbidden());
        mvc.perform(post("/api/auth/logout").with(oauth2Login())).andExpect(status().isForbidden());
        mvc.perform(post("/api/auth/logout").with(oauth2Login()).with(csrf())).andExpect(status().isNoContent());
    }
    @Test void profileReturnsOnlyPublicFields() throws Exception {
        Member member = members.saveGitHubMember(1, "octocat", "Octocat", "");
        mvc.perform(get("/api/me").with(oauth2Login().attributes(a -> {
            a.put("id", 1); a.put("login", "old-octocat"); a.put("email", "private@example.com");
        }))).andExpect(status().isOk()).andExpect(jsonPath("$.id").value(1))
                .andExpect(jsonPath("$.login").value("octocat"))
                .andExpect(jsonPath("$.memberId").value(member.getId()))
                .andExpect(jsonPath("$.email").doesNotExist()).andExpect(jsonPath("$.accessToken").doesNotExist());
    }
    @Test void installStartsWithServerGeneratedState() throws Exception {
        mvc.perform(post("/api/github/installations/start").with(oauth2Login()).with(csrf()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.url", startsWith("https://github.com/apps/qa-test/installations/new?state=")));
    }
    @Test void callbackVerifiesInstallationAndRejectsReplay() throws Exception {
        MockHttpSession session = new MockHttpSession();
        String state = states.issue(session);
        Map<String, Object> installation = Map.of("id", 101L, "app_id", 42,
                "account", Map.of("login", "octocat", "type", "User"), "repository_selection", "selected");
        when(github.fetchInstallationsPage(eq(1), any()))
                .thenReturn(Map.of("installations", List.of(installation)));
        when(github.fetchRepositoriesPage(eq(101L), eq(1), any()))
                .thenReturn(Map.of("total_count", 0, "repositories", List.of()));
        mvc.perform(get("/api/github/installations/callback").session(session).with(oauth2Login().attributes(a -> a.put("id", 1)))
                        .param("state", state).param("installation_id", "101").param("setup_action", "install"))
                .andExpect(redirectedUrl("http://localhost:3000/?installation=success"));
        mvc.perform(get("/api/github/installations/callback").session(session).with(oauth2Login().attributes(a -> a.put("id", 1)))
                        .param("state", state).param("installation_id", "101").param("setup_action", "install"))
                .andExpect(redirectedUrl("http://localhost:3000/?installation=invalid-state"));
        verify(github, times(1)).fetchInstallationsPage(eq(1), any());
    }
    @Test void cannotClaimAnotherUsersInstallation() throws Exception {
        MockHttpSession session = new MockHttpSession();
        String state = states.issue(session);
        when(github.fetchInstallationsPage(eq(1), any())).thenReturn(Map.of("installations", List.of()));
        mvc.perform(get("/api/github/installations/callback").session(session).with(oauth2Login().attributes(a -> a.put("id", 1)))
                        .param("state", state).param("installation_id", "999").param("setup_action", "install"))
                .andExpect(redirectedUrl("http://localhost:3000/?installation=unverified"));
    }
    @Test void pendingOrganizationApprovalIsNotSuccess() throws Exception {
        MockHttpSession session = new MockHttpSession();
        String state = states.issue(session);
        mvc.perform(get("/api/github/installations/callback").session(session).with(oauth2Login())
                        .param("state", state).param("setup_action", "request"))
                .andExpect(redirectedUrl("http://localhost:3000/?installation=pending"));
        verifyNoInteractions(github);
    }
}
