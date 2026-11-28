package com.example.learnweave.content.dto;

import java.util.List;

public record SourceProcessingResult(
        String schemaVersion,
        String jobId,
        String sourceVersionId,
        int attempt,
        String leaseToken,
        String processorVersion,
        String configHash,
        List<Block> blocks) {

    public SourceProcessingResult {
        blocks = List.copyOf(blocks);
    }

    public record Block(String blockId, int ordinal, String text, Locator locator) {
    }

    public sealed interface Locator permits TextLocator, PageLocator {
        String kind();
    }

    public record TextLocator(int startCodePoint, int endCodePoint) implements Locator {
        @Override
        public String kind() {
            return "textRange";
        }
    }

    public record PageLocator(int pageNumber, double x, double y,
                              double width, double height) implements Locator {
        @Override
        public String kind() {
            return "pageRegion";
        }
    }
}