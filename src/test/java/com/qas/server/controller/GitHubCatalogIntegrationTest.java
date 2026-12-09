package com.qas.server.controller;

import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
import com.qas.server.client.GitHubApiClient;
import com.qas.server.dto.GitHubInstallationResponse;
import com.qas.server.dto.GitHubRepositoryResponse;
import com.qas.server.exception.GitHubIntegrationException;
import com.qas.server.repository.MemberRepository;
import com.qas.server.repository.GitHubInstallationRepository;
import com.qas.server.service.GitHubCatalogService;
import com.qas.server.service.GitHubInstallationStateService;
import com.qas.server.service.MemberService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.core.user.OAuth2User;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.OAuth2LoginRequestPostProcessor;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {"app.github.client-id=test-client", "app.github.client-secret=test-secret",
        "app.github.app-id=42", "app.github.slug=qa-test", "app.frontend.base-url=http://localhost:3000"})
@AutoConfigureMockMvc
@TestPropertySource(locations = "classpath:database-test.properties")
class GitHubCatalogIntegrationTest {
    private static final String BASE = "/api/github/installations";
    @Autowired MockMvc mvc;
    @Autowired MemberService members;
    @Autowired MemberRepository memberRepository;
    @Autowired GitHubInstallationRepository gitHubInstallationRepository;
    @Autowired GitHubCatalogService catalog;
    @Autowired GitHubInstallationStateService states;
    @MockitoBean GitHubApiClient github;

    @BeforeEach void registerMembers() {
        gitHubInstallationRepository.deleteAll();
        memberRepository.deleteAll();
        members.saveGitHubMember(201, "alice", "Alice", "");
        members.saveGitHubMember(202, "bob", "Bob", "");
    }

