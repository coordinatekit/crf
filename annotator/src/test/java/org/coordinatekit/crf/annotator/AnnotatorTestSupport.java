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

import static org.coordinatekit.crf.core.feature.Feature.createFeature;
import org.coordinatekit.crf.annotator.terminal.TerminalTaggingInterface;
import org.coordinatekit.crf.core.CrfInputException;
import org.coordinatekit.crf.core.PositionedToken;
import org.coordinatekit.crf.core.StringTagProvider;
import org.coordinatekit.crf.core.TagProvider;
import org.coordinatekit.crf.core.io.Provenance;
import org.coordinatekit.crf.core.io.ProvenanceSource;
import org.coordinatekit.crf.core.io.TrainingDataReader;
import org.coordinatekit.crf.core.io.TrainingEntry;
import org.coordinatekit.crf.core.io.TrainingEntryWriter;
import org.coordinatekit.crf.core.io.XmlTrainingData;
import org.coordinatekit.crf.core.feature.Feature;
import org.coordinatekit.crf.core.preprocessing.InvalidInputException;
import org.coordinatekit.crf.core.preprocessing.Segment;
import org.coordinatekit.crf.core.preprocessing.Segments;
import org.coordinatekit.crf.core.preprocessing.Tokenization;
import org.coordinatekit.crf.core.preprocessing.Tokenizer;
import org.coordinatekit.crf.core.preprocessing.TrainingPositionedToken;
import org.coordinatekit.crf.core.preprocessing.TrainingSegment;
import org.coordinatekit.crf.core.preprocessing.TrainingSequence;
import org.coordinatekit.crf.core.preprocessing.WhitespaceTokenizer;
import org.coordinatekit.crf.core.tag.CrfTagger;
import org.coordinatekit.crf.core.tag.TaggedSequence;
import org.coordinatekit.crf.core.tag.TaggedTokenization;
import org.coordinatekit.crf.core.tag.TaggedTokenizations;
import org.jline.terminal.Terminal;
import org.jline.terminal.impl.DumbTerminal;
import org.jline.utils.AttributedString;
import org.jline.utils.AttributedStyle;
import org.jspecify.annotations.Nullable;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.Serial;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Stream;

import static org.coordinatekit.crf.core.io.TrainingEntry.tagged;
import static org.coordinatekit.crf.core.preprocessing.TrainingSegments.excluded;
import static org.coordinatekit.crf.core.preprocessing.TrainingSegments.token;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Shared fixtures and helpers for the annotator unit and integration tests. */
public final class AnnotatorTestSupport {
    /**
     * How the user finishes with a sequence: the answer a {@link ScriptedTaggingInterface} is scripted
     * with, and the result of {@link #presentToDecision}.
     *
     * @param choice whether the sequence was accepted, skipped, or ended the session
     * @param tags the accepted tags, empty unless the choice is {@link Choice#ACCEPT}
     */
    public record Answer<T> (Choice choice, List<T> tags) {}

    /** The three ways to finish with a sequence. */
    public enum Choice {
        ACCEPT, EXIT, SKIP
    }

    /** An input failure that a component declares itself, rather than one of the library's. */
    public static final class ComponentInputException extends RuntimeException implements CrfInputException {
        @Serial
        private static final long serialVersionUID = 1L;

        public ComponentInputException(@Nullable String message) {
            super(message);
        }
    }

    /**
     * A tagger with canned per-token tag scores keyed by surface, tokenized by
     * {@link PunctuationTokenizer} unless another tokenizer is given.
     */
    public static final class FixedTagger implements CrfTagger<String> {
        private final Map<String, List<Map<String, Double>>> tagScoresBySurface;
        private final Tokenizer tokenizer;

        FixedTagger(Map<String, List<Map<String, Double>>> tagScoresBySurface) {
            this(tagScoresBySurface, new PunctuationTokenizer());
        }

        FixedTagger(Map<String, List<Map<String, Double>>> tagScoresBySurface, Tokenizer tokenizer) {
            this.tagScoresBySurface = tagScoresBySurface;
            this.tokenizer = tokenizer;
        }

