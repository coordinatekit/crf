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

import java.util.Map;

/**
 * One tag screen, paired with the tags it lists. The {@link TagScreenViewModel} carries the
 * pre-formatted display rows and {@code tagsByNumber} maps the number on each row back to its tag,
 * so a number the screen does not show cannot be looked up.
 *
 * @param viewModel the terminal-free description rendered to the screen
 * @param tagsByNumber the listed tags, keyed by the number on their row
 * @param <T> the tag type
 */
record TagScreen<T> (TagScreenViewModel viewModel, Map<Integer, T> tagsByNumber) {
    TagScreen {
        tagsByNumber = Map.copyOf(tagsByNumber);
    }
}
