package com.example.learnweave.platform;

import java.util.List;

public interface PlatformConfigService {
    record Snapshot(long version, boolean pdfEnabled, long pdfMaxFileBytes, long textMaxFileBytes,
                    String mineruModelVersion, int topK, boolean mineruKeyConfigured, PdfProcessingLimits pdfLimits) {
        public Snapshot(long version, boolean pdfEnabled, long pdfMaxFileBytes, long textMaxFileBytes,
                        String mineruModelVersion, int topK, boolean mineruKeyConfigured) {
            this(version, pdfEnabled, pdfMaxFileBytes, textMaxFileBytes, mineruModelVersion, topK,
                    mineruKeyConfigured, PdfProcessingLimits.defaults(pdfMaxFileBytes));
        }
    }
    record Change(long expectedVersion, boolean pdfEnabled, long pdfMaxFileBytes,
                  long textMaxFileBytes, String mineruModelVersion, int topK,
                  String mineruApiKey, String reason, PdfProcessingLimits pdfLimits) {
        public Change(long expectedVersion, boolean pdfEnabled, long pdfMaxFileBytes,
                      long textMaxFileBytes, String mineruModelVersion, int topK,
                      String mineruApiKey, String reason) {
            this(expectedVersion, pdfEnabled, pdfMaxFileBytes, textMaxFileBytes,
                    mineruModelVersion, topK, mineruApiKey, reason, PdfProcessingLimits.defaults(pdfMaxFileBytes));
        }
    }
    Snapshot current(String actorId);
    Snapshot effective();
    Snapshot version(long version);
    Snapshot update(String actorId, Change change);
    List<Snapshot> history();
    /** 仅供服务内部受控 worker 使用；不得经浏览器配置接口返回。 */
    String mineruApiKey(long version);
}
