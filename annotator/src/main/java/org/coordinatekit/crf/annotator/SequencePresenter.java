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

import org.jspecify.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Presents one sequence until the user accepts it, skips it, or exits, applying every other
 * {@link TaggingAction} along the way.
 *
 * <p>
 * The presenter holds the sequence's current tags and its undo history. Each change keeps the
 * earlier {@link AnnotatorSequence} on a stack, and undo returns to it. Sequences are immutable and
 * share their tokens, so an earlier state costs only its list of tags.
 *
 * <p>
 * An instance handles one sequence and is not thread-safe.
 *
 * @param <T> the tag type
 */
final class SequencePresenter<T extends Comparable<T>> {
    /**
     * How the user finished with a sequence.
     *
     * @param outcome whether the sequence was accepted, skipped, or ended the session
     * @param tags the accepted tags, one per token, or empty unless the outcome is
     *        {@link Outcome#ACCEPT}
     * @param <T> the tag type
     */
    record Decision<T extends Comparable<T>> (Outcome outcome, List<T> tags) {
        Decision {
            tags = List.copyOf(tags);
        }
    }

    /** The three ways to finish with a sequence. */
    enum Outcome {
        ACCEPT, EXIT, SKIP
    }

    private final Set<T> definedTags;
    private final SessionProgress progress;
    private AnnotatorSequence<T> sequence;
    private final TaggingInterface<T> taggingInterface;
    private final Deque<AnnotatorSequence<T>> undoStack = new ArrayDeque<>();

    SequencePresenter(
            TaggingInterface<T> taggingInterface,
            AnnotatorSequence<T> sequence,
            SessionProgress progress,
            Set<T> definedTags
    ) {
        this.definedTags = Objects.requireNonNull(definedTags, "definedTags must not be null");
        this.progress = Objects.requireNonNull(progress, "progress must not be null");
        this.sequence = Objects.requireNonNull(sequence, "sequence must not be null");
        this.taggingInterface = Objects.requireNonNull(taggingInterface, "taggingInterface must not be null");
    }

    /**
     * Applies {@code action} to the sequence.
     *
     * @return how the user finished, or {@code null} when the sequence has to be presented again
     */
    private @Nullable Decision<T> apply(TaggingAction<T> action) {
        return switch (action.kind()) {
            case ACCEPT -> new Decision<>(Outcome.ACCEPT, sequence.currentTags());
            case CHANGE_TAG -> {
                changeTag(action.position(), action.tag());
                yield null;
            }
            case EXIT -> new Decision<>(Outcome.EXIT, List.<T>of());
            case SKIP -> new Decision<>(Outcome.SKIP, List.<T>of());
            case UNDO -> {
                undo();
                yield null;
            }
        };
    }

    private void changeTag(int position, T tag) {
        int tokenCount = sequence.tokens().size();
        if (position >= tokenCount) {
            throw new IllegalArgumentException(
                    "the tagging interface returned a change tag action for a position past the last token, position: "
                            + position + ", tag: " + tag + ", tokens: " + tokenCount
            );
        }
        if (!definedTags.contains(tag)) {
            throw new IllegalArgumentException(
                    "the tagging interface returned a change tag action with a tag the tag provider does not define, "
                            + "position: " + position + ", tag: " + tag
            );
        }
        List<T> tags = new ArrayList<>(sequence.currentTags());
        T previousTag = tags.set(position, tag);
        if (!tag.equals(previousTag)) {
            undoStack.push(sequence);
            sequence = sequence.withCurrentTags(tags);
        }
    }

    /**
     * Presents the sequence, and presents it again after each change, until the user finishes with it.
     * Exceptions from the tagging interface propagate unchanged.
     *
     * @return how the user finished
     * @throws IllegalArgumentException if the interface changes the tag of a position past the last
     *         token, or gives a token a tag that is not defined
     * @throws NullPointerException if the interface returns no action
     */
    Decision<T> present() {
        Decision<T> decision = null;
        while (decision == null) {
            decision = apply(
                    Objects.requireNonNull(
                            taggingInterface.present(sequence, progress),
                            "the tagging interface returned no action"
                    )
            );
        }
        return decision;
    }

    private void undo() {
        if (!undoStack.isEmpty()) {
            sequence = undoStack.pop();
        }
    }
}
