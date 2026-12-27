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

import org.coordinatekit.crf.core.CrfInputException;
import org.coordinatekit.crf.core.PositionedToken;
import org.coordinatekit.crf.core.Sequence;
import org.coordinatekit.crf.core.TagProvider;
import org.coordinatekit.crf.core.io.EmptyTagSetException;
import org.coordinatekit.crf.core.io.InvalidTrainingDataException;
import org.coordinatekit.crf.core.io.TrainingDataAppender;
import org.coordinatekit.crf.core.io.TrainingDataSequencer;
import org.coordinatekit.crf.core.io.TrainingSequenceWriter;
import org.coordinatekit.crf.core.feature.Feature;
import org.coordinatekit.crf.core.feature.FeatureExtractor;
import org.coordinatekit.crf.core.preprocessing.Tokenization;
import org.coordinatekit.crf.core.preprocessing.TrainingPositionedToken;
import org.coordinatekit.crf.core.preprocessing.TrainingSequence;
import org.coordinatekit.crf.core.preprocessing.Tokenizer;
import org.coordinatekit.crf.core.tag.CrfTagger;
import org.coordinatekit.crf.core.tag.TaggedPositionedToken;
import org.coordinatekit.crf.core.tag.TaggedTokenization;
import org.jline.terminal.Terminal;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Stream;

import static org.coordinatekit.crf.annotator.AnnotatorModels.annotatorSequence;
import static org.coordinatekit.crf.annotator.AnnotatorSupport.extractDisplayFeatures;
import static org.coordinatekit.crf.annotator.AnnotatorSupport.resolveVerboseFeatures;
import static org.coordinatekit.crf.annotator.AnnotatorSupport.toSegments;

/**
 * Orchestrates an interactive annotation session over an input file of one-sequence-per-line text.
 *
 * <p>
 * Each non-blank input line is tokenized and presented through the configured
 * {@link TaggingInterface}. When the user accepts a sequence, the resulting tokens, tags, and the
 * excluded character runs the tokenizer dropped around them are appended to the output training
 * data file and flushed immediately, so a crash leaves every confirmed sequence in the file. The
 * captured excluded runs make the written sequence losslessly reconstructable:
 * {@link TrainingSequence#surface()} reproduces the original line exactly. Re-running against the
 * same output file skips any input line whose tokenization matches one already present in the
 * output, compared by a 64-bit content fingerprint of the token list (content-match resume).
 *
 * <p>
 * The caller supplies the training data format, as a {@link TrainingDataSequencer} that reads the
 * output file and a {@link TrainingDataAppender} that writes to it. A format reports an unusable
 * file with an exception that implements {@link CrfInputException}, which {@link AnnotatorRunner}
 * prints as one line.
 *
 * <p>
 * When a {@link CrfTagger} is configured it is the authoritative source of tokens and excluded
 * runs. Each line is tagged once, the tagger's tokenization is used as written, and its suggested
 * tags are always shown. When no tagger is configured the {@link Tokenizer} splits each line
 * instead and the user tags every token starting from {@link TagProvider#startingTag()}. At least
 * one of the two must be present.
 *
 * <p>
 * The "Sequence N of M" counters reported through {@link AnnotatorSequence} use a stable
 * denominator: {@code M} is the total number of non-blank input lines, including lines already
 * present in the output (so "of M" does not drift between sessions). {@code N} is the position of
 * the shown sequence within that input — the number of lines auto-skipped so far plus the number
 * presented so far — so resuming after 50 skipped lines shows the next sequence as "51 of M".
 *
 * <p>
 * Instances are constructed via the nested {@link Builder}.
 *
 * @param <T> the tag type
 * @see Builder
 */
@NullMarked
public final class Annotator<T extends Comparable<T>> {
    private static final class AnnotationState<T extends Comparable<T>> {
        int presentationNumber;
        final Set<Long> seenHashes;
        int skipped;
        boolean startupMessageEmitted;
        final int totalSequences;
        int untokenizable;
        final TrainingSequenceWriter<T> writer;

        AnnotationState(TrainingSequenceWriter<T> writer, Set<Long> seenHashes, int totalSequences) {
            this.seenHashes = seenHashes;
            this.totalSequences = totalSequences;
            this.writer = writer;
        }
    }

