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
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.stream.Stream;

import static org.coordinatekit.crf.annotator.TaggingAction.accept;
import static org.coordinatekit.crf.annotator.TaggingAction.changeTag;
import static org.coordinatekit.crf.annotator.TaggingAction.editText;
import static org.coordinatekit.crf.annotator.TaggingAction.exit;
import static org.coordinatekit.crf.annotator.TaggingAction.skip;
import static org.coordinatekit.crf.annotator.TaggingAction.undo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class TaggingActionTest {
    record ExceptionParameters(
            String name,
            Executable action,
            Class<? extends Exception> expectedClass,
            String expectedMessage
    ) {}

    @SuppressWarnings({"DataFlowIssue", "NullAway"})
    static Stream<ExceptionParameters> changeTag__exception() {
        return Stream.of(
                new ExceptionParameters(
                        "negative_position",
                        () -> changeTag(-1, "NN"),
                        IllegalArgumentException.class,
                        "position must not be negative, got: -1"
                ),
                new ExceptionParameters(
                        "null_tag",
                        () -> TaggingAction.<String>changeTag(0, null),
                        NullPointerException.class,
                        "tag must not be null"
                )
        );
    }

    @MethodSource
    @ParameterizedTest
    void changeTag__exception(ExceptionParameters parameters) {
        // ACT //
        Exception exception = assertThrows(parameters.expectedClass(), parameters.action());

        // ASSERT //
        assertEquals(parameters.expectedMessage(), exception.getMessage());
    }

    record EqualsParameters(
            String name,
            TaggingAction<String> first,
            TaggingAction<String> second,
            boolean expectedEqual
    ) {}

    static Stream<EqualsParameters> equals() {
        TaggingAction<String> sameInstance = changeTag(0, "NN");
        return Stream.of(
                new EqualsParameters("same_instance", sameInstance, sameInstance, true),
                new EqualsParameters("accept", accept(), accept(), true),
                new EqualsParameters("change_tag", changeTag(0, "NN"), changeTag(0, "NN"), true),
                new EqualsParameters("edit_text", editText("a b"), editText("a b"), true),
                new EqualsParameters("exit", exit(), exit(), true),
                new EqualsParameters("skip", skip(), skip(), true),
                new EqualsParameters("undo", undo(), undo(), true),
                new EqualsParameters("change_tag_position", changeTag(0, "NN"), changeTag(1, "NN"), false),
                new EqualsParameters("change_tag_tag", changeTag(0, "NN"), changeTag(0, "VB"), false),
                new EqualsParameters("edit_text_text", editText("a b"), editText("a  b"), false),
                new EqualsParameters("different_kinds", accept(), skip(), false)
        );
    }

    @MethodSource
    @ParameterizedTest
    void equals(EqualsParameters parameters) {
        // ACT //
        boolean actual = parameters.first().equals(parameters.second());

        // ASSERT //
        assertEquals(parameters.expectedEqual(), actual);
        assertEquals(parameters.expectedEqual(), parameters.first().hashCode() == parameters.second().hashCode());
        assertEquals(parameters.expectedEqual(), parameters.first().toString().equals(parameters.second().toString()));
    }

    record EqualsNullOrOtherTypeParameters(String name, @Nullable Object other) {}

    static Stream<EqualsNullOrOtherTypeParameters> equals__nullOrOtherType() {
        return Stream.of(
                new EqualsNullOrOtherTypeParameters("null", null),
                new EqualsNullOrOtherTypeParameters("other_type", "a")
        );
    }

    @MethodSource
    @ParameterizedTest
    void equals__nullOrOtherType(EqualsNullOrOtherTypeParameters parameters) {
        // ACT + ASSERT //
        // The action goes first so that its own equals method is the one called.
        assertNotEquals(accept(), parameters.other());
    }

    static Stream<ExceptionParameters> position__exception() {
        return Stream.of(
                new ExceptionParameters(
                        "accept",
                        () -> accept().position(),
                        IllegalStateException.class,
                        "only CHANGE_TAG has a position, not ACCEPT"
                ),
                new ExceptionParameters(
                        "undo",
                        () -> undo().position(),
                        IllegalStateException.class,
                        "only CHANGE_TAG has a position, not UNDO"
                )
        );
    }

    @MethodSource
    @ParameterizedTest
    void position__exception(ExceptionParameters parameters) {
        // ACT //
        Exception exception = assertThrows(parameters.expectedClass(), parameters.action());

        // ASSERT //
        assertEquals(parameters.expectedMessage(), exception.getMessage());
    }

    static Stream<ExceptionParameters> tag__exception() {
        return Stream.of(
                new ExceptionParameters(
                        "exit",
                        () -> exit().tag(),
                        IllegalStateException.class,
                        "only CHANGE_TAG has a tag, not EXIT"
                ),
                new ExceptionParameters(
                        "skip",
                        () -> skip().tag(),
                        IllegalStateException.class,
                        "only CHANGE_TAG has a tag, not SKIP"
                )
        );
    }

    @MethodSource
    @ParameterizedTest
    void tag__exception(ExceptionParameters parameters) {
        // ACT //
        Exception exception = assertThrows(parameters.expectedClass(), parameters.action());

        // ASSERT //
        assertEquals(parameters.expectedMessage(), exception.getMessage());
    }

    record TextParameters(String name, String text) {}

    static Stream<TextParameters> text() {
        return Stream.of(new TextParameters("kept_as_given", "  a !! b\\ "), new TextParameters("empty", ""));
    }

    @MethodSource
    @ParameterizedTest
    void text(TextParameters parameters) {
        // ACT //
        String actual = TaggingAction.<String>editText(parameters.text()).text();

        // ASSERT //
        assertEquals(parameters.text(), actual);
    }

    static Stream<ExceptionParameters> text__exception() {
        return Stream.of(
                new ExceptionParameters(
                        "change_tag",
                        () -> changeTag(0, "NN").text(),
                        IllegalStateException.class,
                        "only EDIT_TEXT has a text, not CHANGE_TAG"
                )
        );
    }

    @MethodSource
    @ParameterizedTest
    void text__exception(ExceptionParameters parameters) {
        // ACT //
        Exception exception = assertThrows(parameters.expectedClass(), parameters.action());

        // ASSERT //
        assertEquals(parameters.expectedMessage(), exception.getMessage());
    }
}
