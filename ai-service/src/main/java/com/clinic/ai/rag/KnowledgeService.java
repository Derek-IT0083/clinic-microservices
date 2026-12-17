package com.clinic.ai.rag;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
public class KnowledgeService {

    private static final Logger log = LoggerFactory.getLogger(KnowledgeService.class);

    /** 來源名稱會放進過濾條件，所以限制字元，不允許引號 */
    public static final Pattern SOURCE_NAME = Pattern.compile("^[\\p{L}\\p{N}_.\\- ]{1,100}$");

    public record Hit(String source, Integer chunk, Double score, String text) {}
    public record IngestResult(int chunks, boolean verified) {}

    private final VectorStore vectorStore;
    private final int topK;
    private final int fetchK;
    private final double threshold;
    private final int chunkChars;
    private final int overlapChars;

    public KnowledgeService(VectorStore vectorStore,
                            @Value("${rag.top-k:2}") int topK,
                            @Value("${rag.fetch-k:200}") int fetchK,
                            @Value("${rag.similarity-threshold:0.45}") double threshold,
                            @Value("${rag.chunk-chars:300}") int chunkChars,
                            @Value("${rag.overlap-chars:50}") int overlapChars) {
        this.vectorStore = vectorStore;
        this.topK = topK;
        this.fetchK = fetchK;
        this.threshold = threshold;
        this.chunkChars = chunkChars;
        this.overlapChars = overlapChars;
    }

    /** 入庫。同一個 source 重複入庫會先刪掉舊片段；每次使用全新的 ID，避免重用被刪除過的 ID。 */
    public IngestResult ingest(String source, String text) {
        if (source == null || !SOURCE_NAME.matcher(source).matches()) {
            throw new IllegalArgumentException("來源名稱只能包含文字、數字、底線、點、減號與空白（最多 100 字）");
        }
        List<String> chunks = split(text == null ? "" : text, chunkChars, overlapChars);
        if (chunks.isEmpty()) {
            throw new IllegalArgumentException("文件沒有可用的內容");
        }
        deleteBySource(source);
        String batch = Long.toString(System.currentTimeMillis(), 36);
        List<Document> docs = new ArrayList<>();
        for (int i = 0; i < chunks.size(); i++) {
            String id = UUID.nameUUIDFromBytes(
                    (source + "#" + i + "@" + batch).getBytes(StandardCharsets.UTF_8)).toString();
            docs.add(new Document(id, chunks.get(i), Map.of("source", source, "chunk", i)));
        }
        vectorStore.add(docs);
        boolean verified = verify(docs);
        log.info("knowledge ingested source={} chunks={} verified={}", source, docs.size(), verified);
        return new IngestResult(docs.size(), verified);
    }

    /** 以 metadata 條件刪除某份文件的所有片段（不依賴向量搜尋） */
    public void deleteBySource(String source) {
        if (source == null || !SOURCE_NAME.matcher(source).matches()) {
            throw new IllegalArgumentException("來源名稱格式不正確");
        }
        try {
            vectorStore.delete("source == '" + source + "'");
            return;
        } catch (RuntimeException e) {
            log.warn("filter delete failed, falling back to id-based delete: {}", e.toString());
        }
        try {
            List<Document> old = vectorStore.similaritySearch(SearchRequest.builder()
                    .query(source).topK(200)
                    .filterExpression("source == '" + source + "'").build());
            if (!old.isEmpty()) {
                vectorStore.delete(old.stream().map(Document::getId).toList());
            }
        } catch (RuntimeException e) {
            log.warn("fallback delete failed (collection may be empty): {}", e.toString());
        }
    }

       /** 寫入後自我檢查：同一個查詢，小 k 的結果必須與大 k（取回接近全部）的前幾名一致 */
    private boolean verify(List<Document> docs) {
        try {
            int n = docs.size();
            int[] picks = n == 1 ? new int[]{0} : n == 2 ? new int[]{0, 1} : new int[]{0, n / 2, n - 1};
            for (int i : picks) {
                String q = docs.get(i).getText();
                if (q.length() > 120) {
                    q = q.substring(0, 120);
                }
                List<String> small = idsOf(vectorStore.similaritySearch(
                        SearchRequest.builder().query(q).topK(3).build()));
                List<String> full = idsOf(vectorStore.similaritySearch(
                        SearchRequest.builder().query(q).topK(Math.max(fetchK, 5)).build()));
                if (small.isEmpty() || full.isEmpty()
                        || !small.get(0).equals(full.get(0))
                        || !full.subList(0, Math.min(5, full.size())).containsAll(small)) {
                    log.warn("verify failed: small-k and large-k results differ (chunk {})", i);
                    return false;
                }
            }
            return true;
        } catch (RuntimeException e) {
            log.warn("verify error: {}", e.toString());
            return false;
        }
    }

