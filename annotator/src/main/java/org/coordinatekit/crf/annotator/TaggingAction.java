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

import java.util.Objects;

/**
 * One thing the user asked for while looking at a sequence.
 *
 * <p>
 * A {@link TaggingInterface} shows one state of a sequence and returns an action. {@link #accept()
 * Accept}, {@link #skip() skip}, and {@link #exit() exit} finish the sequence.
 * {@link #changeTag(int, Comparable) Change tag}, {@link #editText(String) edit text}, and
 * {@link #undo() undo} revise it, after which the interface is asked to present the sequence again.
 *
 * <p>
 * Actions are values, so two actions of the same kind with the same content are equal:
 *
 * <pre>
 * {@code
 * assertEquals(changeTag(1, "VB"), taggingInterface.present(sequence, progress));
 * }
 * </pre>
 *
 * @param <T> the tag type
 * @see TaggingInterface
 */
public final class TaggingAction<T extends Comparable<T>> {
    enum Kind {
        ACCEPT, CHANGE_TAG, EDIT_TEXT, EXIT, SKIP, UNDO
    }

    private final Kind kind;
    private final int position;
    private final @Nullable T tag;
    private final @Nullable String text;

    private TaggingAction(Kind kind) {
        this(kind, 0, null, null);
    }

    private TaggingAction(Kind kind, int position, @Nullable T tag, @Nullable String text) {
        this.kind = kind;
        this.position = position;
        this.tag = tag;
        this.text = text;
    }

    /**
     * Returns the action that accepts the sequence with its current tags.
     *
     * <p>
     * The sequence is written with its current text, including any {@link #editText(String) edit}.
     *
     * @param <T> the tag type
     * @return the accept action
     */
    public static <T extends Comparable<T>> TaggingAction<T> accept() {
        return new TaggingAction<>(Kind.ACCEPT);
    }

    /**
     * Returns the action that gives one token a different tag.
     *
     * <p>
     * Choosing the token's current tag changes nothing and adds nothing to undo. The sequence is
     * presented again.
     *
     * @param position the zero-based position of the token
     * @param tag the tag to give it
     * @param <T> the tag type
     * @return the change tag action
     * @throws IllegalArgumentException if {@code position} is negative
     * @throws NullPointerException if {@code tag} is {@code null}
     */
    public static <T extends Comparable<T>> TaggingAction<T> changeTag(int position, T tag) {
        if (position < 0) {
            throw new IllegalArgumentException("position must not be negative, got: " + position);
        }
        Objects.requireNonNull(tag, "tag must not be null");
        return new TaggingAction<>(Kind.CHANGE_TAG, position, tag, null);
    }

    /**
     * Returns the action that replaces the text of the sequence.
     *
     * <p>
     * The new text is split into tokens and tagged again. Text equal to the sequence's
     * {@link AnnotatorSequence#surface() surface} changes nothing and adds nothing to undo. Text that
     * cannot be prepared changes nothing either, and the next presentation carries it as the
     * {@link AnnotatorSequence#rejectedEdit() rejected edit}. In every case the sequence is presented
     * again.
     *
     * @param text the new text, exactly as the user typed it, which may be empty
     * @param <T> the tag type
     * @return the edit text action
     * @throws NullPointerException if {@code text} is {@code null}
     */
    public static <T extends Comparable<T>> TaggingAction<T> editText(String text) {
        Objects.requireNonNull(text, "text must not be null");
        return new TaggingAction<>(Kind.EDIT_TEXT, 0, null, text);
    }

    @Override
    public boolean equals(@Nullable Object other) {
        if (this == other) {
            return true;
        }
        return other instanceof TaggingAction<?> action && kind == action.kind && position == action.position
                && Objects.equals(tag, action.tag) && Objects.equals(text, action.text);
    }

    /**
     * Returns the action that ends the whole session.
     *
     * @param <T> the tag type
     * @return the exit action
     */
    public static <T extends Comparable<T>> TaggingAction<T> exit() {
        return new TaggingAction<>(Kind.EXIT);
    }

    @Override
    public int hashCode() {
        return Objects.hash(kind, position, tag, text);
    }

    Kind kind() {
        return kind;
    }

    /**
     * Returns the zero-based position of the token whose tag changes.
     *
     * @return the position
     * @throws IllegalStateException if this is not a change tag action
     */
    int position() {
        if (kind != Kind.CHANGE_TAG) {
            throw new IllegalStateException("only CHANGE_TAG has a position, not " + kind);
        }
        return position;
    }

    /**
     * Returns the action that leaves the sequence without a tagging.
     *
     * <p>
     * Any {@link #editText(String) edit} is discarded, and the sequence is written with the text from
     * the input.
     *
     * @param <T> the tag type
     * @return the skip action
     */
    public static <T extends Comparable<T>> TaggingAction<T> skip() {
        return new TaggingAction<>(Kind.SKIP);
    }

    /**
     * Returns the tag to give the token.
     *
     * @return the tag
     * @throws IllegalStateException if this is not a change tag action
     */
    T tag() {
        if (tag == null) {
            throw new IllegalStateException("only CHANGE_TAG has a tag, not " + kind);
        }
        return tag;
    }

    /**
     * Returns the new text of the sequence.
     *
     * @return the text
     * @throws IllegalStateException if this is not an edit text action
     */
    String text() {
        if (text == null) {
            throw new IllegalStateException("only EDIT_TEXT has a text, not " + kind);
        }
        return text;
    }

    @Override
    public String toString() {
        return "TaggingAction[kind=" + kind + ", position=" + position + ", tag=" + tag + ", text=" + text + "]";
    }

    /**
     * Returns the action that reverts the most recent change to the sequence.
     *
     * <p>
     * When there is no change to revert, the action does nothing and the sequence is presented again.
     *
     * @param <T> the tag type
     * @return the undo action
     */
    public static <T extends Comparable<T>> TaggingAction<T> undo() {
        return new TaggingAction<>(Kind.UNDO);
    }
}
