package com.cloudopshub.cloudaccount.credential;

import java.time.LocalDateTime;

import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface CloudAccountCredentialMapper {

	@Select("""
			SELECT tenant_id AS tenantId, key_version AS keyVersion, ciphertext
			FROM cloud_account_credential
			WHERE cloud_account_id = #{cloudAccountId} AND tenant_id = #{tenantId}
			""")
	CredentialRow selectByAccount(@Param("tenantId") long tenantId, @Param("cloudAccountId") long cloudAccountId);

	@Insert("""
			INSERT INTO cloud_account_credential (cloud_account_id, tenant_id, key_version, ciphertext, created_at, updated_at)
			VALUES (#{cloudAccountId}, #{tenantId}, #{keyVersion}, #{ciphertext}, #{now}, #{now})
			""")
	int insert(@Param("tenantId") long tenantId, @Param("cloudAccountId") long cloudAccountId,
			@Param("keyVersion") int keyVersion, @Param("ciphertext") byte[] ciphertext, @Param("now") LocalDateTime now);

	@Update("""
			UPDATE cloud_account_credential
			SET key_version = #{keyVersion}, ciphertext = #{ciphertext}, updated_at = #{now}
			WHERE cloud_account_id = #{cloudAccountId} AND tenant_id = #{tenantId}
			""")
	int update(@Param("tenantId") long tenantId, @Param("cloudAccountId") long cloudAccountId,
			@Param("keyVersion") int keyVersion, @Param("ciphertext") byte[] ciphertext, @Param("now") LocalDateTime now);

	@Delete("""
			DELETE FROM cloud_account_credential
			WHERE cloud_account_id = #{cloudAccountId} AND tenant_id = #{tenantId}
			""")
	int delete(@Param("tenantId") long tenantId, @Param("cloudAccountId") long cloudAccountId);

	record CredentialRow(long tenantId, int keyVersion, byte[] ciphertext) {
	}
}