        @Override
        public TaggedTokenization<String> tag(String input) {
            List<Map<String, Double>> tagScores = tagScoresBySurface.get(input);
            if (tagScores == null) {
                throw new AssertionError("FixedTagger has no scripted response for input: " + input);
            }
            Tokenization tokenization = tokenizer.tokenize(input);
            List<String> tokens = tokenization.sequence().stream().map(PositionedToken::token).toList();
            List<Set<Feature>> features = tokens.stream().map(unused -> Set.<Feature>of()).toList();
            return TaggedTokenizations.of(new TaggedSequence<>(tokens, features, tagScores), tokenization, tags -> 0.0);
        }

        @Override
        public Set<String> tagNames() {
            return Set.of();
        }
    }

    /**
     * A whitespace tokenizer that additionally peels each chunk's trailing run of {@code ','} and
     * {@code '.'} characters into separate single-character tokens, and rejects any surface containing
     * {@code '?'}. Surfaces tokenized whole under the old data therefore misalign here.
     */
    public static final class PunctuationTokenizer implements Tokenizer {
        @Override
        public Tokenization tokenize(String input) {
            Objects.requireNonNull(input, "input must not be null");
            if (input.isBlank()) {
                throw new InvalidInputException(input, "The input string is blank");
            }
            if (input.indexOf('?') >= 0) {
                throw new InvalidInputException(input, "The input string contains an unsupported '?' character");
            }

            List<Segment> segments = new ArrayList<>();
            int index = 0;
            int length = input.length();
            while (index < length) {
                int whitespaceStart = index;
                while (index < length && Character.isWhitespace(input.charAt(index))) {
                    index++;
                }
                if (index > whitespaceStart) {
                    segments.add(Segments.excluded(input.substring(whitespaceStart, index)));
                }
                if (index >= length) {
                    break;
                }
                int chunkStart = index;
                while (index < length && !Character.isWhitespace(input.charAt(index))) {
                    index++;
                }
                String chunk = input.substring(chunkStart, index);
                int wordEnd = chunk.length();
                while (wordEnd > 0 && (chunk.charAt(wordEnd - 1) == ',' || chunk.charAt(wordEnd - 1) == '.')) {
                    wordEnd--;
                }
                if (wordEnd > 0) {
                    segments.add(Segments.token(chunk.substring(0, wordEnd)));
                }
                for (int position = wordEnd; position < chunk.length(); position++) {
                    segments.add(Segments.token(String.valueOf(chunk.charAt(position))));
                }
            }
            return new Tokenization(segments);
        }
    }

    /**
     * A tagging interface that finishes each sequence with the next of its {@link #results}, and
     * records what it was asked to present.
     *
     * <p>
     * An {@link Choice#ACCEPT accept} answer takes several presentations: one change for each token
     * whose current tag differs from the answer, then the accept.
     */
    public static final class ScriptedTaggingInterface<T extends Comparable<T>> implements TaggingInterface<T> {
        /** The answer to the sequence being presented, or {@code null} between sequences. */
        private @Nullable Answer<T> pending;

        /** The first presentation of each sequence, in order. */
        final List<AnnotatorSequence<T>> presented = new ArrayList<>();
        final Deque<Answer<T>> results = new ArrayDeque<>();

        /** Thrown once, by the first presentation after the scripted results run out. */
        @Nullable
        RuntimeException throwAfterScriptedResults;

        private Answer<T> nextAnswer() {
            if (!results.isEmpty()) {
                return results.removeFirst();
            }
            RuntimeException toThrow = throwAfterScriptedResults;
            if (toThrow != null) {
                throwAfterScriptedResults = null;
                throw toThrow;
            }
            throw new AssertionError(
                    "ScriptedTaggingInterface exhausted: no scripted result for presentation " + presented.size()
            );
        }

