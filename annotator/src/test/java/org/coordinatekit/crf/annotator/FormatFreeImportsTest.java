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

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/**
 * Guards the format-free seam: no main source in this module may import {@code XmlTrainingData}, so
 * the caller chooses the training data format. (Javadoc may still link to it by its fully qualified
 * name.)
 */
class FormatFreeImportsTest {
    @Test
    void mainSources__importNoXmlTrainingData() throws IOException {
        // ARRANGE //
        Path root = sourceRoot();
        List<Path> sources;
        try (Stream<Path> paths = Files.walk(root)) {
            sources = paths.filter(path -> path.toString().endsWith(".java")).toList();
        }

        // ACT //
        List<String> formatImports = new ArrayList<>();
        for (Path source : sources) {
            Files.readAllLines(source, StandardCharsets.UTF_8)
                    .stream()
                    .map(String::trim)
                    .filter(line -> line.startsWith("import ") && line.contains("XmlTrainingData"))
                    .forEach(line -> formatImports.add(source.getFileName() + ": " + line));
        }

        // ASSERT //
        assertFalse(sources.isEmpty(), "found no sources under " + root);
        assertEquals(List.of(), formatImports);
    }

    private static Path sourceRoot() {
        List<Path> candidates = List.of(Path.of("src/main/java"), Path.of("annotator/src/main/java"));
        return candidates.stream()
                .filter(Files::isDirectory)
                .findFirst()
                .orElseThrow(() -> new AssertionError("could not locate the main sources under any of " + candidates));
    }
}