    /**
     * Builder for {@link Annotator}.
     *
     * <p>
     * {@link #tagProvider(TagProvider)}, {@link #taggingInterface(TaggingInterface)},
     * {@link #terminal(Terminal)}, {@link #trainingDataAppender(TrainingDataAppender)}, and
     * {@link #trainingDataSequencer(TrainingDataSequencer)} are required.
     * {@link #trainingData(TrainingDataSequencer) trainingData} sets the last two from one object. At
     * least one of {@link #tokenizer(Tokenizer) tokenizer} or {@link #tagger(CrfTagger) tagger} must be
     * set: a tagger supplies both the tokenization and tag suggestions, while a tokenizer alone drives
     * the manual-only path, as the class-level Javadoc describes.
     *
     * @param <T> the tag type
     */
    public static final class Builder<T extends Comparable<T>> {
        private @Nullable FeatureExtractor featureExtractor;
        private @Nullable CrfTagger<T> tagger;
        private @Nullable TaggingInterface<T> taggingInterface;
        private @Nullable TagProvider<T> tagProvider;
        private @Nullable Terminal terminal;
        private @Nullable Tokenizer tokenizer;
        private @Nullable TrainingDataAppender<T> trainingDataAppender;
        private @Nullable TrainingDataSequencer<T> trainingDataSequencer;
        private @Nullable FeatureExtractor verboseFeatureExtractor;

        private Builder() {}

        /**
         * Builds the annotator.
         *
         * @return a new {@link Annotator}
         * @throws EmptyTagSetException if the supplied {@link TagProvider#tags()} set is empty
         * @throws IllegalStateException if {@link #tagProvider(TagProvider) tagProvider},
         *         {@link #taggingInterface(TaggingInterface) taggingInterface}, {@link #terminal(Terminal)
         *         terminal}, {@link #trainingDataSequencer(TrainingDataSequencer) trainingDataSequencer},
         *         or {@link #trainingDataAppender(TrainingDataAppender) trainingDataAppender} have not been
         *         set; or if neither a {@link #tokenizer(Tokenizer) tokenizer} nor a
         *         {@link #tagger(CrfTagger) tagger} has been set
         */
        public Annotator<T> build() {
            if (tagProvider == null) {
                throw new IllegalStateException("tagProvider must be set");
            } else if (taggingInterface == null) {
                throw new IllegalStateException("taggingInterface must be set");
            } else if (terminal == null) {
                throw new IllegalStateException("terminal must be set");
            } else if (tagProvider.tags().isEmpty()) {
                throw new EmptyTagSetException(
                        String.format(
                                "The tag provider must contain at least one tag. This can be accomplished by ensuring"
                                        + " `tags()` returns a value on `%s`.",
                                tagProvider.getClass().getName()
                        )
                );
            } else if (tokenizer == null && tagger == null) {
                throw new IllegalStateException("at least one of tokenizer or tagger must be set");
            } else if (trainingDataSequencer == null) {
                throw new IllegalStateException("trainingDataSequencer must be set");
            } else if (trainingDataAppender == null) {
                throw new IllegalStateException("trainingDataAppender must be set");
            }

            return new Annotator<>(this);
        }

        /**
         * Sets the feature extractor used to compute the key display features shown by the feature view of
         * the tagging interface. May be {@code null}; when {@code null}, the key-feature view is not
         * offered (the all-features view may still be, when a verbose source applies). The extracted
         * features are presentational only — they have no effect on tagging or training output.
         *
         * @param featureExtractor the display feature extractor, or {@code null} to disable the feature
         *        display
         * @return this builder
         */
        public Builder<T> featureExtractor(@Nullable FeatureExtractor featureExtractor) {
            this.featureExtractor = featureExtractor;
            return this;
        }

        /**
         * Sets the CRF tagger used to suggest tags for each input line. May be {@code null}. When present
         * the tagger is the authoritative source of tokens and excluded runs — its tokenization is used
         * directly and its suggestions are always shown — and the {@link #tokenizer(Tokenizer)} becomes
         * optional. When absent the tokenizer supplies the tokenization instead.
         *
         * @param tagger the tagger, or {@code null} to run without tag suggestions
         * @return this builder
         */
        public Builder<T> tagger(@Nullable CrfTagger<T> tagger) {
            this.tagger = tagger;
            return this;
        }

