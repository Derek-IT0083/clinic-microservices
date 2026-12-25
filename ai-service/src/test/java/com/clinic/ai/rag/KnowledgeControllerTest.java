package com.clinic.ai.rag;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.server.ResponseStatusException;

class KnowledgeControllerTest {

    private final KnowledgeService knowledge = mock(KnowledgeService.class);
    private final KnowledgeController controller = new KnowledgeController(knowledge);

    private static MockMultipartFile file(String name, String content) {
        return new MockMultipartFile("file", name, "text/markdown", content.getBytes(StandardCharsets.UTF_8));
    }

    private static void expectStatus(Runnable call, int status) {
        assertThatThrownBy(call::run).isInstanceOfSatisfying(ResponseStatusException.class,
                e -> assertThat(e.getStatusCode().value()).isEqualTo(status));
    }

    @Test
    void uploadIngestsAndReportsVerification() {
        when(knowledge.ingest(eq("a.md"), anyString())).thenReturn(new KnowledgeService.IngestResult(2, true));
        var resp = controller.upload(file("a.md", "\uFEFF# 標題\n內容"), null, false);
        assertThat(resp.getStatusCode().value()).isEqualTo(200);
        assertThat(resp.getBody()).containsEntry("chunks", 2).containsEntry("verified", true).doesNotContainKey("warning");
        verify(knowledge).ingest("a.md", "# 標題\n內容");   // BOM 已移除
    }

    @Test
    void uploadWarnsWhenVerificationFails() {
        when(knowledge.ingest(anyString(), anyString())).thenReturn(new KnowledgeService.IngestResult(1, false));
        var resp = controller.upload(file("a.md", "內容"), null, false);
        assertThat(resp.getBody()).containsKey("warning");
    }

    @Test
    void existingSourceNeedsForce() {
        when(knowledge.exists("a.md")).thenReturn(true);
        var resp = controller.upload(file("a.md", "內容"), null, false);
        assertThat(resp.getStatusCode().value()).isEqualTo(409);
        verify(knowledge, never()).ingest(anyString(), anyString());

        when(knowledge.ingest(anyString(), anyString())).thenReturn(new KnowledgeService.IngestResult(1, true));
        assertThat(controller.upload(file("a.md", "內容"), null, true).getStatusCode().value()).isEqualTo(200);
    }

    @Test
    void uploadRejectsBadFilesAndNames() {
        expectStatus(() -> controller.upload(file("a.pdf", "x"), null, false), 400);
        var noName = new MockMultipartFile("file", "", "text/markdown", "x".getBytes(StandardCharsets.UTF_8));
        expectStatus(() -> controller.upload(noName, " ", false), 400);
        when(knowledge.ingest(anyString(), anyString())).thenThrow(new IllegalArgumentException("壞內容"));
        expectStatus(() -> controller.upload(file("a.md", "x"), null, false), 400);
    }

    @Test
    void customSourceNameIsUsed() {
        when(knowledge.ingest(eq("faq.md"), anyString())).thenReturn(new KnowledgeService.IngestResult(1, true));
        assertThat(controller.upload(file("upload.md", "內容"), "faq.md", false).getBody()).containsEntry("source", "faq.md");
    }

    @Test
    void deleteAndSearch() {
        assertThat(controller.delete("a.md")).containsEntry("deleted", true);
        org.mockito.Mockito.doThrow(new IllegalArgumentException("x")).when(knowledge).deleteBySource("bad");
        expectStatus(() -> controller.delete("bad"), 400);

        controller.search("問題", 100, 0.0);
        verify(knowledge).search("問題", 20, 0.0);   // topK 上限 20
    }

    @Test
    void blankSourceFallsBackToFilename() {
        when(knowledge.ingest(eq("upload.md"), anyString())).thenReturn(new KnowledgeService.IngestResult(1, true));
        assertThat(controller.upload(file("upload.md", "內容"), " ", false).getBody()).containsEntry("source", "upload.md");
    }
}