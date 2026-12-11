package com.example.learnweave.platform;

/** PDF 任务冻结的资源限制；构造时校验，不能保存前后端互不一致的值。 */
public record PdfProcessingLimits(long maxInputBytes, int maxPages, long maxArchiveBytes,
        long maxUncompressedBytes, int maxArchiveEntries, long maxJsonBytes,
        int maxBlocks, int maxTextCodePoints, int maxImages, long maxImageBytes,
        long maxImagePixels, long maxDerivedBytes, int maxTableRows, int maxTableColumns,
        int maxTableCells, int supplierTimeoutSeconds) {
    public PdfProcessingLimits {
        if (!within(maxInputBytes, 200_000_000L) || !within(maxPages, 200)
                || !within(maxArchiveBytes, 536_870_912L) || !within(maxUncompressedBytes, 1_073_741_824L)
                || !within(maxArchiveEntries, 20_000) || !within(maxJsonBytes, 67_108_864L)
                || !within(maxBlocks, 20_000) || !within(maxTextCodePoints, 1_000_000)
                || !within(maxImages, 1000) || !within(maxImageBytes, 20_000_000L)
                || !within(maxImagePixels, 40_000_000L) || !within(maxDerivedBytes, 1_000_000_000L)
                || !within(maxTableRows, 10_000) || !within(maxTableColumns, 1000)
                || !within(maxTableCells, 100_000) || supplierTimeoutSeconds < 30 || supplierTimeoutSeconds > 7200) {
            throw new IllegalArgumentException("INVALID_PDF_PROCESSING_LIMITS");
        }
    }

    private static boolean within(long value, long maximum) { return value >= 1 && value <= maximum; }

    public static PdfProcessingLimits defaults(long inputBytes) {
        return new PdfProcessingLimits(Math.min(inputBytes, 200_000_000L), 200, 134_217_728,
                536_870_912, 10_000, 16_777_216, 10_000, 1_000_000, 500,
                10_000_000, 20_000_000, 500_000_000, 2000, 200, 20_000, 1800);
    }
}