        /**
         * Sets the tagging interface used to present each sequence to the user.
         *
         * @param taggingInterface the tagging interface
         * @return this builder
         */
        public Builder<T> taggingInterface(TaggingInterface<T> taggingInterface) {
            this.taggingInterface = Objects.requireNonNull(taggingInterface, "taggingInterface must not be null");
            return this;
        }

        /**
         * Sets the tag provider, whose {@link TagProvider#tags()} set defines the tag space.
         *
         * @param tagProvider the tag provider
         * @return this builder
         */
        public Builder<T> tagProvider(TagProvider<T> tagProvider) {
            this.tagProvider = Objects.requireNonNull(tagProvider, "tagProvider must not be null");
            return this;
        }

        /**
         * Sets the JLine terminal used to emit the one-line resume message at session start. Ownership is
         * not transferred; the caller is responsible for closing it.
         *
         * @param terminal the terminal
         * @return this builder
         */
        public Builder<T> terminal(Terminal terminal) {
            this.terminal = Objects.requireNonNull(terminal, "terminal must not be null");
            return this;
        }

        /**
         * Sets the tokenizer used to split every input line into tokens and excluded runs. Required only
         * when no {@link #tagger(CrfTagger) tagger} is configured; when a tagger is present it supplies the
         * tokenization and this tokenizer is unused.
         *
         * @param tokenizer the tokenizer
         * @return this builder
         */
        public Builder<T> tokenizer(Tokenizer tokenizer) {
            this.tokenizer = Objects.requireNonNull(tokenizer, "tokenizer must not be null");
            return this;
        }

        /**
         * Sets the training data format from one object that both reads and appends, such as
         * {@link org.coordinatekit.crf.core.io.XmlTrainingData}. This is the same as passing the object to
         * {@link #trainingDataSequencer(TrainingDataSequencer) trainingDataSequencer} and
         * {@link #trainingDataAppender(TrainingDataAppender) trainingDataAppender}.
         *
         * <p>
         * A format that uses a tag provider must be given the same one as this builder. Nothing checks that
         * they match.
         *
         * @param <F> the format type
         * @param trainingData the format of the output file
         * @return this builder
         */
        public <F extends TrainingDataSequencer<T> & TrainingDataAppender<T>> Builder<T> trainingData(F trainingData) {
            Objects.requireNonNull(trainingData, "trainingData must not be null");
            this.trainingDataAppender = trainingData;
            this.trainingDataSequencer = trainingData;
            return this;
        }

        /**
         * Sets the appender that writes accepted sequences to the output file.
         *
         * @param trainingDataAppender the appender
         * @return this builder
         */
        public Builder<T> trainingDataAppender(TrainingDataAppender<T> trainingDataAppender) {
            this.trainingDataAppender = Objects
                    .requireNonNull(trainingDataAppender, "trainingDataAppender must not be null");
            return this;
        }

        /**
         * Sets the sequencer that reads the existing output file, whose sequences are skipped on resume. It
         * must read the format that the {@link #trainingDataAppender(TrainingDataAppender) appender}
         * writes.
         *
         * @param trainingDataSequencer the sequencer
         * @return this builder
         */
        public Builder<T> trainingDataSequencer(TrainingDataSequencer<T> trainingDataSequencer) {
            this.trainingDataSequencer = Objects
                    .requireNonNull(trainingDataSequencer, "trainingDataSequencer must not be null");
            return this;
        }

        /**
         * Sets the feature extractor used to compute the verbose display features shown only by the
         * all-features view of the tagging interface. May be {@code null}; when {@code null} and a
         * {@link #tagger(CrfTagger) tagger} is configured, the all-features view falls back to the tagger's
         * embedded {@link TaggedPositionedToken#features() features} which are the features the model
         * actually saw. Setting this extractor overrides that fallback. The extracted features are
         * presentational only and have no effect on tagging or training output.
         *
         * @param verboseFeatureExtractor the verbose display feature extractor, or {@code null} to use the
         *        tagger fallback (or no verbose display)
         * @return this builder
         */
        public Builder<T> verboseFeatureExtractor(@Nullable FeatureExtractor verboseFeatureExtractor) {
            this.verboseFeatureExtractor = verboseFeatureExtractor;
            return this;
        }
    }

