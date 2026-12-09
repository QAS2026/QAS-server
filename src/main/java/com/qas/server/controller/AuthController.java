package com.qas.server.controller;

import java.net.URI;
import com.qas.server.dto.GitHubUserResponse;
import com.qas.server.service.AuthService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
public class AuthController { //로그인 시작 요청, 로그인한 사용자 정보 조회
    private final AuthService authService;

    @GetMapping("/api/auth/login")
    public ResponseEntity<Void> login() {
        return ResponseEntity.status(HttpStatus.FOUND)
                .location(URI.create(authService.getLoginRedirectUrl()))
                .build();
    }

    @GetMapping("/api/me")
    public GitHubUserResponse getCurrentUser(Authentication authentication) {
        return authService.getCurrentUser(authentication);
    }
}
