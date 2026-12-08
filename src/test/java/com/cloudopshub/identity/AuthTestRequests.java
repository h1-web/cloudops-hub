package com.cloudopshub.identity;

import com.jayway.jsonpath.JsonPath;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

public final class AuthTestRequests {
	private AuthTestRequests() {
	}

	public static CsrfSession fetchCsrf(MockMvc mvc, MockHttpSession existingSession) throws Exception {
		MockHttpServletRequestBuilder request = get("/api/v1/auth/csrf");
		if (existingSession != null) {
			request.session(existingSession);
		}
		MvcResult result = mvc.perform(request).andExpect(status().isOk())
				.andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store")).andReturn();
		String body = result.getResponse().getContentAsString();
		return new CsrfSession((MockHttpSession) result.getRequest().getSession(false),
				JsonPath.read(body, "$.headerName"), JsonPath.read(body, "$.token"));
	}

	public static MockHttpServletRequestBuilder loginRequest(CsrfSession csrf, String username, String password) {
		return post("/api/v1/auth/login").session(csrf.session()).header(csrf.headerName(), csrf.token())
				.formField("username", username).formField("password", password)
				.with(request -> {
					// MockMvc's session() binds the session but does not simulate the incoming session cookie.
					request.setRequestedSessionId(csrf.session().getId());
					request.setRequestedSessionIdValid(true);
					request.setRequestedSessionIdFromCookie(true);
					return request;
				});
	}

	public record CsrfSession(MockHttpSession session, String headerName, String token) {
	}
}
