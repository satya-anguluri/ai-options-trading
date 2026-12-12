package com.aioptionstrading.paper;

import java.time.Instant;
import java.util.List;

/** Decides which held positions to sell. */
public interface ExitAdvisor {

    List<ExitInstruction> exits(List<PaperHolding> holdings, Instant now);
}
