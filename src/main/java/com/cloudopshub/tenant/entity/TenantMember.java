package com.cloudopshub.tenant.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

@TableName("tenant_member")
public class TenantMember {

	@TableId(type = IdType.AUTO)
	private Long id;
	private Long tenantId;
	private Long userId;
	private TenantRole role;

	public Long getId() {
		return id;
	}

	public void setId(Long id) {
		this.id = id;
	}

	public Long getTenantId() {
		return tenantId;
	}

	public void setTenantId(Long tenantId) {
		this.tenantId = tenantId;
	}

	public Long getUserId() {
		return userId;
	}

	public void setUserId(Long userId) {
		this.userId = userId;
	}

	public TenantRole getRole() {
		return role;
	}

	public void setRole(TenantRole role) {
		this.role = role;
	}
}
