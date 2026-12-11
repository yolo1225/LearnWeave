package com.example.learnweave.content;

import com.example.learnweave.common.BusinessException;
import com.example.learnweave.content.service.impl.SourceAcceptancePolicy;
import com.example.learnweave.platform.PlatformConfigService;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SourceAcceptancePolicyTest {
    private final SourceAcceptancePolicy policy = new SourceAcceptancePolicy();

    @Test
    void configuredTextLimitIsAppliedAtByteBoundary() {
        // 配置值以整数 bytes 表达；边界检查不依赖前端提示。
        var config = new PlatformConfigService.Snapshot(7, false, 50, 4, "vlm", 5, false);
        assertThat(policy.validateDeclaration("notes.txt", 4, config).mediaType()).isEqualTo("text/plain");
        assertThatThrownBy(() -> policy.validateDeclaration("notes.txt", 5, config))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("文件超过允许大小");
    }

    @Test
    void pdfRequiresThePublishedFeatureSwitchAndConfiguredMineruKey() {
        var disabled = new PlatformConfigService.Snapshot(3, false, 100, 20, "vlm", 5, true);
        assertThatThrownBy(() -> policy.validateDeclaration("handout.pdf", 8, disabled))
                .isInstanceOf(BusinessException.class);
        var enabled = new PlatformConfigService.Snapshot(4, true, 100, 20, "vlm", 5, true);
        assertThat(policy.validateDeclaration("handout.pdf", 8, enabled).mediaType()).isEqualTo("application/pdf");
        var missingKey = new PlatformConfigService.Snapshot(5, true, 100, 20, "vlm", 5, false);
        assertThatThrownBy(() -> policy.validateDeclaration("handout.pdf", 8, missingKey))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void pdfMagicIsCheckedBeforeItsDigestIsAccepted() throws Exception {
        var format = new SourceAcceptancePolicy.Format("pdf", "application/pdf");
        assertThatThrownBy(() -> policy.inspect(new ByteArrayInputStream("not a pdf".getBytes()), 9, format))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void objectInspectionUsesFrozenLimitRatherThanCurrentDefault() throws Exception {
        var frozen = new PlatformConfigService.Snapshot(7, false, 50, 4, "vlm", 5, false);
        var format = new SourceAcceptancePolicy.Format("txt", "text/plain");
        assertThat(policy.inspect(new ByteArrayInputStream(new byte[]{65, 66, 67, 68}), 4, format, frozen)
                .byteSize()).isEqualTo(4);
        assertThatThrownBy(() -> policy.inspect(new ByteArrayInputStream(new byte[5]), 5, format, frozen))
                .isInstanceOf(BusinessException.class);
    }
}