    private final @Nullable FeatureExtractor featureExtractor;
    private final @Nullable CrfTagger<T> tagger;
    private final TaggingInterface<T> taggingInterface;
    private final TagProvider<T> tagProvider;
    private final Terminal terminal;
    private final @Nullable Tokenizer tokenizer;
    private final TrainingDataAppender<T> trainingDataAppender;
    private final TrainingDataSequencer<T> trainingDataSequencer;
    private final @Nullable FeatureExtractor verboseFeatureExtractor;

    /**
     * Constructs an annotator from a populated builder.
     *
     * @param builder the builder providing configured fields; {@code tagProvider},
     *        {@code taggingInterface}, {@code terminal}, {@code trainingDataAppender}, and
     *        {@code trainingDataSequencer} must be non-null
     * @throws NullPointerException if any required builder field is null
     */
    private Annotator(Builder<T> builder) {
        this.featureExtractor = builder.featureExtractor;
        this.tagger = builder.tagger;
        this.tagProvider = Objects.requireNonNull(builder.tagProvider, "tagProvider must be set");
        this.taggingInterface = Objects.requireNonNull(builder.taggingInterface, "taggingInterface must be set");
        this.terminal = Objects.requireNonNull(builder.terminal, "terminal must be set");
        this.tokenizer = builder.tokenizer;
        this.trainingDataAppender = Objects
                .requireNonNull(builder.trainingDataAppender, "trainingDataAppender must be set");
        this.trainingDataSequencer = Objects
                .requireNonNull(builder.trainingDataSequencer, "trainingDataSequencer must be set");
        this.verboseFeatureExtractor = builder.verboseFeatureExtractor;
    }

    /**
     * Annotates the input file, appending accepted sequences to the output file.
     *
     * <p>
     * Walks {@code inputFile} line-by-line, skipping blank lines and any line whose token list is
     * already present in {@code outputFile}. Each remaining line is tokenized by the configured
     * {@link Tokenizer}, built into an {@link AnnotatorSequence}, and presented via the configured
     * {@link TaggingInterface}. On {@link TaggingAction#ACCEPT ACCEPT} the tokens, the user-chosen
     * tags, and the tokenizer's excluded runs are written and flushed to the output file. On
     * {@link TaggingAction#SKIP SKIP} the line is left unwritten and will be re-presented on the next
     * run. On {@link TaggingAction#EXIT EXIT} the writer is closed and this method returns.
     *
     * <p>
     * A one-line "Resumed: skipped K of N input lines already present in output." message is written to
     * the configured {@link Terminal} once per call — either immediately before the first presentation,
     * or after the input is exhausted if no presentation occurred.
     *
     * @param inputFile the file to read input lines from, UTF-8 encoded, one sequence per line
     * @param outputFile the training data file to append accepted sequences to
     * @throws IOException if reading the input, reading the existing output, or writing the output
     *         fails
     * @throws InvalidInputFileException if the input is not valid UTF-8
     * @throws InvalidTrainingDataException if the existing output is not a training-data document that
     *         can be appended to
     * @throws java.io.UncheckedIOException if reading the existing output fails after it is opened
     */
    public void annotate(Path inputFile, Path outputFile) throws IOException {
        Set<Long> seenHashes = readSeenHashes(outputFile);
        int totalSequences = countNonBlankLines(inputFile);

        try (TrainingSequenceWriter<T> writer = trainingDataAppender.appendingWriter(outputFile);
                BufferedReader reader = Files.newBufferedReader(inputFile, StandardCharsets.UTF_8)) {
            AnnotationState<T> state = new AnnotationState<>(writer, seenHashes, totalSequences);
            for (String line = readInputLine(reader, inputFile); line != null; line = readInputLine(
                    reader,
                    inputFile
            )) {
                if (!processLine(state, line)) {
                    return;
                }
            }
            if (!state.startupMessageEmitted) {
                state.startupMessageEmitted = true;
                emitResumeMessage(state.skipped, state.totalSequences);
            }
        }
    }

