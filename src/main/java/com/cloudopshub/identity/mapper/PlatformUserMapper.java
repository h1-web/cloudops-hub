package com.cloudopshub.identity.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.cloudopshub.identity.entity.PlatformUser;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface PlatformUserMapper extends BaseMapper<PlatformUser> {
	@Select("SELECT id, username FROM platform_user WHERE username = #{username}")
	PlatformUser selectByUsername(@Param("username") String username);
}
