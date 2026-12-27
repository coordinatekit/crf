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

import org.coordinatekit.crf.annotator.TrainingDataRewriter.Outcome;
import org.coordinatekit.crf.core.CrfInputException;
import org.coordinatekit.crf.core.PositionedToken;
import org.coordinatekit.crf.core.Sequence;
import org.coordinatekit.crf.core.TagProvider;
import org.coordinatekit.crf.core.feature.FeatureExtractor;
import org.coordinatekit.crf.core.io.EmptyTagSetException;
import org.coordinatekit.crf.core.io.Provenance;
import org.coordinatekit.crf.core.io.TrainingDataProvenanceReader;
import org.coordinatekit.crf.core.io.TrainingDataProvenanceWriter;
import org.coordinatekit.crf.core.io.TrainingDataSequencer;
import org.coordinatekit.crf.core.io.TrainingDataStreamer;
import org.coordinatekit.crf.core.preprocessing.SegmentKind;
import org.coordinatekit.crf.core.preprocessing.TrainingPositionedToken;
import org.coordinatekit.crf.core.preprocessing.TrainingSequence;
import org.coordinatekit.crf.core.tag.CrfTagger;
import org.coordinatekit.crf.core.tag.TagScore;
import org.coordinatekit.crf.core.tag.TaggedPositionedToken;
import org.coordinatekit.crf.core.tag.TaggedTokenization;
import org.jline.terminal.Terminal;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Path;
import java.util.BitSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.stream.Stream;

import static org.coordinatekit.crf.annotator.AnnotatorSupport.extractDisplayFeatures;
import static org.coordinatekit.crf.annotator.AnnotatorSupport.replaceTags;
import static org.coordinatekit.crf.annotator.AnnotatorSupport.requireProvenanceWriter;
import static org.coordinatekit.crf.annotator.AnnotatorSupport.requireTags;
import static org.coordinatekit.crf.annotator.AnnotatorSupport.resolveVerboseFeatures;

/**
 * Reviews a training data file for labels that a model disagrees with, and rewrites a corrected
 * copy.
 *
 * <p>
 * Training files contain wrong labels. {@link #review(Path, Path, int)} tags the
 * {@link TrainingSequence#surface() surface} of every stored sequence and scores each stored tag
 * with the probability the model gives it for that token. A tag the model does not know scores
 * {@code 0.0}. A sequence with any token scoring strictly below the
 * {@link Builder#threshold(double) threshold} is flagged and presented through the configured
 * {@link TaggingInterface}, starting from its stored tags. With a threshold of {@code 0.80}, a
 * stored tag scoring {@code 0.79} flags its sequence and one scoring {@code 0.80} does not.
 *
 * <p>
 * The output of a completed review holds <em>exactly one sequence per input sequence, in document
 * order</em>. Only a flagged sequence that the user accepts with different tags is changed, and its
 * excluded text is kept as stored. A review that throws partway can leave a well-formed output that
 * holds only the sequences written so far, and so looks complete.
 *
 * <p>
 * The tagger must accept the surface of every stored sequence and split it into the stored tokens,
 * or the stored tags cannot be scored. A file with any rejected or mismatched sequence fails with
 * {@link UnreviewableTrainingDataException} before anything is presented or written.
 * {@link RetokenizeReviewer} repairs a token mismatch. It repairs neither a rejected sequence nor
 * missing spacing.
 *
 * <p>
 * The caller supplies the training data format, as a {@link TrainingDataSequencer} that reads the
 * input file and a {@link TrainingDataStreamer} that writes the output file. The two may be
 * different formats. A format reports an unusable file with an exception that implements
 * {@link CrfInputException}, which {@link ReviewRunner} prints as one line.
 *
 * <p>
 * Instances are constructed via the nested {@link Builder}.
 *
 * @param <T> the tag type
 * @see Builder
 * @see RetokenizeReviewer
 */
