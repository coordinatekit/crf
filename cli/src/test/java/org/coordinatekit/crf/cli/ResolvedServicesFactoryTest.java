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
package org.coordinatekit.crf.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.coordinatekit.crf.core.InputSequence;
import org.coordinatekit.crf.core.PositionedToken;
import org.coordinatekit.crf.core.Sequence;
import org.coordinatekit.crf.core.StringTagProvider;
import org.coordinatekit.crf.core.TagProvider;
import org.coordinatekit.crf.core.feature.DefaultFeatureFormat;
import org.coordinatekit.crf.core.feature.FeatureExtractor;
import org.coordinatekit.crf.core.feature.FeatureFormat;
import org.coordinatekit.crf.core.feature.configuration.FeatureConfigurationParseException;
import org.coordinatekit.crf.core.io.InvalidTrainingDataException;
import org.coordinatekit.crf.core.preprocessing.WhitespaceTokenizer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Tests the parts of {@link ResolvedServicesFactory} that run before a session: loading a feature
 * configuration onto a services builder, and checking the files named on the command line. The
 * resolution precedence and the model-loading guards are covered by {@link ResolvedServicesTest}.
 * {@link ResolvedServicesFactory#sessionBuilder} is covered by {@link SessionCommandTestSupport}.
 */
class ResolvedServicesFactoryTest {
    private static final String FEATURE_CONFIGURATION_NAMESPACE = "https://coordinatekit.org/schema/crf/feature-configuration";
    private static final FeatureExtractor FEATURE_EXTRACTOR = (sequence, position) -> Set.of();
    private static final FeatureFormat FEATURE_FORMAT = new DefaultFeatureFormat();
    private static final TagProvider<String> TAG_PROVIDER = new StringTagProvider(Set.of("NN"), "NN");

    record LoadFailureParameters(String name, RuntimeException thrown, String expectedReason) {}

    static Stream<LoadFailureParameters> applyFeatureConfiguration__loadFailuresWrappedAsStartupException() {
        return Stream.of(
                new LoadFailureParameters("input_marker", new InvalidTrainingDataException("bad input"), "bad input"),
                new LoadFailureParameters("configuration_marker", new CrfStartupException("bad setup"), "bad setup")
        );
    }

    @MethodSource
    @ParameterizedTest
    void applyFeatureConfiguration__loadFailuresWrappedAsStartupException(LoadFailureParameters parameters) {
        // ARRANGE //
        ResolvedServices.Builder builder = ResolvedServices.builder();
        Path file = Path.of("features.xml");

        // ACT //
        CrfStartupException exception = assertThrows(
                CrfStartupException.class,
                () -> ResolvedServicesFactory.applyFeatureConfiguration(builder, file, ignored -> {
                    throw parameters.thrown();
                })
        );

        // ASSERT //
        assertEquals(
                "failed to load feature configuration from " + file + ": " + parameters.expectedReason(),
                exception.getMessage()
        );
        assertSame(parameters.thrown(), exception.getCause(), "the boundary should preserve the cause");
    }

    @Test
    void applyFeatureConfiguration__malformedFileTranslatesToStartupException(@TempDir Path tempDirectory)
            throws IOException {
        // ARRANGE //
        Path file = tempDirectory.resolve("features.xml");
        Files.writeString(file, "not xml");
        ResolvedServices.Builder builder = ResolvedServices.builder();

        // ACT //
        CrfStartupException exception = assertThrows(
                CrfStartupException.class,
                () -> ResolvedServicesFactory.applyFeatureConfiguration(builder, file)
        );

        // ASSERT //
        String message = exception.getMessage();
        assertNotNull(message);
        assertTrue(
                message.contains("failed to load feature configuration from " + file),
                "message should name the file; was: " + message
        );
        Throwable cause = exception.getCause();
        assertInstanceOf(FeatureConfigurationParseException.class, cause);
        assertTrue(
                message.contains(cause.getMessage()),
                "message should append the underlying reason; was: " + message
        );
    }

    @Test
    void applyFeatureConfiguration__nullFileIsNoop() {
        // ARRANGE //
        ResolvedServices.Builder builder = configuredBuilder().fullFeatureExtractor(FEATURE_EXTRACTOR);

        // ACT //
        ResolvedServicesFactory.applyFeatureConfiguration(builder, null);

        // ASSERT //
        assertSame(FEATURE_EXTRACTOR, builder.resolve().fullFeatureExtractor());
    }

    record UnrecognizedFailureParameters(String name, RuntimeException thrown) {}

    static Stream<UnrecognizedFailureParameters> applyFeatureConfiguration__unrecognizedFailurePropagates() {
        return Stream.of(
                new UnrecognizedFailureParameters("defect", new IllegalStateException("broken invariant")),
                new UnrecognizedFailureParameters(
                        "unchecked_io_exception",
                        new UncheckedIOException(new IOException("disk gone"))
                )
        );
    }

    @MethodSource
    @ParameterizedTest
    void applyFeatureConfiguration__unrecognizedFailurePropagates(UnrecognizedFailureParameters parameters) {
        // ARRANGE //
        ResolvedServices.Builder builder = ResolvedServices.builder();

        // ACT //
        RuntimeException propagated = assertThrows(
                RuntimeException.class,
                () -> ResolvedServicesFactory.applyFeatureConfiguration(builder, Path.of("features.xml"), ignored -> {
                    throw parameters.thrown();
                })
        );

        // ASSERT //
        assertSame(parameters.thrown(), propagated);
    }

    @Test
    void applyFeatureConfiguration__wiresAssembledExtractors(@TempDir Path tempDirectory) throws IOException {
        // ARRANGE //
        Path file = writeFeatureConfiguration(
                tempDirectory,
                "<extractor type=\"window\"><parameter name=\"before\" value=\"1\"/>"
                        + "<parameter name=\"after\" value=\"0\"/>"
                        + "<extractor type=\"composite\" key=\"true\"><extractor type=\"length\"/></extractor>"
                        + "</extractor>"
        );
        ResolvedServices.Builder builder = configuredBuilder();

        // ACT //
        ResolvedServicesFactory.applyFeatureConfiguration(builder, file);

        // ASSERT //
        ResolvedServices resolved = builder.resolve();
        FeatureExtractor full = resolved.fullFeatureExtractor();
        FeatureExtractor key = resolved.keyFeatureExtractor();
        assertNotNull(full);
        assertNotNull(key);
        assertEquals(Set.of("LENGTH=3", "PREV_1__LENGTH=2"), renderFeatures(full, List.of("ab", "cde"), 1));
        assertEquals(Set.of("LENGTH=3"), renderFeatures(key, List.of("ab", "cde"), 1));
    }

    @Test
    void applyFeatureConfiguration__withoutKeyMarkerLeavesKeyUnset(@TempDir Path tempDirectory) throws IOException {
        // ARRANGE //
        Path file = writeFeatureConfiguration(tempDirectory, "<extractor type=\"length\"/>");
        ResolvedServices.Builder builder = configuredBuilder();

        // ACT //
        ResolvedServicesFactory.applyFeatureConfiguration(builder, file);

        // ASSERT //
        ResolvedServices resolved = builder.resolve();
        assertNotNull(resolved.fullFeatureExtractor());
        assertNull(resolved.keyFeatureExtractor());
    }

    private static ResolvedServices.Builder configuredBuilder() {
        return ResolvedServices.builder().tagProvider(TAG_PROVIDER).tokenizer(new WhitespaceTokenizer());
    }

    private static Set<String> renderFeatures(FeatureExtractor extractor, List<String> tokens, int position) {
        Sequence<PositionedToken> sequence = new InputSequence(tokens);
        return extractor.extractAt(sequence, position).stream().map(FEATURE_FORMAT::render).collect(Collectors.toSet());
    }

    private static Path writeFeatureConfiguration(Path directory, String extractorsBody) throws IOException {
        Path file = directory.resolve("features.xml");
        Files.writeString(
                file,
                "<featureExtractors xmlns=\"" + FEATURE_CONFIGURATION_NAMESPACE + "\">" + extractorsBody
                        + "</featureExtractors>"
        );
        return file;
    }
}
