package com.qas.server.service;

import java.time.Instant;
import com.qas.server.entity.Member;
import com.qas.server.repository.MemberRepository;
import com.qas.server.repository.GitHubInstallationRepository;
import org.springframework.security.oauth2.core.user.OAuth2User;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.userinfo.OAuth2UserRequest;
import org.springframework.security.oauth2.core.OAuth2AccessToken;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.context.TestPropertySource;
import org.springframework.web.client.RestTemplate;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(locations = "classpath:database-test.properties")
class GitHubMemberLoginTest {
    @Autowired GitHubOAuth2UserService users;
    @Autowired MemberRepository members;
    @Autowired GitHubInstallationRepository gitHubInstallationRepository;
    @Autowired ClientRegistrationRepository registrations;
    @Autowired MockMvc mvc;
    MockRestServiceServer github;

    @BeforeEach void setup() {
        gitHubInstallationRepository.deleteAll();
        members.deleteAll();
        RestTemplate rest = new RestTemplate();
        github = MockRestServiceServer.createServer(rest);
        users.setRestOperations(rest);
    }

    @AfterEach void verifyGitHubRequests() {
        github.verify();
        users.setRestOperations(new RestTemplate());
    }

    @Test void githubProfileIsPersistedBeforeMeAndSurvivesLogoutAndRelogin() throws Exception {
        expectProfile("""
                {"id": 201, "login": "octocat", "name": "Octocat", "avatar_url": "https://avatars.githubusercontent.com/u/201",
                 "email": "private@example.com"}
                """);
        OAuth2User user = users.loadUser(request());
        Member first = members.findByGithubId(201).orElseThrow();
        MockHttpSession session = new MockHttpSession();
        mvc.perform(get("/api/me").session(session).with(oauth2Login().oauth2User(user)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(201))
                .andExpect(jsonPath("$.memberId").value(first.getId()))
                .andExpect(jsonPath("$.email").doesNotExist())
                .andExpect(jsonPath("$.accessToken").doesNotExist());
        mvc.perform(post("/api/auth/logout").session(session).with(csrf()))
                .andExpect(status().isNoContent());
        assertTrue(session.isInvalid());
        assertTrue(members.existsById(first.getId()));
        mvc.perform(get("/api/me")).andExpect(status().isUnauthorized());

        github.reset();
        expectProfile("{\"id\": 201, \"login\": \"renamed\", \"name\": null, \"avatar_url\": null}");
        OAuth2User returningUser = users.loadUser(request());
        mvc.perform(get("/api/me").with(oauth2Login().oauth2User(returningUser)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.memberId").value(first.getId()))
                .andExpect(jsonPath("$.login").value("renamed"))
                .andExpect(jsonPath("$.name").value("renamed"))
                .andExpect(jsonPath("$.avatarUrl").value(""));
        assertEquals(1, members.count());
        assertEquals(first.getCreatedAt(), members.findByGithubId(201).orElseThrow().getCreatedAt());
    }

    @Test void profileReadsDoNotRegisterMembers() throws Exception {
        mvc.perform(get("/api/me").with(oauth2Login().attributes(a -> a.put("id", 999))))
                .andExpect(status().isUnauthorized());
        assertEquals(0, members.count());
    }

    private void expectProfile(String body) {
        github.expect(requestTo("https://api.github.com/user"))
                .andExpect(org.springframework.test.web.client.match.MockRestRequestMatchers.header("Authorization", "Bearer test-access-token"))
                .andRespond(withSuccess(body, MediaType.APPLICATION_JSON));
    }

    private OAuth2UserRequest request() {
        Instant now = Instant.now();
        return new OAuth2UserRequest(registrations.findByRegistrationId("github"),
                new OAuth2AccessToken(OAuth2AccessToken.TokenType.BEARER, "test-access-token", now, now.plusSeconds(3600)));
    }
}
