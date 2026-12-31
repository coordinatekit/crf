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
import java.util.function.BiFunction;

/**
 * Presents one sequence until the user accepts it, skips it, or exits, applying every other
 * {@link TaggingAction} along the way.
 *
 * <p>
 * The presenter holds the sequence and its undo history. Each change keeps the earlier
 * {@link AnnotatorSequence} on a stack, and undo returns to it, so one undo restores the text,
 * tokens, and tags together. Sequences are immutable, so a change of tag shares the earlier tokens
 * and costs only a list of tags.
 *
 * <p>
 * An edit to the text that cannot be prepared is shown in the next presentation only. It never
 * becomes the presenter's sequence or enters the undo history.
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
     * @param sequence the sequence as the user left it
     * @param <T> the tag type
     */
    record Decision<T extends Comparable<T>> (Outcome outcome, AnnotatorSequence<T> sequence) {}

    /** The three ways to finish with a sequence. */
    enum Outcome {
        ACCEPT, EXIT, SKIP
    }

    private final Set<T> definedTags;
    private final BiFunction<AnnotatorSequence<T>, String, AnnotatorSequence<T>> editPreparer;
    private final SessionProgress progress;
    /** The sequence with a rejected edit that the next presentation shows, or {@code null}. */
    private @Nullable AnnotatorSequence<T> rejected;
    private AnnotatorSequence<T> sequence;
    private final TaggingInterface<T> taggingInterface;
    private final Deque<AnnotatorSequence<T>> undoStack = new ArrayDeque<>();

    /**
     * Creates a presenter for one sequence.
     *
     * @param taggingInterface the interface that presents the sequence
     * @param sequence the sequence as first shown
     * @param progress the progress to present with it
     * @param definedTags the tags that a change of tag may use
     * @param editPreparer prepares an edited text for a sequence, and returns either the new sequence
     *        or the old one with a {@link RejectedEdit}
     */
    SequencePresenter(
            TaggingInterface<T> taggingInterface,
            AnnotatorSequence<T> sequence,
            SessionProgress progress,
            Set<T> definedTags,
            BiFunction<AnnotatorSequence<T>, String, AnnotatorSequence<T>> editPreparer
    ) {
        this.definedTags = Objects.requireNonNull(definedTags, "definedTags must not be null");
        this.editPreparer = Objects.requireNonNull(editPreparer, "editPreparer must not be null");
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
            case ACCEPT -> new Decision<>(Outcome.ACCEPT, sequence);
            case CHANGE_TAG -> {
                changeTag(action.position(), action.tag());
                yield null;
            }
            case EDIT_TEXT -> {
                editText(action.text());
                yield null;
            }
            case EXIT -> new Decision<>(Outcome.EXIT, sequence);
            case SKIP -> new Decision<>(Outcome.SKIP, sequence);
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

    private void editText(String text) {
        if (text.equals(sequence.surface())) {
            return;
        }
        AnnotatorSequence<T> edited = editPreparer.apply(sequence, text);
        if (edited.rejectedEdit().isPresent()) {
            rejected = edited;
        } else {
            undoStack.push(sequence);
            sequence = edited;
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
            // An action on a rejected edit applies to the sequence from before it.
            AnnotatorSequence<T> presented = rejected != null ? rejected : sequence;
            rejected = null;
            decision = apply(
                    Objects.requireNonNull(
                            taggingInterface.present(presented, progress),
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
