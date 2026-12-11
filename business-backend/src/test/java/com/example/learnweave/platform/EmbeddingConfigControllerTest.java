package com.example.learnweave.platform;

import com.example.learnweave.common.BusinessException;
import com.example.learnweave.content.storage.IndexExecutorClient;
import com.example.learnweave.identity.dto.IdentityResponse;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class EmbeddingConfigControllerTest {
    private final IndexExecutorClient client = mock(IndexExecutorClient.class);
    private final EmbeddingConfigController controller = new EmbeddingConfigController(client);

    @Test void rejectsAnonymousAndOrdinaryUsersBeforeCallingInternalService() {
        assertThatThrownBy(() -> controller.get(null, new MockHttpServletRequest()))
                .isInstanceOf(BusinessException.class);
        var user = new IdentityResponse("id", "user", "user", "user", "active", "learner");
        assertThatThrownBy(() -> controller.get(user, new MockHttpServletRequest()))
                .isInstanceOf(BusinessException.class);
        verifyNoInteractions(client);
    }

    @Test void adminReadsAndWritesThroughAuthenticatedClientWithNoStore() {
        var admin = new IdentityResponse("id", "admin", "admin", "admin", "active", "learner");
        var body = JsonMapper.builder().build().createObjectNode().put("model", "test-model");
        when(client.call("GET", "/internal/v1/runtime/embedding", null)).thenReturn(body);
        when(client.call("PUT", "/internal/v1/runtime/embedding", body)).thenReturn(body);
        assertThat(controller.get(admin, new MockHttpServletRequest()).getHeaders().getCacheControl())
                .isEqualTo("no-store");
        assertThat(controller.save(admin, body, new MockHttpServletRequest()).getBody().data()).isEqualTo(body);
    }
}
