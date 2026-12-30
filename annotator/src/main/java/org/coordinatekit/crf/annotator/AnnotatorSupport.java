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

import static org.coordinatekit.crf.core.preprocessing.TrainingSegments.excluded;
import static org.coordinatekit.crf.core.preprocessing.TrainingSegments.token;

import org.coordinatekit.crf.core.PositionedToken;
import org.coordinatekit.crf.core.Sequence;
import org.coordinatekit.crf.core.TagProvider;
import org.coordinatekit.crf.core.feature.Feature;
import org.coordinatekit.crf.core.feature.FeatureExtractor;
import org.coordinatekit.crf.core.io.EmptyTagSetException;
import org.coordinatekit.crf.core.io.TrainingDataProvenanceReader;
import org.coordinatekit.crf.core.io.TrainingDataProvenanceWriter;
import org.coordinatekit.crf.core.io.TrainingDataReader;
import org.coordinatekit.crf.core.io.TrainingEntry;
import org.coordinatekit.crf.core.preprocessing.Segment;
import org.coordinatekit.crf.core.preprocessing.SegmentKind;
import org.coordinatekit.crf.core.preprocessing.Tokenization;
import org.coordinatekit.crf.core.preprocessing.TrainingSegment;
import org.coordinatekit.crf.core.preprocessing.TrainingSequence;
import org.coordinatekit.crf.core.tag.TaggedPositionedToken;
import org.coordinatekit.crf.core.tag.TaggedTokenization;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.ObjIntConsumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * The stateless helpers of this package, used by {@link AnnotationSession}, its files and runner,
 * and the exceptions that quote a token.
 *
 * <p>
 * Each method derives its result from its arguments and the files they name, with no dependence on
 * a session's configuration.
 */
@NullMarked
final class AnnotatorSupport {
    private static final Pattern LINE_BREAK = Pattern.compile("[\\n\\x0B\\f\\r\\x85\\u2028\\u2029]");

    private AnnotatorSupport() {}

    /**
     * Counts the entries in a training data file, tagged or not, parsing every one of them and passing
     * each one to an action.
     *
     * @param reader the reader of the file's format
     * @param path the file to count
     * @param action receives each entry with its zero-based position
     * @param <T> the tag type
     * @return the number of entries in the file
     * @throws IOException if the file cannot be opened or closed, or the reader fails to read it
     * @throws org.coordinatekit.crf.core.io.InvalidTrainingDataException if the file is malformed; a
     *         format may report this with a different
     *         {@link org.coordinatekit.crf.core.CrfInputException}
     * @throws java.io.UncheckedIOException if reading the file fails after it is opened
     */
    static <T extends Comparable<T>> int countEntries(
            TrainingDataReader<T> reader,
            Path path,
            ObjIntConsumer<TrainingEntry<T>> action
    ) throws IOException {
        try (Stream<TrainingEntry<T>> stream = reader.readEntries(path)) {
            // Not Stream.count(), which may skip the pipeline of a sized source and so parse nothing. Every
            // entry has to be parsed here, so malformed input fails before anything is written.
            int count = 0;
            for (Iterator<TrainingEntry<T>> entries = stream.iterator(); entries.hasNext(); count++) {
                action.accept(entries.next(), count);
            }
            return count;
        }
    }

    /**
     * Runs a display feature extractor over every position of a positioned-token sequence.
     *
     * @param extractor the extractor to run, or {@code null} when not configured
     * @param positionedTokens the positioned tokens to extract features from
     * @return one feature set per token, or {@code null} when {@code extractor} is {@code null}
     */
    static @Nullable List<Set<Feature>> extractDisplayFeatures(
            @Nullable FeatureExtractor extractor,
            Sequence<? extends PositionedToken> positionedTokens
    ) {
        if (extractor == null) {
            return null;
        }
        List<Set<Feature>> features = new ArrayList<>(positionedTokens.size());
        for (int position = 0; position < positionedTokens.size(); position++) {
            features.add(extractor.extractAt(positionedTokens, position));
        }
        return features;
    }

    /**
     * Returns an exception's message on one line.
     *
     * @param exception the exception to describe
     * @return the message with its line breaks replaced by spaces, or the exception's
     *         {@code toString()} when it has no message
     */
    static String oneLineMessage(Throwable exception) {
        String message = exception.getMessage();
        return message == null ? exception.toString() : message.replaceAll("\\R+", " ");
    }

    /**
     * Returns a training data format as a provenance writer.
     *
     * @param format the object that writes the output file
     * @param <T> the tag type
     * @return the format itself, or {@code null} if it cannot write provenance
     */
    static <T extends Comparable<T>> @Nullable TrainingDataProvenanceWriter<T> provenanceWriterOf(Object format) {
        if (format instanceof TrainingDataProvenanceWriter<?> writer) {
            // The format's tag type is not reified, so the writer is assumed to share it.
            @SuppressWarnings("unchecked")
            TrainingDataProvenanceWriter<T> typedWriter = (TrainingDataProvenanceWriter<T>) writer;
            return typedWriter;
        }
        return null;
    }