        @Override
        public TaggingAction<T> present(AnnotatorSequence<T> sequence) {
            Answer<T> answer = pending;
            if (answer == null) {
                presented.add(sequence);
                answer = nextAnswer();
                pending = answer;
            }
            if (answer.choice() == Choice.ACCEPT) {
                List<T> currentTags = sequence.currentTags();
                if (answer.tags().size() != currentTags.size()) {
                    throw new AssertionError(
                            "ScriptedTaggingInterface has " + answer.tags().size() + " tags for " + currentTags.size()
                                    + " tokens"
                    );
                }
                for (int position = 0; position < currentTags.size(); position++) {
                    T tag = answer.tags().get(position);
                    if (!tag.equals(currentTags.get(position))) {
                        return TaggingAction.changeTag(position, tag);
                    }
                }
            }
            pending = null;
            return switch (answer.choice()) {
                case ACCEPT -> TaggingAction.accept();
                case EXIT -> TaggingAction.exit();
                case SKIP -> TaggingAction.skip();
            };
        }
    }

    /**
     * Malformed XML whose unterminated {@code xmlns:crf="unclosed} attribute makes parsing fail with an
     * {@code XMLStreamException} regardless of the root element name, for exercising the parse-failure
     * path.
     */
    public static final String MALFORMED_XML = "<crf:Collection xmlns:crf=\"unclosed";

    public static final TagProvider<String> TAG_PROVIDER = new StringTagProvider(Set.of("DT", "NN", "VB"), "NN");

    private AnnotatorTestSupport() {}

    /** Returns an answer that accepts the presented sequence with {@code tags}. */
    public static Answer<String> accept(String... tags) {
        return new Answer<>(Choice.ACCEPT, List.of(tags));
    }

    /** Builds the annotate flow's typed beans (string tags, whitespace tokenizer) onto a terminal. */
    public static AnnotatorRunner.AnnotatorFactory annotatorFactory() {
        return (configuration, sharedTerminal) -> {
            TerminalTaggingInterface<String> ui = TerminalTaggingInterface.<String>builder()
                    .tagProvider(TAG_PROVIDER)
                    .terminal(sharedTerminal)
                    .threshold(configuration.threshold())
                    .build();
            return Annotator.<String>builder()
                    .tagProvider(TAG_PROVIDER)
                    .trainingData(new XmlTrainingData<>(TAG_PROVIDER))
                    .taggingInterface(ui)
                    .terminal(sharedTerminal)
                    .tokenizer(new WhitespaceTokenizer())
                    .build();
        };
    }

    /**
     * Asserts that {@code exception} carries a non-null detail message containing every given member of
     * {@code fragments}, failing with the actual message when it does not.
     */
    public static void assertMessageContains(Throwable exception, String... fragments) {
        String message = exception.getMessage();
        assertNotNull(message, "expected a detail message");
        for (String fragment : fragments) {
            assertTrue(message.contains(fragment), "expected message to contain \"" + fragment + "\"; was: " + message);
        }
    }

    /**
     * Asserts that {@code output} carries exactly one untokenizable warning for {@code sequenceNumber},
     * with the flow-specific {@code verbPhrase} ("was skipped" for annotate, "was copied through
     * unchanged" for review) and the tokenizer's {@code reasonFragment}.
     */
    public static void assertUntokenizableWarning(
            String output,
            int sequenceNumber,
            String verbPhrase,
            String reasonFragment
    ) {
        String warning = "sequence " + sequenceNumber + " is untokenizable and " + verbPhrase + ":";
        assertTrue(output.contains(warning), "expected warning \"" + warning + "\"; was: " + output);
        assertTrue(output.contains(reasonFragment), "expected reason \"" + reasonFragment + "\"; was: " + output);
        String marker = "is untokenizable";
        int occurrences = (output.length() - output.replace(marker, "").length()) / marker.length();
        assertEquals(1, occurrences, "expected exactly one untokenizable warning; was: " + output);
    }

    /** Returns the ANSI escape prefix emitted for a bold-yellow style, for asserting styled rows. */
    public static String boldYellowEscape() {
        AttributedStyle style = AttributedStyle.BOLD.foreground(AttributedStyle.YELLOW);
        String ansi = new AttributedString("X", style).toAnsi();
        return ansi.substring(0, ansi.indexOf('X'));
    }

