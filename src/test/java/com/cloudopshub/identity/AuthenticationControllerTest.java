package com.cloudopshub.identity;

import java.util.UUID;

import com.cloudopshub.identity.mapper.PlatformUserCredentialMapper;
import com.cloudopshub.identity.mapper.PlatformUserCredentialMapper.LoginCredential;
import com.cloudopshub.identity.security.ApiSecurityConfiguration;
import com.cloudopshub.identity.security.AuthenticationController;
import com.cloudopshub.identity.security.PasswordHashConfiguration;
import com.cloudopshub.identity.security.PlatformUserDetails;
import com.cloudopshub.identity.service.PlatformUserDetailsService;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(AuthenticationController.class)
@Import({ApiSecurityConfiguration.class, PasswordHashConfiguration.class, PlatformUserDetailsService.class})
class AuthenticationControllerTest {
	private static final String LOGIN = "/api/v1/auth/login";
	private static final String ME = "/api/v1/auth/me";
	private static final String LOGOUT = "/api/v1/auth/logout";

	private final MockMvc mvc;
	private final PasswordEncoder passwordEncoder;

	@MockitoBean
	private PlatformUserCredentialMapper credentialMapper;

	@Autowired
	AuthenticationControllerTest(MockMvc mvc, PasswordEncoder passwordEncoder) {
		this.mvc = mvc;
		this.passwordEncoder = passwordEncoder;
	}

	@Test
	void loginRotatesSessionAndFreshCsrfAllowsLogout() throws Exception {
		String password = UUID.randomUUID().toString();
		String hash = passwordEncoder.encode(password);
		assertThat(hash).startsWith("$argon2id$");
		when(credentialMapper.findByUsername("xiaolin")).thenReturn(new LoginCredential(1001L, "xiaolin", hash));

		var beforeLogin = AuthTestRequests.fetchCsrf(mvc, null);
		String anonymousSessionId = beforeLogin.session().getId();
		MockHttpSession session = (MockHttpSession) mvc.perform(AuthTestRequests.loginRequest(beforeLogin, "  XIAOLIN  ", password))
				.andExpect(status().isOk()).andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
				.andExpect(jsonPath("$.userId").value(1001)).andExpect(jsonPath("$.username").value("xiaolin"))
				.andExpect(jsonPath("$.password").doesNotExist()).andReturn().getRequest().getSession(false);
		assertThat(session.getId()).isNotEqualTo(anonymousSessionId);
		SecurityContext context = (SecurityContext) session.getAttribute(
				HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY);
		assertThat(context.getAuthentication().getCredentials()).isNull();
		assertThat(((PlatformUserDetails) context.getAuthentication().getPrincipal()).getPassword()).isNull();

		mvc.perform(get(ME).session(session)).andExpect(status().isOk())
				.andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
				.andExpect(jsonPath("$.userId").value(1001)).andExpect(jsonPath("$.username").value("xiaolin"));
		mvc.perform(get(ME).cookie(new Cookie("JSESSIONID", anonymousSessionId)))
				.andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("AUTHENTICATION_REQUIRED"));
		var afterLogin = AuthTestRequests.fetchCsrf(mvc, session);
		mvc.perform(post(LOGOUT).session(session).header(beforeLogin.headerName(), beforeLogin.token()))
				.andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("CSRF_INVALID"));
		String authenticatedSessionId = session.getId();
		mvc.perform(post(LOGOUT).session(session).header(afterLogin.headerName(), afterLogin.token()))
				.andExpect(status().isNoContent()).andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
				.andExpect(cookie().maxAge("JSESSIONID", 0));
		assertThat(session.isInvalid()).isTrue();
		mvc.perform(get(ME).cookie(new Cookie("JSESSIONID", authenticatedSessionId)))
				.andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("AUTHENTICATION_REQUIRED"));
	}

	@Test
	void wrongPasswordAndMissingCredentialHaveTheSameResponse() throws Exception {
		when(credentialMapper.findByUsername("xiaolin")).thenReturn(new LoginCredential(1001L, "xiaolin",
				passwordEncoder.encode(UUID.randomUUID().toString())));
		String attemptedPassword = UUID.randomUUID().toString();
		var csrf = AuthTestRequests.fetchCsrf(mvc, null);
		String wrongPasswordBody = mvc.perform(AuthTestRequests.loginRequest(csrf, "xiaolin", attemptedPassword))
				.andExpect(status().isUnauthorized()).andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
				.andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS")).andReturn().getResponse().getContentAsString();
		String missingCredentialBody = mvc.perform(AuthTestRequests.loginRequest(csrf, "no-credential", attemptedPassword))
				.andExpect(status().isUnauthorized()).andReturn().getResponse().getContentAsString();
		assertThat(missingCredentialBody).isEqualTo(wrongPasswordBody);
		mvc.perform(get(ME).session(csrf.session())).andExpect(status().isUnauthorized());
	}

	@Test
	void loginWithoutCsrfAndForgedIdentityAreRejected() throws Exception {
		mvc.perform(post(LOGIN).formField("username", "xiaolin").formField("password", UUID.randomUUID().toString()))
				.andExpect(status().isForbidden()).andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
				.andExpect(jsonPath("$.code").value("CSRF_INVALID"));
		mvc.perform(get(ME).header("X-User-Id", "1001").param("userId", "1001").param("role", "ADMIN"))
				.andExpect(status().isUnauthorized()).andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
				.andExpect(jsonPath("$.code").value("AUTHENTICATION_REQUIRED"));
		verifyNoInteractions(credentialMapper);
	}

	@Test
	void loginOnlyAcceptsFormBodyCredentials() throws Exception {
		var csrf = AuthTestRequests.fetchCsrf(mvc, null);
		mvc.perform(post(LOGIN).session(csrf.session()).header(csrf.headerName(), csrf.token())
				.contentType(MediaType.APPLICATION_FORM_URLENCODED).queryParam("username", "xiaolin")
				.queryParam("password", UUID.randomUUID().toString()))
				.andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));
		verifyNoInteractions(credentialMapper);
	}
}