    private static List<String> idsOf(List<Document> docs) {
        return docs.stream().map(Document::getId).toList();
    }

    /** 該來源是否已經入庫（用較大的 k 查詢，避免依賴小 k 的行為） */
    public boolean exists(String source) {
        if (source == null || !SOURCE_NAME.matcher(source).matches()) {
            throw new IllegalArgumentException("來源名稱格式不正確");
        }
        try {
            return !vectorStore.similaritySearch(SearchRequest.builder()
                    .query(source).topK(Math.max(fetchK, 1))
                    .filterExpression("source == '" + source + "'").build()).isEmpty();
        } catch (RuntimeException e) {
            log.warn("exists check failed: {}", e.toString());
            return false;
        }
    }

    /** 除錯用：可指定 topK 與門檻 */
    public List<Hit> search(String query, int k, double minScore) {
        String q = query == null ? "" : query.trim();
        if (q.isEmpty()) {
            return List.of();
        }
        List<Document> docs = vectorStore.similaritySearch(SearchRequest.builder()
                .query(q).topK(k).similarityThreshold(minScore).build());
        return docs.stream().map(d -> new Hit(
                String.valueOf(d.getMetadata().get("source")),
                d.getMetadata().get("chunk") instanceof Number n ? n.intValue() : null,
                d.getScore(),
                d.getText())).toList();
    }

    /** 聊天用：多取候選、自己排序，避免向量庫在小 k 時漏掉真正最相近的片段。失敗時回傳空清單。 */
    public List<Hit> retrieve(String query) {
        try {
            int k = Math.max(fetchK, topK);
            List<Hit> sorted = search(query, k, 0.0).stream()
                    .filter(h -> h.score() != null)
                    .sorted(java.util.Comparator.comparingDouble(Hit::score).reversed())
                    .toList();
            log.info("rag raw={} threshold={}", describe(sorted.stream().limit(5).toList()), threshold);
            return sorted.stream().filter(h -> h.score() >= threshold).limit(topK).toList();
        } catch (RuntimeException e) {
            log.warn("retrieve failed: {}", e.toString());
            return List.of();
        }
    }

    private static List<String> describe(List<Hit> hits) {
        return hits.stream()
                .map(h -> h.source() + "#" + h.chunk() + ":" + String.format("%.3f", h.score()))
                .toList();
    }

    // ---- 切段：先依空行分段，再合併到上限；超長段落依句號等標點切開並保留重疊 ----

        static List<String> split(String text, int max, int overlap) {
        String t = text.replace("\r\n", "\n").replace('\r', '\n').trim();
        List<String> out = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        for (String p : t.split("\\n\\s*\\n")) {
            String para = p.trim();
            if (para.isEmpty()) {
                continue;
            }
            boolean startsSection = para.startsWith("#");   // markdown 標題：一定另起新片段
            if (para.length() > max) {
                flush(out, cur);
                slide(out, para, max, overlap);
            } else if (cur.length() > 0
                    && (startsSection || cur.length() + 2 + para.length() > max)) {
                flush(out, cur);
                cur.append(para);
            } else {
                if (cur.length() > 0) {
                    cur.append("\n\n");
                }
                cur.append(para);
            }
        }
        flush(out, cur);
        return out;
    }

    private static void flush(List<String> out, StringBuilder cur) {
        if (cur.length() > 0) {
            out.add(cur.toString());
            cur.setLength(0);
        }
    }

    private static void slide(List<String> out, String para, int max, int overlap) {
        int start = 0;
        while (start < para.length()) {
            int end = Math.min(start + max, para.length());
            if (end < para.length()) {
                int cut = lastBreak(para, start + max / 2, end);
                if (cut > 0) {
                    end = cut;
                }
            }
            String piece = para.substring(start, end).trim();
            if (!piece.isEmpty()) {
                out.add(piece);
            }
            if (end >= para.length()) {
                break;
            }
            start = Math.max(end - overlap, start + 1);
        }
    }

    private static int lastBreak(String s, int from, int to) {
        for (int i = to - 1; i >= from; i--) {
            if ("。！？；.!?;\n".indexOf(s.charAt(i)) >= 0) {
                return i + 1;
            }
        }
        return -1;
    }
}