@NullMarked
public final class TrainingDataReviewer<T extends Comparable<T>> {
    /**
     * Builder for {@link TrainingDataReviewer}.
     *
     * <p>
     * {@link #tagProvider(TagProvider)}, {@link #tagger(CrfTagger)},
     * {@link #taggingInterface(TaggingInterface)}, {@link #terminal(Terminal)},
     * {@link #trainingDataSequencer(TrainingDataSequencer)}, and
     * {@link #trainingDataStreamer(TrainingDataStreamer)} are required.
     * {@link #trainingData(TrainingDataSequencer) trainingData} sets the last two from one object. The
     * threshold defaults to {@link ReviewConfiguration#DEFAULT_THRESHOLD}. There is no tokenizer
     * setting, because the tagger's tokenization is the one that stored tokens must match.
     *
     * @param <T> the tag type
     */
    public static final class Builder<T extends Comparable<T>> {
        private @Nullable FeatureExtractor featureExtractor;
        private @Nullable CrfTagger<T> tagger;
        private @Nullable TaggingInterface<T> taggingInterface;
        private @Nullable TagProvider<T> tagProvider;
        private @Nullable Terminal terminal;
        private double threshold = ReviewConfiguration.DEFAULT_THRESHOLD;
        private @Nullable TrainingDataSequencer<T> trainingDataSequencer;
        private @Nullable TrainingDataStreamer<T> trainingDataStreamer;
        private @Nullable FeatureExtractor verboseFeatureExtractor;

        private Builder() {}

        /**
         * Builds the reviewer.
         *
         * @return a new {@link TrainingDataReviewer}
         * @throws EmptyTagSetException if the supplied {@link TagProvider#tags()} set is empty
         * @throws IllegalStateException if {@link #tagProvider(TagProvider) tagProvider},
         *         {@link #taggingInterface(TaggingInterface) taggingInterface}, {@link #terminal(Terminal)
         *         terminal}, {@link #tagger(CrfTagger) tagger},
         *         {@link #trainingDataSequencer(TrainingDataSequencer) trainingDataSequencer}, or
         *         {@link #trainingDataStreamer(TrainingDataStreamer) trainingDataStreamer} have not been
         *         set; or if the sequencer is a {@link TrainingDataProvenanceReader} and the streamer is
         *         not a {@link TrainingDataProvenanceWriter}
         */
        public TrainingDataReviewer<T> build() {
            if (tagProvider == null) {
                throw new IllegalStateException("tagProvider must be set");
            } else if (taggingInterface == null) {
                throw new IllegalStateException("taggingInterface must be set");
            } else if (terminal == null) {
                throw new IllegalStateException("terminal must be set");
            } else if (tagger == null) {
                throw new IllegalStateException("tagger must be set");
            }
            requireTags(tagProvider);
            if (trainingDataSequencer == null) {
                throw new IllegalStateException("trainingDataSequencer must be set");
            } else if (trainingDataStreamer == null) {
                throw new IllegalStateException("trainingDataStreamer must be set");
            }
            requireProvenanceWriter(trainingDataSequencer, trainingDataStreamer);

            return new TrainingDataReviewer<>(this);
        }

        /**
         * Sets the feature extractor used to compute the key display features shown by the feature view of
         * the tagging interface. When {@code null}, the key-feature view is not offered. The extracted
         * features are presentational only and have no effect on flagging or the written training data.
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
         * Sets the CRF tagger that scores the stored tags. Its tokenizer must split each stored surface
         * into the stored tokens.
         *
         * @param tagger the tagger
         * @return this builder
         */
        public Builder<T> tagger(CrfTagger<T> tagger) {
            this.tagger = Objects.requireNonNull(tagger, "tagger must not be null");
            return this;
        }

        /**
         * Sets the tagging interface used to present each flagged sequence to the user.
         *
         * @param taggingInterface the tagging interface
         * @return this builder
         */
        public Builder<T> taggingInterface(TaggingInterface<T> taggingInterface) {
            this.taggingInterface = Objects.requireNonNull(taggingInterface, "taggingInterface must not be null");
            return this;
        }

        /**
         * Sets the tag provider. The reviewer reads its {@link TagProvider#tags()} set only to reject an
         * empty tag set in {@link #build()}. The tags offered to the user come from the tagging interface,
         * and decoding is up to the training data format.
         *
         * @param tagProvider the tag provider
         * @return this builder
         */
        public Builder<T> tagProvider(TagProvider<T> tagProvider) {
            this.tagProvider = Objects.requireNonNull(tagProvider, "tagProvider must not be null");
            return this;
        }

        /**
         * Sets the JLine terminal used to emit the closing summary. Ownership is not transferred; the
         * caller is responsible for closing it.
         *
         * @param terminal the terminal
         * @return this builder
         */
        public Builder<T> terminal(Terminal terminal) {
            this.terminal = Objects.requireNonNull(terminal, "terminal must not be null");
            return this;
        }

