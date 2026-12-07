package com.qas.server.dto;

import jakarta.validation.constraints.Positive;

public record GitHubSelectionRequest(@Positive long installationId, @Positive long repositoryId) {}
