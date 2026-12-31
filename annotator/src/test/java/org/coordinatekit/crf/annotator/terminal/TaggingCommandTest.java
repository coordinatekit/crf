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
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.stream.Stream;

import static org.coordinatekit.crf.annotator.terminal.TaggingCommand.accept;
import static org.coordinatekit.crf.annotator.terminal.TaggingCommand.editText;
import static org.coordinatekit.crf.annotator.terminal.TaggingCommand.editToken;
import static org.coordinatekit.crf.annotator.terminal.TaggingCommand.exit;
import static org.coordinatekit.crf.annotator.terminal.TaggingCommand.noop;
import static org.coordinatekit.crf.annotator.terminal.TaggingCommand.skip;
import static org.coordinatekit.crf.annotator.terminal.TaggingCommand.toggleAllFeatures;
import static org.coordinatekit.crf.annotator.terminal.TaggingCommand.toggleKeyFeatures;
import static org.coordinatekit.crf.annotator.terminal.TaggingCommand.undo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class TaggingCommandTest {
    record EqualsParameters(String name, TaggingCommand first, TaggingCommand second, boolean expectedEqual) {}

    static Stream<EqualsParameters> equals() {
        TaggingCommand sameInstance = editToken(0);
        return Stream.of(
                new EqualsParameters("same_instance", sameInstance, sameInstance, true),
                new EqualsParameters("accept", accept(), accept(), true),
                new EqualsParameters("edit_text", editText(), editText(), true),
                new EqualsParameters("edit_token", editToken(0), editToken(0), true),
                new EqualsParameters("exit", exit(), exit(), true),
                new EqualsParameters("noop", noop(), noop(), true),
                new EqualsParameters("skip", skip(), skip(), true),
                new EqualsParameters("toggle_all_features", toggleAllFeatures(), toggleAllFeatures(), true),
                new EqualsParameters("toggle_key_features", toggleKeyFeatures(), toggleKeyFeatures(), true),
                new EqualsParameters("undo", undo(), undo(), true),
                new EqualsParameters("edit_token_position", editToken(0), editToken(1), false),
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
        // The command goes first so that its own equals method is the one called.
        assertNotEquals(accept(), parameters.other());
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
                        "edit_token_negative_position",
                        () -> editToken(-1),
                        IllegalArgumentException.class,
                        "position must not be negative, got: -1"
                ),
                new ExceptionParameters(
                        "position_of_accept",
                        () -> accept().position(),
                        IllegalStateException.class,
                        "only EDIT_TOKEN has a position, not ACCEPT"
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
}
