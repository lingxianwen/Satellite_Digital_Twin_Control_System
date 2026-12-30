package org.example.satellite.mapper;


import com.baomidou.mybatisplus.core.mapper.BaseMapper;

import org.apache.ibatis.annotations.Mapper;
import org.example.satellite.entity.SysUser;

// 1. 用户 Mapper
@Mapper
public interface SysUserMapper extends BaseMapper<SysUser> {}
