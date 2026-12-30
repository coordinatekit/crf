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

import org.coordinatekit.crf.core.io.XmlTrainingData;
import org.jspecify.annotations.NullUnmarked;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.nio.file.Path;
import java.util.stream.Stream;

import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.TAG_PROVIDER;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class AnnotationSessionConfigurationTest {
    private static final Path INPUT = Path.of("input.xml");
    private static final Path OUTPUT = Path.of("output.xml");
    private static final XmlTrainingData<String> XML = new XmlTrainingData<>(TAG_PROVIDER);

    @Test
    void build() {
        // ACT //
        AnnotationSessionConfiguration<String> configuration = builder().commandName("crf review")
                .input(INPUT, XML)
                .output(OUTPUT, XML)
                .build();

        // ASSERT //
        assertEquals("crf review", configuration.commandName());
        assertEquals(INPUT, configuration.input());
        assertEquals(OUTPUT, configuration.output());
        assertEquals(INPUT, configuration.files().input());
        assertEquals(OUTPUT, configuration.files().output());
    }

    private static AnnotationSessionConfiguration.Builder<String> builder() {
        return AnnotationSessionConfiguration.<String>builder();
    }

    record BuilderExceptionParameters(
            String name,
            Executable action,
            Class<? extends Exception> expectedClass,
            String expectedMessage
    ) {}

    // Unmarked, because the cases pass null on purpose.
    @NullUnmarked
    static Stream<BuilderExceptionParameters> builder__exception() {
        return Stream.of(
                new BuilderExceptionParameters(
                        "missing_command_name",
                        () -> builder().input(INPUT, XML).output(OUTPUT, XML).build(),
                        IllegalStateException.class,
                        "commandName must be set"
                ),
                new BuilderExceptionParameters(
                        "missing_input",
                        () -> builder().commandName("crf review").output(OUTPUT, XML).build(),
                        IllegalStateException.class,
                        "input must be set"
                ),
                new BuilderExceptionParameters(
                        "missing_output",
                        () -> builder().commandName("crf review").input(INPUT, XML).build(),
                        IllegalStateException.class,
                        "output must be set"
                ),
                new BuilderExceptionParameters(
                        "blank_command_name",
                        () -> builder().commandName(" "),
                        IllegalArgumentException.class,
                        "commandName must not be blank"
                ),
                new BuilderExceptionParameters(
                        "null_command_name",
                        () -> builder().commandName(null),
                        NullPointerException.class,
                        "commandName must not be null"
                ),
                new BuilderExceptionParameters(
                        "null_input",
                        () -> builder().input(null, XML),
                        NullPointerException.class,
                        "input must not be null"
                ),
                new BuilderExceptionParameters(
                        "null_input_reader",
                        () -> builder().input(INPUT, null),
                        NullPointerException.class,
                        "inputReader must not be null"
                ),
                new BuilderExceptionParameters(
                        "null_output",
                        () -> builder().output(null, XML),
                        NullPointerException.class,
                        "output must not be null"
                ),
                new BuilderExceptionParameters(
                        "null_output_format",
                        () -> builder().output(OUTPUT, (XmlTrainingData<String>) null),
                        NullPointerException.class,
                        "outputFormat must not be null"
                ),
                new BuilderExceptionParameters(
                        "output_cannot_keep_provenance",
                        () -> builder().commandName("crf review")
                                .input(INPUT, XML)
                                .output(OUTPUT, new LineTrainingData())
                                .build(),
                        IllegalStateException.class,
                        "the input reader can read provenance, but the output format cannot write it; pass a method"
                                + " reference such as `format::readEntries` as the reader to drop provenance"
                )
        );
    }

    @MethodSource
    @ParameterizedTest
    void builder__exception(BuilderExceptionParameters parameters) {
        // ACT //
        Exception exception = assertThrows(parameters.expectedClass(), parameters.action());

        // ASSERT //
        assertEquals(parameters.expectedMessage(), exception.getMessage());
    }
}
