package com.qas.server.service;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import com.qas.server.entity.Member;
import com.qas.server.exception.GitHubIntegrationException;
import com.qas.server.repository.MemberRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class MemberService {
    private final MemberRepository members;
    private final TransactionTemplate transactions;

    public MemberService(MemberRepository members, PlatformTransactionManager transactionManager) {
        this.members = members;
        this.transactions = new TransactionTemplate(transactionManager);
        this.transactions.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public Member saveGitHubMember(long githubId, String login, String name, String avatarUrl) {
        try {
            return transactions.execute(status -> {
                var now = now();
                var member = members.findByGithubId(githubId)
                        .orElseGet(() -> new Member(githubId, login, name, avatarUrl, now));
                member.updateGitHubProfile(login, name, avatarUrl, now);
                return members.saveAndFlush(member);
            });
        } catch (DataIntegrityViolationException exception) {
            // Concurrent first logins can race on the unique GitHub ID. Retry only after rollback.
            return transactions.execute(status -> {
                var member = members.findByGithubId(githubId).orElseThrow(() -> exception);
                member.updateGitHubProfile(login, name, avatarUrl, now());
                return members.saveAndFlush(member);
            });
        }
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
