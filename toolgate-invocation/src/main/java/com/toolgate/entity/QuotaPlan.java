package com.toolgate.entity;

import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

@Data
/**
 * 教学说明：数据库实体：字段对应表记录，TableName 指定表，TableId 标记主键，TableField 声明时间填充等规则。Data 自动生成访问器；JsonIgnore 字段不会出现在普通 JSON 返回中。对照下方字段及建表 SQL 阅读，不应将实体误认为业务服务。
 * 文件路径：src/main/java/com/agentgate/entity/QuotaPlan.java
 * 阅读建议：先看字段和入口方法，再沿调用链阅读异常分支与数据访问。
 */
public class QuotaPlan implements Serializable {

    private static final long serialVersionUID = 1L;

    private Long id;
    private String name;
    private Integer qpsLimit;
    private Integer dailyQuota;
    private Integer monthlyQuota;
    private String description;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;
}
