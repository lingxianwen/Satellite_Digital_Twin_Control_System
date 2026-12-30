package org.example.satellite.entity;


import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/**
 * 卫星表
 * 对应数据库表: satellite
 */
@Data
@TableName("satellite")
public class satellite {

    @TableId(type = IdType.AUTO)
    private Long satelliteId;

    private String satelliteName;

    private String satelliteCode;
}
