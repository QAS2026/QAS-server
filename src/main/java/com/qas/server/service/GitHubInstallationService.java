package com.qas.server.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import jakarta.servlet.http.HttpSession;
import com.qas.server.client.GitHubApiClient;
import com.qas.server.config.GitHubProperties;
import com.qas.server.config.FrontendProperties;
import com.qas.server.dto.GitHubInstallationResponse;
import com.qas.server.dto.GitHubRepositoryResponse;
import com.qas.server.dto.GitHubRepositoryPageResponse;
import com.qas.server.dto.GitHubSelectionRequest;
import com.qas.server.dto.GitHubSelectionResponse;
import com.qas.server.exception.GitHubIntegrationException;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataAccessException;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.core.user.OAuth2User;
import org.springframework.stereotype.Service;
import org.springframework.transaction.TransactionException;

@Service
@RequiredArgsConstructor
public class GitHubInstallationService {
    private static final int INSTALLATIONS_PER_PAGE = 100;
    private static final int MAX_INSTALLATION_PAGES = 100;
    private static final int MAX_REPOSITORY_PAGES = 10000;
    private final GitHubApiClient gitHubApiClient;
    private final GitHubProperties gitHubProperties;
    private final GitHubInstallationStateService installationStateService;
    private final FrontendProperties frontendProperties;
    private final MemberService members;
    private final GitHubCatalogService catalog;

    public List<GitHubInstallationResponse> getInstallations(Authentication authentication) {
        long memberId = getMemberId(authentication);
        ensureInitialized(memberId, authentication);
        return catalog.getInstallations(memberId);
    }

    public List<GitHubInstallationResponse> refresh(Authentication authentication) {
        long memberId = getMemberId(authentication);
        return synchronize(memberId, authentication);
    }

    private List<GitHubInstallationResponse> fetchInstallations(Authentication authentication) {
        List<GitHubInstallationResponse> installations = new ArrayList<>();
        for (int page = 1; page <= MAX_INSTALLATION_PAGES; page++) {
            Map<String, Object> response = gitHubApiClient.fetchInstallationsPage(page, authentication);
            List<Map<String, Object>> rows = getRows(response, "installations");
            for (Map<String, Object> row : rows) {
                if (!isActiveInstallationForCurrentApp(row)) {
                    continue;
                }
                Map<String, Object> account = getObject(row.get("account"));
                installations.add(new GitHubInstallationResponse(((Number) row.get("id")).longValue(),
                        String.valueOf(account.get("login")), String.valueOf(account.get("type")),
                        String.valueOf(row.get("repository_selection"))));
            }
            if (rows.size() < INSTALLATIONS_PER_PAGE) {
                return installations;
            }
        }
        throw new GitHubIntegrationException(502, "설치 목록이 너무 큽니다. 조회 범위를 확인해 주세요.");
    }

    public GitHubRepositoryPageResponse getRepositories(long installationId, int page, Authentication authentication) {
        if (installationId <= 0 || page < 1 || page > MAX_REPOSITORY_PAGES) {
            throw new GitHubIntegrationException(400, "올바른 설치 ID와 페이지를 입력해 주세요.");
        }
        long memberId = getMemberId(authentication);
        ensureInitialized(memberId, authentication);
        return catalog.getRepositories(memberId, installationId, page);
    }

    public GitHubSelectionResponse getSelection(Authentication authentication) {
        return catalog.getSelection(getMemberId(authentication));
    }

    public GitHubSelectionResponse select(GitHubSelectionRequest selection, Authentication authentication) {
        long memberId = getMemberId(authentication);
        ensureInitialized(memberId, authentication);
        return catalog.select(memberId, selection.installationId(), selection.repositoryId());
    }

    public String createInstallationUrl(HttpSession session) {
        if (!gitHubProperties.configured()) {
            throw new GitHubIntegrationException(503, "GitHub App 설정이 필요합니다.");
        }
        String state = installationStateService.issue(session);
        return "https://github.com/apps/" + gitHubProperties.slug() + "/installations/new?state=" + state;
    }

    public String completeInstallation(String state, Long installationId, String setupAction,
            HttpSession session, Authentication authentication) {
        if (!installationStateService.consume(session, state)) {
            return frontendProperties.redirectToHome("installation=invalid-state");
        }
        if ("request".equals(setupAction)) {
            return frontendProperties.redirectToHome("installation=pending");
        }
        if (installationId == null || !("install".equals(setupAction) || "update".equals(setupAction))) {
            return frontendProperties.redirectToHome("installation=failed");
        }
        try {
            // A callback must always use fresh GitHub data, even if this member has a saved catalog.
            List<GitHubInstallationResponse> installations = refresh(authentication);
            return installations.stream().anyMatch(installation -> installation.id() == installationId)
                    ? frontendProperties.redirectToHome("installation=success") : frontendProperties.redirectToHome("installation=unverified");
        } catch (GitHubIntegrationException | DataAccessException | TransactionException exception) {
            return frontendProperties.redirectToHome("installation=unverified");
        }
    }

    private void ensureInitialized(long memberId, Authentication authentication) {
        if (!catalog.isInitialized(memberId)) {
            synchronize(memberId, authentication);
        }
    }

    private List<GitHubInstallationResponse> synchronize(long memberId, Authentication authentication) {
        List<GitHubInstallationResponse> installations = fetchInstallations(authentication);
        List<GitHubCatalogService.InstallationSnapshot> snapshots = new ArrayList<>();
        for (GitHubInstallationResponse installation : installations) {
            snapshots.add(new GitHubCatalogService.InstallationSnapshot(installation,
                    fetchRepositories(installation.id(), authentication)));
        }
        // Only replace the saved catalog after every GitHub request has succeeded.
        catalog.replace(memberId, snapshots);
        return installations;
    }

    private List<GitHubRepositoryResponse> fetchRepositories(long installationId, Authentication authentication) {
        List<GitHubRepositoryResponse> repositories = new ArrayList<>();
        for (int page = 1; page <= MAX_REPOSITORY_PAGES; page++) {
            Map<String, Object> response = gitHubApiClient.fetchRepositoriesPage(installationId, page, authentication);
            List<Map<String, Object>> rows = getRows(response, "repositories");
            repositories.addAll(rows.stream().map(row -> new GitHubRepositoryResponse(
                    ((Number) row.get("id")).longValue(), String.valueOf(row.get("full_name")),
                    Boolean.TRUE.equals(row.get("private")), String.valueOf(row.get("html_url")))).toList());
            if (repositories.size() >= ((Number) response.get("total_count")).intValue()) {
                return repositories;
            }
            if (rows.isEmpty()) {
                throw new GitHubIntegrationException(502, "저장소 목록을 모두 가져오지 못했습니다. 다시 갱신해 주세요.");
            }
        }
        throw new GitHubIntegrationException(502, "저장소 목록이 너무 큽니다. 조회 범위를 확인해 주세요.");
    }

    private long getMemberId(Authentication authentication) {
        OAuth2User user = (OAuth2User) authentication.getPrincipal();
        long githubId = Long.parseLong(String.valueOf(user.getAttributes().get("id")));
        return members.getByGitHubId(githubId).getId();
    }

    private boolean isActiveInstallationForCurrentApp(Map<String, Object> installation) {
        return gitHubProperties.appId().equals(String.valueOf(installation.get("app_id")))
                && installation.get("suspended_at") == null;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> getObject(Object value) {
        return (Map<String, Object>) value;
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> getRows(Map<String, Object> response, String key) {
        return (List<Map<String, Object>>) response.getOrDefault(key, List.of());
    }
}
