package com.aioptionstrading.intelligence.research;

/**
 * A language model used for contextual research. Kept to one call so it maps directly onto Spring
 * AI's {@code ChatModel.call(Prompt)} or a Bedrock Converse call; see docs/market-intelligence.md
 * for the adapter. The model never prices, sizes or approves anything: its output is parsed by
 * {@link GroundedResearchParser}, and only claims that cite snapshot evidence survive.
 */
public interface ResearchModel {

    /** A stable id for the model and version, recorded with every report. */
    String modelId();

    /** Whether the model is configured and may be called. */
    boolean available();

    /** Returns the model's raw text. Throws {@link ResearchModelException} on any failure. */
    String complete(ResearchPrompt prompt);
}
