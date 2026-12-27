package cn.learnloop.system.ai.indexing.parser;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.FutureTask;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.Semaphore;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import java.util.function.LongSupplier;

/**
 * 课程资料解析入口：消费调用方已授权的私有原件字节，产出原文单元、中文切片、安全预览与覆盖/告警信号。
 * 无状态、无 Spring 容器依赖、不访问数据库/网络/文件系统，可并发调用；解析工作提交到进程级有界工作池，
 * 满载时快速拒绝，不感知用户、课程或角色。
 */
public final class MaterialDocumentParser {

    static final int DEFAULT_MAX_CONCURRENT_PARSES = 4;
    private static final BoundedParseExecutor SHARED_EXECUTOR =
            new BoundedParseExecutor(DEFAULT_MAX_CONCURRENT_PARSES, "learnloop-material-parser-");

    private final LongSupplier nanoClock;
    private final Function<MaterialFormat, FormatParser> parserFactory;
    private final BoundedParseExecutor executor;

    public MaterialDocumentParser() {
        this(System::nanoTime);
    }

    MaterialDocumentParser(LongSupplier nanoClock) {
        this(nanoClock, MaterialDocumentParser::defaultParser);
    }

    MaterialDocumentParser(LongSupplier nanoClock, Function<MaterialFormat, FormatParser> parserFactory) {
        this(nanoClock, parserFactory, SHARED_EXECUTOR);
    }

    MaterialDocumentParser(LongSupplier nanoClock, Function<MaterialFormat, FormatParser> parserFactory,
                           BoundedParseExecutor executor) {
        this.nanoClock = Objects.requireNonNull(nanoClock, "nanoClock");
        this.parserFactory = Objects.requireNonNull(parserFactory, "parserFactory");
        this.executor = Objects.requireNonNull(executor, "executor");
    }

    private static FormatParser defaultParser(MaterialFormat format) {
        return switch (format) {
            case PDF -> new PdfMaterialParser();
            case PPTX -> new PptxMaterialParser();
            case DOCX -> new DocxMaterialParser();
            case TXT -> new PlainTextMaterialParser();
            case MARKDOWN -> new MarkdownMaterialParser();
        };
    }

    public ParsedMaterial parse(ParseInput input) {
        return parse(input, ParseLimits.defaults());
    }