    /**
     * Returns a token or a text in backticks, for a message.
     *
     * @param text the text to quote
     * @return the text in backticks, with each line break written as a {@code \}{@code uXXXX} escape
     */
    static String quote(String text) {
        // Line breaks are escaped, not removed, so that two different tokens never look the same.
        String escaped = LINE_BREAK.matcher(text)
                .replaceAll(
                        match -> Matcher
                                .quoteReplacement(String.format(Locale.ROOT, "\\u%04X", (int) match.group().charAt(0)))
                );
        return "`" + escaped + "`";
    }

    /**
     * Returns the token at a position in backticks, as {@link #quote(String)} does, for a message that
     * compares two tokenizations.
     *
     * @param tokens the tokens of one tokenization
     * @param index the zero-based position of the token
     * @return the quoted token, or {@code none} when the tokenization ends before {@code index}
     */
    static String quoteToken(List<String> tokens, int index) {
        return index < tokens.size() ? quote(tokens.get(index)) : "none";
    }

    /**
     * Checks that a reader which reads provenance is paired with a format which writes it.
     *
     * @param reader the reader that reads the input file
     * @param writer the object that writes the output file
     * @param readerName what the message calls the reader
     * @param writerName what the message calls the writer
     * @throws IllegalStateException if the reader is a {@link TrainingDataProvenanceReader} and the
     *         writer is not a {@link TrainingDataProvenanceWriter}
     */
    static void requireProvenanceWriter(
            TrainingDataReader<?> reader,
            Object writer,
            String readerName,
            String writerName
    ) {
        if (reader instanceof TrainingDataProvenanceReader && !(writer instanceof TrainingDataProvenanceWriter<?>)) {
            throw new IllegalStateException(
                    readerName + " can read provenance, but " + writerName + " cannot write it; pass a method"
                            + " reference such as `format::readEntries` as the reader to drop provenance"
            );
        }
    }

    /**
     * Checks that a tag provider defines at least one tag.
     *
     * @param tagProvider the tag provider to check
     * @param <T> the tag type
     * @throws EmptyTagSetException if {@link TagProvider#tags()} is empty
     */
    static <T extends Comparable<T>> void requireTags(TagProvider<T> tagProvider) {
        if (tagProvider.tags().isEmpty()) {
            throw new EmptyTagSetException(
                    String.format(
                            "The tag provider must contain at least one tag. This can be accomplished by ensuring"
                                    + " `tags()` returns a value on `%s`.",
                            tagProvider.getClass().getName()
                    )
            );
        }
    }

    /**
     * Resolves the per-token verbose display features for a sequence, by source priority: the supplied
     * {@code verboseFeatureExtractor} when set, then the tagger's embedded
     * {@link TaggedPositionedToken#features() features} when the sequence was tagged, then none.
     *
     * @param verboseFeatureExtractor the verbose display feature extractor, or {@code null} when not
     *        configured
     * @param tagged the tagger's output for the sequence, or {@code null} on the no-tagger path
     * @param positionedTokens the positioned tokens of the sequence
     * @param <T> the tag type
     * @return one verbose feature set per token, or {@code null} when no verbose source applies
     */
    static <T extends Comparable<T>> @Nullable List<Set<Feature>> resolveVerboseFeatures(
            @Nullable FeatureExtractor verboseFeatureExtractor,
            @Nullable TaggedTokenization<T> tagged,
            Sequence<? extends PositionedToken> positionedTokens
    ) {
        if (verboseFeatureExtractor != null) {
            return extractDisplayFeatures(verboseFeatureExtractor, positionedTokens);
        }
        if (tagged != null) {
            return tagged.taggedSequence().stream().map(TaggedPositionedToken::features).toList();
        }
        return null;
    }

    /**
     * Returns the token at each position of a sequence, in order.
     *
     * @param sequence the sequence whose tokens to list
     * @return the tokens, one per position
     */
    static List<String> tokensOf(Sequence<? extends PositionedToken> sequence) {
        return sequence.stream().map(PositionedToken::token).toList();
    }

    /**
     * Assembles the ordered training segments for an accepted sequence by mapping each tokenizer
     * segment in document order: excluded runs pass through untagged, and each token segment is paired
     * with the user-chosen tag at the matching token index. The mapping is surface-preserving, so a
     * {@link org.coordinatekit.crf.core.preprocessing.TrainingSequence#surface() surface} built from
     * the result reproduces the tokenizer's input exactly.
     *
     * @param tokenized the authoritative tokenization, carrying tokens and excluded runs as segments
     * @param tags the per-token tags chosen by the user, one per token in order
     * @param <T> the tag type
     * @return the segments in document order
     * @throws IllegalArgumentException if {@code tags} does not have one tag per token segment
     */
    static <T> List<TrainingSegment<T>> toSegments(Tokenization tokenized, List<T> tags) {
        long tokenSegmentCount = tokenized.segments()
                .stream()
                .filter(segment -> segment.kind() == SegmentKind.TOKEN)
                .count();
        if (tags.size() != tokenSegmentCount) {
            throw new IllegalArgumentException(
                    String.format(
                            "Expected one tag per token segment: got %d tags for %d token segments.",
                            tags.size(),
                            tokenSegmentCount
                    )
            );
        }
        List<TrainingSegment<T>> segments = new ArrayList<>();
        int tokenIndex = 0;
        for (Segment segment : tokenized.segments()) {
            if (segment.kind() == SegmentKind.TOKEN) {
                segments.add(token(tags.get(tokenIndex++), segment.text()));
            } else {
                segments.add(excluded(segment.text()));
            }
        }
        return segments;
    }
}
