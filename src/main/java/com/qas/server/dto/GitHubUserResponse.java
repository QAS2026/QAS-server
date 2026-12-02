package com.qas.server.dto;

public record GitHubUserResponse(long id, String login, String name, String avatarUrl, long memberId) {}
