package com.qas.server.repository;

import java.util.List;
import java.util.Optional;
import com.qas.server.entity.GitHubInstallation;
import org.springframework.data.jpa.repository.JpaRepository;

public interface GitHubInstallationRepository extends JpaRepository<GitHubInstallation, Long> {
    List<GitHubInstallation> findByCatalog_MemberIdOrderByInstallationId(long memberId);
    Optional<GitHubInstallation> findByCatalog_MemberIdAndInstallationId(long memberId, long installationId);
    void deleteByCatalog_MemberId(long memberId);
}
