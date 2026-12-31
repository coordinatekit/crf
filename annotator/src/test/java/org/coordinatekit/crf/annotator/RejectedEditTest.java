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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;

class RejectedEditTest {
    @Test
    void accessors__returnTheValues() {
        // ACT //
        RejectedEdit rejectedEdit = new RejectedEdit("the text", "the reason");

        // ASSERT //
        assertEquals("the text", rejectedEdit.text());
        assertEquals("the reason", rejectedEdit.reason());
    }

    record EqualsParameters(String name, RejectedEdit first, @Nullable Object second, boolean expectedEqual) {}

    static Stream<EqualsParameters> equals() {
        RejectedEdit sameInstance = new RejectedEdit("text", "reason");
        return Stream.of(
                new EqualsParameters("same_instance", sameInstance, sameInstance, true),
                new EqualsParameters("equal", sameInstance, new RejectedEdit("text", "reason"), true),
                new EqualsParameters("different_text", sameInstance, new RejectedEdit("other", "reason"), false),
                new EqualsParameters("different_reason", sameInstance, new RejectedEdit("text", "other"), false),
                new EqualsParameters("null", sameInstance, null, false),
                new EqualsParameters("other_type", sameInstance, "text", false)
        );
    }

    @MethodSource
    @ParameterizedTest
    void equals(EqualsParameters parameters) {
        // ARRANGE //
        Object second = parameters.second();

        // ACT //
        boolean actual = parameters.first().equals(second);

        // ASSERT //
        assertEquals(parameters.expectedEqual(), actual);
        if (second != null) {
            assertEquals(parameters.expectedEqual(), parameters.first().hashCode() == second.hashCode());
            assertEquals(parameters.expectedEqual(), parameters.first().toString().equals(second.toString()));
        }
    }
}
