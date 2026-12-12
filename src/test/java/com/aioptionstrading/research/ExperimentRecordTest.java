package com.aioptionstrading.research;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class ExperimentRecordTest {

    @Test
    void rawTextIsCutByUtf8BytesAtACharacterBoundary() {
        String euros = "€".repeat(30_000); // 90,000 bytes in 30,000 characters
        String cut = ExperimentRecord.truncateUtf8(euros, ExperimentRecord.MAX_RAW);

        assertThat(cut.getBytes(StandardCharsets.UTF_8).length).isLessThanOrEqualTo(ExperimentRecord.MAX_RAW);
        assertThat(cut).hasSize(20_000);

        String emoji = "a" + "😀".repeat(3); // 1 + 3 x 4 bytes; never split a surrogate pair
        assertThat(ExperimentRecord.truncateUtf8(emoji, 7)).isEqualTo("a😀");
        assertThat(ExperimentRecord.truncateUtf8("plain", 60_000)).isEqualTo("plain");
    }
}
