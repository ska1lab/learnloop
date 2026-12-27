package cn.learnloop.system.ai.indexing.parser;

import org.junit.jupiter.api.Test;

import java.lang.reflect.RecordComponent;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ParserLimitsTest {

    private final MaterialDocumentParser parser = new MaterialDocumentParser();

    @Test
    void nullOrEmptyInputFailsWithEmptyInput() {
        assertEquals(ParseFailureCode.EMPTY_INPUT,
                assertThrows(MaterialParseException.class, () -> parser.parse(null)).failureCode());
        assertEquals(ParseFailureCode.EMPTY_INPUT,
                assertThrows(MaterialParseException.class,
                        () -> parser.parse(ParseInput.of("a.txt", null))).failureCode());
        assertEquals(ParseFailureCode.EMPTY_INPUT,
                assertThrows(MaterialParseException.class,
                        () -> parser.parse(ParseInput.of("a.txt", new byte[0]))).failureCode());
    }

    @Test
    void unsupportedExtensionsAndUnsafeFileNamesAreRejected() {
        byte[] bytes = "hello".getBytes(StandardCharsets.UTF_8);
        for (String name : new String[]{"a.doc", "a.ppt", "a.pptx.exe", "noext", "dir/a.txt",
                "dir\\a.txt", "a.txt\u0001", "  ", null}) {
            MaterialParseException ex = assertThrows(MaterialParseException.class,
                    () -> parser.parse(ParseInput.of(name, bytes)), "应拒绝文件名: " + name);
            assertEquals(ParseFailureCode.UNSUPPORTED_FORMAT, ex.failureCode());
        }
    }

    @Test
    void fileSizeLimitsAreEnforcedPerFormat() {
        byte[] bytes = "12345".getBytes(StandardCharsets.UTF_8);
        ParseLimits limits = ParseLimits.builder()
                .maxPdfBytes(4).maxPptxBytes(4).maxDocxBytes(4).maxTextBytes(4).build();
        for (String name : new String[]{"a.pdf", "a.pptx", "a.docx", "a.txt", "a.md"}) {
            MaterialParseException ex = assertThrows(MaterialParseException.class,
                    () -> parser.parse(ParseInput.of(name, bytes), limits), "应触发大小限制: " + name);
            assertEquals(ParseFailureCode.FILE_TOO_LARGE, ex.failureCode());
        }
    }

    @Test
    void extractedCharAndChunkLimitsAreEnforced() {
        byte[] bytes = "第一段足够长的内容。".getBytes(StandardCharsets.UTF_8);
        MaterialParseException chars = assertThrows(MaterialParseException.class,
                () -> parser.parse(ParseInput.of("chars.txt", bytes),
                        ParseLimits.builder().maxExtractedChars(2).build()));
        assertEquals(ParseFailureCode.LIMIT_EXCEEDED, chars.failureCode());

        byte[] longText = "中".repeat(1000).getBytes(StandardCharsets.UTF_8);
        MaterialParseException chunks = assertThrows(MaterialParseException.class,
                () -> parser.parse(ParseInput.of("chunks.txt", longText),
                        ParseLimits.builder().maxChunks(1).build()));
        assertEquals(ParseFailureCode.LIMIT_EXCEEDED, chunks.failureCode());
    }

    @Test
    void timeoutIsCheckedWithInjectedClock() {
        AtomicInteger calls = new AtomicInteger();
        MaterialDocumentParser timedParser = new MaterialDocumentParser(
                () -> calls.getAndIncrement() == 0 ? 0L : 2_000_000L);
        byte[] bytes = "第一段。\n\n第二段。".getBytes(StandardCharsets.UTF_8);

        MaterialParseException ex = assertThrows(MaterialParseException.class,
                () -> timedParser.parse(ParseInput.of("slow.txt", bytes),
                        ParseLimits.builder().maxParseMillis(1).build()));

        assertEquals(ParseFailureCode.PARSE_TIMEOUT, ex.failureCode());
    }

    @Test
    void slowLibraryCallIsBoundedByWallClockWatchdogAndFailsWithParseTimeout() {
        FormatParser slow = (content, context) -> {
            long end = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(800);
            while (System.nanoTime() < end) {
                try {
                    Thread.sleep(20);
                } catch (InterruptedException ignored) {
                    // 模拟忽略中断的库内部长耗时调用
                }
            }
            ParseDraft draft = new ParseDraft();
            draft.addUnit(context, UnitKind.PARAGRAPH, "段 1", SourceLocation.page(1), List.of(), "正文");
            return draft;
        };
        ParseLimits limits = ParseLimits.builder().maxParseMillis(80).build();
        byte[] stub = "stub".getBytes(StandardCharsets.UTF_8);
        try (MaterialDocumentParser.BoundedParseExecutor parseExecutor =
                     new MaterialDocumentParser.BoundedParseExecutor(2, "test-slow-parser-")) {
            MaterialDocumentParser slowParser = new MaterialDocumentParser(System::nanoTime,
                    format -> slow, parseExecutor);
            for (String name : new String[]{"slow.pdf", "slow.docx"}) {
                long started = System.nanoTime();
                MaterialParseException ex = assertThrows(MaterialParseException.class,
                        () -> slowParser.parse(ParseInput.of(name, stub), limits));
                long elapsedMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);
                assertEquals(ParseFailureCode.PARSE_TIMEOUT, ex.failureCode());
                assertTrue(elapsedMillis < 500, "watchdog 应快速返回超时: " + elapsedMillis + "ms");
            }
        }
    }

    @Test
    void watchdogCancelsCooperativeWorkerAfterTimeout() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch interrupted = new CountDownLatch(1);
        FormatParser blocking = (content, context) -> {
            started.countDown();
            try {
                Thread.sleep(10_000);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                interrupted.countDown();
                throw ParserSupport.failure(ParseFailureCode.PARSE_TIMEOUT, "文档解析超过时间预算");
            }
            ParseDraft draft = new ParseDraft();
            draft.addUnit(context, UnitKind.PARAGRAPH, "段 1", SourceLocation.page(1), List.of(), "正文");
            return draft;
        };
        ParseLimits limits = ParseLimits.builder().maxParseMillis(200).build();
        try (MaterialDocumentParser.BoundedParseExecutor parseExecutor =
                     new MaterialDocumentParser.BoundedParseExecutor(1, "test-coop-parser-")) {
            MaterialDocumentParser blockingParser = new MaterialDocumentParser(System::nanoTime,
                    format -> blocking, parseExecutor);

            MaterialParseException ex = assertThrows(MaterialParseException.class,
                    () -> blockingParser.parse(ParseInput.of("block.txt",
                            "正文".getBytes(StandardCharsets.UTF_8)), limits));

            assertEquals(ParseFailureCode.PARSE_TIMEOUT, ex.failureCode());
            assertTrue(started.await(1, TimeUnit.SECONDS));
            assertTrue(interrupted.await(1, TimeUnit.SECONDS), "超时后应中断工作线程以释放资源");
        }
    }

    @Test
    void boundedConcurrencyRejectsFastWhenSaturated() throws Exception {
        int maxConcurrency = 2;
        CountDownLatch started = new CountDownLatch(maxConcurrency);
        CountDownLatch release = new CountDownLatch(1);
        AtomicInteger active = new AtomicInteger();
        AtomicInteger maxActive = new AtomicInteger();
        FormatParser blocking = (content, context) -> {
            int current = active.incrementAndGet();
            maxActive.accumulateAndGet(current, Math::max);
            started.countDown();
            try {
                while (release.getCount() > 0) {
                    try {
                        release.await(20, TimeUnit.MILLISECONDS);
                    } catch (InterruptedException ignored) {
                        // 模拟不可中断的第三方库调用
                    }
                }
            } finally {
                active.decrementAndGet();
            }
            ParseDraft draft = new ParseDraft();
            draft.addUnit(context, UnitKind.PARAGRAPH, "段 1", SourceLocation.page(1), List.of(), "正文");
            return draft;
        };
        MaterialDocumentParser.BoundedParseExecutor parseExecutor =
                new MaterialDocumentParser.BoundedParseExecutor(maxConcurrency, "test-material-parser-");
        MaterialDocumentParser boundedParser = new MaterialDocumentParser(System::nanoTime,
                format -> blocking, parseExecutor);
        ParseLimits longLimit = ParseLimits.builder().maxParseMillis(5_000).build();
        ParseLimits shortLimit = ParseLimits.builder().maxParseMillis(2_000).build();
        ExecutorService callers = Executors.newFixedThreadPool(maxConcurrency);
        List<Future<ParsedMaterial>> accepted = new ArrayList<>();
        try {
            for (int i = 0; i < maxConcurrency; i++) {
                accepted.add(callers.submit(() -> boundedParser.parse(
                        ParseInput.of("busy.txt", "正文".getBytes(StandardCharsets.UTF_8)), longLimit)));
            }
            assertTrue(started.await(2, TimeUnit.SECONDS), "应达到并发上限");

            long startedAt = System.nanoTime();
            MaterialParseException rejected = assertThrows(MaterialParseException.class,
                    () -> boundedParser.parse(ParseInput.of("busy5.txt",
                            "正文".getBytes(StandardCharsets.UTF_8)), shortLimit));
            long elapsedMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAt);

            assertEquals(ParseFailureCode.LIMIT_EXCEEDED, rejected.failureCode());
            assertTrue(rejected.getMessage().contains("并发"), "满载拒绝应可区分: " + rejected.getMessage());
            assertTrue(elapsedMillis < 500, "满载应快速拒绝，实际 " + elapsedMillis + "ms");
        } finally {
            release.countDown();
            for (Future<ParsedMaterial> future : accepted) {
                future.get(5, TimeUnit.SECONDS);
            }
            callers.shutdownNow();
            parseExecutor.close();
        }
        assertEquals(maxConcurrency, maxActive.get(), "并发工作线程不得超过上限");
    }

    @Test
    void boundedExecutorReusesDaemonWorkerThreadsAcrossRequests() {
        List<Thread> workers = new ArrayList<>();
        FormatParser capture = (content, context) -> {
            workers.add(Thread.currentThread());
            ParseDraft draft = new ParseDraft();
            draft.addUnit(context, UnitKind.PARAGRAPH, "段 1", SourceLocation.page(1), List.of(), "正文");
            return draft;
        };
        try (MaterialDocumentParser.BoundedParseExecutor parseExecutor =
                     new MaterialDocumentParser.BoundedParseExecutor(1, "test-reuse-parser-")) {
            MaterialDocumentParser reuseParser = new MaterialDocumentParser(System::nanoTime,
                    format -> capture, parseExecutor);
            reuseParser.parse(ParseInput.of("a.txt", "正文".getBytes(StandardCharsets.UTF_8)));
            reuseParser.parse(ParseInput.of("b.txt", "正文".getBytes(StandardCharsets.UTF_8)));
        }
        assertEquals(2, workers.size());
        assertSame(workers.get(0), workers.get(1), "有界工作池应复用工作线程");
        assertTrue(workers.get(0).isDaemon(), "解析工作线程应为守护线程");
        assertEquals("test-reuse-parser-1", workers.get(0).getName());
    }

    @Test
    void runtimeFailureInChunkingIsWrappedAsMaterialParseException() {
        FormatParser malformedDraft = (content, context) -> {
            ParseDraft draft = new ParseDraft();
            draft.units.add(new SourceUnit(-1, UnitKind.PARAGRAPH, "段 1",
                    SourceLocation.page(1), "正文内容。", List.of()));
            return draft;
        };
        MaterialDocumentParser brokenParser = new MaterialDocumentParser(System::nanoTime,
                format -> malformedDraft);

        MaterialParseException ex = assertThrows(MaterialParseException.class,
                () -> brokenParser.parse(ParseInput.of("broken.txt",
                        "正文内容。".getBytes(StandardCharsets.UTF_8))));

        assertEquals(ParseFailureCode.CORRUPTED, ex.failureCode());
    }

    @Test
    void parsingIsDeterministicAndThreadSafe() throws Exception {
        String markdown = "# 并发\n\n" + ("中".repeat(249) + "。").repeat(4)
                + "\n\n| A | B |\n|---|---|\n| 1 | 2 |\n";
        byte[] bytes = markdown.getBytes(StandardCharsets.UTF_8);
        ParsedMaterial baseline = parser.parse(ParseInput.of("same.md", bytes));

        ExecutorService executor = Executors.newFixedThreadPool(4);
        try {
            List<Callable<ParsedMaterial>> tasks = new ArrayList<>();
            for (int i = 0; i < 8; i++) {
                tasks.add(() -> parser.parse(ParseInput.of("same.md", bytes)));
            }
            List<Future<ParsedMaterial>> futures = executor.invokeAll(tasks);
            for (Future<ParsedMaterial> future : futures) {
                assertEquals(baseline, future.get());
            }
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void outputRecordsExposeOnlyPlainTextAndLocationFieldsWithoutHtmlOrUrlFields() {
        List<Class<?>> outputTypes = List.of(PreviewBlock.class, PreviewUnit.class, PreviewDocument.class,
                SourceUnit.class, ContentBlock.class, DocumentChunk.class, ParsedMaterial.class,
                SourceLocation.class, ParseWarning.class, CoverageReport.class, OfficeSignals.class,
                ParseInput.class);
        for (Class<?> type : outputTypes) {
            for (RecordComponent component : type.getRecordComponents()) {
                String name = component.getName().toLowerCase();
                assertFalse(name.contains("html"), type.getSimpleName() + "." + name);
                assertFalse(name.contains("url"), type.getSimpleName() + "." + name);
                assertFalse(name.contains("href"), type.getSimpleName() + "." + name);
                assertFalse(name.contains("script"), type.getSimpleName() + "." + name);
                assertFalse(name.contains("src"), type.getSimpleName() + "." + name);
            }
        }
        Set<String> blockTypes = java.util.Arrays.stream(BlockType.values()).map(Enum::name)
                .collect(Collectors.toSet());
        assertEquals(Set.of("HEADING", "PARAGRAPH", "TABLE", "CODE", "LIST_ITEM", "PLAIN_TEXT"), blockTypes);
    }

    @Test
    void defaultLimitsMatchAdrBaselineAndRejectInvalidValues() {
        ParseLimits limits = ParseLimits.defaults();
        assertEquals(50L * 1024 * 1024, limits.maxPdfBytes());
        assertEquals(50L * 1024 * 1024, limits.maxPptxBytes());
        assertEquals(30L * 1024 * 1024, limits.maxDocxBytes());
        assertEquals(5L * 1024 * 1024, limits.maxTextBytes());
        assertEquals(1000, limits.maxPdfPages());
        assertEquals(500, limits.maxPptxSlides());
        assertEquals(256L * 1024 * 1024, limits.maxOfficeUncompressedBytes());
        assertEquals(5000, limits.maxOfficeEntries());
        assertEquals(2_000_000, limits.maxExtractedChars());
        assertEquals(5000, limits.maxChunks());
        assertEquals(120_000L, limits.maxParseMillis());
        assertEquals(new ParseLimits.ChunkLimits(500, 400, 600, 80, 50), limits.chunk());

        assertThrows(IllegalArgumentException.class, () -> new ParseLimits.ChunkLimits(100, 200, 600, 10, 50));
        assertThrows(IllegalArgumentException.class, () -> new ParseLimits.ChunkLimits(500, 400, 501, 500, 50));
        assertThrows(IllegalArgumentException.class, () -> new ParseLimits.ChunkLimits(500, 400, 1, 0, 50));
        assertThrows(IllegalArgumentException.class, () -> ParseLimits.builder().maxPdfPages(0).build());
        assertThrows(IllegalArgumentException.class, () -> ParseLimits.builder().maxParseMillis(0).build());
        assertThrows(IllegalArgumentException.class, () -> ParseLimits.builder().chunk(null).build());
    }

    @Test
    void longHeadingAndRepetitiveDerivedLocationsFailWithLimitExceeded() {
        String longHeading = "# " + "标".repeat(5000) + "\n\n正文。";
        MaterialParseException headingEx = assertThrows(MaterialParseException.class,
                () -> parser.parse(ParseInput.of("heading.md",
                        longHeading.getBytes(StandardCharsets.UTF_8))));
        assertEquals(ParseFailureCode.LIMIT_EXCEEDED, headingEx.failureCode());
        assertFalse(headingEx.getMessage().contains("标标"));

        StringBuilder repetitive = new StringBuilder();
        for (int level = 1; level <= 6; level++) {
            repetitive.append("#".repeat(level)).append(' ').append("标".repeat(200)).append("\n\n");
        }
        for (int i = 0; i < 4000; i++) {
            repetitive.append("第").append(i).append("段。\n\n");
        }
        MaterialParseException derivedEx = assertThrows(MaterialParseException.class,
                () -> parser.parse(ParseInput.of("many-paths.md",
                        repetitive.toString().getBytes(StandardCharsets.UTF_8))));
        assertEquals(ParseFailureCode.LIMIT_EXCEEDED, derivedEx.failureCode());
        assertFalse(derivedEx.getMessage().contains("标标"));
    }

    @Test
    void formatDetectionUsesSupportedExtensionsOnly() {
        assertEquals(MaterialFormat.PDF, MaterialFormat.fromFileName("A.PDF").orElseThrow());
        assertEquals(MaterialFormat.PPTX, MaterialFormat.fromFileName("slides.pptx").orElseThrow());
        assertEquals(MaterialFormat.DOCX, MaterialFormat.fromFileName("notes.docx").orElseThrow());
        assertEquals(MaterialFormat.TXT, MaterialFormat.fromFileName("readme.txt").orElseThrow());
        assertEquals(MaterialFormat.MARKDOWN, MaterialFormat.fromFileName("readme.md").orElseThrow());
        assertEquals(MaterialFormat.MARKDOWN, MaterialFormat.fromFileName("readme.markdown").orElseThrow());
        assertTrue(MaterialFormat.fromFileName("legacy.doc").isEmpty());
        assertTrue(MaterialFormat.fromFileName("archive.pdf.zip").isEmpty());
        assertTrue(MaterialFormat.fromFileName(null).isEmpty());
    }
}
