package com.aioptionstrading.intelligence.research;

/** Used until a model is configured. Reports still run; their research says it is unavailable. */
public final class DisabledResearchModel implements ResearchModel {

    @Override
    public String modelId() {
        return "none";
    }

    @Override
    public boolean available() {
        return false;
    }

    @Override
    public String complete(ResearchPrompt prompt) {
        throw new ResearchModelException("No research model is configured");
    }
}
