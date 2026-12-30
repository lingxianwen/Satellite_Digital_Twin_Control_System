package org.example.satellite.entity;


import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import java.time.LocalDateTime;

/**
 * 用户表
 * 对应数据库表: sys_user
 */
@Data // Lombok注解，自动生成Getter/Setter/ToString
@TableName("sys_user") // 指定数据库表名
public class SysUser {

    /**
     * 用户ID (主键)
     * IdType.AUTO 表示数据库自增 (AUTO_INCREMENT)
     */
    @TableId(value = "user_id", type = IdType.AUTO)
    private Long userId;

    /** 用户名 */
    private String username;

    /** 密码 (存加密后的字符串) */
    private String password;

    /** 角色 (例如: ADMIN, OPERATOR) */
    private String role;

    /** 创建时间 */
    private LocalDateTime createTime;
}