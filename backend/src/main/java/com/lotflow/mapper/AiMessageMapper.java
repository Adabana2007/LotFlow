package com.lotflow.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.lotflow.entity.AiMessageDO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * AI Copilot 多轮消息持久化接口。
 *
 * @author LotFlow
 * @date 2026/12/09
 */
@Mapper
public interface AiMessageMapper extends BaseMapper<AiMessageDO> {

    /**
     * 按会话 ID 顺序查询历史消息，用于前端刷新恢复完整对话流与引用抽屉。
     *
     * @param conversationId 会话主键 ID
     * @param limit 最大条数
     * @return 按时间正序排列的消息列表
     */
    @Select("""
            select id, conversation_id, role, content, intent, citations_json, trace_steps_json,
                   model_name, prompt_tokens, completion_tokens, latency_ms,
                   is_cache_hit as cache_hit, trace_id, create_time, update_time,
                   is_deleted as deleted
            from ai_message
            where conversation_id = #{conversationId} and is_deleted = false
            order by id asc
            limit #{limit}
            """)
    List<AiMessageDO> selectByConversation(@Param("conversationId") long conversationId,
                                           @Param("limit") int limit);
}
