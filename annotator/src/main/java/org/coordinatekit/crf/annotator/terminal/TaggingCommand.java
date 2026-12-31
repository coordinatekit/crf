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
package org.coordinatekit.crf.annotator.terminal;

import org.jspecify.annotations.Nullable;

import java.util.Objects;

/**
 * A parsed sequence-screen command: the result of mapping one line of user input to an intention,
 * independent of how it is rendered or applied.
 *
 * <p>
 * Commands are values, so two commands of the same kind with the same position are equal.
 */
final class TaggingCommand {
    enum Kind {
        ACCEPT, EDIT_TEXT, EDIT_TOKEN, EXIT, NOOP, SKIP, TOGGLE_ALL_FEATURES, TOGGLE_KEY_FEATURES, UNDO
    }

    private final Kind kind;
    private final int position;

    private TaggingCommand(Kind kind) {
        this(kind, 0);
    }

    private TaggingCommand(Kind kind, int position) {
        this.kind = kind;
        this.position = position;
    }

    /** Returns the command that accepts the current tags for the sequence. */
    static TaggingCommand accept() {
        return new TaggingCommand(Kind.ACCEPT);
    }

    /** Returns the command that opens the text of the sequence for editing. */
    static TaggingCommand editText() {
        return new TaggingCommand(Kind.EDIT_TEXT);
    }

    /**
     * Returns the command that opens the tag screen for one token.
     *
     * @param position the zero-based position of the token
     * @return the edit token command
     * @throws IllegalArgumentException if {@code position} is negative
     */
    static TaggingCommand editToken(int position) {
        if (position < 0) {
            throw new IllegalArgumentException("position must not be negative, got: " + position);
        }
        return new TaggingCommand(Kind.EDIT_TOKEN, position);
    }

    @Override
    public boolean equals(@Nullable Object other) {
        if (this == other) {
            return true;
        }
        return other instanceof TaggingCommand command && kind == command.kind && position == command.position;
    }

    /** Returns the command that exits the annotation session. */
    static TaggingCommand exit() {
        return new TaggingCommand(Kind.EXIT);
    }

    @Override
    public int hashCode() {
        return Objects.hash(kind, position);
    }

    Kind kind() {
        return kind;
    }

    /** Returns the command for unrecognized or empty input, which redraws without changing anything. */
    static TaggingCommand noop() {
        return new TaggingCommand(Kind.NOOP);
    }

    /**
     * Returns the zero-based position of the token to edit.
     *
     * @return the position
     * @throws IllegalStateException if this is not an edit token command
     */
    int position() {
        if (kind != Kind.EDIT_TOKEN) {
            throw new IllegalStateException("only EDIT_TOKEN has a position, not " + kind);
        }
        return position;
    }

    /** Returns the command that skips the sequence without recording any tags. */
    static TaggingCommand skip() {
        return new TaggingCommand(Kind.SKIP);
    }

    /** Returns the command that toggles the all-features (key and verbose union) view. */
    static TaggingCommand toggleAllFeatures() {
        return new TaggingCommand(Kind.TOGGLE_ALL_FEATURES);
    }

    /** Returns the command that toggles the key-features view. */
    static TaggingCommand toggleKeyFeatures() {
        return new TaggingCommand(Kind.TOGGLE_KEY_FEATURES);
    }

    @Override
    public String toString() {
        return "TaggingCommand[kind=" + kind + ", position=" + position + "]";
    }

    /** Returns the command that undoes the most recent change to the sequence. */
    static TaggingCommand undo() {
        return new TaggingCommand(Kind.UNDO);
    }
}
