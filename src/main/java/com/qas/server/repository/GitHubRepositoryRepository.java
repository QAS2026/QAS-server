package com.qas.server.repository;

import com.qas.server.entity.GitHubRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface GitHubRepositoryRepository extends JpaRepository<GitHubRepository, Long> {
    Page<GitHubRepository> findByInstallation_Id(long installationRowId, Pageable pageable);
    boolean existsByInstallation_IdAndRepositoryId(long installationRowId, long repositoryId);
}
