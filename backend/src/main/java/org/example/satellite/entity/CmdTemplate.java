package org.example.satellite.entity;


import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/**
 * 指令模板表 (菜单)
 * 对应数据库表: cmd_template
 */
@Data
@TableName("cmd_template")
public class CmdTemplate {

    /** 指令代码 (主键, 如: CMD_MOVE_01) */
    @TableId(value = "cmd_code", type = IdType.INPUT)
    private String cmdCode;

    /** 指令名称 */
    private String cmdName;

    /** * 参数定义 (JSON字符串)
     * 例如: {"speed": "double", "duration": "int"}
     */
    private String paramsDef;

    /** 是否为外部Excel导入 (1:是, 0:否) */
    private Integer isImported;
}