    /**
     * Returns a {@link DumbTerminal} that writes to the caller-supplied {@code output}, so tests can
     * read back what the reviewer rendered (summaries, warnings). Like {@link #interactiveTerminal} it
     * carries the {@code "ansi"} type, so it passes the interactive-terminal precondition.
     */
    public static Terminal capturingTerminal(ByteArrayOutputStream output) throws IOException {
        return new DumbTerminal("test", "ansi", new ByteArrayInputStream(new byte[0]), output, StandardCharsets.UTF_8);
    }

    /** Renders each entry of an XML file as its kind and surface, in document order. */
    public static List<String> describe(Path file) throws IOException {
        return describe(file, new XmlTrainingData<>(TAG_PROVIDER));
    }

    /** Renders each entry that {@code reader} finds in a file as its kind and surface, in order. */
    public static List<String> describe(Path file, TrainingDataReader<String> reader) throws IOException {
        try (Stream<TrainingEntry<String>> entries = reader.readEntries(file)) {
            return entries.map(entry -> (entry.sequence().isPresent() ? "tagged:" : "untagged:") + entry.surface())
                    .toList();
        }
    }

    /** Returns an answer that ends the session. */
    public static Answer<String> exit() {
        return new Answer<>(Choice.EXIT, List.of());
    }

    /** Returns each token's initial tag, in token order. */
    public static <T extends Comparable<T>> List<T> initialTagsOf(AnnotatorSequence<T> sequence) {
        return sequence.tokens().stream().map(AnnotatorToken::initialTag).toList();
    }

    /**
     * Returns a {@link DumbTerminal} carrying the {@code "ansi"} type and the given scripted input.
     * Despite the {@code DumbTerminal} implementation class, the {@code "ansi"} type <em>passes</em>
     * the interactive-terminal precondition, so this is the terminal the happy-path tests run against.
     * Contrast {@link #nonInteractiveTerminal()}.
     */
    public static DumbTerminal interactiveTerminal(String scriptedInput) throws IOException {
        return new DumbTerminal(
                "test",
                "ansi",
                new ByteArrayInputStream(scriptedInput.getBytes(StandardCharsets.UTF_8)),
                new ByteArrayOutputStream(),
                StandardCharsets.UTF_8
        );
    }

    /**
     * Returns a {@link DumbTerminal} carrying the {@link Terminal#TYPE_DUMB} type, which <em>fails</em>
     * the interactive-terminal precondition. This is the terminal the {@code run__dumbTerminalRejected}
     * tests run against. Contrast {@link #interactiveTerminal(String)}.
     */
    public static DumbTerminal nonInteractiveTerminal() throws IOException {
        return new DumbTerminal(
                "test",
                Terminal.TYPE_DUMB,
                new ByteArrayInputStream(new byte[0]),
                new ByteArrayOutputStream(),
                StandardCharsets.UTF_8
        );
    }

    /**
     * Presents {@code sequence} through {@code taggingInterface} as the orchestrators do, applying each
     * action until the sequence is finished.
     */
    public static <T extends Comparable<T>> Answer<T> presentToDecision(
            TaggingInterface<T> taggingInterface,
            AnnotatorSequence<T> sequence,
            Set<T> definedTags
    ) {
        SequencePresenter.Decision<T> decision = new SequencePresenter<>(taggingInterface, sequence, definedTags)
                .present();
        Choice choice = switch (decision.outcome()) {
            case ACCEPT -> Choice.ACCEPT;
            case EXIT -> Choice.EXIT;
            case SKIP -> Choice.SKIP;
        };
        return new Answer<>(choice, decision.tags());
    }

    /**
     * Returns an interactive {@link DumbTerminal} with no scripted input, for tests that reach an error
     * or precondition before reading a response.
     */
    public static DumbTerminal quietTerminal() throws IOException {
        return interactiveTerminal("");
    }

