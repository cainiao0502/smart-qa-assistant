package com.nailinai.ragent.agent.tool;

import com.nailinai.ragent.agent.ObservationBuilder;
import com.nailinai.ragent.agent.dto.ToolContext;
import com.nailinai.ragent.agent.dto.ToolExecutionResult;
import com.nailinai.ragent.chat.service.DocumentService;
import com.nailinai.ragent.dto.request.ChatRequest;
import com.nailinai.ragent.dto.response.DocumentResponse;
import com.nailinai.ragent.entity.Document;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class TableQueryToolExecutorTest {

    @TempDir
    Path tempDir;

    @Test
    @DisplayName("CSV 过滤排序与分组聚合：准确执行数值比较、sum/avg 聚合")
    void csvFilterAndAggregate_shouldComputeAccurateResults() throws Exception {
        Path csv = tempDir.resolve("sales.csv");
        Files.writeString(csv, """
                region,product,amount
                华北,服务器,"¥1,200"
                华北,存储,800
                华南,服务器,500
                华东,GPU,3000
                """, StandardCharsets.UTF_8);

        DocumentService documentService = mock(DocumentService.class);
        Document doc = new Document();
        doc.setId(10L);
        doc.setKbId(1L);
        doc.setName("sales.csv");
        doc.setFileType("csv");
        doc.setStoragePath(csv.toString());
        when(documentService.listByKbId(1L)).thenReturn(List.of(
                DocumentResponse.builder().id(10L).kbId(1L).name("sales.csv").fileType("csv").build()));
        when(documentService.getById(10L)).thenReturn(doc);

        TableQueryToolExecutor executor = new TableQueryToolExecutor(documentService, new ObservationBuilder());
        ToolContext ctx = toolContext(1L);

        ToolExecutionResult filtered = executor.execute(Map.of(
                "docId", 10,
                "mode", "filter",
                "where", List.of(Map.of("column", "amount", "op", "gte", "value", "800")),
                "sortBy", "amount",
                "sortOrder", "desc"
        ), ctx);
        assertThat(filtered.getObservation())
                .contains("matchedRows=3")
                .contains("GPU")
                .doesNotContain("华南");

        ToolExecutionResult agg = executor.execute(Map.of(
                "documentName", "sales",
                "mode", "aggregate",
                "groupBy", "region",
                "metricColumn", "amount",
                "sortBy", "sum",
                "sortOrder", "desc"
        ), ctx);
        assertThat(agg.getObservation())
                .contains("| 华东 | 1 | 3000 | 3000 | 3000 | 3000 |")
                .contains("| 华北 | 2 | 2000 | 1000 | 800 | 1200 |");
    }

    @Test
    @DisplayName("Excel 多 Sheet 解析与 schema 检查：支持指定工作表读取")
    void excelWorkbook_shouldReadNamedSheetSchemaAndRows() throws Exception {
        Path xlsx = tempDir.resolve("budget.xlsx");
        try (XSSFWorkbook wb = new XSSFWorkbook()) {
            Sheet summary = wb.createSheet("Summary");
            Row r0 = summary.createRow(0);
            r0.createCell(0).setCellValue("item");
            Row r1 = summary.createRow(1);
            r1.createCell(0).setCellValue("overview");

            Sheet dept = wb.createSheet("Departments");
            Row h = dept.createRow(0);
            h.createCell(0).setCellValue("department");
            h.createCell(1).setCellValue("budget");
            Row d1 = dept.createRow(1);
            d1.createCell(0).setCellValue("AI平台");
            d1.createCell(1).setCellValue(450);

            try (FileOutputStream fos = new FileOutputStream(xlsx.toFile())) {
                wb.write(fos);
            }
        }

        DocumentService documentService = mock(DocumentService.class);
        Document doc = new Document();
        doc.setId(20L);
        doc.setKbId(1L);
        doc.setName("budget.xlsx");
        doc.setFileType("xlsx");
        doc.setStoragePath(xlsx.toString());
        when(documentService.listByKbId(1L)).thenReturn(List.of(
                DocumentResponse.builder().id(20L).kbId(1L).name("budget.xlsx").fileType("xlsx").build()));
        when(documentService.getById(20L)).thenReturn(doc);

        TableQueryToolExecutor executor = new TableQueryToolExecutor(documentService, new ObservationBuilder());
        ToolExecutionResult schema = executor.execute(Map.of(
                "docId", 20,
                "sheet", "Departments",
                "mode", "schema"
        ), toolContext(1L));

        assertThat(schema.getObservation())
                .contains("sheets=Summary, Departments")
                .contains("| department | text |")
                .contains("| budget | number | 1 | 450 |");
    }

    private ToolContext toolContext(Long kbId) {
        ChatRequest req = new ChatRequest();
        req.setKbId(kbId);
        req.setSessionId("sess-table");
        req.setQuestion("统计金额");
        return ToolContext.builder().request(req).build();
    }
}
