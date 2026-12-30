package org.example.satellite.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.example.satellite.entity.CmdExecutionLog;

@Mapper
public interface CmdExecutionLogMapper extends BaseMapper<CmdExecutionLog> {}