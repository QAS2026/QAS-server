package com.qas.server.service;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.*;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.client.*;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.core.*;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import com.qas.server.config.GitHubProperties;
import com.qas.server.config.FrontendProperties;
import com.qas.server.client.GitHubApiClient;
import com.qas.server.exception.GitHubIntegrationException;
import com.qas.server.dto.GitHubRepositoryPageResponse;
import com.qas.server.entity.Member;
import org.springframework.security.oauth2.core.user.OAuth2User;
import org.mockito.ArgumentCaptor;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.any;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

class GitHubInstallationServiceTest {
    GitHubInstallationService installationService;
    MockRestServiceServer server;
    Authentication authentication = mock(Authentication.class);
    GitHubCatalogService catalog = mock(GitHubCatalogService.class);
    @BeforeEach void setup() {
        RestClient.Builder builder = RestClient.builder().baseUrl("https://api.github.com");
        server = MockRestServiceServer.bindTo(builder).build();
        OAuth2AuthorizedClientManager manager = mock(OAuth2AuthorizedClientManager.class);
        ClientRegistration registration = ClientRegistration.withRegistrationId("github").clientId("client").clientSecret("secret")
                .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE).redirectUri("http://localhost/callback")
                .authorizationUri("https://github.com/login/oauth/authorize").tokenUri("https://github.com/login/oauth/access_token")
                .userInfoUri("https://api.github.com/user").userNameAttributeName("id").build();
        OAuth2AccessToken token = new OAuth2AccessToken(OAuth2AccessToken.TokenType.BEARER, "server-only-token", Instant.now(), Instant.now().plusSeconds(3600));
        when(manager.authorize(any())).thenReturn(new OAuth2AuthorizedClient(registration, "test-user", token));
        OAuth2User user = mock(OAuth2User.class);
        when(user.getAttributes()).thenReturn(Map.of("id", 1));
        when(authentication.getPrincipal()).thenReturn(user);
        MemberService members = mock(MemberService.class);
        Member member = mock(Member.class);
        when(member.getId()).thenReturn(1L);
        when(members.getByGitHubId(1)).thenReturn(member);
        installationService = new GitHubInstallationService(new GitHubApiClient(builder.build(), manager),
                new GitHubProperties("client", "secret", "42", "qa-test"), new GitHubInstallationStateService(),
                new FrontendProperties("http://localhost:3000"), members, catalog);
    }
    @AfterEach void verifyRequests() { server.verify(); }
    @Test void filtersOtherAppsAndSuspendedInstallations() {
        server.expect(requestTo("https://api.github.com/user/installations?per_page=100&page=1"))
                .andExpect(header("Authorization", "Bearer server-only-token"))
                .andRespond(withSuccess("""
                  {"installations":[
                    {"id":101,"app_id":42,"account":{"login":"octocat","type":"User"},"repository_selection":"selected","suspended_at":null},
                    {"id":102,"app_id":99,"account":{},"suspended_at":null},
                    {"id":103,"app_id":42,"account":{},"suspended_at":"2026-01-01"}]}
                  """, MediaType.APPLICATION_JSON));
        server.expect(requestTo("https://api.github.com/user/installations/101/repositories?per_page=30&page=1"))
                .andRespond(withSuccess("{\"total_count\":0,\"repositories\":[]}", MediaType.APPLICATION_JSON));
        installationService.refresh(authentication);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<GitHubCatalogService.InstallationSnapshot>> snapshots = ArgumentCaptor.forClass(List.class);
        verify(catalog).replace(eq(1L), snapshots.capture());
        assertEquals(1, snapshots.getValue().size());
        assertEquals(101, snapshots.getValue().getFirst().installation().id());
    }
    @Test void cachedRepositoryPagesDoNotCallGitHub() {
        when(catalog.isInitialized(1)).thenReturn(true);
        GitHubRepositoryPageResponse page = new GitHubRepositoryPageResponse(0, 2, List.of());
        when(catalog.getRepositories(1, 101, 2)).thenReturn(page);
        assertEquals(page, installationService.getRepositories(101, 2, authentication));
    }
    @Test void revokedTokenReturnsReauthenticationWithoutLeakingGitHubResponse() {
        server.expect(anything()).andRespond(withUnauthorizedRequest());
        GitHubIntegrationException error = assertThrows(GitHubIntegrationException.class, () -> installationService.getInstallations(authentication));
        assertEquals(401, error.getStatus()); assertFalse(error.getMessage().contains("server-only-token"));
        verify(catalog, never()).replace(anyLong(), anyList());
    }
    @Test void failedRepositoryRefreshDoesNotReplaceSavedCatalog() {
        server.expect(anything()).andRespond(withSuccess("""
                {"installations":[{"id":101,"app_id":42,"account":{"login":"octocat","type":"User"},
                "repository_selection":"selected"}]}
                """, MediaType.APPLICATION_JSON));
        server.expect(anything()).andRespond(withServerError());
        assertThrows(GitHubIntegrationException.class, () -> installationService.refresh(authentication));
        verify(catalog, never()).replace(anyLong(), anyList());
    }
}
