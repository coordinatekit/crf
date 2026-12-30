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

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.Set;
import java.util.stream.Stream;

import static org.coordinatekit.crf.annotator.terminal.TagCommand.findTags;
import static org.coordinatekit.crf.annotator.terminal.TagCommand.noop;
import static org.coordinatekit.crf.annotator.terminal.TagCommand.selectTag;
import static org.coordinatekit.crf.annotator.terminal.TagCommand.showAll;
import static org.junit.jupiter.api.Assertions.assertEquals;

class TagInputParserTest {
    record ParseParameters(String name, String input, TagCommand expected) {}

    static Stream<ParseParameters> parse() {
        return Stream.of(
                new ParseParameters("listed_number", "1", selectTag(1)),
                new ParseParameters("listed_number_after_a_gap", "9", selectTag(9)),
                new ParseParameters("listed_number_trimmed", " 9 ", selectTag(9)),
                new ParseParameters("hidden_number", "2", noop()),
                new ParseParameters("zero", "0", noop()),
                new ParseParameters("out_of_range_number", "10", noop()),
                new ParseParameters("number_larger_than_an_int", "99999999999", noop()),
                new ParseParameters("empty", "", showAll()),
                new ParseParameters("blank", "   ", showAll()),
                new ParseParameters("text", "str", findTags("str")),
                new ParseParameters("text_trimmed", "  str  ", findTags("str")),
                new ParseParameters("letter_c", "C", findTags("C")),
                new ParseParameters("digits_followed_by_letters", "1a", findTags("1a")),
                new ParseParameters("signed_number", "-1", findTags("-1"))
        );
    }

    @MethodSource
    @ParameterizedTest
    void parse(ParseParameters parameters) {
        // ARRANGE //
        TagInputParser parser = new TagInputParser();

        // ACT //
        TagCommand command = parser.parse(parameters.input(), Set.of(1, 9));

        // ASSERT //
        assertEquals(parameters.expected(), command);
    }
}