    public ParsedMaterial parse(ParseInput input, ParseLimits limits) {
        Objects.requireNonNull(limits, "limits");
        if (input == null || input.content() == null || input.content().length == 0) {
            throw new MaterialParseException(ParseFailureCode.EMPTY_INPUT, "文件内容为空");
        }
        String fileName = validateFileName(input.fileName());
        MaterialFormat format = MaterialFormat.fromFileName(fileName)
                .orElseThrow(() -> new MaterialParseException(ParseFailureCode.UNSUPPORTED_FORMAT,
                        "不支持的文件格式"));
        byte[] content = input.content();
        long maxBytes = switch (format) {
            case PDF -> limits.maxPdfBytes();
            case PPTX -> limits.maxPptxBytes();
            case DOCX -> limits.maxDocxBytes();
            case TXT, MARKDOWN -> limits.maxTextBytes();
        };
        if ((long) content.length > maxBytes) {
            throw new MaterialParseException(ParseFailureCode.FILE_TOO_LARGE, "文件大小超过上限");
        }

        ParseContext context = new ParseContext(limits, nanoClock);
        Future<ParsedMaterial> task;
        try {
            task = executor.submit(() -> parsePipeline(format, content, context));
        } catch (RejectedExecutionException ex) {
            throw new MaterialParseException(ParseFailureCode.LIMIT_EXCEEDED, "解析并发数已达上限，请稍后重试");
        }
        try {
            return task.get(limits.maxParseMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException ex) {
            task.cancel(true);
            throw new MaterialParseException(ParseFailureCode.PARSE_TIMEOUT, "文档解析超过时间预算");
        } catch (InterruptedException ex) {
            task.cancel(true);
            Thread.currentThread().interrupt();
            throw new MaterialParseException(ParseFailureCode.PARSE_TIMEOUT, "文档解析超过时间预算");
        } catch (ExecutionException ex) {
            Throwable cause = ex.getCause();
            if (cause instanceof MaterialParseException parseException) {
                throw parseException;
            }
            if (cause instanceof Error error) {
                throw error;
            }
            throw new MaterialParseException(ParseFailureCode.CORRUPTED, "文档解析失败");
        }
    }

    /**
     * 在固定上限的守护工作池内顺序执行解析、分块与预览组装；由信号量限制并发任务数，达到上限时快速拒绝，
     * 有界队列仅用于工作线程交接。已知限制：墙钟看门狗无法强制终止不可中断的第三方库调用，超时后仅中断工作线程并丢弃迟到结果；
     * 此类调用会继续占用工作线程直至返回，但线程总数受并发上限约束，不会无限累积。
     */
    private ParsedMaterial parsePipeline(MaterialFormat format, byte[] content, ParseContext context) {
        try {
            FormatParser parser = parserFactory.apply(format);
            ParseDraft draft = parser.parse(content, context);
            if (draft.units.stream().noneMatch(unit -> !unit.text().isBlank())) {
                throw new MaterialParseException(ParseFailureCode.NO_EXTRACTABLE_TEXT, "文档没有可提取的文字");
            }
            List<DocumentChunk> chunks = TextChunker.chunk(draft, context);
            List<SourceUnit> units = List.copyOf(draft.units);
            CoverageReport coverage = draft.coverage == null ? CoverageReport.notApplicable() : draft.coverage;
            List<ParseWarning> warnings = List.copyOf(draft.warnings);
            OfficeSignals officeSignals = draft.officeSignals == null
                    ? OfficeSignals.notApplicable() : draft.officeSignals;
            PreviewDocument preview = buildPreview(format, units, coverage, warnings);
            return new ParsedMaterial(format, units, chunks, preview, coverage, warnings, officeSignals);
        } catch (MaterialParseException ex) {
            throw ex;
        } catch (RuntimeException ex) {
            throw new MaterialParseException(ParseFailureCode.CORRUPTED, "文档解析失败");
        }
    }

    private static String validateFileName(String fileName) {
        if (fileName == null || fileName.isBlank()) {
            throw new MaterialParseException(ParseFailureCode.UNSUPPORTED_FORMAT, "缺少有效的文件名");
        }
        String trimmed = fileName.strip();
        for (int i = 0; i < trimmed.length(); i++) {
            char c = trimmed.charAt(i);
            if (c == '/' || c == '\\' || c < 0x20 || c == 0x7F) {
                throw new MaterialParseException(ParseFailureCode.UNSUPPORTED_FORMAT, "文件名不合法");
            }
        }
        return trimmed;
    }

    private static PreviewDocument buildPreview(MaterialFormat format, List<SourceUnit> units,
                                                CoverageReport coverage, List<ParseWarning> warnings) {
        List<PreviewUnit> previewUnits = new ArrayList<>(units.size());
        for (SourceUnit unit : units) {
            List<PreviewBlock> blocks = new ArrayList<>(unit.blocks().size());
            for (ContentBlock block : unit.blocks()) {
                blocks.add(new PreviewBlock(block.type(), block.text(), block.rows(), block.language(),
                        block.lineStart(), block.lineEnd()));
            }
            previewUnits.add(new PreviewUnit(unit.unitIndex(), unit.kind(), unit.displayLocation(),
                    unit.location(), blocks));
        }
        return new PreviewDocument(format, previewUnits, coverage, warnings);
    }

    /**
     * 有界解析工作池：固定守护工作线程 + 与并发上限等长的有界队列，由信号量做准入控制；
     * 满载时 tryAcquire 立即失败并抛出 {@link RejectedExecutionException}。
     * 超时被取消但仍在运行的不可中断任务继续占用许可与线程，任务返回后释放并复用线程。
     */
    static final class BoundedParseExecutor implements AutoCloseable {

        private final Semaphore permits;
        private final ThreadPoolExecutor executor;

        BoundedParseExecutor(int maxConcurrency, String threadNamePrefix) {
            if (maxConcurrency <= 0) {
                throw new IllegalArgumentException("解析并发上限必须为正数");
            }
            Objects.requireNonNull(threadNamePrefix, "threadNamePrefix");
            this.permits = new Semaphore(maxConcurrency);
            AtomicInteger sequence = new AtomicInteger();
            this.executor = new ThreadPoolExecutor(maxConcurrency, maxConcurrency, 0L, TimeUnit.MILLISECONDS,
                    new ArrayBlockingQueue<>(maxConcurrency), runnable -> {
                        Thread thread = new Thread(runnable, threadNamePrefix + sequence.incrementAndGet());
                        thread.setDaemon(true);
                        return thread;
                    }, new ThreadPoolExecutor.AbortPolicy());
        }

        Future<ParsedMaterial> submit(Callable<ParsedMaterial> task) {
            if (!permits.tryAcquire()) {
                throw new RejectedExecutionException("解析并发数已达上限");
            }
            PermitFuture future = new PermitFuture(task, permits);
            try {
                executor.execute(future);
                return future;
            } catch (RuntimeException ex) {
                future.releaseIfNeverStarted();
                throw ex;
            }
        }

        @Override
        public void close() {
            for (Runnable pending : executor.shutdownNow()) {
                if (pending instanceof PermitFuture future) {
                    future.releaseIfNeverStarted();
                }
            }
            try {
                executor.awaitTermination(1, TimeUnit.SECONDS);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
        }
    }

    /**
     * 仅在任务真正结束（正常完成、异常或运行中被取消后返回）或从未开始即被取消/拒绝时释放许可；
     * 避免取消排队任务时许可泄漏，也避免运行中被取消的不可中断调用提前释放许可。
     */
    private static final class Permit {
        private static final int QUEUED = 0;
        private static final int RUNNING = 1;
        private static final int RELEASED = 2;

        private final Semaphore permits;
        private final AtomicInteger phase = new AtomicInteger(QUEUED);

        Permit(Semaphore permits) {
            this.permits = permits;
        }

        boolean tryStart() {
            return phase.compareAndSet(QUEUED, RUNNING);
        }

        void releaseAfterRun() {
            if (phase.getAndSet(RELEASED) != RELEASED) {
                permits.release();
            }
        }

        void releaseIfNeverStarted() {
            if (phase.compareAndSet(QUEUED, RELEASED)) {
                permits.release();
            }
        }
    }

    private static final class PermitFuture extends FutureTask<ParsedMaterial> {

        private final Permit permit;

        PermitFuture(Callable<ParsedMaterial> task, Semaphore permits) {
            this(task, new Permit(permits));
        }

        private PermitFuture(Callable<ParsedMaterial> task, Permit permit) {
            super(() -> {
                if (!permit.tryStart()) {
                    return null;
                }
                try {
                    return task.call();
                } finally {
                    permit.releaseAfterRun();
                }
            });
            this.permit = permit;
        }

        @Override
        public boolean cancel(boolean mayInterruptIfRunning) {
            boolean cancelled = super.cancel(mayInterruptIfRunning);
            if (cancelled) {
                permit.releaseIfNeverStarted();
            }
            return cancelled;
        }

        void releaseIfNeverStarted() {
            permit.releaseIfNeverStarted();
        }
    }
}
