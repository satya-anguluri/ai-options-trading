package com.aioptionstrading.paper;

/**
 * A paper venue that fills resting orders when asked rather than on its own. The paper job calls
 * {@link #match()} before each engine tick; a real paper broker fills on its own and does not
 * implement this.
 */
public interface PaperVenue {

    void match();
}
