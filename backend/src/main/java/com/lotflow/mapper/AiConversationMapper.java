package com.lotflow.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.lotflow.entity.AiConversationDO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * AI Copilot 多轮对话会话头持久化接口。
 *
 * @author LotFlow
 * @date 2026/12/09
 */
@Mapper
public interface AiConversationMapper extends BaseMapper<AiConversationDO> {

    /**
     * 按 LangGraph threadId 查询会话头。
     *
     * @param threadId 线程唯一标识
     * @return 会话头记录，不存在返回 {@code null}
     */
    @Select("""
            select id, thread_id, user_id, title, last_intent, message_count, last_message_at,
                   create_time, update_time, is_deleted as deleted, version
            from ai_conversation
            where thread_id = #{threadId} and is_deleted = false
            """)
    AiConversationDO selectByThreadId(@Param("threadId") String threadId);

    /**
     * 按用户 ID 倒序分页读取最近会话列表。
     *
     * @param userId 用户 ID
     * @param limit 返回条数上限
     * @return 会话头列表
     */
    @Select("""
            select id, thread_id, user_id, title, last_intent, message_count, last_message_at,
                   create_time, update_time, is_deleted as deleted, version
            from ai_conversation
            where user_id = #{userId} and is_deleted = false
            order by last_message_at desc, id desc
            limit #{limit}
            """)
    List<AiConversationDO> selectRecentByUser(@Param("userId") long userId,
                                              @Param("limit") int limit);
}
