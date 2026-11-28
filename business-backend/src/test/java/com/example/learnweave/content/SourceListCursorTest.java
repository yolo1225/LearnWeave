package com.example.learnweave.content;

import com.example.learnweave.common.BusinessException;
import com.example.learnweave.content.service.impl.SourceListCursor;
import com.example.learnweave.identity.config.AuthProperties;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.time.LocalDateTime;
import java.util.Base64;
import java.util.List;

import static org.assertj.core.api.Assertions.*;

class SourceListCursorTest {
    static AuthProperties testAuth() {
        // 测试专用固定值，绝不读取或写出本机业务密钥。
        return new AuthProperties(Base64.getEncoder().encodeToString(new byte[32]),
                "test", "test", 15, 7, false, List.of("http://localhost:5173"));
    }

    @Test void cursorRoundTripsMicrosecondsAndBindsEveryQueryDimension() {
        var cursors = new SourceListCursor(testAuth(), JsonMapper.builder().build());
        var position = new SourceListCursor.Position(LocalDateTime.parse("2026-11-26T01:02:03.123456"),
                "11111111-1111-4111-8111-111111111111");
        String token = cursors.encode("owner", "collection", 20, position);
        assertThat(cursors.decode(token, "owner", "collection", 20)).isEqualTo(position);
        assertThat(cursors.decode(null, "owner", "collection", 20)).isNull();
        for (Runnable decode : List.<Runnable>of(
                () -> cursors.decode(token, "other", "collection", 20),
                () -> cursors.decode(token, "owner", "other", 20),
                () -> cursors.decode(token, "owner", "collection", 1))) {
            assertThatThrownBy(decode::run).isInstanceOfSatisfying(BusinessException.class,
                    error -> assertThat(error.getCode()).isEqualTo("INVALID_CURSOR"));
        }
    }

    @Test void corruptedAndOversizedCursorsAreClientErrors() {
        var cursors = new SourceListCursor(testAuth(), JsonMapper.builder().build());
        String token = cursors.encode("a", "b", 1, new SourceListCursor.Position(
                LocalDateTime.now(), "11111111-1111-4111-8111-111111111111"));
        for (String invalid : List.of("", "no-dot", "a.b.c", "*.!", "x".repeat(2049),
                (token.startsWith("A") ? "B" : "A") + token.substring(1))) {
            assertThatThrownBy(() -> cursors.decode(invalid, "a", "b", 1))
                    .isInstanceOfSatisfying(BusinessException.class,
                            error -> assertThat(error.getCode()).isEqualTo("INVALID_CURSOR"));
        }
    }
}