    @Test void allPagesAndSelectionSurviveLogoutWithoutMoreGitHubCalls() throws Exception {
        List<Map<String, Object>> rows = IntStream.rangeClosed(1, 31).mapToObj(i -> repository(i)).toList();
        givenCatalog(101, rows);
        MockHttpSession session = new MockHttpSession();
        mvc.perform(get(BASE).session(session).with(user(201)))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value(101));
        mvc.perform(get(BASE + "/101/repositories").param("page", "2").session(session).with(user(201)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalCount").value(31))
                .andExpect(jsonPath("$.repositories.length()").value(1))
                .andExpect(jsonPath("$.repositories[0].id").value(31));
        select(201, 101, 31);
        mvc.perform(post("/api/auth/logout").session(session).with(user(201)).with(csrf()))
                .andExpect(status().isNoContent());
        assertTrue(session.isInvalid());
        verify(github, times(1)).fetchInstallationsPage(eq(1), any());
        verify(github, times(1)).fetchRepositoriesPage(eq(101L), eq(1), any());
        verify(github, times(1)).fetchRepositoriesPage(eq(101L), eq(2), any());
        clearInvocations(github);

        mvc.perform(get(BASE).session(new MockHttpSession()).with(user(201)))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value(101));
        mvc.perform(get(BASE + "/selection").with(user(201)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.installationId").value(101))
                .andExpect(jsonPath("$.repositoryId").value(31));
        mvc.perform(get(BASE + "/101/repositories").with(user(201)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.repositories.length()").value(30));
        mvc.perform(get(BASE + "/101/repositories").param("page", "3").with(user(201)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalCount").value(31))
                .andExpect(jsonPath("$.repositories").isEmpty());
        verifyNoInteractions(github);
    }

    @Test void anEmptyCatalogIsSavedAndOnlyExplicitRefreshFetchesAgain() throws Exception {
        when(github.fetchInstallationsPage(eq(1), any())).thenReturn(Map.of("installations", List.of()));
        mvc.perform(get(BASE).with(user(201))).andExpect(status().isOk()).andExpect(content().json("[]"));
        mvc.perform(get(BASE).with(user(201))).andExpect(status().isOk()).andExpect(content().json("[]"));
        mvc.perform(get(BASE + "/101/repositories").with(user(201))).andExpect(status().isForbidden());
        verify(github, times(1)).fetchInstallationsPage(eq(1), any());

        givenCatalog(101, List.of(repository(1)));
        mvc.perform(post(BASE + "/refresh").with(user(201)).with(csrf()))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].id").value(101));
        mvc.perform(get(BASE + "/101/repositories").with(user(201)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.repositories[0].id").value(1));
        verify(github, times(2)).fetchInstallationsPage(eq(1), any());
    }

    @Test void sharedInstallationsStillHaveSeparateRepositoryAccessAndSelectionPerMember() throws Exception {
        when(github.fetchInstallationsPage(eq(1), any()))
                .thenReturn(Map.of("installations", List.of(installation(101))));
        when(github.fetchRepositoriesPage(eq(101L), eq(1), any())).thenAnswer(invocation -> {
            Authentication authentication = invocation.getArgument(2);
            OAuth2User user = (OAuth2User) authentication.getPrincipal();
            long id = ((Number) user.getAttribute("id")).longValue();
            return Map.of("total_count", 1, "repositories", List.of(repository(id == 201 ? 1 : 2)));
        });
        mvc.perform(get(BASE).with(user(201))).andExpect(status().isOk());
        mvc.perform(get(BASE).with(user(202))).andExpect(status().isOk());
        select(201, 101, 1);
        mvc.perform(get(BASE + "/101/repositories").with(user(202)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.repositories.length()").value(1))
                .andExpect(jsonPath("$.repositories[0].id").value(2));
        mvc.perform(post(BASE + "/selection").with(user(202)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(selection(101, 1)))
                .andExpect(status().isForbidden());
        mvc.perform(get(BASE + "/999/repositories").with(user(202))).andExpect(status().isForbidden());
        mvc.perform(post(BASE + "/selection").with(user(202)).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(selection(999, 2)))
                .andExpect(status().isForbidden());
        mvc.perform(get(BASE + "/selection").with(user(202)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.installationId").isEmpty())
                .andExpect(jsonPath("$.repositoryId").isEmpty());
        mvc.perform(get(BASE + "/selection").with(user(201)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.repositoryId").value(1));
    }

    @Test void refreshKeepsValidSelectionAndClearsRemovedRepositoriesOrInstallations() throws Exception {
        givenCatalog(101, List.of(repository(1)));
        mvc.perform(get(BASE).with(user(201))).andExpect(status().isOk());
        select(201, 101, 1);
        Map<String, Object> renamed = Map.of("id", 1L, "full_name", "owner/renamed",
                "private", false, "html_url", "https://github.com/owner/renamed");
        givenCatalog(101, List.of(renamed));
        mvc.perform(post(BASE + "/refresh").with(user(201)).with(csrf())).andExpect(status().isOk());
        mvc.perform(get(BASE + "/selection").with(user(201)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.repositoryId").value(1));
        mvc.perform(get(BASE + "/101/repositories").with(user(201)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.repositories[0].fullName").value("owner/renamed"))
                .andExpect(jsonPath("$.repositories[0].privateRepository").value(false));

        givenCatalog(101, List.of(repository(2)));
        mvc.perform(post(BASE + "/refresh").with(user(201)).with(csrf())).andExpect(status().isOk());
        mvc.perform(get(BASE + "/selection").with(user(201)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.installationId").isEmpty())
                .andExpect(jsonPath("$.repositoryId").isEmpty());
        select(201, 101, 2);
        when(github.fetchInstallationsPage(eq(1), any())).thenReturn(Map.of("installations", List.of()));
        mvc.perform(post(BASE + "/refresh").with(user(201)).with(csrf()))
                .andExpect(status().isOk()).andExpect(content().json("[]"));
        mvc.perform(get(BASE + "/101/repositories").with(user(201))).andExpect(status().isForbidden());
        mvc.perform(get(BASE + "/selection").with(user(201)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.repositoryId").isEmpty());
    }

    @Test void failedRemoteRefreshPreservesTheWholePreviousCatalogAndSelection() throws Exception {
        givenCatalog(101, List.of(repository(1)));
        mvc.perform(get(BASE).with(user(201))).andExpect(status().isOk());
        select(201, 101, 1);
        when(github.fetchInstallationsPage(eq(1), any()))
                .thenReturn(Map.of("installations", List.of(installation(101), installation(102))));
        when(github.fetchRepositoriesPage(eq(101L), eq(1), any()))
                .thenReturn(Map.of("total_count", 1, "repositories", List.of(repository(2))));
        when(github.fetchRepositoriesPage(eq(102L), eq(1), any()))
                .thenThrow(new GitHubIntegrationException(502, "GitHub에 연결할 수 없습니다."));
        mvc.perform(post(BASE + "/refresh").with(user(201)).with(csrf())).andExpect(status().isBadGateway());
        clearInvocations(github);
        mvc.perform(get(BASE).with(user(201)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1));
        mvc.perform(get(BASE + "/101/repositories").with(user(201)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.repositories[0].id").value(1));
        mvc.perform(get(BASE + "/selection").with(user(201)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.repositoryId").value(1));
        verifyNoInteractions(github);
    }

    @Test void failedDatabaseReplacementRollsBackDeletedRowsAndSelectionChanges() throws Exception {
        givenCatalog(101, List.of(repository(1)));
        mvc.perform(get(BASE).with(user(201))).andExpect(status().isOk());
        select(201, 101, 1);
        long memberId = members.getByGitHubId(201).getId();
        GitHubRepositoryResponse duplicate = new GitHubRepositoryResponse(2, "owner/repo", true, "https://github.com/owner/repo");
        GitHubCatalogService.InstallationSnapshot snapshot = new GitHubCatalogService.InstallationSnapshot(
                new GitHubInstallationResponse(101, "owner", "User", "selected"), List.of(duplicate, duplicate));
        assertThrows(DataIntegrityViolationException.class, () -> catalog.replace(memberId, List.of(snapshot)));
        mvc.perform(get(BASE + "/101/repositories").with(user(201)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.repositories[0].id").value(1));
        mvc.perform(get(BASE + "/selection").with(user(201)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.repositoryId").value(1));
    }

    @Test void callbackRefreshesSavedCatalogAndDoesNotTrustAStaleInstallation() throws Exception {
        givenCatalog(101, List.of(repository(1)));
        mvc.perform(get(BASE).with(user(201))).andExpect(status().isOk());
        select(201, 101, 1);
        when(github.fetchInstallationsPage(eq(1), any())).thenReturn(Map.of("installations", List.of()));
        MockHttpSession session = new MockHttpSession();
        String state = states.issue(session);
        mvc.perform(get(BASE + "/callback").session(session).with(user(201)).param("state", state)
                        .param("installation_id", "101").param("setup_action", "install"))
                .andExpect(redirectedUrl("http://localhost:3000/?installation=unverified"));
        mvc.perform(get(BASE).with(user(201))).andExpect(status().isOk()).andExpect(content().json("[]"));
        mvc.perform(get(BASE + "/selection").with(user(201)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.repositoryId").isEmpty());
        verify(github, times(2)).fetchInstallationsPage(eq(1), any());
    }

    @Test void newEndpointsRequireAuthenticationCsrfAndValidIds() throws Exception {
        mvc.perform(get(BASE + "/selection")).andExpect(status().isUnauthorized());
        mvc.perform(post(BASE + "/refresh").with(csrf())).andExpect(status().isUnauthorized());
        mvc.perform(post(BASE + "/selection").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content(selection(101, 1))).andExpect(status().isUnauthorized());
        mvc.perform(post(BASE + "/refresh").with(user(201))).andExpect(status().isForbidden());
        mvc.perform(post(BASE + "/selection").with(user(201)).contentType(MediaType.APPLICATION_JSON)
                        .content(selection(101, 1))).andExpect(status().isForbidden());
        mvc.perform(post(BASE + "/selection").with(user(201)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content(selection(0, 1))).andExpect(status().isBadRequest());
        mvc.perform(post(BASE + "/selection").with(user(201)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"installationId\":101}")).andExpect(status().isBadRequest());
        mvc.perform(get(BASE + "/101/repositories").param("page", "0").with(user(201)))
                .andExpect(status().isBadRequest());
        mvc.perform(get(BASE + "/101/repositories").param("page", "10001").with(user(201)))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(github);
    }

    private void givenCatalog(long installationId, List<Map<String, Object>> rows) {
        when(github.fetchInstallationsPage(eq(1), any()))
                .thenReturn(Map.of("installations", List.of(installation(installationId))));
        when(github.fetchRepositoriesPage(eq(installationId), anyInt(), any())).thenAnswer(invocation -> {
            int page = invocation.getArgument(1);
            int from = Math.min((page - 1) * 30, rows.size());
            return Map.of("total_count", rows.size(), "repositories", rows.subList(from, Math.min(from + 30, rows.size())));
        });
    }

    private void select(long githubId, long installationId, long repositoryId) throws Exception {
        mvc.perform(post(BASE + "/selection").with(user(githubId)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content(selection(installationId, repositoryId)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.installationId").value(installationId))
                .andExpect(jsonPath("$.repositoryId").value(repositoryId));
    }

    private static OAuth2LoginRequestPostProcessor user(long githubId) {
        return oauth2Login().attributes(attributes -> attributes.put("id", githubId));
    }

    private static String selection(long installationId, long repositoryId) {
        return "{\"installationId\":" + installationId + ",\"repositoryId\":" + repositoryId + "}";
    }

    private static Map<String, Object> installation(long id) {
        return Map.of("id", id, "app_id", 42, "account", Map.of("login", "owner", "type", "User"),
                "repository_selection", "selected");
    }

    private static Map<String, Object> repository(long id) {
        String name = "owner/repo-%03d".formatted(id);
        return Map.of("id", id, "full_name", name, "private", true, "html_url", "https://github.com/" + name);
    }
}
