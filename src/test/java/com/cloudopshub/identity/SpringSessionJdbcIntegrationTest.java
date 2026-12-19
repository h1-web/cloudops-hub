package com.cloudopshub.identity;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.UUID;

import com.cloudopshub.identity.mapper.PlatformUserCredentialMapper;
import com.cloudopshub.identity.service.PlatformUserService;
import com.jayway.jsonpath.JsonPath;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * S8: with Spring Session JDBC the HTTP session lives in MySQL. This test clears the
 * mysql-it profile's exclusion so the JDBC session auto-configuration is active, then drives
 * the flow with cookies (Spring Session identifies the session by its SESSION cookie, not by
 * MockHttpSession). It proves the session row holds the authenticated user and CSRF token and is
 * removed on logout. A true multi-JVM check needs two running instances (CI / deployment).
 */
@EnabledIfSystemProperty(named = "cloudops.mysql.integration", matches = "true")
@ActiveProfiles("mysql-it")
@SpringBootTest(properties = "spring.autoconfigure.exclude=")
@AutoConfigureMockMvc
class SpringSessionJdbcIntegrationTest {
	@Autowired private MockMvc mvc;
	@Autowired private JdbcTemplate jdbc;
	@Autowired private PlatformUserService users;
	@Autowired private PlatformUserCredentialMapper credentials;
	@Autowired private PasswordEncoder encoder;

	@Test
	void loginPersistsTheSessionInMySqlAndLogoutRemovesIt() throws Exception {
		String username = "session-" + UUID.randomUUID();
		String password = UUID.randomUUID().toString();
		long userId = users.createUser(username).getId();
		credentials.insert(userId, encoder.encode(password));
		try {
			// 1) Fetch CSRF: Spring Session creates a session and sets the SESSION cookie.
			MvcResult csrfResult = mvc.perform(get("/api/v1/auth/csrf"))
					.andExpect(status().isOk()).andReturn();
			Cookie sessionCookie = sessionCookie(csrfResult);
			String csrfHeader = JsonPath.read(csrfResult.getResponse().getContentAsString(), "$.headerName");
			String csrfToken = JsonPath.read(csrfResult.getResponse().getContentAsString(), "$.token");

			// 2) Login with the SESSION cookie; session id is rotated on authentication.
			// formField (not param) sets application/x-www-form-urlencoded, which the login
			// authenticationDetailsSource requires.
			MvcResult loginResult = mvc.perform(post("/api/v1/auth/login")
							.cookie(sessionCookie)
							.header(csrfHeader, csrfToken)
							.formField("username", username).formField("password", password))
					.andExpect(status().isOk()).andReturn();
			Cookie authenticatedCookie = sessionCookie(loginResult);
			// Spring Session's DefaultCookieSerializer base64-encodes the session id in the cookie.
			String sessionId = new String(Base64.getDecoder().decode(authenticatedCookie.getValue()),
					StandardCharsets.UTF_8);

			String principal = jdbc.queryForObject(
					"SELECT PRINCIPAL_NAME FROM SPRING_SESSION WHERE SESSION_ID = ?", String.class, sessionId);
			assertThat(principal).isEqualTo(username);
			assertThat(jdbc.queryForObject(
					"SELECT COUNT(*) FROM SPRING_SESSION WHERE SESSION_ID = ? AND EXPIRY_TIME > LAST_ACCESS_TIME",
					Long.class, sessionId)).isEqualTo(1L);
			assertThat(jdbc.queryForObject("""
					SELECT COUNT(*) FROM SPRING_SESSION_ATTRIBUTES a
					JOIN SPRING_SESSION s ON s.PRIMARY_ID = a.SESSION_PRIMARY_ID
					WHERE s.SESSION_ID = ?
					""", Long.class, sessionId)).isPositive();

			// 3) The same cookie stays authenticated without any in-memory session store.
			mvc.perform(get("/api/v1/auth/me").cookie(authenticatedCookie)).andExpect(status().isOk());

			// 4) Fetch a fresh CSRF token with the cookie, then log out.
			MvcResult freshCsrf = mvc.perform(get("/api/v1/auth/csrf").cookie(authenticatedCookie))
					.andExpect(status().isOk()).andReturn();
			String freshHeader = JsonPath.read(freshCsrf.getResponse().getContentAsString(), "$.headerName");
			String freshToken = JsonPath.read(freshCsrf.getResponse().getContentAsString(), "$.token");

			// Re-use the same SESSION cookie: an existing session is not re-issued a cookie.
			mvc.perform(post("/api/v1/auth/logout").cookie(authenticatedCookie)
							.header(freshHeader, freshToken))
					.andExpect(status().isNoContent());
			assertThat(jdbc.queryForObject(
					"SELECT COUNT(*) FROM SPRING_SESSION WHERE SESSION_ID = ?", Long.class, sessionId)).isZero();
		} finally {
			jdbc.update("DELETE FROM platform_user_credential WHERE user_id = ?", userId);
			jdbc.update("DELETE FROM platform_user WHERE id = ?", userId);
		}
	}

	private static Cookie sessionCookie(MvcResult result) {
		Cookie cookie = result.getResponse().getCookie("SESSION");
		assertThat(cookie).as("Spring Session SESSION cookie").isNotNull();
		return cookie;
	}
}
