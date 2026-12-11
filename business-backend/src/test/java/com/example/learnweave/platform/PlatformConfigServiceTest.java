package com.example.learnweave.platform;

import com.example.learnweave.common.BusinessException;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.ResultSetExtractor;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class PlatformConfigServiceTest {
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final PlatformTransactionManager transactions = mock(PlatformTransactionManager.class);
    private final PlatformConfigServiceImpl service = new PlatformConfigServiceImpl(jdbc,
            JsonMapper.builder().build(), new PlatformSecretCipher(""), transactions);

    @Test
    void zeroVersionUsesDefaultsWithoutLookingUpMissingRevision() {
        when(jdbc.query(anyString(), org.mockito.ArgumentMatchers.<ResultSetExtractor<Long>>any()))
                .thenReturn(0L);
        assertThat(service.effective().version()).isZero();
        verify(jdbc, never()).queryForObject(anyString(), eq(Long.class), anyLong());
    }

    @Test
    void initializationUpdatesTheMigratedSingletonInsteadOfInsertingAgain() {
        when(transactions.getTransaction(any())).thenReturn(mock(TransactionStatus.class));
        when(jdbc.query(anyString(), org.mockito.ArgumentMatchers.<ResultSetExtractor<Long>>any()))
                .thenReturn(0L);
        when(jdbc.queryForObject(anyString(), eq(Long.class), eq(1L))).thenReturn(1L);
        // 行更新失败必须中断，不能继续返回一个没有活动指针的配置。
        assertThatThrownBy(() -> service.current("synthetic-admin"))
                .isInstanceOf(IllegalStateException.class).hasMessage("PLATFORM_CONFIG_HEAD_MISSING");
        verify(jdbc).update("UPDATE platform_config_head SET revision_id=?,version=? WHERE id=1", 1L, 1L);
    }

    @Test
    void pdfCannotBeEnabledWithoutMineruCredentials() {
        assertThatThrownBy(() -> service.update("synthetic-admin", new PlatformConfigService.Change(
                1, true, 1048576, 1048576, "vlm", 5, null, "")))
                .isInstanceOfSatisfying(BusinessException.class,
                        error -> assertThat(error.getCode()).isEqualTo("MINERU_NOT_CONFIGURED"));
    }
}
