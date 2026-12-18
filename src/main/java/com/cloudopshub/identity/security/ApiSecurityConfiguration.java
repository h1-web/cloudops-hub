package com.cloudopshub.identity.security;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import jakarta.servlet.http.HttpServletResponse;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.WebAuthenticationDetails;
import org.springframework.security.web.csrf.CsrfException;
import org.springframework.security.web.csrf.HttpSessionCsrfTokenRepository;
import tools.jackson.databind.ObjectMapper;

import com.cloudopshub.common.web.ApiErrorResponse;

@Configuration(proxyBeanMethods = false)
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class ApiSecurityConfiguration {

	private static final String LOGIN = "/api/v1/auth/login";
	private static final String LOGOUT = "/api/v1/auth/logout";

	@Bean
	SecurityFilterChain apiSecurityFilterChain(HttpSecurity http, UserDetailsService userDetailsService,
			PasswordEncoder passwordEncoder, ObjectMapper json) throws Exception {
		DaoAuthenticationProvider provider = new DaoAuthenticationProvider(userDetailsService);
		provider.setPasswordEncoder(passwordEncoder);

		return http.securityMatcher("/api/**")
				.authenticationProvider(provider)
				.authorizeHttpRequests(auth -> auth
						.requestMatchers(HttpMethod.GET, "/api/v1/auth/csrf").permitAll()
						.requestMatchers(HttpMethod.POST, LOGIN, LOGOUT).permitAll()
						.anyRequest().authenticated())
				.requestCache(AbstractHttpConfigurer::disable)
				.sessionManagement(session -> session.sessionFixation(fixation -> fixation.changeSessionId()))
				.csrf(csrf -> csrf.csrfTokenRepository(new HttpSessionCsrfTokenRepository()))
				.exceptionHandling(errors -> errors
						.authenticationEntryPoint((request, response, exception) -> writeJson(json, response,
								HttpStatus.UNAUTHORIZED, new ApiErrorResponse("AUTHENTICATION_REQUIRED", "需要已认证的调用方身份")))
						.accessDeniedHandler((request, response, exception) -> writeJson(json, response,
								HttpStatus.FORBIDDEN, exception instanceof CsrfException
										? new ApiErrorResponse("CSRF_INVALID", "CSRF Token 缺失或无效")
										: new ApiErrorResponse("ACCESS_DENIED", "无权访问目标接口"))))
				.formLogin(form -> form.loginPage("/login").loginProcessingUrl(LOGIN)
						.authenticationDetailsSource(request -> {
							String contentType = request.getContentType();
							if (request.getQueryString() != null || contentType == null
									|| !MediaType.APPLICATION_FORM_URLENCODED_VALUE.equalsIgnoreCase(contentType.split(";", 2)[0].strip())) {
								throw new BadCredentialsException("Login credentials must be posted as form fields");
							}
							return new WebAuthenticationDetails(request);
						})
						.successHandler((request, response, authentication) -> {
							PlatformUserDetails user = (PlatformUserDetails) authentication.getPrincipal();
							writeJson(json, response, HttpStatus.OK, CurrentUserResponse.from(user));
						})
						.failureHandler((request, response, exception) -> writeJson(json, response,
									HttpStatus.UNAUTHORIZED, new ApiErrorResponse("INVALID_CREDENTIALS", "用户名或密码无效"))))
				.logout(logout -> logout.logoutUrl(LOGOUT).deleteCookies("JSESSIONID")
						.logoutSuccessHandler((request, response, authentication) -> {
							response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
							response.setStatus(HttpStatus.NO_CONTENT.value());
						}))
				.build();
	}

	private static void writeJson(ObjectMapper json, HttpServletResponse response, HttpStatus status, Object body)
			throws IOException {
		response.setStatus(status.value());
		response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
		response.setContentType(MediaType.APPLICATION_JSON_VALUE);
		response.setCharacterEncoding(StandardCharsets.UTF_8.name());
		response.getWriter().write(json.writeValueAsString(body));
	}

	record CurrentUserResponse(long userId, String username) {
		static CurrentUserResponse from(PlatformUserDetails user) {
			return new CurrentUserResponse(user.userId(), user.getUsername());
		}
	}
}
