package com.lotflow.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Getter;
import lombok.Setter;

import java.time.OffsetDateTime;

/**
 * RabbitMQ 消费者幂等去重记录数据对象。
 *
 * @author LotFlow
 * @date 2026/12/09
 */
@Getter
@Setter
@TableName("consumed_event")
public class ConsumedEventDO {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long eventId;
    private String consumerName;
    private String status;
    private Integer retryCount;
    private String lastError;
    private OffsetDateTime startedAt;
    private OffsetDateTime completedAt;

    @TableField(fill = FieldFill.INSERT)
    private OffsetDateTime createTime;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private OffsetDateTime updateTime;
}
