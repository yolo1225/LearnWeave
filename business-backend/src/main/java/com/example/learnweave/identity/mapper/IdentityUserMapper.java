package com.example.learnweave.identity.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.example.learnweave.identity.entity.IdentityUser;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface IdentityUserMapper extends BaseMapper<IdentityUser> {
}
