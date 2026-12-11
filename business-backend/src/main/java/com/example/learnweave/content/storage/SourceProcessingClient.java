package com.example.learnweave.content.storage;

import com.example.learnweave.common.BusinessException;
import com.example.learnweave.content.dto.SourceProcessingResult;
import com.example.learnweave.content.mapper.SourceMapper.Work;
import com.example.learnweave.content.processing.SourceProcessingException;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

@Component
public class SourceProcessingClient {
    public static final String VERSION = "langchain-text-1";
    private final IndexExecutorClient executor;

    public SourceProcessingClient(IndexExecutorClient executor) {
        this.executor = executor;
    }

    public void acceptPdf(Work work, String token, Map<String, Object> command) {
        var identity = new java.util.HashMap<>(command);
        identity.put("schemaVersion", "source-processing-2");
        identity.put("sourceVersionId", work.versionPublic());
        identity.put("leaseToken", token);
        identity.put("mediaType", work.mediaType());
        executor.call("POST", "/internal/v1/pdf-tasks", identity);
    }

    public SourceProcessingResult process(Work work, String token) {
        String inputHash = work.digest().toLowerCase(Locale.ROOT);
        var command = Map.of(
                "schemaVersion", "source-processing-1", "jobId", work.jobPublic(),
                "sourceVersionId", work.versionPublic(), "attempt", work.attempt() + 1,
                "leaseToken", token, "mediaType", work.mediaType(), "processorVersion", work.processorVersion(),
                "configHash", work.configHash(), "inputHash", inputHash, "byteSize", work.byteSize());
        JsonNode response;
        try {
            response = executor.call("POST", "/internal/v1/source-processing-tasks", command);
        } catch (BusinessException failure) {
            if (!"INDEX_EXECUTOR_UNAVAILABLE".equals(failure.getCode())) throw failure;
            try {
                response = executor.call("GET", "/internal/v1/source-processing-tasks/"
                        + work.jobPublic() + "/" + (work.attempt() + 1) + "/result", null, token);
            } catch (BusinessException lookup) {
                if (lookup.getStatus().value() != 404) throw lookup;
                throw failure;
            }
        }
        if (!inputHash.equals(response.path("inputHash").asText()) || !response.path("blocks").isArray()
                || response.path("blocks").size() > 500) {
            throw new SourceProcessingException("INVALID_RESULT");
        }
        var blocks = new ArrayList<SourceProcessingResult.Block>();
        var body = new StringBuilder();
        for (JsonNode block : response.path("blocks")) {
            var locator = block.path("locator");
            var text = block.path("text");
            if (!"textRange".equals(locator.path("kind").asText()) || !text.isString()
                    || !("block-" + blocks.size()).equals(block.path("blockId").asText())) {
                throw new SourceProcessingException("INVALID_RESULT");
            }
            body.append(text.asText());
            blocks.add(new SourceProcessingResult.Block(block.path("blockId").asText(),
                    block.path("ordinal").asInt(-1), text.asText(), new SourceProcessingResult.TextLocator(
                    locator.path("startCodePoint").asInt(-1), locator.path("endCodePoint").asInt(-1))));
        }
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(body.toString().getBytes(StandardCharsets.UTF_8));
            if (!HexFormat.of().formatHex(digest).equals(response.path("resultHash").asText())) {
                throw new SourceProcessingException("INVALID_RESULT");
            }
        } catch (NoSuchAlgorithmException failure) {
            throw new IllegalStateException("SHA-256 unavailable", failure);
        }
        return new SourceProcessingResult(response.path("schemaVersion").asText(), response.path("jobId").asText(),
                response.path("sourceVersionId").asText(), response.path("attempt").asInt(-1),
                response.path("leaseToken").asText(), response.path("processorVersion").asText(),
                response.path("configHash").asText(), blocks);
    }
}
