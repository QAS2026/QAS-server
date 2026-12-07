package com.qas.server.repository;

import com.qas.server.entity.GitHubCatalog;
import org.springframework.data.jpa.repository.JpaRepository;

public interface GitHubCatalogRepository extends JpaRepository<GitHubCatalog, Long> {}
