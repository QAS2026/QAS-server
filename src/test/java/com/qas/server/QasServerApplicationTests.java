package com.qas.server;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {"app.github.slug=", "app.frontend.base-url=http://localhost:3000"})
@AutoConfigureMockMvc
@TestPropertySource(locations = "classpath:database-test.properties")
class QasServerApplicationTests {

	@Autowired
	MockMvc mvc;

	@Test
	void loginRedirectsToFrontendWhenGitHubAppIsNotConfigured() throws Exception {
		mvc.perform(get("/api/auth/login"))
				.andExpect(status().isFound())
				.andExpect(redirectedUrl("http://localhost:3000/?authError=configuration"));
	}

}
