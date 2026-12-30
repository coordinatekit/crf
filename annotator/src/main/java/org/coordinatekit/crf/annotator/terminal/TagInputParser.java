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

import java.util.Set;

import static org.coordinatekit.crf.annotator.terminal.TagCommand.findTags;
import static org.coordinatekit.crf.annotator.terminal.TagCommand.noop;
import static org.coordinatekit.crf.annotator.terminal.TagCommand.selectTag;
import static org.coordinatekit.crf.annotator.terminal.TagCommand.showAll;

/**
 * Maps a line of tag screen input to a {@link TagCommand}. The mapping is total and pure: it has no
 * terminal, performs no I/O, and never throws. The input is trimmed first. Blank input shows every
 * tag, input that is all digits selects the tag listed under that number or does nothing when no
 * tag is, and any other input searches the tag names.
 */
final class TagInputParser {
    /**
     * Parses {@code input} against the numbers on the screen.
     *
     * @param input the raw line of input
     * @param listedNumbers the numbers of the listed tags, bounding a valid selection
     * @return the parsed command
     */
    TagCommand parse(String input, Set<Integer> listedNumbers) {
        String trimmed = input.trim();
        if (trimmed.isEmpty()) {
            return showAll();
        }
        if (!trimmed.chars().allMatch(Character::isDigit)) {
            return findTags(trimmed);
        }
        try {
            int number = Integer.parseInt(trimmed);
            return listedNumbers.contains(number) ? selectTag(number) : noop();
        } catch (NumberFormatException exception) {
            // Digits too large for an int name no listed tag.
            return noop();
        }
    }
}
