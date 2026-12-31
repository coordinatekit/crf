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

import org.coordinatekit.crf.core.io.InvalidTrainingDataException;
import org.coordinatekit.crf.core.io.TrainingDataReader;
import org.coordinatekit.crf.core.io.TrainingEntry;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.stream.Stream;

/**
 * Reads UTF-8 text as training data, with one untagged entry for each line that is not blank.
 *
 * <p>
 * An entry holds its line without the line end and otherwise unchanged. A line that repeats gives
 * an entry each time. A byte order mark at the start of the text is not part of the first line. A
 * line ends at a line feed, a carriage return, or the two together, and the last line needs no line
 * end.
 *
 * <p>
 * Pass it to {@link AnnotationSessionConfiguration.Builder#input input} to tag raw text in an
 * {@link AnnotationSession}. Its entries have no tags, so {@link #readSequences(InputStream)
 * readSequences} always returns an empty stream, which gives a CRF trainer nothing to learn from.
 *
 * @param <T> the tag type of the entries
 */
@NullMarked
public final class UntaggedPlainTextReader<T extends Comparable<T>> implements TrainingDataReader<T> {
    private static final String BYTE_ORDER_MARK = "\uFEFF";

    /** Creates a reader of untagged plain text. */
    public UntaggedPlainTextReader() {}

    /**
     * {@inheritDoc}
     *
     * @throws InvalidTrainingDataException if the text is not valid UTF-8, from this call or from the
     *         returned stream
     * @throws UncheckedIOException if reading the input fails, from this call or from the returned
     *         stream
     */
    @Override
    public Stream<TrainingEntry<T>> readEntries(InputStream input) {
        // A new decoder reports malformed bytes, while a reader given the charset replaces them.
        BufferedReader reader = new BufferedReader(new InputStreamReader(input, StandardCharsets.UTF_8.newDecoder()));
        return Stream.iterate(withoutByteOrderMark(readLine(reader)), Objects::nonNull, previous -> readLine(reader))
                // The predicate above drops the null that ends the input, which the element type does not show.
                .map(Objects::requireNonNull)
                .filter(line -> !line.isBlank())
                .map(TrainingEntry::untagged);
    }

    private static @Nullable String readLine(BufferedReader reader) {
        try {
            return reader.readLine();
        } catch (CharacterCodingException exception) {
            throw new InvalidTrainingDataException("The text is not valid UTF-8.", exception);
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    private static @Nullable String withoutByteOrderMark(@Nullable String line) {
        return line != null && line.startsWith(BYTE_ORDER_MARK) ? line.substring(BYTE_ORDER_MARK.length()) : line;
    }
}
