package com.qas.server.entity;

import java.time.LocalDateTime;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.CascadeType;
import jakarta.persistence.FetchType;
import jakarta.persistence.OneToOne;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Entity
@Table(name = "members")
public class Member {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "github_id", nullable = false, updatable = false, unique = true)
    private long githubId;

    @Column(name = "github_login", nullable = false)
    private String githubLogin;

    @Column(name = "display_name", nullable = false)
    private String displayName;

    @Column(name = "avatar_url", nullable = false, length = 2048) // 깃헙 프로필사진
    private String avatarUrl;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    @Column(name = "last_login_at", nullable = false)
    private LocalDateTime lastLoginAt;

    @OneToOne(mappedBy = "member", fetch = FetchType.LAZY, cascade = CascadeType.ALL, orphanRemoval = true)
    private GitHubCatalog gitHubCatalog;

    public Member(long githubId, String githubLogin, String displayName, String avatarUrl, LocalDateTime now) {
        this.githubId = githubId;
        this.createdAt = now;
        updateGitHubProfile(githubLogin, displayName, avatarUrl, now);
    }

    public void updateGitHubProfile(String githubLogin, String displayName, String avatarUrl, LocalDateTime now) {
        this.githubLogin = githubLogin;
        this.displayName = displayName;
        this.avatarUrl = avatarUrl;
        this.updatedAt = now;
        this.lastLoginAt = now;
    }
}
