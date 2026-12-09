package com.qas.server.service;

import java.util.List;
import com.qas.server.dto.*;
import com.qas.server.entity.GitHubCatalog;
import com.qas.server.entity.GitHubInstallation;
import com.qas.server.entity.GitHubRepository;
import com.qas.server.entity.Member;
import com.qas.server.exception.GitHubIntegrationException;
import com.qas.server.repository.*;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Page;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class GitHubCatalogService {
    public static final int REPOSITORIES_PER_PAGE = 30;
    private final GitHubCatalogRepository gitHubCatalogRepository;
    private final GitHubInstallationRepository gitHubInstallationRepository;
    private final GitHubRepositoryRepository gitHubRepositoryRepository;
    private final MemberRepository memberRepository;

    public record InstallationSnapshot(GitHubInstallationResponse installation,
            List<GitHubRepositoryResponse> repositories) {}

    public boolean isInitialized(long memberId) {
        return gitHubCatalogRepository.existsById(memberId);
    }

    public List<GitHubInstallationResponse> getInstallations(long memberId) {
        return gitHubInstallationRepository.findByCatalog_MemberIdOrderByInstallationId(memberId).stream()
                .map(GitHubInstallation::toResponse).toList();
    }

    public GitHubRepositoryPageResponse getRepositories(long memberId, long installationId, int page) {
        GitHubInstallation installation = getInstallation(memberId, installationId);
        Page<GitHubRepository> result = gitHubRepositoryRepository.findByInstallation_Id(installation.getId(),
                PageRequest.of(page - 1, REPOSITORIES_PER_PAGE, Sort.by("fullName", "repositoryId")));
        return new GitHubRepositoryPageResponse(Math.toIntExact(result.getTotalElements()), page,
                result.getContent().stream().map(GitHubRepository::toResponse).toList());
    }

    public GitHubSelectionResponse getSelection(long memberId) {
        return gitHubCatalogRepository.findById(memberId).map(this::selection)
                .orElseGet(() -> new GitHubSelectionResponse(null, null));
    }

    @Transactional
    public GitHubSelectionResponse select(long memberId, long installationId, long repositoryId) {
        lockMember(memberId);
        GitHubInstallation installation = getInstallation(memberId, installationId);
        if (!gitHubRepositoryRepository.existsByInstallation_IdAndRepositoryId(installation.getId(), repositoryId)) {
            throw new GitHubIntegrationException(403, "이 저장소를 선택할 권한이 없습니다.");
        }
        GitHubCatalog catalog = gitHubCatalogRepository.findById(memberId).orElseThrow();
        catalog.select(installationId, repositoryId);
        return selection(catalog);
    }

    @Transactional
    public void replace(long memberId, List<InstallationSnapshot> snapshots) {
        // Serialize refresh/selection writes for one member, including the very first sync.
        Member member = lockMember(memberId);
        GitHubCatalog catalog = gitHubCatalogRepository.findById(memberId)
                .orElseGet(() -> gitHubCatalogRepository.saveAndFlush(new GitHubCatalog(member)));
        boolean selectionStillExists = snapshots.stream().anyMatch(snapshot ->
                Long.valueOf(snapshot.installation().id()).equals(catalog.getSelectedInstallationId())
                && snapshot.repositories().stream().anyMatch(repository ->
                        Long.valueOf(repository.id()).equals(catalog.getSelectedRepositoryId())));
        if (!selectionStillExists) {
            catalog.select(null, null);
        }

        // Delete the previous rows before inserting the same member/installation keys.
        gitHubInstallationRepository.deleteByCatalog_MemberId(memberId);
        gitHubInstallationRepository.flush();
        for (InstallationSnapshot snapshot : snapshots) {
            GitHubInstallation installation = new GitHubInstallation(catalog, snapshot.installation());
            for (GitHubRepositoryResponse repository : snapshot.repositories()) {
                installation.addRepository(new GitHubRepository(installation, repository));
            }
            gitHubInstallationRepository.save(installation);
        }
        catalog.markSynced();
    }

    private Member lockMember(long memberId) {
        return memberRepository.findByIdForUpdate(memberId).orElseThrow(() ->
                new GitHubIntegrationException(401, "회원 정보를 찾을 수 없습니다. 다시 로그인해 주세요."));
    }

    private GitHubInstallation getInstallation(long memberId, long installationId) {
        return gitHubInstallationRepository.findByCatalog_MemberIdAndInstallationId(memberId, installationId)
                .orElseThrow(() -> new GitHubIntegrationException(403, "이 설치에 접근할 권한이 없습니다."));
    }

    private GitHubSelectionResponse selection(GitHubCatalog catalog) {
        return new GitHubSelectionResponse(catalog.getSelectedInstallationId(), catalog.getSelectedRepositoryId());
    }
}
