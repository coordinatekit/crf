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

/**
 * Shows one state of a sequence to a user and reports the action they asked for.
 *
 * <p>
 * Implementations render the sequence, read the user's input, and translate it into a
 * {@link TaggingAction}. The caller owns the text, the tags, and the undo history: it applies the
 * action and calls {@link #present(AnnotatorSequence, SessionProgress) present} again after each
 * action other than {@link TaggingAction#accept() accept}, {@link TaggingAction#skip() skip}, and
 * {@link TaggingAction#exit() exit}. The sequence passed in carries the
 * {@link AnnotatorSequence#surface() text} and the {@link AnnotatorSequence#currentTags() current
 * tags}, so an implementation keeps no text, tags, or undo history of its own.
 *
 * <p>
 * An {@link TaggingAction#editText(String) edit text} action replaces the text of the sequence.
 * When the new text cannot be prepared, the next presentation carries a
 * {@link AnnotatorSequence#rejectedEdit() rejected edit}. An implementation then reopens its editor
 * with the edit's {@link RejectedEdit#text() text} and shows its {@link RejectedEdit#reason()
 * reason}. A rejection comes with one presentation only.
 *
 * <p>
 * The {@link SessionProgress} passed in describes the session. Its
 * {@link SessionProgress#sequenceNumber() sequence number} stays the same while one sequence is
 * presented and differs for the next, so it tells a new sequence from a repeated one. Two sequences
 * with the same text can be equal.
 *
 * @param <T> the tag type
 * @see org.coordinatekit.crf.annotator.terminal.TerminalTaggingInterface
 */
public interface TaggingInterface<T extends Comparable<T>> {
    /**
     * Presents the given sequence to the user and returns the action they asked for.
     *
     * <p>
     * A {@link TaggingAction#changeTag(int, Comparable) change tag} action must name the position of
     * one of the sequence's {@link AnnotatorSequence#tokens() tokens}, and a tag that is in the tag
     * provider's {@link org.coordinatekit.crf.core.TagProvider#tags() tags}. The session rejects any
     * other with {@link IllegalArgumentException}.
     *
     * @param sequence the sequence to present, carrying its current tags
     * @param progress the position of the sequence in the input and the counts of the session, the same
     *        each time one sequence is presented
     * @return the action, never {@code null}
     */
    TaggingAction<T> present(AnnotatorSequence<T> sequence, SessionProgress progress);
}
