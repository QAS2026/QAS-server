package com.qas.server.service;

import com.qas.server.entity.Member;
import com.qas.server.config.FrontendProperties;
import com.qas.server.config.GitHubProperties;
import com.qas.server.dto.GitHubUserResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.core.user.OAuth2User;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class AuthService {
    private final GitHubProperties gitHubProperties;
    private final FrontendProperties frontendProperties;
    private final MemberService memberService;

    public String getLoginRedirectUrl() { // 로그인주소반환
        return gitHubProperties.configured() ? "/oauth2/authorization/github" : frontendProperties.redirectToHome("authError=configuration");
    } // 깃헙 설정 있으면 로그인 주소 없으면 에러처리(프론트엔드단에서 에러로 넘겨버림)

    public GitHubUserResponse getCurrentUser(Authentication authentication) { //로그인한 사용자 조회
        OAuth2User user = (OAuth2User) authentication.getPrincipal();
        Member member = memberService.getByGitHubId(Long.parseLong(String.valueOf(user.getAttributes().get("id"))));
        return new GitHubUserResponse(member.getGithubId(), member.getGithubLogin(),
                member.getDisplayName(), member.getAvatarUrl(), member.getId());
    }
}
