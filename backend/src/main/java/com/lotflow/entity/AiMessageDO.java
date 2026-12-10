package com.lotflow.entity;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import com.lotflow.common.JsonbStringTypeHandler;
import com.lotflow.entity.enums.DomainEnums.AiMessageRole;
import lombok.Getter;
import lombok.Setter;

import java.time.OffsetDateTime;

/**
 * AI Copilot 多轮消息、知识库引用与推理轨迹持久化数据对象。
 *
 * @author LotFlow
 * @date 2026/12/09
 */
@Getter
@Setter
@TableName(value = "ai_message", autoResultMap = true)
public class AiMessageDO {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long conversationId;
    private AiMessageRole role;
    private String content;
    private String intent;

    /** 知识库引用快照 JSON 数组。 */
    @TableField(typeHandler = JsonbStringTypeHandler.class)
    private String citationsJson;

    /** Agent 节点推理与工具调用轨迹 JSON 数组。 */
    @TableField(typeHandler = JsonbStringTypeHandler.class)
    private String traceStepsJson;

    private String modelName;
    private Integer promptTokens;
    private Integer completionTokens;

    /** 本轮端到端延迟（毫秒）。 */
    private Long latencyMs;

    /** 是否命中规则库语义缓存。 */
    @TableField("is_cache_hit")
    private Boolean cacheHit;

    private String traceId;

    @TableField(fill = FieldFill.INSERT)
    private OffsetDateTime createTime;

    @TableField(fill = FieldFill.INSERT_UPDATE)
    private OffsetDateTime updateTime;

    @TableLogic
    @TableField("is_deleted")
    private Boolean deleted;
}
