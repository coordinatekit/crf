/*
 * Copyright 2025-present Andy Marek
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *    http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package org.coordinatekit.crf.annotator;

import org.jspecify.annotations.NullMarked;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The text that {@link AnnotationSessionRunner} prints about a session. Nothing here prints, and
 * numbers are formatted for the default locale.
 */
@NullMarked
final class SessionMessages {
    private SessionMessages() {
        throw new UnsupportedOperationException("SessionMessages is a utility class and cannot be instantiated");
    }

    /** Returns the message for an output that already holds every entry of a non-empty input. */
    static String alreadyComplete(Path output, int total) {
        return String.format(Locale.getDefault(), "%s is already complete: it holds %s.", output, everySequence(total));
    }

    /**
     * Returns the lines that end a run: its counts, when there are any, and then how far the output has
     * come.
     */
    static List<String> closing(Path output, SessionSummary summary) {
        List<String> lines = new ArrayList<>();
        List<String> counts = counts(summary);
        if (!counts.isEmpty()) {
            lines.add("This run: " + String.join(", ", counts) + ".");
        }

        int left = summary.total() - summary.settled();
        if (left == 0) {
            lines.add(
                    String.format(
                            Locale.getDefault(),
                            "%s is complete: it holds %s.",
                            output,
                            everySequence(summary.total())
                    )
            );
        } else if (summary.unsettled() > 0) {
            // Only a run that reached the end of the input leaves failures unwritten.
            lines.add(String.format(Locale.getDefault(), "%s is incomplete: it holds %s.", output, held(summary)));
            lines.add(
                    summary.unsettled() == 1
                            ? "The last one could not be prepared. Running the same command again will retry it."
                            : String.format(
                                    Locale.getDefault(),
                                    "The last %,d could not be prepared. Running the same command again will retry"
                                            + " them.",
                                    summary.unsettled()
                            )
            );
        } else {
            lines.add(
                    String.format(
                            Locale.getDefault(),
                            "%s is incomplete: it holds %s, and %,d %s left.",
                            output,
                            held(summary),
                            left,
                            left == 1 ? "is" : "are"
                    )
            );
            lines.add("Run the same command again to continue.");
        }
        return lines;
    }

    /** Returns the message for a run that starts after the first entry. */
    static String continuing(SessionFiles.Counts counts) {
        return String.format(
                Locale.getDefault(),
                "Continuing at sequence %,d of %,d.",
                counts.settled() + 1,
                counts.total()
        );
    }

    private static List<String> counts(SessionSummary summary) {
        List<String> counts = new ArrayList<>();
        if (summary.passedOver() > 0) {
            counts.add(String.format(Locale.getDefault(), "%,d passed over", summary.passedOver()));
        }
        if (summary.accepted() > 0) {
            String changed = summary.changed() > 0
                    ? String.format(Locale.getDefault(), " (%,d changed)", summary.changed())
                    : "";
            counts.add(String.format(Locale.getDefault(), "%,d accepted", summary.accepted()) + changed);
        }
        if (summary.skipped() > 0) {
            counts.add(String.format(Locale.getDefault(), "%,d skipped", summary.skipped()));
        }
        if (summary.failed() > 0) {
            counts.add(String.format(Locale.getDefault(), "%,d could not be prepared", summary.failed()));
        }
        return counts;
    }

    private static String everySequence(int total) {
        return total == 1 ? "its only sequence" : String.format(Locale.getDefault(), "all %,d sequences", total);
    }

    private static String held(SessionSummary summary) {
        return String.format(
                Locale.getDefault(),
                "%,d of %,d %s",
                summary.settled(),
                summary.total(),
                summary.total() == 1 ? "sequence" : "sequences"
        );
    }

    /** Returns the message for an input that holds no entries. */
    static String noSequences(Path input) {
        return String.format(Locale.getDefault(), "%s holds no sequences, so there is nothing to do.", input);
    }

    /** Returns the warning for a sequence that failed. */
    static String skipped(int sequenceNumber, String reason) {
        return String.format(Locale.getDefault(), "Warning: sequence %,d was skipped: %s", sequenceNumber, reason);
    }

    /** Returns the warning for tags of the model that the tag provider does not define. */
    static String undefinedTags(List<String> tagNames) {
        return "Warning: the model has tags that are not defined, so their scores are ignored: "
                + String.join(", ", tagNames);
    }
}
