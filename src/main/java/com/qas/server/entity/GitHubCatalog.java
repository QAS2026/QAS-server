package com.qas.server.entity;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "member_github_catalogs")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class GitHubCatalog {
    @Id
    private Long memberId;

    @MapsId
    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "member_id")
    private Member member;

    @Column(nullable = false)
    private Instant syncedAt;

    private Long selectedInstallationId;
    private Long selectedRepositoryId;

    @OneToMany(mappedBy = "catalog", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<GitHubInstallation> installations = new ArrayList<>();

    public GitHubCatalog(Member member) {
        this.member = member;
        this.syncedAt = Instant.now();
    }

    public void select(Long installationId, Long repositoryId) {
        this.selectedInstallationId = installationId;
        this.selectedRepositoryId = repositoryId;
    }

    public void markSynced() {
        this.syncedAt = Instant.now();
    }

    public void clearInstallations() {
        installations.clear();
    }

    public void addInstallation(GitHubInstallation installation) {
        installations.add(installation);
    }
}
