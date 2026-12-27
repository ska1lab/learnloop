package cn.learnloop.system.ai.indexing.parser;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * TXT 解析器：严格解码后按空行与章节标题模式划分逻辑单元，保留行号范围与行内原始文本。
 */
final class PlainTextMaterialParser implements FormatParser {

    private static final Pattern HEADING_PATTERN = Pattern.compile(
            "^第([0-9一二三四五六七八九十百千万零〇两]+)(章|节|部分)(.*)$");
    private static final int MAX_HEADING_LENGTH = 60;

    @Override
    public ParseDraft parse(byte[] content, ParseContext context) {
        String decoded = StrictTextDecoder.decode(content).text();
        List<LineIndex.Line> lines = LineIndex.lines(decoded);
        ParseDraft draft = new ParseDraft();
        List<String> headingPath = new ArrayList<>();
        List<Integer> headingLevels = new ArrayList<>();

        int index = 0;
        while (index < lines.size()) {
            context.checkDeadline();
            LineIndex.Line line = lines.get(index);
            HeadingMatch heading = matchHeading(line.content());
            if (heading != null) {
                while (!headingLevels.isEmpty() && headingLevels.get(headingLevels.size() - 1) >= heading.level()) {
                    headingLevels.remove(headingLevels.size() - 1);
                    headingPath.remove(headingPath.size() - 1);
                }
                headingLevels.add(heading.level());
                headingPath.add(heading.title());
                UnitBuilder builder = new UnitBuilder();
                builder.addText(BlockType.HEADING, heading.title(), line.number(), line.number());
                SourceLocation location = SourceLocation.lines(List.copyOf(headingPath), line.number(), line.number());
                draft.addUnit(context, UnitKind.SECTION,
                        ParserSupport.formatLineLocation(location.headingPath(), line.number(), line.number()),
                        location, builder);
                index++;
                continue;
            }
            if (line.content().isBlank()) {
                index++;
                continue;
            }
            int first = index;
            int last = index;
            index++;
            while (index < lines.size()) {
                LineIndex.Line next = lines.get(index);
                if (next.content().isBlank() || matchHeading(next.content()) != null) {
                    break;
                }
                last = index;
                index++;
            }
            LineIndex.Line firstLine = lines.get(first);
            LineIndex.Line lastLine = lines.get(last);
            String paragraphText = decoded.substring(firstLine.start(), lastLine.end());
            UnitBuilder builder = new UnitBuilder();
            builder.addText(BlockType.PARAGRAPH, paragraphText, firstLine.number(), lastLine.number());
            List<String> path = List.copyOf(headingPath);
            SourceLocation location = SourceLocation.lines(path, firstLine.number(), lastLine.number());
            draft.addUnit(context, UnitKind.PARAGRAPH,
                    ParserSupport.formatLineLocation(path, firstLine.number(), lastLine.number()),
                    location, builder);
        }
        if (draft.units.stream().noneMatch(unit -> !unit.text().isBlank())) {
            throw ParserSupport.failure(ParseFailureCode.NO_EXTRACTABLE_TEXT, "文本文件没有可提取的内容");
        }
        return draft;
    }

    private static HeadingMatch matchHeading(String content) {
        String stripped = content.strip();
        if (stripped.isEmpty() || stripped.length() > MAX_HEADING_LENGTH) {
            return null;
        }
        if (stripped.indexOf('。') >= 0 || stripped.indexOf('！') >= 0 || stripped.indexOf('？') >= 0
                || stripped.indexOf('!') >= 0 || stripped.indexOf('?') >= 0 || stripped.indexOf('；') >= 0
                || stripped.indexOf(';') >= 0) {
            return null;
        }
        Matcher matcher = HEADING_PATTERN.matcher(stripped);
        if (!matcher.matches()) {
            return null;
        }
        String rest = matcher.group(3);
        if (!rest.isEmpty()) {
            char first = rest.charAt(0);
            if (!Character.isWhitespace(first) && "：:、.．-—_".indexOf(first) < 0) {
                return null;
            }
        }
        int level = "节".equals(matcher.group(2)) ? 2 : 1;
        return new HeadingMatch(level, stripped);
    }

    private record HeadingMatch(int level, String title) {
    }
}
