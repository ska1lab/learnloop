package cn.learnloop.system.ai.indexing.parser;

/**
 * 解析与分块限额。默认值来自 ADR-0012/ADR-0015 首版配置；上层可以通过 Builder 注入更小或实验用参数。
 */
public record ParseLimits(
        long maxPdfBytes,
        long maxPptxBytes,
        long maxDocxBytes,
        long maxTextBytes,
        int maxPdfPages,
        int maxPptxSlides,
        long maxOfficeUncompressedBytes,
        int maxOfficeEntries,
        int maxExtractedChars,
        int maxChunks,
        long maxParseMillis,
        ChunkLimits chunk
) {

    public static final long MIB = 1024L * 1024L;
    public static final long DEFAULT_MAX_PDF_BYTES = 50L * MIB;
    public static final long DEFAULT_MAX_PPTX_BYTES = 50L * MIB;
    public static final long DEFAULT_MAX_DOCX_BYTES = 30L * MIB;
    public static final long DEFAULT_MAX_TEXT_BYTES = 5L * MIB;
    public static final int DEFAULT_MAX_PDF_PAGES = 1000;
    public static final int DEFAULT_MAX_PPTX_SLIDES = 500;
    public static final long DEFAULT_MAX_OFFICE_UNCOMPRESSED_BYTES = 256L * MIB;
    public static final int DEFAULT_MAX_OFFICE_ENTRIES = 5000;
    public static final int DEFAULT_MAX_EXTRACTED_CHARS = 2_000_000;
    public static final int DEFAULT_MAX_CHUNKS = 5000;
    public static final long DEFAULT_MAX_PARSE_MILLIS = 120_000L;

    public ParseLimits {
        if (maxPdfBytes <= 0 || maxPptxBytes <= 0 || maxDocxBytes <= 0 || maxTextBytes <= 0) {
            throw new IllegalArgumentException("文件大小上限必须为正数");
        }
        if (maxPdfPages <= 0 || maxPptxSlides <= 0 || maxOfficeEntries <= 0) {
            throw new IllegalArgumentException("页数、幻灯片数与条目数上限必须为正数");
        }
        if (maxOfficeUncompressedBytes <= 0 || maxExtractedChars <= 0 || maxChunks <= 0 || maxParseMillis <= 0) {
            throw new IllegalArgumentException("解压、字符、切片与耗时上限必须为正数");
        }
        if (chunk == null) {
            throw new IllegalArgumentException("缺少分块参数");
        }
    }

    public static ParseLimits defaults() {
        return builder().build();
    }

    public static Builder builder() {
        return new Builder();
    }

    /**
     * 中文切片参数。target 为目标长度，范围 [minChars, maxChars]，相邻块重叠 overlapChars 字。
     */
    public record ChunkLimits(int targetChars, int minChars, int maxChars, int overlapChars, int shortMergeChars) {

        public ChunkLimits {
            if (minChars <= 0 || maxChars < 2 || targetChars < minChars || targetChars > maxChars) {
                throw new IllegalArgumentException("分块目标/最小/最大长度不合法");
            }
            if (overlapChars < 0 || overlapChars >= targetChars) {
                throw new IllegalArgumentException("分块重叠长度不合法");
            }
            if (shortMergeChars < 0) {
                throw new IllegalArgumentException("短片段合并阈值不合法");
            }
        }

        public static ChunkLimits defaults() {
            return new ChunkLimits(500, 400, 600, 80, 50);
        }
    }

    public static final class Builder {

        private long maxPdfBytes = DEFAULT_MAX_PDF_BYTES;
        private long maxPptxBytes = DEFAULT_MAX_PPTX_BYTES;
        private long maxDocxBytes = DEFAULT_MAX_DOCX_BYTES;
        private long maxTextBytes = DEFAULT_MAX_TEXT_BYTES;
        private int maxPdfPages = DEFAULT_MAX_PDF_PAGES;
        private int maxPptxSlides = DEFAULT_MAX_PPTX_SLIDES;
        private long maxOfficeUncompressedBytes = DEFAULT_MAX_OFFICE_UNCOMPRESSED_BYTES;
        private int maxOfficeEntries = DEFAULT_MAX_OFFICE_ENTRIES;
        private int maxExtractedChars = DEFAULT_MAX_EXTRACTED_CHARS;
        private int maxChunks = DEFAULT_MAX_CHUNKS;
        private long maxParseMillis = DEFAULT_MAX_PARSE_MILLIS;
        private ChunkLimits chunk = ChunkLimits.defaults();

        private Builder() {
        }

        public Builder maxPdfBytes(long value) {
            this.maxPdfBytes = value;
            return this;
        }

        public Builder maxPptxBytes(long value) {
            this.maxPptxBytes = value;
            return this;
        }

        public Builder maxDocxBytes(long value) {
            this.maxDocxBytes = value;
            return this;
        }

        public Builder maxTextBytes(long value) {
            this.maxTextBytes = value;
            return this;
        }

        public Builder maxPdfPages(int value) {
            this.maxPdfPages = value;
            return this;
        }

        public Builder maxPptxSlides(int value) {
            this.maxPptxSlides = value;
            return this;
        }

        public Builder maxOfficeUncompressedBytes(long value) {
            this.maxOfficeUncompressedBytes = value;
            return this;
        }

        public Builder maxOfficeEntries(int value) {
            this.maxOfficeEntries = value;
            return this;
        }

        public Builder maxExtractedChars(int value) {
            this.maxExtractedChars = value;
            return this;
        }

        public Builder maxChunks(int value) {
            this.maxChunks = value;
            return this;
        }

        public Builder maxParseMillis(long value) {
            this.maxParseMillis = value;
            return this;
        }

        public Builder chunk(ChunkLimits value) {
            this.chunk = value;
            return this;
        }

        public ParseLimits build() {
            return new ParseLimits(maxPdfBytes, maxPptxBytes, maxDocxBytes, maxTextBytes, maxPdfPages,
                    maxPptxSlides, maxOfficeUncompressedBytes, maxOfficeEntries, maxExtractedChars, maxChunks,
                    maxParseMillis, chunk);
        }
    }
}
