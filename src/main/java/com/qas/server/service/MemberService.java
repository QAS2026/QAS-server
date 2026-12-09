package com.qas.server.service;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import com.qas.server.entity.Member;
import com.qas.server.exception.GitHubIntegrationException;
import com.qas.server.repository.MemberRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class MemberService {
    private final MemberRepository members;

    @Transactional
    public Member saveGitHubMember(long githubId, String login, String name, String avatarUrl) {
        LocalDateTime now = now();
        Member member = members.findByGithubId(githubId)
                .orElseGet(() -> new Member(githubId, login, name, avatarUrl, now));
        member.updateGitHubProfile(login, name, avatarUrl, now);
        return members.saveAndFlush(member);
    }

    @Transactional(readOnly = true)
    public Member getByGitHubId(long githubId) {
        return members.findByGithubId(githubId).orElseThrow(() ->
                new GitHubIntegrationException(401, "회원 정보를 찾을 수 없습니다. 다시 로그인해 주세요."));
    }

    private LocalDateTime now() {
        return LocalDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS);
    }
}