        /**
         * Sets the probability below which a stored tag flags its sequence. This does not configure the
         * highlighting of the tagging interface, which has its own threshold.
         *
         * @param threshold the threshold, in the closed interval {@code [0.0, 1.0]}
         * @return this builder
         * @throws IllegalArgumentException if the threshold is {@code NaN} or outside {@code [0.0, 1.0]}
         */
        public Builder<T> threshold(double threshold) {
            if (Double.isNaN(threshold) || threshold < 0.0 || threshold > 1.0) {
                throw new IllegalArgumentException("threshold must be in [0.0, 1.0], got: " + threshold);
            }
            this.threshold = threshold;
            return this;
        }

        /**
         * Sets the training data format from one object that both reads and streams, such as
         * {@link org.coordinatekit.crf.core.io.XmlTrainingData}.
         *
         * <p>
         * A format that uses a tag provider must be given the same one as this builder. Nothing checks that
         * they match.
         *
         * @param <F> the format type
         * @param trainingData the format of the input and output files
         * @return this builder
         */
        public <F extends TrainingDataSequencer<T> & TrainingDataStreamer<T>> Builder<T> trainingData(F trainingData) {
            Objects.requireNonNull(trainingData, "trainingData must not be null");
            this.trainingDataSequencer = trainingData;
            this.trainingDataStreamer = trainingData;
            return this;
        }

        /**
         * Sets the sequencer that reads the input file.
         *
         * <p>
         * When the sequencer is a {@link TrainingDataProvenanceReader}, the input's provenance is carried
         * over to the output, and the {@link #trainingDataStreamer(TrainingDataStreamer) streamer} must be
         * a {@link TrainingDataProvenanceWriter}. To drop provenance, pass {@code format::read}.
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
         * Sets the streamer that writes the output file.
         *
         * <p>
         * When the input has provenance, the output is opened through the streamer's
         * {@link TrainingDataProvenanceWriter} method instead.
         *
         * @param trainingDataStreamer the streamer
         * @return this builder
         */
        public Builder<T> trainingDataStreamer(TrainingDataStreamer<T> trainingDataStreamer) {
            this.trainingDataStreamer = Objects
                    .requireNonNull(trainingDataStreamer, "trainingDataStreamer must not be null");
            return this;
        }

        /**
         * Sets the feature extractor used to compute the verbose display features shown only by the
         * all-features view of the tagging interface. When {@code null}, the all-features view shows the
         * tagger's embedded {@link TaggedPositionedToken#features() features}. The extracted features are
         * presentational only and have no effect on flagging or the written training data.
         *
         * @param verboseFeatureExtractor the verbose display feature extractor, or {@code null} to use the
         *        tagger's features
         * @return this builder
         */
        public Builder<T> verboseFeatureExtractor(@Nullable FeatureExtractor verboseFeatureExtractor) {
            this.verboseFeatureExtractor = verboseFeatureExtractor;
            return this;
        }
    }

    /**
     * Mutable tally of the second pass. Every input sequence increments exactly one of
     * {@link #beforeStart}, {@link #changed}, {@link #confirmed}, {@link #copiedAfterExit},
     * {@link #skipped}, and {@link #unflagged}.
     */
    private static final class ReviewSummary {
        int beforeStart;
        int changed;
        int confirmed;
        int copiedAfterExit;
        int presented;
        int skipped;
        /** The 1-based number of the sequence on screen when the user exited, or {@code 0}. */
        int stoppedAt;
        /** The number of flagged sequences at or after the start. */
        final int toPresent;
        int unflagged;

        ReviewSummary(int toPresent) {
            this.toPresent = toPresent;
        }
    }

    /**
     * What the first pass over the input found. Sequence numbers are 1-based, and {@code 0} means there
     * is no such sequence.
     *
     * @param total the number of sequences in the input
     * @param flagged the zero-based indices of the sequences to present
     * @param mismatched the number of sequences whose tokens the tagger does not reproduce
     * @param firstMismatch the first mismatched sequence
     * @param firstUnspacedMismatch the first mismatched sequence that has several tokens and no
     *        excluded text
     * @param rejected the number of sequences whose surface the tagger rejects
     * @param firstRejected the first rejected sequence
     * @param firstRejection the tagger's exception for the first rejected sequence, or {@code null}
     *        when none is rejected
     */
    private record Scan(
            int total,
            BitSet flagged,
            int mismatched,
            int firstMismatch,
            int firstUnspacedMismatch,
            int rejected,
            int firstRejected,
            @Nullable RuntimeException firstRejection
    ) {}

