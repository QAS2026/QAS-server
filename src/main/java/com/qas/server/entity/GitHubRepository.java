package com.qas.server.entity;

import jakarta.persistence.*;
import com.qas.server.dto.GitHubRepositoryResponse;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "member_github_repositories", uniqueConstraints =
        @UniqueConstraint(columnNames = {"installation_row_id", "repository_id"}))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class GitHubRepository {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "installation_row_id", nullable = false)
    private GitHubInstallation installation;

    @Column(name = "repository_id", nullable = false)
    private long repositoryId;

    @Column(nullable = false)
    private String fullName;

    @Column(nullable = false)
    private boolean privateRepository;

    @Column(nullable = false, length = 2048)
    private String htmlUrl;

    public GitHubRepository(GitHubInstallation installation, GitHubRepositoryResponse response) {
        this.installation = installation;
        this.repositoryId = response.id();
        this.fullName = response.fullName();
        this.privateRepository = response.privateRepository();
        this.htmlUrl = response.htmlUrl();
    }

    public GitHubRepositoryResponse toResponse() {
        return new GitHubRepositoryResponse(repositoryId, fullName, privateRepository, htmlUrl);
    }
}
