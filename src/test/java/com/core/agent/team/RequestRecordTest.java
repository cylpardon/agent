package com.core.agent.team;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Tests for RequestRecord — typed protocol request with state machine and persistence.
 */
class RequestRecordTest {

    // ── 1. constructor fills all fields, status defaults to pending ────

    @Test
    void shouldConstructWithDefaultPendingStatus() {
        RequestRecord record = new RequestRecord("req-001", RequestRecord.Kind.shutdown,
                "lead", "worker", "");

        assertThat(record.getRequestId()).isEqualTo("req-001");
        assertThat(record.getKind()).isEqualTo(RequestRecord.Kind.shutdown);
        assertThat(record.getStatus()).isEqualTo(RequestRecord.Status.pending);
        assertThat(record.getFrom()).isEqualTo("lead");
        assertThat(record.getTo()).isEqualTo("worker");
        assertThat(record.getPayload()).isEqualTo("");
        assertThat(record.getTimestamp()).isPositive();
    }

    // ── 2. setStatus(APPROVED) succeeds ───────────────────────────────

    @Test
    void shouldTransitionToApproved() {
        RequestRecord record = new RequestRecord("req-001", RequestRecord.Kind.plan,
                "submitter", "lead", "plan text");

        record.setStatus(RequestRecord.Status.approved);

        assertThat(record.getStatus()).isEqualTo(RequestRecord.Status.approved);
    }

    // ── 3. setStatus(REJECTED) succeeds ───────────────────────────────

    @Test
    void shouldTransitionToRejected() {
        RequestRecord record = new RequestRecord("req-001", RequestRecord.Kind.plan,
                "submitter", "lead", "plan text");

        record.setStatus(RequestRecord.Status.rejected);

        assertThat(record.getStatus()).isEqualTo(RequestRecord.Status.rejected);
    }

    // ── 4. repeated setStatus throws IllegalStateException ────────────

    @Test
    void shouldThrowOnRepeatedSetStatus() {
        RequestRecord record = new RequestRecord("req-001", RequestRecord.Kind.shutdown,
                "lead", "worker", "");
        record.setStatus(RequestRecord.Status.approved);

        assertThatThrownBy(() -> record.setStatus(RequestRecord.Status.rejected))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("already approved");
    }

    // ── 5. respondMessage() shutdown type produces correct response ───

    @Test
    void shouldProduceShutdownResponse() {
        RequestRecord record = new RequestRecord("req-shutdown", RequestRecord.Kind.shutdown,
                "lead", "worker", "");

        TeamMessage response = record.respondMessage(true);

        assertThat(response.getRequestId()).isEqualTo("req-shutdown");
        assertThat(response.getFrom()).isEqualTo("lead");
        assertThat(response.getTo()).isEqualTo("worker");
        assertThat(response.getType()).isEqualTo(TeamMessage.Type.shutdown_response);
        assertThat(response.getContent()).isEqualTo("Shutdown approved. You may shut down.");
    }

    // ── 6. respondMessage() plan type produces correct response ───────

    @Test
    void shouldProducePlanApprovalResponse() {
        RequestRecord record = new RequestRecord("req-plan", RequestRecord.Kind.plan,
                "submitter", "lead", "my plan");

        TeamMessage response = record.respondMessage(true);

        assertThat(response.getRequestId()).isEqualTo("req-plan");
        // Plan response: from/to swapped (lead → submitter)
        assertThat(response.getFrom()).isEqualTo("lead");
        assertThat(response.getTo()).isEqualTo("submitter");
        assertThat(response.getType()).isEqualTo(TeamMessage.Type.plan_approval_response);
        assertThat(response.getContent()).isEqualTo("Plan approved. Proceed.");
    }

    // ── 7. serialize/deserialize round-trip (special characters) ─────

    @Test
    void shouldSurviveSerializationRoundTrip(@TempDir Path tempDir) throws Exception {
        String payload = "Plan with \"quotes\" and\nnewlines\tand\\backslashes";
        RequestRecord original = new RequestRecord("req-roundtrip", RequestRecord.Kind.plan,
                "submitter", "lead", payload);
        original.setStatus(RequestRecord.Status.approved);

        Path file = tempDir.resolve("req-roundtrip.json");
        RequestRecord.save(original, file);

        assertThat(file).exists();

        RequestRecord loaded = RequestRecord.load(file);
        assertThat(loaded.getRequestId()).isEqualTo("req-roundtrip");
        assertThat(loaded.getKind()).isEqualTo(RequestRecord.Kind.plan);
        assertThat(loaded.getStatus()).isEqualTo(RequestRecord.Status.approved);
        assertThat(loaded.getFrom()).isEqualTo("submitter");
        assertThat(loaded.getTo()).isEqualTo("lead");
        assertThat(loaded.getPayload()).isEqualTo(payload);
        assertThat(loaded.getTimestamp()).isEqualTo(original.getTimestamp());
    }

    // ── 8. null payload handling ─────────────────────────────────────

    @Test
    void shouldHandleNullPayload() {
        RequestRecord record = new RequestRecord("req-null", RequestRecord.Kind.shutdown,
                "lead", "worker", null);

        assertThat(record.getPayload()).isEqualTo("");
    }
}
