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
 * A parsed tag screen command: the result of mapping one line of user input to an intention while a
 * single token's tag is being chosen. There is no cancel command, because Ctrl-C ends the input
 * line before it can be parsed.
 *
 * <p>
 * Commands are values, so two commands of the same kind with the same number and text are equal.
 */
final class TagCommand {
    enum Kind {
        FIND_TAGS, NOOP, SELECT_TAG, SHOW_ALL
    }

    private final Kind kind;
    private final int number;
    private final String text;

    private TagCommand(Kind kind) {
        this(kind, 0, "");
    }

    private TagCommand(Kind kind, int number, String text) {
        this.kind = kind;
        this.number = number;
        this.text = text;
    }

    @Override
    public boolean equals(@Nullable Object other) {
        if (this == other) {
            return true;
        }
        return other instanceof TagCommand command && kind == command.kind && number == command.number
                && text.equals(command.text);
    }

    /**
     * Returns the command that searches the tag names.
     *
     * @param text the text to search for
     * @return the find tags command
     */
    static TagCommand findTags(String text) {
        return new TagCommand(Kind.FIND_TAGS, 0, text);
    }

    @Override
    public int hashCode() {
        return Objects.hash(kind, number, text);
    }

    Kind kind() {
        return kind;
    }

    /** Returns the command for a number that is not listed, which redraws without changing anything. */
    static TagCommand noop() {
        return new TagCommand(Kind.NOOP);
    }

    /**
     * Returns the number of the tag to select, as displayed.
     *
     * @return the number, starting at 1
     * @throws IllegalStateException if this is not a select tag command
     */
    int number() {
        if (kind != Kind.SELECT_TAG) {
            throw new IllegalStateException("only SELECT_TAG has a number, not " + kind);
        }
        return number;
    }

    /**
     * Returns the command that selects the tag listed under a number.
     *
     * @param number the number of the tag as displayed, starting at 1
     * @return the select tag command
     * @throws IllegalArgumentException if {@code number} is not positive
     */
    static TagCommand selectTag(int number) {
        if (number <= 0) {
            throw new IllegalArgumentException("number must be positive, got: " + number);
        }
        return new TagCommand(Kind.SELECT_TAG, number, "");
    }

    /** Returns the command that lists every tag again. */
    static TagCommand showAll() {
        return new TagCommand(Kind.SHOW_ALL);
    }

    /**
     * Returns the text to search the tag names for.
     *
     * @return the text
     * @throws IllegalStateException if this is not a find tags command
     */
    String text() {
        if (kind != Kind.FIND_TAGS) {
            throw new IllegalStateException("only FIND_TAGS has text, not " + kind);
        }
        return text;
    }

    @Override
    public String toString() {
        return "TagCommand[kind=" + kind + ", number=" + number + ", text=" + text + "]";
    }
}
