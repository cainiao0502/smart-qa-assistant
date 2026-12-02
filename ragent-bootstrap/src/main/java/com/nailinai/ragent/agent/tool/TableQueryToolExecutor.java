package com.nailinai.ragent.agent.tool;

import com.nailinai.ragent.agent.ObservationBuilder;
import com.nailinai.ragent.agent.dto.ToolContext;
import com.nailinai.ragent.agent.dto.ToolExecutionResult;
import com.nailinai.ragent.chat.service.DocumentService;
import com.nailinai.ragent.dto.response.DocumentResponse;
import com.nailinai.ragent.dto.response.ToolCallTraceResponse;
import com.nailinai.ragent.entity.Document;
import com.nailinai.ragent.framework.common.BusinessException;
import com.nailinai.ragent.framework.common.ErrorCode;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.FormulaEvaluator;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 面向 Excel（.xlsx/.xls）与 CSV/TSV 表格型文档的结构化只读查询工具。
 *
 * <p>通用 RAG 对电子表格做文本切分后会丢失列结构且只能命中零散几片，难以完成
 * 条件过滤、排序 Top-N 与分组聚合。本工具按当前知识库归属权限校验后直接读取原表，
 * 提供 schema / preview / filter / aggregate 四种确定性只读分析模式。</p>
 */
@Component
public class TableQueryToolExecutor implements ToolExecutor {

    private static final String TOOL_NAME = "table_query";
    private static final Set<String> SUPPORTED_TYPES = Set.of("xlsx", "xls", "csv", "tsv");
    private static final int MAX_LOADED_ROWS = 20_000;
    private static final int DEFAULT_LIMIT = 20;
    private static final int MAX_LIMIT = 100;

    private final DocumentService documentService;
    private final ObservationBuilder observationBuilder;

    public TableQueryToolExecutor(DocumentService documentService,
                                  ObservationBuilder observationBuilder) {
        this.documentService = documentService;
        this.observationBuilder = observationBuilder;
    }

    @Override
    public String getToolName() {
        return TOOL_NAME;
    }

    @Override
    public String getDisplayName() {
        return "Table Query";
    }

    @Override
    public String getDescription() {
        return "对知识库内的 Excel(.xlsx/.xls) 与 CSV/TSV 表格执行结构化查询：支持查看表头与类型(schema)、预览(preview)、条件过滤与排序(filter)、以及计数/求和/均值/最值/分组聚合(aggregate)。";
    }

    @Override
    public Map<String, Object> getParametersSchema() {
        Map<String, Object> properties = new LinkedHashMap<>();
        properties.put("docId", Map.of("type", "integer", "description", "表格文档 ID（来自 kb_catalog）；缺省时可通过 documentName 指定"));
        properties.put("documentName", ToolExecutor.stringProperty("表格文档名或关键词"));
        properties.put("sheet", ToolExecutor.stringProperty("Excel 工作表名（可选，默认首个工作表）"));
        properties.put("mode", Map.of(
                "type", "string",
                "enum", List.of("schema", "preview", "filter", "aggregate"),
                "description", "查询模式：schema(查看列名/样本)、preview(分页预览)、filter(条件过滤/排序)、aggregate(统计聚合)"));
        properties.put("columns", Map.of(
                "type", "array",
                "items", Map.of("type", "string"),
                "description", "可选，要返回的列名列表"));
        properties.put("where", Map.of(
                "type", "array",
                "description", "可选过滤条件数组，每项为 {column, op, value}，op 支持 eq/neq/contains/gt/gte/lt/lte",
                "items", Map.of(
                        "type", "object",
                        "properties", Map.of(
                                "column", Map.of("type", "string"),
                                "op", Map.of("type", "string", "enum", List.of("eq", "neq", "contains", "gt", "gte", "lt", "lte")),
                                "value", Map.of("type", "string")))));
        properties.put("sortBy", ToolExecutor.stringProperty("排序列名；aggregate 模式下可填 count/sum/avg/min/max/group"));
        properties.put("sortOrder", Map.of("type", "string", "enum", List.of("asc", "desc"), "description", "排序方向"));
        properties.put("groupBy", ToolExecutor.stringProperty("aggregate 模式下的分组列名（可选）"));
        properties.put("metricColumn", ToolExecutor.stringProperty("aggregate 模式下计算 sum/avg/min/max 的数值列名（可选，仅计数可省略）"));
        properties.put("offset", ToolExecutor.integerProperty("跳过前多少行（用于 preview/filter 分页）", 0, 100_000));
        properties.put("limit", ToolExecutor.integerProperty("返回最多行数或分组数（默认 20，最大 100）", 1, MAX_LIMIT));
        return ToolExecutor.objectSchema(properties, List.of());
    }