    public static List<TrainingSequence<String>> readLines(Path file) throws IOException {
        try (Stream<TrainingSequence<String>> stream = new LineTrainingData().readSequences(file)) {
            return stream.toList();
        }
    }

    public static List<TrainingSequence<String>> readOutput(Path outputFile) throws IOException {
        XmlTrainingData<String> xml = new XmlTrainingData<>(TAG_PROVIDER);
        try (Stream<TrainingSequence<String>> stream = xml.readSequences(outputFile)) {
            return stream.toList();
        }
    }

    /**
     * Builds the retokenize flow's typed beans (string tags, {@link PunctuationTokenizer}) onto a
     * terminal.
     */
    public static RetokenizeRunner.ReviewerFactory reviewerFactory() {
        return (configuration, sharedTerminal) -> {
            TerminalTaggingInterface<String> ui = TerminalTaggingInterface.<String>builder()
                    .tagProvider(TAG_PROVIDER)
                    .terminal(sharedTerminal)
                    .threshold(configuration.threshold())
                    .build();
            return RetokenizeReviewer.<String>builder()
                    .tagProvider(TAG_PROVIDER)
                    .trainingData(new XmlTrainingData<>(TAG_PROVIDER))
                    .taggingInterface(ui)
                    .terminal(sharedTerminal)
                    .tokenizer(new PunctuationTokenizer())
                    .build();
        };
    }

    public static <T> Map<T, Double> scoreMap(T firstTag, double firstScore, T secondTag, double secondScore) {
        Map<T, Double> scores = new LinkedHashMap<>();
        scores.put(firstTag, firstScore);
        scores.put(secondTag, secondScore);
        return scores;
    }

    public static <T> Map<T, Double> scoreMap(
            T firstTag,
            double firstScore,
            T secondTag,
            double secondScore,
            T thirdTag,
            double thirdScore
    ) {
        Map<T, Double> scores = new LinkedHashMap<>();
        scores.put(firstTag, firstScore);
        scores.put(secondTag, secondScore);
        scores.put(thirdTag, thirdScore);
        return scores;
    }

    /**
     * Returns a two-token ("the", "fox") annotator sequence whose key and verbose feature presence
     * matches {@code availability}, for exercising feature-view logic.
     */
    public static AnnotatorSequence<String> sequenceWith(FeatureAvailability availability) {
        List<String> tokens = List.of("the", "fox");
        List<Set<Feature>> key = List.of(Set.of(createFeature("k0")), Set.of(createFeature("k1")));
        List<Set<Feature>> verbose = List.of(Set.of(createFeature("v0")), Set.of(createFeature("v1")));
        return AnnotatorSequence.builder(tokenization(tokens), TAG_PROVIDER)
                .position(1, 1)
                .features(availability.keyAvailable() ? key : null)
                .verboseFeatures(availability.verboseAvailable() ? verbose : null)
                .build();
    }

    /** Returns an answer that skips the presented sequence. */
    public static Answer<String> skip() {
        return new Answer<>(Choice.SKIP, List.of());
    }

    /** Returns a tagger that tags with {@code tag} and reports no tag names. */
    public static CrfTagger<String> taggerOf(Function<String, TaggedTokenization<String>> tag) {
        return new CrfTagger<>() {
            @Override
            public TaggedTokenization<String> tag(String input) {
                return tag.apply(input);
            }

            @Override
            public Set<String> tagNames() {
                return Set.of();
            }
        };
    }

    /**
     * Returns a tagger that reports {@code tagNames} and scores every token of its input as {@code NN}.
     */
    public static CrfTagger<String> taggerWithTagNames(Set<String> tagNames) {
        return new CrfTagger<>() {
            @Override
            public TaggedTokenization<String> tag(String input) {
                Tokenization tokenization = new WhitespaceTokenizer().tokenize(input);
                List<String> tokens = tokenization.sequence().stream().map(PositionedToken::token).toList();
                return TaggedTokenizations.of(
                        new TaggedSequence<>(
                                tokens,
                                tokens.stream().map(unused -> Set.<Feature>of()).toList(),
                                tokens.stream().map(unused -> Map.of("NN", 1.0)).toList()
                        ),
                        tokenization,
                        tags -> 0.0
                );
            }

            @Override
            public Set<String> tagNames() {
                return tagNames;
            }
        };
    }