    /**
     * Returns a new builder for {@link Annotator}.
     *
     * @param <T> the tag type
     * @return a new builder with no values set
     */
    public static <T extends Comparable<T>> Builder<T> builder() {
        return new Builder<>();
    }

    /**
     * Counts the non-blank lines in the input file. Used to compute the stable {@code M} denominator
     * for "Sequence N of M" counters so it does not drift between sessions.
     *
     * @param inputFile the UTF-8 input file to scan
     * @return the number of lines for which {@link String#isBlank()} returns {@code false}
     * @throws IOException if reading the file fails
     * @throws InvalidInputFileException if the file is not valid UTF-8
     */
    private int countNonBlankLines(Path inputFile) throws IOException {
        try (BufferedReader reader = Files.newBufferedReader(inputFile, StandardCharsets.UTF_8)) {
            int count = 0;
            for (String line = readInputLine(reader, inputFile); line != null; line = readInputLine(
                    reader,
                    inputFile
            )) {
                if (!line.isBlank()) {
                    count++;
                }
            }
            return count;
        }
    }

    /**
     * Writes the one-line "Resumed: skipped K of N..." message to the configured terminal and flushes
     * it. Invoked exactly once per {@link #annotate(Path, Path)} call.
     *
     * @param skipped the number of input lines auto-skipped because their tokenization matched an
     *        existing entry in the output
     * @param totalSequences the total number of non-blank input lines
     */
    private void emitResumeMessage(int skipped, int totalSequences) {
        String message = String.format(
                Locale.getDefault(),
                "Resumed: skipped %,d of %,d input lines already present in output.%n",
                skipped,
                totalSequences
        );
        terminal.writer().write(message);
        terminal.writer().flush();
    }

    /**
     * Writes a warning that a non-blank input line could not be tokenized and was skipped, and flushes
     * it. The annotate flow does not write the line, so the session continues to the next line and the
     * skipped line will be re-presented on the next run.
     *
     * @param sequenceNumber the 1-based ordinal of the untokenizable line within the non-blank input
     * @param failureReason the tokenizer-supplied reason
     */
    private void emitUntokenizableWarning(int sequenceNumber, String failureReason) {
        String message = String.format(
                Locale.getDefault(),
                "Warning: sequence %,d is untokenizable and was skipped: %s",
                sequenceNumber,
                failureReason
        );
        terminal.writer().write(message + System.lineSeparator());
        terminal.writer().flush();
    }

