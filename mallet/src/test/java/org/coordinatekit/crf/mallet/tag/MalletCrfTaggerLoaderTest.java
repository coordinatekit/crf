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
package org.coordinatekit.crf.mallet.tag;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.coordinatekit.crf.core.preprocessing.WhitespaceTokenizer;
import org.coordinatekit.crf.core.tag.CrfTagger;
import org.coordinatekit.crf.core.tag.CrfTaggerLoader;
import org.coordinatekit.crf.core.tag.TaggedTokenization;
import org.coordinatekit.crf.core.util.DeserializationException;
import org.coordinatekit.crf.mallet.model.PartsOfSpeechModel;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.EOFException;
import java.io.IOException;
import java.io.StreamCorruptedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.ServiceLoader;
import java.util.stream.Stream;

/**
 * Tests {@link MalletCrfTaggerLoader}: its registration as the sole {@link CrfTaggerLoader}
 * service, that {@link MalletCrfTaggerLoader#load} returns a working tagger when handed the
 * parts-of-speech model's components, that a missing model surfaces as an {@link IOException}, and
 * that a file that is not a model surfaces as a {@link DeserializationException}.
 */
class MalletCrfTaggerLoaderTest {
    record InvalidModelParameters(
            String name,
            String content,
            String expectedMessage,
            Class<? extends IOException> expectedCause
    ) {}

    static Stream<InvalidModelParameters> load__invalidModelThrowsDeserializationException() {
        return Stream.of(
                new InvalidModelParameters(
                        "empty_file",
                        "",
                        "The file could not be deserialized: java.io.EOFException",
                        EOFException.class
                ),
                new InvalidModelParameters(
                        "text_file",
                        "this is not a model",
                        "The file could not be deserialized: java.io.StreamCorruptedException: invalid stream header: 74686973",
                        StreamCorruptedException.class
                )
        );
    }

    @MethodSource
    @ParameterizedTest
    void load__invalidModelThrowsDeserializationException(
            InvalidModelParameters parameters,
            @TempDir Path temporaryDirectory
    ) throws IOException {
        // ARRANGE //
        Path model = Files.writeString(temporaryDirectory.resolve("model.crf"), parameters.content());
        MalletCrfTaggerLoader loader = new MalletCrfTaggerLoader();

        // ACT //
        DeserializationException exception = assertThrows(
                DeserializationException.class,
                () -> loader.load(
                        model,
                        PartsOfSpeechModel.INSTANCE.featureExtractor(),
                        PartsOfSpeechModel.INSTANCE.featureFormat(),
                        PartsOfSpeechModel.INSTANCE.tagProvider(),
                        new WhitespaceTokenizer()
                )
        );

        // ASSERT //
        assertEquals(parameters.expectedMessage(), exception.getMessage());
        assertInstanceOf(parameters.expectedCause(), exception.getCause());
    }

    @Test
    void load__missingModelThrowsIoException() {
        // ARRANGE //
        MalletCrfTaggerLoader loader = new MalletCrfTaggerLoader();

        // ACT & ASSERT //
        assertThrows(
                IOException.class,
                () -> loader.load(
                        Path.of("does-not-exist.crf"),
                        PartsOfSpeechModel.INSTANCE.featureExtractor(),
                        PartsOfSpeechModel.INSTANCE.featureFormat(),
                        PartsOfSpeechModel.INSTANCE.tagProvider(),
                        new WhitespaceTokenizer()
                )
        );
    }

    @Test
    void load__returnsWorkingTagger() throws IOException {
        // ARRANGE //
        MalletCrfTaggerLoader loader = new MalletCrfTaggerLoader();

        // ACT //
        CrfTagger<?> tagger = loader.load(
                PartsOfSpeechModel.INSTANCE.modelPath(),
                PartsOfSpeechModel.INSTANCE.featureExtractor(),
                PartsOfSpeechModel.INSTANCE.featureFormat(),
                PartsOfSpeechModel.INSTANCE.tagProvider(),
                new WhitespaceTokenizer()
        );

        // ASSERT //
        assertNotNull(tagger);
        TaggedTokenization<?> tagged = tagger.tag("They quickly opened the door");
        assertTrue(tagged.taggedSequence().size() > 0, "the loaded tagger should label the input");
    }

    @Test
    void name__isMallet() {
        // ACT & ASSERT //
        assertEquals("mallet", new MalletCrfTaggerLoader().name());
    }

    @Test
    void serviceLoader__discoversExactlyMalletLoader() {
        // ACT //
        List<CrfTaggerLoader> loaders = ServiceLoader.load(CrfTaggerLoader.class)
                .stream()
                .map(ServiceLoader.Provider::get)
                .toList();

        // ASSERT //
        assertEquals(1, loaders.size(), "exactly one CrfTaggerLoader should be registered; was: " + loaders);
        assertInstanceOf(MalletCrfTaggerLoader.class, loaders.getFirst());
    }
}
