package org.example.satellite.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.example.satellite.telemetry.pojo.TelemetryParamDef;

@Mapper
public interface TelemetryParamDefMapper extends BaseMapper<TelemetryParamDef> {}