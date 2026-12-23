package com.clinic.ai.rag;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;

class KnowledgeServiceTest {

    private final VectorStore store = mock(VectorStore.class);
    private final KnowledgeService service = new KnowledgeService(store, 2, 20, 0.5, 300, 50);

    private static Document doc(String id, String source, int chunk, double score) {
        return Document.builder().id(id).text("文字" + id)
                .metadata(Map.of("source", source, "chunk", chunk)).score(score).build();
    }

    // ---- 切段 ----

    @Test
    void everyMarkdownHeadingStartsNewChunk() {
        var chunks = KnowledgeService.split("# A\n內容一\n\n# B\n內容二", 300, 50);
        assertThat(chunks).containsExactly("# A\n內容一", "# B\n內容二");
    }

    @Test
    void shortParagraphsWithoutHeadingsAreMerged() {
        var chunks = KnowledgeService.split("段落一。\r\n\r\n段落二。", 300, 50);
        assertThat(chunks).hasSize(1);
        assertThat(chunks.get(0)).contains("段落一").contains("段落二").doesNotContain("\r");
    }

    @Test
    void longParagraphIsSplitWithinLimit() {
        var chunks = KnowledgeService.split("甲".repeat(700), 300, 50);
        assertThat(chunks).hasSize(3);
        assertThat(chunks).allSatisfy(c -> assertThat(c.length()).isLessThanOrEqualTo(300));
    }

    @Test
    void longParagraphPrefersSentenceBoundaries() {
        var chunks = KnowledgeService.split("這是一個句子。".repeat(100), 300, 50);
        assertThat(chunks.get(0)).endsWith("。");
    }

    @Test
    void blankTextProducesNoChunks() {
        assertThat(KnowledgeService.split("   ", 300, 50)).isEmpty();
    }

    // ---- 入庫與刪除 ----

    @Test
    void ingestWritesChunksAndVerifies() {
        when(store.similaritySearch(any(SearchRequest.class))).thenReturn(List.of(doc("a", "x.md", 0, 0.9)));
        var r = service.ingest("x.md", "# A\n內容一\n\n# B\n內容二");
        assertThat(r.chunks()).isEqualTo(2);
        assertThat(r.verified()).isTrue();
        verify(store).add(any());
    }

    @Test
    void ingestReportsFailedVerification() {
        when(store.similaritySearch(any(SearchRequest.class)))
                .thenReturn(List.of(doc("a", "x.md", 0, 0.9)))
                .thenReturn(List.of(doc("b", "x.md", 1, 0.8)));
        assertThat(service.ingest("x.md", "# A\n內容").verified()).isFalse();
    }

    @Test
    void ingestRejectsBadInput() {
        assertThatThrownBy(() -> service.ingest("a'b", "內容")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.ingest("x.md", "  ")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void deleteUsesMetadataFilterAndFallsBackToIds() {
        service.deleteBySource("a.md");
        verify(store).delete(eq("source == 'a.md'"));

        doThrow(new RuntimeException("unsupported")).when(store).delete(anyString());
        when(store.similaritySearch(any(SearchRequest.class))).thenReturn(List.of(doc("old", "a.md", 0, 0.9)));
        service.deleteBySource("a.md");
        verify(store).delete(List.of("old"));

        assertThatThrownBy(() -> service.deleteBySource("a'b")).isInstanceOf(IllegalArgumentException.class);
    }

    // ---- 檢索 ----

    @Test
    void retrieveSortsFiltersByThresholdAndLimits() {
        when(store.similaritySearch(any(SearchRequest.class))).thenReturn(List.of(
                doc("1", "a.md", 0, 0.3), doc("2", "a.md", 1, 0.9), doc("3", "b.md", 0, 0.7), doc("4", "b.md", 1, 0.6)));
        var hits = service.retrieve("問題");
        assertThat(hits).extracting(KnowledgeService.Hit::score).containsExactly(0.9, 0.7);
        assertThat(hits.get(0).source()).isEqualTo("a.md");
        assertThat(hits.get(0).chunk()).isEqualTo(1);
    }

    @Test
    void retrieveSwallowsFailures() {
        when(store.similaritySearch(any(SearchRequest.class))).thenThrow(new RuntimeException("down"));
        assertThat(service.retrieve("問題")).isEmpty();
    }

    @Test
    void searchAndExists() {
        assertThat(service.search("  ", 5, 0)).isEmpty();
        when(store.similaritySearch(any(SearchRequest.class))).thenReturn(List.of(doc("1", "a.md", 0, 0.9)));
        assertThat(service.exists("a.md")).isTrue();
        when(store.similaritySearch(any(SearchRequest.class))).thenReturn(List.of());
        assertThat(service.exists("a.md")).isFalse();
        when(store.similaritySearch(any(SearchRequest.class))).thenThrow(new RuntimeException("down"));
        assertThat(service.exists("a.md")).isFalse();
        assertThatThrownBy(() -> service.exists("a'b")).isInstanceOf(IllegalArgumentException.class);
    }
}