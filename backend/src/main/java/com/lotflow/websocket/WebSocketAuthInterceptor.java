package com.lotflow.websocket;

import com.lotflow.service.ChatService;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

/** WebSocket 连接身份和订阅权限校验。 */
@Component
public class WebSocketAuthInterceptor implements ChannelInterceptor {

    private final ChatService chatService;

    public WebSocketAuthInterceptor(ChatService chatService) {
        this.chatService = chatService;
    }

    @Override
    public Message<?> preSend(Message<?> message, MessageChannel channel) {
        StompHeaderAccessor accessor = MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
        if (accessor == null) {
            return message;
        }
        if (accessor.getCommand() == StompCommand.CONNECT) {
            Object userId = resolveSessionUserId(accessor);
            if (userId == null) {
                throw new IllegalArgumentException("WebSocket authentication required");
            }
            Authentication authentication = UsernamePasswordAuthenticationToken.authenticated(
                    userId.toString(), null, List.of(new SimpleGrantedAuthority("ROLE_USER")));
            accessor.setUser(authentication);
        }
        if (accessor.getCommand() == StompCommand.SUBSCRIBE) {
            authorizeSubscription(accessor);
        }
        return message;
    }

    private Object resolveSessionUserId(StompHeaderAccessor accessor) {
        Map<String, Object> attrs = accessor.getSessionAttributes();
        return attrs == null ? null : attrs.get(WebSocketTicketHandshakeInterceptor.USER_ID_ATTRIBUTE);
    }

    private void authorizeSubscription(StompHeaderAccessor accessor) {
        String destination = accessor.getDestination();
        // 拍卖行情是公开频道；聊天频道还必须证明当前用户属于该会话。
        if (destination == null || destination.startsWith("/topic/auctions/")) {
            return;
        }
        if (destination.startsWith("/topic/conversations/")) {
            String principalName = accessor.getUser() != null ? accessor.getUser().getName() : null;
            if (principalName == null) {
                Object sessionUid = resolveSessionUserId(accessor);
                principalName = sessionUid == null ? null : sessionUid.toString();
            }
            if (principalName != null) {
                long conversationId = Long.parseLong(destination.substring("/topic/conversations/".length()));
                long userId = Long.parseLong(principalName);
                if (!chatService.canAccess(conversationId, userId)) {
                    throw new IllegalArgumentException("conversation subscription forbidden");
                }
                return;
            }
        }
        throw new IllegalArgumentException("unsupported subscription destination");
    }
}
