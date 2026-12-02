package com.qas.server.service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import com.qas.server.entity.Member;
import com.qas.server.repository.MemberRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@TestPropertySource(locations = "classpath:database-test.properties")
class MemberServiceTest {
    @Autowired MemberService service;
    @Autowired MemberRepository members;
    @Autowired JdbcTemplate jdbc;

    @BeforeEach void clearMembers() {
        members.deleteAll();
    }

    @Test void firstLoginCreatesStableLocalIdentity() {
        var member = service.saveGitHubMember(101, "octocat", "Octocat", "https://avatars.githubusercontent.com/u/101");
        var saved = members.findByGithubId(101).orElseThrow();
        assertNotNull(saved.getId());
        assertEquals(member.getId(), saved.getId());
        assertEquals("octocat", saved.getGithubLogin());
        assertEquals("Octocat", saved.getDisplayName());
        assertEquals(member.getCreatedAt(), saved.getCreatedAt());
        assertEquals(saved.getCreatedAt(), saved.getLastLoginAt());
    }

    @Test void returningMemberKeepsIdentityAndCreationDateWhenGitHubLoginChanges() {
        var first = service.saveGitHubMember(101, "old-login", "Old Name", "old-avatar");
        var previousLogin = LocalDateTime.of(2025, 1, 1, 0, 0);
        jdbc.update("UPDATE members SET updated_at = ?, last_login_at = ? WHERE id = ?",
                previousLogin, previousLogin, first.getId());

        var returning = service.saveGitHubMember(101, "new-login", "New Name", "new-avatar");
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
        var first = service.saveGitHubMember(101, "reused-login", "First", "");
        var second = service.saveGitHubMember(102, "reused-login", "Second", "");
        assertNotEquals(first.getId(), second.getId());
        assertEquals(2, members.count());
    }

    @Test void concurrentFirstLoginsResolveToOneMember() throws Exception {
        var ready = new CountDownLatch(6);
        var start = new CountDownLatch(1);
        var results = new ArrayList<Future<Member>>();
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int i = 0; i < 6; i++) {
                results.add(executor.submit(() -> {
                    ready.countDown();
                    assertTrue(start.await(10, TimeUnit.SECONDS));
                    return service.saveGitHubMember(103, "concurrent", "Concurrent", "");
                }));
            }
            try {
                assertTrue(ready.await(10, TimeUnit.SECONDS));
            } finally {
                start.countDown();
            }
            Long id = results.getFirst().get(15, TimeUnit.SECONDS).getId();
            for (var result : results) assertEquals(id, result.get(15, TimeUnit.SECONDS).getId());
        }
        assertEquals(1, members.count());
    }
}
