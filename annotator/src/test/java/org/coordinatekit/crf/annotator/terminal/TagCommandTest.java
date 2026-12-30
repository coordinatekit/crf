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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.stream.Stream;

import static org.coordinatekit.crf.annotator.terminal.TagCommand.findTags;
import static org.coordinatekit.crf.annotator.terminal.TagCommand.noop;
import static org.coordinatekit.crf.annotator.terminal.TagCommand.selectTag;
import static org.coordinatekit.crf.annotator.terminal.TagCommand.showAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class TagCommandTest {
    record EqualsParameters(String name, TagCommand first, TagCommand second, boolean expectedEqual) {}

    static Stream<EqualsParameters> equals() {
        TagCommand sameInstance = selectTag(1);
        return Stream.of(
                new EqualsParameters("same_instance", sameInstance, sameInstance, true),
                new EqualsParameters("find_tags", findTags("str"), findTags("str"), true),
                new EqualsParameters("noop", noop(), noop(), true),
                new EqualsParameters("select_tag", selectTag(1), selectTag(1), true),
                new EqualsParameters("show_all", showAll(), showAll(), true),
                new EqualsParameters("find_tags_text", findTags("str"), findTags("cit"), false),
                new EqualsParameters("select_tag_number", selectTag(1), selectTag(2), false),
                new EqualsParameters("different_kinds", noop(), showAll(), false)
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
        // The command goes first so that its own equals method is the one called.
        assertNotEquals(noop(), parameters.other());
    }

    record ExceptionParameters(
            String name,
            Executable action,
            Class<? extends Exception> expectedClass,
            String expectedMessage
    ) {}

    static Stream<ExceptionParameters> exception() {
        return Stream.of(
                new ExceptionParameters(
                        "number_of_noop",
                        () -> noop().number(),
                        IllegalStateException.class,
                        "only SELECT_TAG has a number, not NOOP"
                ),
                new ExceptionParameters(
                        "select_tag_zero",
                        () -> selectTag(0),
                        IllegalArgumentException.class,
                        "number must be positive, got: 0"
                ),
                new ExceptionParameters(
                        "text_of_show_all",
                        () -> showAll().text(),
                        IllegalStateException.class,
                        "only FIND_TAGS has text, not SHOW_ALL"
                )
        );
    }

    @MethodSource
    @ParameterizedTest
    void exception(ExceptionParameters parameters) {
        // ACT //
        Exception exception = assertThrows(parameters.expectedClass(), parameters.action());

        // ASSERT //
        assertEquals(parameters.expectedMessage(), exception.getMessage());
    }

    @Test
    void number() {
        // ACT + ASSERT //
        assertEquals(9, selectTag(9).number());
    }

    @Test
    void text() {
        // ACT + ASSERT //
        assertEquals("str", findTags("str").text());
    }
}
