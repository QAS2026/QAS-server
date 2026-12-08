package com.qas.server.service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.ExecutorService;
import com.qas.server.entity.Member;
import com.qas.server.repository.MemberRepository;
import com.qas.server.repository.GitHubInstallationRepository;
import org.mockito.stubbing.Answer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@SpringBootTest
@TestPropertySource(locations = "classpath:database-test.properties")
class MemberServiceTest {
    @Autowired MemberService service;
    @MockitoSpyBean MemberRepository members;
    @Autowired GitHubInstallationRepository gitHubInstallationRepository;
    @Autowired JdbcTemplate jdbc;

    @BeforeEach void clearMembers() {
        gitHubInstallationRepository.deleteAll();
        members.deleteAll();
    }

    @Test void firstLoginCreatesStableLocalIdentity() {
        Member member = service.saveGitHubMember(101, "octocat", "Octocat", "https://avatars.githubusercontent.com/u/101");
        Member saved = members.findByGithubId(101).orElseThrow();
        assertNotNull(saved.getId());
        assertEquals(member.getId(), saved.getId());
        assertEquals("octocat", saved.getGithubLogin());
        assertEquals("Octocat", saved.getDisplayName());
        assertEquals(member.getCreatedAt(), saved.getCreatedAt());
        assertEquals(saved.getCreatedAt(), saved.getLastLoginAt());
    }

    @Test void returningMemberKeepsIdentityAndCreationDateWhenGitHubLoginChanges() {
        Member first = service.saveGitHubMember(101, "old-login", "Old Name", "old-avatar");
        LocalDateTime previousLogin = LocalDateTime.of(2025, 1, 1, 0, 0);
        jdbc.update("UPDATE members SET updated_at = ?, last_login_at = ? WHERE id = ?",
                previousLogin, previousLogin, first.getId());

        Member returning = service.saveGitHubMember(101, "new-login", "New Name", "new-avatar");
        assertEquals(1, members.count());
        assertEquals(first.getId(), returning.getId());
        assertEquals(first.getCreatedAt(), returning.getCreatedAt());
        assertEquals("new-login", returning.getGithubLogin());
        assertEquals("New Name", returning.getDisplayName());
        assertEquals("new-avatar", returning.getAvatarUrl());
        assertTrue(returning.getLastLoginAt().isAfter(previousLogin));
        assertEquals(returning.getLastLoginAt(), returning.getUpdatedAt());
    }

    @Test void reusedGitHubLoginDoesNotMergeDifferentAccounts() {
        Member first = service.saveGitHubMember(101, "reused-login", "First", "");
        Member second = service.saveGitHubMember(102, "reused-login", "Second", "");
        assertNotEquals(first.getId(), second.getId());
        assertEquals(2, members.count());
    }

    @Test void concurrentFirstLoginsRejectConflictingInsertsWithoutRetry() throws Exception {
        CountDownLatch reads = new CountDownLatch(6);
        Answer<?> repositoryAnswer = mockingDetails(members).getMockCreationSettings().getDefaultAnswer();
        doAnswer(invocation -> {
            Object result = repositoryAnswer.answer(invocation);
            // Let all six transactions observe a missing member before any of them inserts it.
            reads.countDown();
            assertTrue(reads.await(10, TimeUnit.SECONDS));
            return result;
        }).when(members).findByGithubId(103);
        List<Future<Member>> results = new ArrayList<>();
        int successes = 0;
        int conflicts = 0;
        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int i = 0; i < 6; i++) {
                results.add(executor.submit(() -> service.saveGitHubMember(103, "concurrent", "Concurrent", "")));
            }
            for (Future<Member> result : results) {
                try {
                    assertNotNull(result.get(15, TimeUnit.SECONDS).getId());
                    successes++;
                } catch (ExecutionException exception) {
                    assertInstanceOf(DataIntegrityViolationException.class, exception.getCause());
                    conflicts++;
                }
            }
        }
        assertEquals(1, successes);
        assertEquals(5, conflicts);
        verify(members, times(6)).findByGithubId(103);
        assertEquals(1, members.count());
    }
}