    /**
     * Computes a 64-bit content fingerprint of a token list for content-match resume. Tokens are
     * encoded as UTF-8 with a NUL byte separator and fed through SHA-256; the leading 8 bytes of the
     * digest are returned as a {@code long}.
     *
     * @param tokens the token list to hash; order is significant
     * @return the 64-bit fingerprint
     * @throws AssertionError if SHA-256 is unavailable, which is forbidden by the JDK specification
     */
    private static long hashTokens(List<String> tokens) {
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException exception) {
            throw new AssertionError("SHA-256 is required by every JDK", exception);
        }
        for (String token : tokens) {
            digest.update(token.getBytes(StandardCharsets.UTF_8));
            digest.update((byte) 0);
        }
        return ByteBuffer.wrap(digest.digest()).getLong();
    }

    /**
     * Processes a single input line: tokenizes it, skips it if its fingerprint is already in the
     * output, otherwise presents it through the {@link TaggingInterface} and applies the user's action.
     * Emits the resume message on first presentation if not already emitted.
     *
     * @param state the mutable per-call state tracking counters, seen hashes, and the writer
     * @param line the raw input line (blank lines are ignored)
     * @return {@code true} to continue processing further lines, {@code false} when the user has
     *         requested {@link TaggingAction#EXIT EXIT}
     * @throws IOException if writing the accepted sequence to the output fails
     */
    private boolean processLine(AnnotationState<T> state, String line) throws IOException {
        if (line.isBlank()) {
            return true;
        }

        TaggedTokenization<T> tagged;
        Tokenization tokenized;
        try {
            tagged = tagger != null ? tagger.tag(line) : null;
            tokenized = tagged != null ? tagged.tokenization()
                    : Objects.requireNonNull(tokenizer, "tokenizer must be set when tagger is null").tokenize(line);
        } catch (RuntimeException exception) {
            if (!(exception instanceof CrfInputException)) {
                throw exception;
            }
            String message = exception.getMessage();
            String failureReason = message != null ? message : exception.toString();
            ++state.untokenizable;
            emitUntokenizableWarning(state.skipped + state.untokenizable + state.presentationNumber, failureReason);
            return true; // skip this line, continue the session
        }
        List<String> tokens = tokenized.sequence().stream().map(PositionedToken::token).toList();

        long tokenHash = hashTokens(tokens);
        if (state.seenHashes.contains(tokenHash)) {
            state.skipped++;
            return true;
        }

        if (!state.startupMessageEmitted) {
            state.startupMessageEmitted = true;
            emitResumeMessage(state.skipped, state.totalSequences);
        }

        Sequence<? extends PositionedToken> presentedTokens = tagged != null ? tagged.taggedSequence()
                : tokenized.sequence();
        List<Set<Feature>> features = extractDisplayFeatures(featureExtractor, presentedTokens);
        List<Set<Feature>> verboseFeatures = resolveVerboseFeatures(verboseFeatureExtractor, tagged, presentedTokens);

        ++state.presentationNumber;
        int currentPresentation = state.skipped + state.untokenizable + state.presentationNumber;
        AnnotatorSequence<T> displaySequence = tagged != null
                ? annotatorSequence(
                        currentPresentation,
                        state.totalSequences,
                        tagged.taggedSequence(),
                        features,
                        verboseFeatures,
                        tagged::probabilityOf
                )
                : annotatorSequence(
                        currentPresentation,
                        state.totalSequences,
                        tokens,
                        tagProvider,
                        features,
                        verboseFeatures
                );

        TaggingResult<T> result = taggingInterface.present(displaySequence);

        return switch (result.action()) {
            case ACCEPT -> {
                state.writer.write(TrainingSequence.ofSegments(toSegments(tokenized, result.finalTags())));
                state.writer.flush();
                state.seenHashes.add(tokenHash);
                yield true;
            }
            case SKIP -> true;
            case EXIT -> false;
        };
    }

    /**
     * Reads the next line of the input file.
     *
     * @param reader the reader open on the input file
     * @param inputFile the file named in the message when it is not valid UTF-8
     * @return the next line, or {@code null} at the end of the file
     * @throws IOException if reading fails
     * @throws InvalidInputFileException if the file is not valid UTF-8
     */
    private static @Nullable String readInputLine(BufferedReader reader, Path inputFile) throws IOException {
        try {
            return reader.readLine();
        } catch (CharacterCodingException exception) {
            throw new InvalidInputFileException(inputFile + " is not valid UTF-8", exception);
        }
    }

    /**
     * Reads the existing output file and returns the set of token-list fingerprints already present,
     * used to auto-skip input lines whose tokenization matches a previously accepted sequence. Returns
     * an empty set if the output file does not exist or is empty.
     *
     * @param outputFile the training data file to scan
     * @return a mutable set of {@link #hashTokens(List)} fingerprints for every sequence in the file
     * @throws IOException if the file's size cannot be read, or the file cannot be opened
     * @throws InvalidTrainingDataException if the sequencer rejects the file
     * @throws java.io.UncheckedIOException if reading the file fails after it is opened
     */
    private Set<Long> readSeenHashes(Path outputFile) throws IOException {
        if (!Files.exists(outputFile) || Files.size(outputFile) == 0) {
            return new HashSet<>();
        }
        Set<Long> seenHashes = new HashSet<>();
        try (Stream<TrainingSequence<T>> stream = trainingDataSequencer.read(outputFile)) {
            stream.forEach(sequence -> {
                List<String> tokens = sequence.stream().map(TrainingPositionedToken::token).toList();
                seenHashes.add(hashTokens(tokens));
            });
        }
        return seenHashes;
    }

}