    private final @Nullable FeatureExtractor featureExtractor;
    private final CrfTagger<T> tagger;
    private final TaggingInterface<T> taggingInterface;
    private final Terminal terminal;
    private final double threshold;
    private final TrainingDataRewriter<T> trainingDataRewriter;
    private final TrainingDataSequencer<T> trainingDataSequencer;
    private final @Nullable FeatureExtractor verboseFeatureExtractor;

    private TrainingDataReviewer(Builder<T> builder) {
        this.featureExtractor = builder.featureExtractor;
        this.tagger = Objects.requireNonNull(builder.tagger, "tagger must be set");
        this.taggingInterface = Objects.requireNonNull(builder.taggingInterface, "taggingInterface must be set");
        this.terminal = Objects.requireNonNull(builder.terminal, "terminal must be set");
        this.threshold = builder.threshold;
        this.trainingDataSequencer = Objects
                .requireNonNull(builder.trainingDataSequencer, "trainingDataSequencer must be set");
        this.trainingDataRewriter = new TrainingDataRewriter<>(
                trainingDataSequencer,
                Objects.requireNonNull(builder.trainingDataStreamer, "trainingDataStreamer must be set")
        );
        this.verboseFeatureExtractor = builder.verboseFeatureExtractor;
    }

    /**
     * Returns a new builder for {@link TrainingDataReviewer}.
     *
     * @param <T> the tag type
     * @return a new builder with the default threshold and no other values set
     */
    public static <T extends Comparable<T>> Builder<T> builder() {
        return new Builder<>();
    }

    private void emitSummary(ReviewSummary summary, int total, Path outputFile) {
        StringBuilder message = new StringBuilder(
                String.format(Locale.getDefault(), "Reviewed %,d sequence(s): ", total)
        );
        if (summary.beforeStart > 0) {
            message.append(String.format(Locale.getDefault(), "%,d before the start, ", summary.beforeStart));
        }
        message.append(
                String.format(
                        Locale.getDefault(),
                        "%,d not flagged, %,d confirmed, %,d changed, %,d skipped",
                        summary.unflagged,
                        summary.confirmed,
                        summary.changed,
                        summary.skipped
                )
        );
        if (summary.copiedAfterExit > 0) {
            message.append(String.format(Locale.getDefault(), ", %,d copied after exit", summary.copiedAfterExit));
        }
        message.append('.').append(System.lineSeparator());
        if (summary.stoppedAt > 0) {
            message.append(
                    String.format(
                            Locale.getDefault(),
                            "Stopped at sequence %,d of %,d. To continue, review %s and start at sequence %,d.",
                            summary.stoppedAt,
                            total,
                            outputFile,
                            summary.stoppedAt
                    )
            ).append(System.lineSeparator());
        }
        terminal.writer().write(message.toString());
        terminal.writer().flush();
    }

    private boolean isFlagged(TrainingSequence<T> sequence, Sequence<TaggedPositionedToken<T>> tagged) {
        for (int position = 0; position < sequence.size(); position++) {
            T storedTag = sequence.get(position).tag();
            double score = tagged.get(position)
                    .tagScores()
                    .stream()
                    .filter(tagScore -> tagScore.tag().equals(storedTag))
                    .mapToDouble(TagScore::score)
                    .findFirst()
                    .orElse(0.0);
            if (score < threshold) {
                return true;
            }
        }
        return false;
    }

    private static <T extends Comparable<T>> boolean isUnspaced(TrainingSequence<T> sequence) {
        return sequence.size() > 1
                && sequence.segments().stream().noneMatch(segment -> segment.kind() == SegmentKind.EXCLUDED);
    }

    private TaggingResult<T> present(
            TrainingSequence<T> sequence,
            List<T> storedTags,
            int sequenceNumber,
            int totalSequences
    ) {
        TaggedTokenization<T> tagged = tagger.tag(sequence.surface());
        Sequence<TaggedPositionedToken<T>> taggedSequence = tagged.taggedSequence();
        return taggingInterface.present(
                AnnotatorSequence.builder(taggedSequence)
                        .initialTags(storedTags)
                        .probabilityFunction(tagged::probabilityOf)
                        .position(sequenceNumber, totalSequences)
                        .features(extractDisplayFeatures(featureExtractor, taggedSequence))
                        .verboseFeatures(resolveVerboseFeatures(verboseFeatureExtractor, tagged, taggedSequence))
                        .build()
        );
    }

