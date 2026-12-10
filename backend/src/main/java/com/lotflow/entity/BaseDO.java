package com.lotflow.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.Version;
import lombok.Getter;
import lombok.Setter;

import java.time.OffsetDateTime;

/**
 * 业务数据对象公共基类，遵循阿里黄山版建表三字段与逻辑删除规约。
 *
 * @author LotFlow
 * @date 2026/12/09
 */
@Getter
@Setter
public abstract class BaseDO {

    /** 主键 ID。 */
    @TableId(type = IdType.AUTO)
    private Long id;

    /** 创建时间（UTC）。 */
    @TableField(fill = FieldFill.INSERT)
    private OffsetDateTime createTime;

    /** 更新时间（UTC）。 */
    @TableField(fill = FieldFill.INSERT_UPDATE)
    private OffsetDateTime updateTime;

    /** 逻辑删除标记（对应数据库 is_deleted）。 */
    @TableLogic
    @TableField("is_deleted")
    private Boolean deleted;

    /** 乐观锁版本号。 */
    @Version
    private Long version;
}
