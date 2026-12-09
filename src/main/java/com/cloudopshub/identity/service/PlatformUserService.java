package com.cloudopshub.identity.service;

import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

import com.cloudopshub.identity.entity.PlatformUser;
import com.cloudopshub.identity.mapper.PlatformUserMapper;
import org.springframework.stereotype.Service;

@Service
public class PlatformUserService {

	private static final Pattern EDGE_WHITESPACE = Pattern.compile("\\A\\s+|\\s+\\z", Pattern.UNICODE_CHARACTER_CLASS);

	private final PlatformUserMapper platformUserMapper;

	public PlatformUserService(PlatformUserMapper platformUserMapper) {
		this.platformUserMapper = platformUserMapper;
	}

	public PlatformUser createUser(String username) {
		String normalizedUsername = normalizeUsername(username);
		if (normalizedUsername.isEmpty()) {
			throw new IllegalArgumentException("Username must not be blank");
		}

		PlatformUser user = new PlatformUser();
		user.setUsername(normalizedUsername);
		platformUserMapper.insert(user);
		return user;
	}

	public Optional<UserIdentity> findByUsername(String username) {
		String normalizedUsername = normalizeUsername(username);
		return Optional.ofNullable(platformUserMapper.selectByUsername(normalizedUsername))
				.filter(user -> normalizedUsername.equals(user.getUsername()))
				.map(user -> new UserIdentity(user.getId(), user.getUsername()));
	}

	public static String normalizeUsername(String username) {
		if (username == null) {
			return "";
		}
		return EDGE_WHITESPACE.matcher(username).replaceAll("").toLowerCase(Locale.ROOT);
	}

	public record UserIdentity(long userId, String username) {
	}
}
