package com.lotflow.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.lotflow.entity.AiApprovalActionDO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/**
 * AI Copilot HITL 写操作审批提案持久化接口。
 *
 * @author LotFlow
 * @date 2026/12/09
 */
@Mapper
public interface AiApprovalActionMapper extends BaseMapper<AiApprovalActionDO> {

    /**
     * 按线程 ID 加锁查询当前待审批提案，防止并发双击重复执行改价或下架。
     *
     * @param threadId LangGraph 线程 ID
     * @return 待审批记录，不存在返回 {@code null}
     */
    @Select("""
            select id, thread_id, conversation_id, user_id, listing_id, action_type,
                   payload_json, status, reject_reason, executed_at, idempotency_key,
                   create_time, update_time, is_deleted as deleted, version
            from ai_approval_action
            where thread_id = #{threadId} and is_deleted = false
            order by id desc
            limit 1
            for update
            """)
    AiApprovalActionDO selectLatestByThreadForUpdate(@Param("threadId") String threadId);
}
