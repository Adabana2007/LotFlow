package com.lotflow.service;

import com.lotflow.dto.AssistantApprovalDTO;
import com.lotflow.dto.AssistantStreamRequestDTO;
import com.lotflow.vo.AiApprovalResultVO;
import com.lotflow.vo.AiConversationVO;
import com.lotflow.vo.AiMessageVO;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.List;

/**
 * AI Copilot 多轮对话流式代理、历史会话持久化与 HITL 审批真实执行服务。
 *
 * @author LotFlow
 * @date 2026/12/09
 */
public interface AiCopilotService {

    /**
     * 打开 SSE 流式会话：落库用户消息、代理 Python 流式事件并在客户端断连时主动取消上游订阅。
     *
     * @param userId 当前登录用户 ID
     * @param request 提问与可选续聊 threadId
     * @return Servlet SSE 发射器
     */
    SseEmitter stream(long userId, AssistantStreamRequestDTO request);

    /**
     * 查询当前用户最近的 AI Copilot 多轮会话列表。
     *
     * @param userId 当前登录用户 ID
     * @param limit 返回数量上限
     * @return 会话列表（绝不返回 {@code null}）
     */
    List<AiConversationVO> listConversations(long userId, int limit);

    /**
     * 查询指定会话线程的完整消息历史（严格校验会话归属权）。
     *
     * @param userId 当前登录用户 ID
     * @param threadId 会话线程 ID
     * @return 消息列表（绝不返回 {@code null}）
     */
    List<AiMessageVO> listMessages(long userId, String threadId);

    /**
     * 审批并执行 HITL 写操作提案：强制校验用户归属与商品状态，在数据库事务内真实改价/下架并提交后回调 Python 收尾。
     *
     * @param userId 当前登录用户 ID
     * @param threadId 挂起线程 ID
     * @param request 审批结论（批准/拒绝）
     * @return 执行结果视图
     */
    AiApprovalResultVO resolveApproval(long userId, String threadId, AssistantApprovalDTO request);
}