    /**
     * Reviews the input file against the model, writing a complete dataset to the output file.
     *
     * <p>
     * The input is read in full before anything is written, to check that every sequence can be scored
     * and to find the flagged ones. It is then rewritten. Each flagged sequence at or after
     * {@code startAt} is presented through the {@link TaggingInterface}. On {@link TaggingAction#ACCEPT
     * ACCEPT} with different tags it is written with the new tags and its stored excluded text. On
     * {@code ACCEPT} with the stored tags, or on {@link TaggingAction#SKIP SKIP}, it is written as
     * stored. On {@link TaggingAction#EXIT EXIT} it and every later sequence are written as stored.
     * Every written sequence is flushed immediately.
     *
     * <p>
     * A one-line summary is written to the configured {@link Terminal} when the pass completes. After
     * an exit, a second line names the output file and the sequence number to pass as {@code startAt}
     * to resume from it.
     *
     * <p>
     * When the sequencer can read provenance, the input's provenance is carried over to the output. It
     * is carried over by value, so its formatting in the input is not preserved.
     *
     * @param inputFile the training data file to review
     * @param outputFile the training data file to write; must be absent or empty and must differ from
     *        {@code inputFile}
     * @param startAt the 1-based number of the first sequence to review; earlier sequences are written
     *        as stored
     * @throws IllegalArgumentException if {@code startAt} is less than {@code 1}
     * @throws ReviewPreconditionException if {@code inputFile} and {@code outputFile} are the same
     *         path, {@code outputFile} already exists and is non-empty, or {@code startAt} is beyond
     *         the last sequence; a {@code startAt} of {@code 1} is accepted for a file with no
     *         sequences
     * @throws UnreviewableTrainingDataException if the tagger rejects the surface of any stored
     *         sequence or does not reproduce its tokens
     * @throws IOException if the input cannot be opened or closed, or the output cannot be checked or
     *         written
     * @throws org.coordinatekit.crf.core.io.InvalidTrainingDataException if the input or its provenance
     *         is malformed, the input has a token under a tag that a non-empty tag set does not list,
     *         or its provenance is misplaced or repeated
     * @throws java.io.UncheckedIOException if reading the input fails after it is opened
     */
    public void review(Path inputFile, Path outputFile, int startAt) throws IOException {
        Objects.requireNonNull(inputFile, "inputFile must not be null");
        Objects.requireNonNull(outputFile, "outputFile must not be null");
        if (startAt < 1) {
            throw new IllegalArgumentException("startAt must be at least 1, got: " + startAt);
        }
        TrainingDataRewriter.validateFreshPass(inputFile, outputFile);

        @Nullable
        Provenance provenance = trainingDataRewriter.readProvenance(inputFile);
        Scan scan = scan(inputFile);
        if (startAt > Math.max(scan.total(), 1)) {
            throw new ReviewPreconditionException(
                    String.format(
                            Locale.getDefault(),
                            "cannot start at sequence %,d; %s has %,d sequence(s)",
                            startAt,
                            inputFile,
                            scan.total()
                    )
            );
        }
        if (scan.rejected() > 0 || scan.mismatched() > 0) {
            throw unreviewable(inputFile, scan);
        }

        ReviewSummary summary = new ReviewSummary(scan.flagged().get(startAt - 1, scan.total()).cardinality());
        // Held in a local because the step also adds to copiedAfterExit, and += on the call itself would
        // read the field before the step runs.
        int copied = trainingDataRewriter.rewrite(
                inputFile,
                outputFile,
                provenance,
                (index, sequence) -> reviewSequence(scan.flagged(), startAt, summary, index, sequence)
        );
        summary.copiedAfterExit += copied;

        emitSummary(summary, scan.total(), outputFile);
    }

    private Outcome<T> reviewSequence(
            BitSet flagged,
            int startAt,
            ReviewSummary summary,
            int index,
            TrainingSequence<T> sequence
    ) {
        if (index < startAt - 1) {
            summary.beforeStart++;
            return Outcome.proceed(sequence);
        }
        if (!flagged.get(index)) {
            summary.unflagged++;
            return Outcome.proceed(sequence);
        }

        List<T> storedTags = sequence.stream().map(TrainingPositionedToken::tag).toList();
        TaggingResult<T> result = present(sequence, storedTags, ++summary.presented, summary.toPresent);
        return switch (result.action()) {
            case ACCEPT -> {
                if (result.finalTags().equals(storedTags)) {
                    summary.confirmed++;
                    yield Outcome.proceed(sequence);
                }
                TrainingSequence<T> retagged = replaceTags(sequence, result.finalTags());
                summary.changed++;
                yield Outcome.proceed(retagged);
            }
            case SKIP -> {
                summary.skipped++;
                yield Outcome.proceed(sequence);
            }
            case EXIT -> {
                summary.copiedAfterExit++;
                summary.stoppedAt = index + 1;
                yield Outcome.stop(sequence);
            }
        };
    }

