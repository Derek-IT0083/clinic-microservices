package com.clinic.ai.support;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import org.springframework.ai.chat.client.ChatClient;

/** 假的 ChatClient：所有串接呼叫都回傳自己，call().content() 與 call().entity() 回傳固定值 */
public final class FakeChatClient {

    private FakeChatClient() {}

    @SuppressWarnings({"unchecked", "rawtypes"})
    public static ChatClient replying(String reply, Object entity) {
        ChatClient.CallResponseSpec call = mock(ChatClient.CallResponseSpec.class);
        when(call.content()).thenReturn(reply);
        if (entity != null) {
            when(call.entity(any(Class.class))).thenReturn(entity);
        }
        ChatClient.ChatClientRequestSpec spec = mock(ChatClient.ChatClientRequestSpec.class, invocation -> {
            Class<?> type = invocation.getMethod().getReturnType();
            if (type.equals(ChatClient.CallResponseSpec.class)) {
                return call;
            }
            if (type.equals(ChatClient.ChatClientRequestSpec.class)) {
                return invocation.getMock();
            }
            return null;
        });
        ChatClient client = mock(ChatClient.class);
        when(client.prompt()).thenReturn(spec);
        return client;
    }
}