    @Override
    public ToolExecutionResult execute(Map<String, Object> arguments, ToolContext context) {
        long startTime = System.currentTimeMillis();
        List<Long> kbIds = context == null || context.getRequest() == null ? List.of() : context.getRequest().resolvedKbIds();
        if (kbIds.isEmpty()) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "table_query requires a selected knowledge base");
        }

        Map<String, Object> args = arguments == null ? Map.of() : arguments;
        Document document = resolveTabularDocument(args, kbIds);
        Path filePath = resolveReadableFile(document);
        String fileType = resolveFileType(document, filePath);
        if (!SUPPORTED_TYPES.contains(fileType)) {
            throw new BusinessException(ErrorCode.BAD_REQUEST,
                    "Document \"%s\" (type=%s) is not a supported spreadsheet/CSV file. Use document_detail or kb_lookup instead."
                            .formatted(document.getName(), fileType));
        }

        String requestedSheet = textArg(args.get("sheet"));
        String mode = normalizeMode(textArg(args.get("mode")));
        int offset = Math.max(0, intArg(args.get("offset"), 0));
        int limit = clamp(intArg(args.get("limit"), DEFAULT_LIMIT), 1, MAX_LIMIT);
        List<WhereClause> whereClauses = parseWhereClauses(args.get("where"));

        LoadedTable table = loadTable(filePath, fileType, requestedSheet);
        List<Map<String, String>> filteredRows = applyWhere(table.rows(), whereClauses);

        String report;
        int returnedCount;
        if ("schema".equals(mode)) {
            report = formatSchemaReport(document, table);
            returnedCount = table.headers().size();
        } else if ("aggregate".equals(mode)) {
            AggregateOutput agg = computeAggregate(
                    document,
                    table,
                    filteredRows,
                    textArg(args.get("groupBy")),
                    textArg(args.get("metricColumn")),
                    textArg(args.get("sortBy")),
                    textArg(args.get("sortOrder")),
                    limit);
            report = agg.markdown();
            returnedCount = agg.groupCount();
        } else {
            List<String> projectedColumns = resolveProjectedColumns(args.get("columns"), table.headers());
            List<Map<String, String>> sortedRows = sortRows(
                    filteredRows, textArg(args.get("sortBy")), textArg(args.get("sortOrder")));
            int end = Math.min(sortedRows.size(), offset + limit);
            List<Map<String, String>> page = offset >= sortedRows.size()
                    ? List.of()
                    : sortedRows.subList(offset, end);
            returnedCount = page.size();
            report = formatRowsReport(document, table, mode, sortedRows.size(), offset, page, projectedColumns);
        }

        String summary = "table_query(%s) on %s [%s]: %d rows scanned, %d returned"
                .formatted(mode, document.getName(), table.activeSheet(), table.rows().size(), returnedCount);

        Map<String, Object> traceArgs = new LinkedHashMap<>();
        traceArgs.put("docId", document.getId());
        traceArgs.put("documentName", document.getName());
        traceArgs.put("sheet", table.activeSheet());
        traceArgs.put("mode", mode);

        return ToolExecutionResult.builder()
                .trace(ToolCallTraceResponse.builder()
                        .toolName(getToolName())
                        .displayName(getDisplayName())
                        .source(getSource())
                        .status("SUCCESS")
                        .arguments(traceArgs)
                        .summary(summary)
                        .resultPreview(observationBuilder.summarizeText(report, 600))
                        .durationMs(System.currentTimeMillis() - startTime)
                        .build())
                .summary(summary)
                .observation(report)
                .supplementalContext(report)
                .references(List.of())
                .build();
    }

    private Document resolveTabularDocument(Map<String, Object> args, List<Long> kbIds) {
        List<DocumentResponse> allDocs = new ArrayList<>();
        for (Long kbId : kbIds) {
            allDocs.addAll(documentService.listByKbId(kbId));
        }
        List<DocumentResponse> tabularDocs = allDocs.stream()
                .filter(d -> d.getFileType() != null && SUPPORTED_TYPES.contains(d.getFileType().toLowerCase(Locale.ROOT)))
                .toList();

        Object docIdObj = args.get("docId");
        Long requestedId = null;
        if (docIdObj instanceof Number n) {
            requestedId = n.longValue();
        } else if (docIdObj instanceof String s && s.trim().matches("\\d+")) {
            requestedId = Long.parseLong(s.trim());
        }
        if (requestedId != null) {
            return documentService.getById(requestedId);
        }

        String docName = textArg(args.get("documentName"));
        if (StringUtils.hasText(docName)) {
            String normalized = docName.toLowerCase(Locale.ROOT);
            DocumentResponse match = allDocs.stream()
                    .filter(d -> d.getName() != null && d.getName().trim().equalsIgnoreCase(docName))
                    .findFirst()
                    .orElseGet(() -> allDocs.stream()
                            .filter(d -> d.getName() != null && d.getName().toLowerCase(Locale.ROOT).contains(normalized))
                            .findFirst()
                            .orElse(null));
            if (match == null) {
                throw new BusinessException(ErrorCode.NOT_FOUND,
                        "Document \"%s\" not found. Available tabular documents: %s"
                                .formatted(docName, describeTabularDocs(tabularDocs)));
            }
            return documentService.getById(match.getId());
        }

        if (tabularDocs.size() == 1) {
            return documentService.getById(tabularDocs.get(0).getId());
        }
        throw new BusinessException(ErrorCode.BAD_REQUEST,
                "Please specify docId or documentName for table_query. Available tabular documents: "
                        + describeTabularDocs(tabularDocs));
    }

    private String describeTabularDocs(List<DocumentResponse> tabularDocs) {
        if (tabularDocs.isEmpty()) {
            return "(none)";
        }
        return tabularDocs.stream()
                .limit(10)
                .map(d -> "#" + d.getId() + " " + d.getName())
                .collect(Collectors.joining(", "));
    }

    private Path resolveReadableFile(Document document) {
        if (!StringUtils.hasText(document.getStoragePath())) {
            throw new BusinessException(ErrorCode.NOT_FOUND,
                    "Source file path is missing for document " + document.getName());
        }
        Path path = Path.of(document.getStoragePath()).toAbsolutePath().normalize();
        if (!Files.isRegularFile(path)) {
            throw new BusinessException(ErrorCode.NOT_FOUND,
                    "Source file not found on disk for document " + document.getName());
        }
        return path;
    }

    private String resolveFileType(Document document, Path path) {
        if (StringUtils.hasText(document.getFileType())) {
            return document.getFileType().trim().toLowerCase(Locale.ROOT);
        }
        String name = path.getFileName().toString();
        int dot = name.lastIndexOf('.');
        return dot >= 0 ? name.substring(dot + 1).toLowerCase(Locale.ROOT) : "";
    }

    private LoadedTable loadTable(Path filePath, String fileType, String requestedSheet) {
        if ("csv".equals(fileType) || "tsv".equals(fileType)) {
            char delimiter = "tsv".equals(fileType) ? '\t' : ',';
            return loadDelimited(filePath, delimiter);
        }
        return loadExcel(filePath.toFile(), requestedSheet);
    }

    private LoadedTable loadDelimited(Path filePath, char defaultDelimiter) {
        List<List<String>> rawRows = new ArrayList<>();
        boolean truncated = false;
        try (BufferedReader reader = Files.newBufferedReader(filePath, StandardCharsets.UTF_8)) {
            char delimiter = defaultDelimiter;
            String line;
            boolean firstLine = true;
            while ((line = reader.readLine()) != null) {
                if (firstLine) {
                    firstLine = false;
                    if (!line.isEmpty() && line.charAt(0) == '\uFEFF') {
                        line = line.substring(1);
                    }
                    if (defaultDelimiter == ',' && countChar(line, '\t') > countChar(line, ',')) {
                        delimiter = '\t';
                    }
                }
                if (line.isBlank()) {
                    continue;
                }
                rawRows.add(parseDelimitedLine(line, delimiter));
                if (rawRows.size() > MAX_LOADED_ROWS) {
                    truncated = true;
                    break;
                }
            }
        } catch (IOException ex) {
            throw new IllegalStateException("failed to read CSV/TSV file: " + ex.getMessage(), ex);
        }
        return materializeTable("default", List.of("default"), rawRows, truncated);
    }

    private LoadedTable loadExcel(File file, String requestedSheet) {
        try (Workbook workbook = WorkbookFactory.create(file, null, true)) {
            int sheetCount = workbook.getNumberOfSheets();
            if (sheetCount == 0) {
                return new LoadedTable("", List.of(), List.of(), List.of(), false);
            }
            List<String> sheetNames = new ArrayList<>(sheetCount);
            for (int i = 0; i < sheetCount; i++) {
                sheetNames.add(workbook.getSheetName(i));
            }
            Sheet sheet;
            if (StringUtils.hasText(requestedSheet)) {
                sheet = workbook.getSheet(requestedSheet);
                if (sheet == null) {
                    sheet = workbook.getSheetAt(0);
                    for (String name : sheetNames) {
                        if (name.equalsIgnoreCase(requestedSheet.trim())) {
                            sheet = workbook.getSheet(name);
                            break;
                        }
                    }
                    if (!sheet.getSheetName().equalsIgnoreCase(requestedSheet.trim())) {
                        throw new BusinessException(ErrorCode.BAD_REQUEST,
                                "Sheet \"%s\" not found. Available sheets: %s"
                                        .formatted(requestedSheet, String.join(", ", sheetNames)));
                    }
                }
            } else {
                sheet = workbook.getSheetAt(0);
            }

            FormulaEvaluator evaluator = workbook.getCreationHelper().createFormulaEvaluator();
            DataFormatter formatter = new DataFormatter(Locale.ROOT);
            List<List<String>> rawRows = new ArrayList<>();
            boolean truncated = false;
            int lastRow = sheet.getLastRowNum();
            for (int r = sheet.getFirstRowNum(); r <= lastRow; r++) {
                Row row = sheet.getRow(r);
                if (row == null) {
                    continue;
                }
                int lastCell = row.getLastCellNum();
                if (lastCell <= 0) {
                    continue;
                }
                List<String> cells = new ArrayList<>(lastCell);
                boolean anyNonBlank = false;
                for (int c = 0; c < lastCell; c++) {
                    Cell cell = row.getCell(c);
                    String val = formatCell(cell, formatter, evaluator);
                    if (StringUtils.hasText(val)) {
                        anyNonBlank = true;
                    }
                    cells.add(val);
                }
                if (anyNonBlank) {
                    rawRows.add(cells);
                    if (rawRows.size() > MAX_LOADED_ROWS) {
                        truncated = true;
                        break;
                    }
                }
            }
            return materializeTable(sheet.getSheetName(), sheetNames, rawRows, truncated);
        } catch (BusinessException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new IllegalStateException("failed to parse Excel workbook: " + ex.getMessage(), ex);
        }
    }

    private String formatCell(Cell cell, DataFormatter formatter, FormulaEvaluator evaluator) {
        if (cell == null) {
            return "";
        }
        try {
            String value = formatter.formatCellValue(cell, evaluator);
            return value == null ? "" : value.trim();
        } catch (Exception ignored) {
            String fallback = formatter.formatCellValue(cell);
            return fallback == null ? "" : fallback.trim();
        }
    }

    private LoadedTable materializeTable(String activeSheet,
                                         List<String> sheetNames,
                                         List<List<String>> rawRows,
                                         boolean truncated) {
        if (rawRows.isEmpty()) {
            return new LoadedTable(activeSheet, sheetNames, List.of(), List.of(), truncated);
        }
        List<String> headerCells = rawRows.get(0);
        int width = headerCells.size();
        for (int i = 1; i < rawRows.size(); i++) {
            width = Math.max(width, rawRows.get(i).size());
        }
        List<String> headers = new ArrayList<>(width);
        Map<String, Integer> seen = new LinkedHashMap<>();
        for (int c = 0; c < width; c++) {
            String raw = c < headerCells.size() ? headerCells.get(c).trim() : "";
            String base = raw.isEmpty() ? "col_" + (c + 1) : raw;
            int count = seen.merge(base, 1, Integer::sum);
            headers.add(count == 1 ? base : base + "_" + count);
        }

        List<Map<String, String>> dataRows = new ArrayList<>(Math.max(0, rawRows.size() - 1));
        for (int r = 1; r < rawRows.size(); r++) {
            List<String> cells = rawRows.get(r);
            Map<String, String> rowMap = new LinkedHashMap<>(width);
            for (int c = 0; c < width; c++) {
                rowMap.put(headers.get(c), c < cells.size() ? cells.get(c) : "");
            }
            dataRows.add(rowMap);
        }
        return new LoadedTable(activeSheet, sheetNames, List.copyOf(headers), dataRows, truncated);
    }

    private List<Map<String, String>> applyWhere(List<Map<String, String>> rows, List<WhereClause> clauses) {
        if (clauses.isEmpty()) {
            return rows;
        }
        return rows.stream()
                .filter(row -> clauses.stream().allMatch(clause -> matchesClause(row, clause)))
                .toList();
    }

    private boolean matchesClause(Map<String, String> row, WhereClause clause) {
        String resolvedCol = resolveColumnName(row.keySet(), clause.column());
        if (resolvedCol == null) {
            return false;
        }
        String cellVal = row.getOrDefault(resolvedCol, "");
        String target = clause.value() == null ? "" : clause.value();
        return switch (clause.op()) {
            case "eq" -> compareEqual(cellVal, target);
            case "neq" -> !compareEqual(cellVal, target);
            case "contains" -> cellVal.toLowerCase(Locale.ROOT).contains(target.toLowerCase(Locale.ROOT));
            case "gt" -> compareNumericOrLex(cellVal, target) > 0;
            case "gte" -> compareNumericOrLex(cellVal, target) >= 0;
            case "lt" -> compareNumericOrLex(cellVal, target) < 0;
            case "lte" -> compareNumericOrLex(cellVal, target) <= 0;
            default -> true;
        };
    }

    private boolean compareEqual(String cellVal, String target) {
        Double n1 = tryParseNumber(cellVal);
        Double n2 = tryParseNumber(target);
        if (n1 != null && n2 != null) {
            return Double.compare(n1, n2) == 0;
        }
        return cellVal.trim().equalsIgnoreCase(target.trim());
    }

    private int compareNumericOrLex(String left, String right) {
        Double n1 = tryParseNumber(left);
        Double n2 = tryParseNumber(right);
        if (n1 != null && n2 != null) {
            return Double.compare(n1, n2);
        }
        return left.trim().compareToIgnoreCase(right.trim());
    }

    private List<Map<String, String>> sortRows(List<Map<String, String>> rows, String sortBy, String sortOrder) {
        if (!StringUtils.hasText(sortBy) || rows.isEmpty()) {
            return rows;
        }
        String resolvedCol = resolveColumnName(rows.get(0).keySet(), sortBy);
        if (resolvedCol == null) {
            throw new BusinessException(ErrorCode.BAD_REQUEST, "Unknown sortBy column: " + sortBy);
        }
        boolean desc = "desc".equalsIgnoreCase(sortOrder);
        Comparator<Map<String, String>> cmp = (a, b) -> {
            int res = compareNumericOrLex(a.getOrDefault(resolvedCol, ""), b.getOrDefault(resolvedCol, ""));
            return desc ? -res : res;
        };
        return rows.stream().sorted(cmp).toList();
    }

    private AggregateOutput computeAggregate(Document document,
                                             LoadedTable table,
                                             List<Map<String, String>> rows,
                                             String groupByArg,
                                             String metricColArg,
                                             String sortByArg,
                                             String sortOrderArg,
                                             int limit) {
        String groupCol = StringUtils.hasText(groupByArg) ? requireColumn(table.headers(), groupByArg) : null;
        String metricCol = StringUtils.hasText(metricColArg) ? requireColumn(table.headers(), metricColArg) : null;

        Map<String, GroupAccumulator> groups = new LinkedHashMap<>();
        for (Map<String, String> row : rows) {
            String key = groupCol == null ? "(ALL)" : blankFallback(row.get(groupCol), "(empty)");
            GroupAccumulator acc = groups.computeIfAbsent(key, k -> new GroupAccumulator());
            acc.count++;
            if (metricCol != null) {
                Double num = tryParseNumber(row.get(metricCol));
                if (num != null) {
                    acc.numericCount++;
                    acc.sum += num;
                    acc.min = Math.min(acc.min, num);
                    acc.max = Math.max(acc.max, num);
                } else {
                    acc.skippedNonNumeric++;
                }
            }
        }

        String effectiveSort = StringUtils.hasText(sortByArg) ? sortByArg.toLowerCase(Locale.ROOT)
                : (metricCol != null ? "sum" : "count");
        boolean asc = "asc".equalsIgnoreCase(sortOrderArg);
        List<Map.Entry<String, GroupAccumulator>> entries = new ArrayList<>(groups.entrySet());
        entries.sort((a, b) -> {
            int cmp = switch (effectiveSort) {
                case "group" -> a.getKey().compareToIgnoreCase(b.getKey());
                case "avg" -> Double.compare(a.getValue().avg(), b.getValue().avg());
                case "min" -> Double.compare(a.getValue().safeMin(), b.getValue().safeMin());
                case "max" -> Double.compare(a.getValue().safeMax(), b.getValue().safeMax());
                case "count" -> Long.compare(a.getValue().count, b.getValue().count);
                default -> metricCol != null
                        ? Double.compare(a.getValue().sum, b.getValue().sum)
                        : Long.compare(a.getValue().count, b.getValue().count);
            };
            return asc ? cmp : -cmp;
        });

        List<Map.Entry<String, GroupAccumulator>> topEntries = entries.stream().limit(limit).toList();
        List<String> cols = new ArrayList<>();
        cols.add(groupCol == null ? "scope" : groupCol);
        cols.add("count");
        if (metricCol != null) {
            cols.add("sum(" + metricCol + ")");
            cols.add("avg(" + metricCol + ")");
            cols.add("min(" + metricCol + ")");
            cols.add("max(" + metricCol + ")");
        }

        List<List<String>> renderedRows = new ArrayList<>(topEntries.size());
        for (Map.Entry<String, GroupAccumulator> entry : topEntries) {
            GroupAccumulator acc = entry.getValue();
            List<String> row = new ArrayList<>(cols.size());
            row.add(entry.getKey());
            row.add(String.valueOf(acc.count));
            if (metricCol != null) {
                row.add(acc.numericCount > 0 ? formatNumber(acc.sum) : "-");
                row.add(acc.numericCount > 0 ? formatNumber(acc.avg()) : "-");
                row.add(acc.numericCount > 0 ? formatNumber(acc.min) : "-");
                row.add(acc.numericCount > 0 ? formatNumber(acc.max) : "-");
            }
            renderedRows.add(row);
        }

        StringBuilder sb = new StringBuilder();
        sb.append("Document: #").append(document.getId()).append(' ').append(document.getName())
                .append(" | sheet=").append(table.activeSheet())
                .append(" | matchedRows=").append(rows.size())
                .append(" | totalGroups=").append(groups.size());
        if (table.truncated()) {
            sb.append(" | NOTE: loaded first ").append(MAX_LOADED_ROWS).append(" rows");
        }
        sb.append("\n\n").append(renderMarkdownGrid(cols, renderedRows));
        return new AggregateOutput(sb.toString(), topEntries.size());
    }

    private String formatSchemaReport(Document document, LoadedTable table) {
        List<String> schemaCols = List.of("column", "inferredType", "nonEmptyCount", "samples");
        List<List<String>> rows = new ArrayList<>(table.headers().size());
        for (String header : table.headers()) {
            int nonEmpty = 0;
            int numeric = 0;
            List<String> samples = new ArrayList<>(3);
            for (Map<String, String> row : table.rows()) {
                String val = row.getOrDefault(header, "");
                if (!val.isBlank()) {
                    nonEmpty++;
                    if (tryParseNumber(val) != null) {
                        numeric++;
                    }
                    if (samples.size() < 3 && !samples.contains(val)) {
                        samples.add(val);
                    }
                }
            }
            String type = nonEmpty > 0 && numeric == nonEmpty ? "number" : "text";
            rows.add(List.of(header, type, String.valueOf(nonEmpty), String.join(" / ", samples)));
        }
        StringBuilder sb = new StringBuilder();
        sb.append("Document: #").append(document.getId()).append(' ').append(document.getName())
                .append(" | activeSheet=").append(table.activeSheet())
                .append(" | sheets=").append(String.join(", ", table.sheetNames()))
                .append(" | totalRows=").append(table.rows().size())
                .append("\n\n")
                .append(renderMarkdownGrid(schemaCols, rows));
        return sb.toString();
    }

    private String formatRowsReport(Document document,
                                    LoadedTable table,
                                    String mode,
                                    int matchedRows,
                                    int offset,
                                    List<Map<String, String>> page,
                                    List<String> cols) {
        List<List<String>> gridRows = new ArrayList<>(page.size());
        for (Map<String, String> row : page) {
            List<String> cells = new ArrayList<>(cols.size());
            for (String col : cols) {
                cells.add(row.getOrDefault(col, ""));
            }
            gridRows.add(cells);
        }
        StringBuilder sb = new StringBuilder();
        sb.append("Document: #").append(document.getId()).append(' ').append(document.getName())
                .append(" | sheet=").append(table.activeSheet())
                .append(" | mode=").append(mode)
                .append(" | matchedRows=").append(matchedRows)
                .append(" | offset=").append(offset)
                .append(" | returned=").append(page.size());
        if (table.truncated()) {
            sb.append(" | NOTE: loaded first ").append(MAX_LOADED_ROWS).append(" rows");
        }
        sb.append("\n\n")
                .append(page.isEmpty() ? "(no matching rows)" : renderMarkdownGrid(cols, gridRows));
        return sb.toString();
    }

    private String renderMarkdownGrid(List<String> headers, List<List<String>> rows) {
        if (headers.isEmpty()) {
            return "(empty table)";
        }
        StringBuilder sb = new StringBuilder();
        sb.append("| ").append(headers.stream().map(this::escapeCell).collect(Collectors.joining(" | "))).append(" |\n");
        sb.append("| ").append(headers.stream().map(h -> "---").collect(Collectors.joining(" | "))).append(" |\n");
        for (List<String> row : rows) {
            sb.append("| ");
            for (int i = 0; i < headers.size(); i++) {
                if (i > 0) {
                    sb.append(" | ");
                }
                sb.append(escapeCell(i < row.size() ? row.get(i) : ""));
            }
            sb.append(" |\n");
        }
        return sb.toString().trim();
    }

    private String escapeCell(String text) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        return text.replace("|", "\\|").replace("\r", " ").replace("\n", " ");
    }

    private List<String> resolveProjectedColumns(Object columnsArg, List<String> available) {
        if (columnsArg == null) {
            return available;
        }
        List<String> requested = new ArrayList<>();
        if (columnsArg instanceof List<?> list) {
            for (Object item : list) {
                if (item != null && StringUtils.hasText(item.toString())) {
                    requested.add(requireColumn(available, item.toString()));
                }
            }
        } else if (columnsArg instanceof String s && StringUtils.hasText(s)) {
            for (String part : s.split(",")) {
                if (StringUtils.hasText(part)) {
                    requested.add(requireColumn(available, part));
                }
            }
        }
        return requested.isEmpty() ? available : requested;
    }

    private String requireColumn(List<String> available, String requested) {
        String match = resolveColumnName(available, requested);
        if (match == null) {
            throw new BusinessException(ErrorCode.BAD_REQUEST,
                    "Column \"%s\" not found. Available columns: %s"
                            .formatted(requested, String.join(", ", available)));
        }
        return match;
    }

    private String resolveColumnName(Iterable<String> available, String target) {
        if (!StringUtils.hasText(target)) {
            return null;
        }
        String trimmed = target.trim();
        for (String col : available) {
            if (col.equalsIgnoreCase(trimmed)) {
                return col;
            }
        }
        return null;
    }

    private List<WhereClause> parseWhereClauses(Object whereArg) {
        if (!(whereArg instanceof List<?> list) || list.isEmpty()) {
            return List.of();
        }
        List<WhereClause> clauses = new ArrayList<>();
        for (Object item : list) {
            if (!(item instanceof Map<?, ?> map)) {
                continue;
            }
            String col = textArg(map.get("column"));
            String op = textArg(map.get("op"));
            Object valObj = map.get("value");
            String value = valObj == null ? "" : String.valueOf(valObj);
            if (StringUtils.hasText(col) && StringUtils.hasText(op)) {
                clauses.add(new WhereClause(col, op.toLowerCase(Locale.ROOT), value));
            }
        }
        return clauses;
    }

    private List<String> parseDelimitedLine(String line, char delimiter) {
        List<String> cells = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean inQuotes = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == '"') {
                if (inQuotes && i + 1 < line.length() && line.charAt(i + 1) == '"') {
                    current.append('"');
                    i++;
                } else {
                    inQuotes = !inQuotes;
                }
            } else if (c == delimiter && !inQuotes) {
                cells.add(current.toString().trim());
                current.setLength(0);
            } else {
                current.append(c);
            }
        }
        cells.add(current.toString().trim());
        return cells;
    }

    private Double tryParseNumber(String raw) {
        if (!StringUtils.hasText(raw)) {
            return null;
        }
        String cleaned = raw.trim()
                .replace(",", "")
                .replace("$", "")
                .replace("¥", "")
                .replace("￥", "");
        if (cleaned.isEmpty()) {
            return null;
        }
        try {
            double val = Double.parseDouble(cleaned);
            return Double.isFinite(val) ? val : null;
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private String formatNumber(double value) {
        if (Math.rint(value) == value && Math.abs(value) < 1e15) {
            return String.valueOf((long) value);
        }
        return BigDecimal.valueOf(value)
                .setScale(4, java.math.RoundingMode.HALF_UP)
                .stripTrailingZeros()
                .toPlainString();
    }

    private String normalizeMode(String rawMode) {
        if (!StringUtils.hasText(rawMode)) {
            return "preview";
        }
        String lower = rawMode.trim().toLowerCase(Locale.ROOT);
        if ("schema".equals(lower) || "preview".equals(lower)
                || "filter".equals(lower) || "aggregate".equals(lower)) {
            return lower;
        }
        return "preview";
    }

    private int countChar(String text, char ch) {
        int count = 0;
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) == ch) {
                count++;
            }
        }
        return count;
    }

    private String textArg(Object val) {
        return val instanceof String s && StringUtils.hasText(s) ? s.trim() : null;
    }

    private int intArg(Object val, int fallback) {
        if (val instanceof Number n) {
            return n.intValue();
        }
        if (val instanceof String s && StringUtils.hasText(s)) {
            try {
                return Integer.parseInt(s.trim());
            } catch (NumberFormatException ignored) {
                return fallback;
            }
        }
        return fallback;
    }

    private int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    private String blankFallback(String value, String fallback) {
        return StringUtils.hasText(value) ? value : fallback;
    }

    private record LoadedTable(String activeSheet,
                               List<String> sheetNames,
                               List<String> headers,
                               List<Map<String, String>> rows,
                               boolean truncated) {
    }

    private record WhereClause(String column, String op, String value) {
    }

    private record AggregateOutput(String markdown, int groupCount) {
    }

    private static final class GroupAccumulator {
        long count;
        long numericCount;
        long skippedNonNumeric;
        double sum;
        double min = Double.POSITIVE_INFINITY;
        double max = Double.NEGATIVE_INFINITY;

        double avg() {
            return numericCount == 0 ? 0.0 : sum / numericCount;
        }

        double safeMin() {
            return numericCount == 0 ? 0.0 : min;
        }

        double safeMax() {
            return numericCount == 0 ? 0.0 : max;
        }
    }
}
