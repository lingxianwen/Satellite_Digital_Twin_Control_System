package org.example.satellite.mapper;


import com.baomidou.mybatisplus.core.mapper.BaseMapper;

import org.apache.ibatis.annotations.Mapper;
import org.example.satellite.entity.TelecommandSendLog;

@Mapper
public interface TelecommandSendLogMapper extends BaseMapper<TelecommandSendLog> {
}