    public static List<String> tagsOf(TrainingSequence<String> sequence) {
        return sequence.stream().map(TrainingPositionedToken::tag).toList();
    }

    /** Returns a tokenization of {@code tokens} joined by single spaces. */
    public static Tokenization tokenization(List<String> tokens) {
        List<Segment> segments = new ArrayList<>();
        for (String text : tokens) {
            if (!segments.isEmpty()) {
                segments.add(Segments.excluded(" "));
            }
            segments.add(Segments.token(text));
        }
        return new Tokenization(segments);
    }

    public static List<String> tokensOf(TrainingSequence<String> sequence) {
        return sequence.stream().map(TrainingPositionedToken::token).toList();
    }

    /** Returns {@code sequence} with {@code currentTags} in place of its current tags. */
    public static <T extends Comparable<T>> AnnotatorSequence<T> withCurrentTags(
            AnnotatorSequence<T> sequence,
            List<T> currentTags
    ) {
        return sequence.withCurrentTags(currentTags);
    }

    /**
     * Builds a training sequence whose tokens are joined by single spaces, with the spaces captured as
     * excluded runs so the surface round-trips. A token ending in punctuation (such as
     * {@code "Smith,"}) makes the sequence misalign under {@link PunctuationTokenizer}.
     */
    public static TrainingSequence<String> words(List<String> tokens, List<String> tags) {
        List<TrainingSegment<String>> segments = new ArrayList<>();
        for (int index = 0; index < tokens.size(); index++) {
            if (index > 0) {
                segments.add(excluded(" "));
            }
            segments.add(token(tags.get(index), tokens.get(index)));
        }
        return TrainingSequence.ofSegments(segments);
    }

    public static Path writeEntries(Path file, List<TrainingEntry<String>> entries) throws IOException {
        XmlTrainingData<String> xml = new XmlTrainingData<>(TAG_PROVIDER);
        try (TrainingEntryWriter<String> writer = xml.appendingWriter(file)) {
            for (TrainingEntry<String> entry : entries) {
                writer.write(entry);
            }
        }
        return file;
    }

    @SafeVarargs
    public static Path writeInput(Path directory, TrainingSequence<String>... sequences) throws IOException {
        return writeSequences(directory.resolve("input.xml"), sequences);
    }

    @SafeVarargs
    public static Path writeLines(Path file, TrainingSequence<String>... sequences) throws IOException {
        try (TrainingEntryWriter<String> writer = new LineTrainingData().appendingWriter(file)) {
            for (TrainingSequence<String> sequence : sequences) {
                writer.write(tagged(sequence));
            }
        }
        return file;
    }

    @SafeVarargs
    public static Path writeSequences(Path file, TrainingSequence<String>... sequences) throws IOException {
        return writeSequences(file, List.of(sequences));
    }

    public static Path writeSequences(Path file, List<TrainingSequence<String>> sequences) throws IOException {
        XmlTrainingData<String> xml = new XmlTrainingData<>(TAG_PROVIDER);
        try (TrainingEntryWriter<String> writer = xml.appendingWriter(file)) {
            for (TrainingSequence<String> sequence : sequences) {
                writer.write(tagged(sequence));
            }
        }
        return file;
    }

    /** Writes {@code sequence} to an XML file under a provenance header, and returns the header. */
    public static Provenance writeWithProvenance(
            XmlTrainingData<String> xml,
            Path file,
            TrainingSequence<String> sequence
    ) throws IOException {
        Provenance provenance = Provenance.builder()
                .addSource(ProvenanceSource.builder("Portal").build())
                .notes("Tagged by hand.")
                .build();
        try (TrainingEntryWriter<String> writer = xml.writer(Files.newOutputStream(file), provenance)) {
            writer.write(tagged(sequence));
        }
        return provenance;
    }
}
