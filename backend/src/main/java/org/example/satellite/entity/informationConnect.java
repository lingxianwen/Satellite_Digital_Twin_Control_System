package org.example.satellite.entity;


import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/**
 * 卫星_遥测关联表
 * 对应数据库表: information_connect
 */
@Data
@TableName("information_connect")
public class informationConnect {
    @TableId(type = IdType.AUTO)
    private Long informationConnectId;

    private String apid;

    private String satelliteCode;
}
