package com.cloudopshub.identity.mapper;

import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface PlatformUserCredentialMapper {

	@Select("""
			SELECT u.id AS userId, u.username, c.password_hash AS passwordHash
			FROM platform_user u
			JOIN platform_user_credential c ON c.user_id = u.id
			WHERE u.username = #{username}
			""")
	LoginCredential findByUsername(@Param("username") String username);

	@Insert("INSERT INTO platform_user_credential (user_id, password_hash) VALUES (#{userId}, #{passwordHash})")
	int insert(@Param("userId") long userId, @Param("passwordHash") String passwordHash);

	record LoginCredential(long userId, String username, String passwordHash) {
	}
}