    private Scan scan(Path inputFile) throws IOException {
        BitSet flagged = new BitSet();
        int firstMismatch = 0;
        int firstRejected = 0;
        @Nullable
        RuntimeException firstRejection = null;
        int firstUnspacedMismatch = 0;
        int mismatched = 0;
        int rejected = 0;
        int total = 0;
        try (Stream<TrainingSequence<T>> stream = trainingDataSequencer.read(inputFile)) {
            for (Iterator<TrainingSequence<T>> sequences = stream.iterator(); sequences.hasNext(); total++) {
                TrainingSequence<T> sequence = sequences.next();
                TaggedTokenization<T> tagged;
                try {
                    tagged = tagAsStored(sequence);
                } catch (RuntimeException exception) {
                    if (!(exception instanceof CrfInputException)) {
                        throw exception;
                    }
                    rejected++;
                    if (firstRejection == null) {
                        firstRejected = total + 1;
                        firstRejection = exception;
                    }
                    continue;
                }
                if (tagged != null) {
                    flagged.set(total, isFlagged(sequence, tagged.taggedSequence()));
                    continue;
                }
                mismatched++;
                if (firstMismatch == 0) {
                    firstMismatch = total + 1;
                }
                if (firstUnspacedMismatch == 0 && isUnspaced(sequence)) {
                    firstUnspacedMismatch = total + 1;
                }
            }
        }
        return new Scan(
                total,
                flagged,
                mismatched,
                firstMismatch,
                firstUnspacedMismatch,
                rejected,
                firstRejected,
                firstRejection
        );
    }

    /**
     * Tags the surface of a stored sequence.
     *
     * @param sequence the stored sequence
     * @return the tagging, or {@code null} when the tagger splits the surface into other tokens than
     *         the stored ones
     */
    private @Nullable TaggedTokenization<T> tagAsStored(TrainingSequence<T> sequence) {
        TaggedTokenization<T> tagged = tagger.tag(sequence.surface());
        List<String> storedTokens = sequence.stream().map(PositionedToken::token).toList();
        List<String> taggedTokens = tagged.taggedSequence().stream().map(PositionedToken::token).toList();
        return taggedTokens.equals(storedTokens) ? tagged : null;
    }

    private UnreviewableTrainingDataException unreviewable(Path inputFile, Scan scan) {
        StringBuilder message = new StringBuilder();
        RuntimeException rejection = scan.firstRejection();
        if (rejection != null) {
            message.append(
                    String.format(
                            Locale.getDefault(),
                            "%,d of %,d sequences in %s were rejected by the tagger (first: sequence %,d)",
                            scan.rejected(),
                            scan.total(),
                            inputFile,
                            scan.firstRejected()
                    )
            );
            String reason = rejection.getMessage();
            if (reason != null) {
                message.append(": ").append(reason.replaceAll("\\R+", " "));
            }
        }
        if (scan.mismatched() > 0) {
            if (!message.isEmpty()) {
                // The tagger's reason may or may not end its own sentence.
                if (".!?".indexOf(message.charAt(message.length() - 1)) < 0) {
                    message.append('.');
                }
                message.append(' ');
            }
            message.append(
                    String.format(
                            Locale.getDefault(),
                            "%,d of %,d sequences in %s do not match the model's tokenizer (first: sequence %,d)."
                                    + " Retokenize the file first.",
                            scan.mismatched(),
                            scan.total(),
                            inputFile,
                            scan.firstMismatch()
                    )
            );
        }
        if (scan.firstUnspacedMismatch() > 0) {
            message.append(
                    String.format(
                            Locale.getDefault(),
                            " Sequence %,d has no text between its tokens, so the file may be missing their spacing,"
                                    + " which retokenizing cannot restore.",
                            scan.firstUnspacedMismatch()
                    )
            );
        }
        return rejection == null ? new UnreviewableTrainingDataException(message.toString())
                : new UnreviewableTrainingDataException(message.toString(), rejection);
    }
}
