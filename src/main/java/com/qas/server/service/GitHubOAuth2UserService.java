package com.qas.server.service;

import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataAccessException;
import org.springframework.security.oauth2.client.userinfo.DefaultOAuth2UserService;
import org.springframework.security.oauth2.client.userinfo.OAuth2UserRequest;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.user.OAuth2User;
import org.springframework.stereotype.Service;
import org.springframework.transaction.TransactionException;

@Service
@RequiredArgsConstructor
public class GitHubOAuth2UserService extends DefaultOAuth2UserService {
    private final MemberService members;

    @Override
    public OAuth2User loadUser(OAuth2UserRequest request) throws OAuth2AuthenticationException {
        OAuth2User user = super.loadUser(request);
        Map<String, Object> attributes = user.getAttributes();
        try {
            long githubId = Long.parseLong(String.valueOf(attributes.get("id")));
            if (githubId <= 0) throw new IllegalArgumentException();
            String login = text(attributes.get("login"), null, 255);
            String name = text(attributes.get("name"), login, 255);
            String avatarUrl = text(attributes.get("avatar_url"), "", 2048);
            members.saveGitHubMember(githubId, login, name, avatarUrl);
        } catch (IllegalArgumentException exception) {
            throw new OAuth2AuthenticationException(new OAuth2Error("invalid_user_info_response"),
                    "GitHub 회원 정보를 확인할 수 없습니다.");
        } catch (DataAccessException | TransactionException exception) {
            // Never complete authentication if the member could not be persisted.
            throw new OAuth2AuthenticationException(new OAuth2Error("member_persistence_failed"),
                    "회원 정보를 저장하지 못했습니다. 잠시 후 다시 로그인해 주세요.");
        }
        return user;
    }

    private String text(Object value, String fallback, int maxLength) {
        if (value == null || value instanceof String text && text.isBlank()) {
            if (fallback == null) throw new IllegalArgumentException();
            return fallback;
        }
        if (!(value instanceof String text) || text.length() > maxLength) throw new IllegalArgumentException();
        return text;
    }
}
