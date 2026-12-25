package com.clinic.ai.rag;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.LinkedHashMap;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.ResponseEntity;

/** 知識庫管理：只有 STAFF 能用（SecurityConfig 與 Gateway 都會擋） */
@Tag(name = "知識庫管理", description = "院內知識庫文件維護與向量檢索測試（僅 STAFF）")
@RestController
@RequestMapping("/api/ai/knowledge")
public class KnowledgeController {

    private final KnowledgeService knowledge;

    public KnowledgeController(KnowledgeService knowledge) {
        this.knowledge = knowledge;
    }

    @Operation(summary = "上傳知識庫文件（STAFF）")
    @PostMapping(path = "/documents", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<Map<String, Object>> upload(
            @RequestPart("file") MultipartFile file,
            @RequestParam(value = "source", required = false) String source,
            @RequestParam(value = "force", defaultValue = "false") boolean force) {
        String name = (source != null && !source.isBlank()) ? source.trim() : file.getOriginalFilename();
        if (name == null || name.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "缺少檔名");
        }
        String lower = name.toLowerCase(Locale.ROOT);
        if (!(lower.endsWith(".md") || lower.endsWith(".txt"))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "目前只支援 .md 與 .txt（UTF-8）");
        }
        try {
            if (!force && knowledge.exists(name)) {
                Map<String, Object> conflict = new LinkedHashMap<>();
                conflict.put("source", name);
                conflict.put("error", "此來源已存在。更新文件請修改 knowledge 資料夾後執行 reindex-all.bat；"
                        + "確定要直接覆蓋請加上 ?force=true（目前的 Chroma 版本在覆蓋後索引可能異常）");
                return ResponseEntity.status(HttpStatus.CONFLICT).body(conflict);
            }
            String text = new String(file.getBytes(), StandardCharsets.UTF_8);
            if (text.startsWith("\uFEFF")) {
                text = text.substring(1);
            }
            KnowledgeService.IngestResult r = knowledge.ingest(name, text);
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("source", name);
            body.put("chunks", r.chunks());
            body.put("verified", r.verified());
            if (!r.verified()) {
                body.put("warning", "寫入後的自我檢查沒有通過，索引可能異常，請執行 reindex-all.bat 重建");
            }
            return ResponseEntity.ok(body);
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
        } catch (IOException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "無法讀取檔案");
        }
    }

    @Operation(summary = "刪除知識庫文件（STAFF）")
    @DeleteMapping("/documents")
    public Map<String, Object> delete(@RequestParam("source") String source) {
        try {
            knowledge.deleteBySource(source);
            return Map.of("source", source, "deleted", true);
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
        }
    }

    /** 除錯：看實際分數，用來調整 rag.similarity-threshold。預設門檻 0 會列出所有結果。 */
    @Operation(summary = "檢索除錯，可看分數（STAFF）")
    @GetMapping("/search")
    public List<KnowledgeService.Hit> search(@RequestParam("q") String q,
                                             @RequestParam(value = "topK", defaultValue = "5") int topK,
                                             @RequestParam(value = "threshold", defaultValue = "0") double threshold) {
        return knowledge.search(q, Math.min(Math.max(topK, 1), 20), threshold);
    }
}