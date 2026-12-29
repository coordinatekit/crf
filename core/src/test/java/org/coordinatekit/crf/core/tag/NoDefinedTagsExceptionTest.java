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
package org.coordinatekit.crf.core.tag;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashSet;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class NoDefinedTagsExceptionTest {
    @Test
    void message__listsEachSetSorted() {
        // ARRANGE //
        var modelTagNames = new LinkedHashSet<>(List.of("Floor", "Building"));
        var definedTagNames = new LinkedHashSet<>(List.of("VB", "NN"));

        // ACT //
        var actual = new NoDefinedTagsException(modelTagNames, definedTagNames);

        // ASSERT //
        assertEquals(
                "The model holds none of the defined tags. (model: Building, Floor; defined: NN, VB)",
                actual.getMessage()
        );
    }
}
