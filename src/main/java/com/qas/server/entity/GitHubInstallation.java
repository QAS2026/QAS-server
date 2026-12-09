package com.qas.server.entity;

import java.util.ArrayList;
import java.util.List;
import jakarta.persistence.*;
import com.qas.server.dto.GitHubInstallationResponse;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "member_github_installations", uniqueConstraints =
        @UniqueConstraint(columnNames = {"member_id", "installation_id"}))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class GitHubInstallation {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "member_id", nullable = false)
    private GitHubCatalog catalog;

    @Column(name = "installation_id", nullable = false)
    private long installationId;

    @Column(nullable = false)
    private String account;

    @Column(nullable = false)
    private String accountType;

    @Column(nullable = false)
    private String repositorySelection;

    @OneToMany(mappedBy = "installation", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<GitHubRepository> repositories = new ArrayList<>();

    public GitHubInstallation(GitHubCatalog catalog, GitHubInstallationResponse response) {
        this.catalog = catalog;
        this.installationId = response.id();
        this.account = response.account();
        this.accountType = response.accountType();
        this.repositorySelection = response.repositorySelection();
    }

    public void addRepository(GitHubRepository repository) {
        repositories.add(repository);
    }

    public GitHubInstallationResponse toResponse() {
        return new GitHubInstallationResponse(installationId, account, accountType, repositorySelection);
    }
}
