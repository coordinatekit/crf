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
import org.coordinatekit.crf.core.io.TrainingDataAppender;
import org.coordinatekit.crf.core.io.TrainingDataReader;
import org.coordinatekit.crf.core.io.TrainingDataStreamer;
import org.coordinatekit.crf.core.io.TrainingEntry;
import org.coordinatekit.crf.core.io.TrainingEntryWriter;
import org.coordinatekit.crf.core.preprocessing.TrainingSegment;
import org.coordinatekit.crf.core.preprocessing.TrainingSequence;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.coordinatekit.crf.core.io.TrainingEntry.tagged;
import static org.coordinatekit.crf.core.io.TrainingEntry.untagged;
import static org.coordinatekit.crf.core.preprocessing.TrainingSegments.excluded;
import static org.coordinatekit.crf.core.preprocessing.TrainingSegments.token;

/**
 * A training data format with no XML and no provenance, for proving that the annotator flows accept
 * a format other than the library's own.
 *
 * <p>
 * Each line holds one entry as tab-separated {@code tag=text} segments. The text is URL-encoded,
 * and an empty tag marks excluded text, so a sequence's surface round-trips. An untagged entry is a
 * line whose only segment is excluded text. A tagged sequence always has a token, so the two cannot
 * be confused.
 */
final class LineTrainingData
        implements TrainingDataAppender<String>, TrainingDataReader<String>, TrainingDataStreamer<String> {
    @Override
    public TrainingEntryWriter<String> appendingWriter(Path output) throws IOException {
        recover(output);
        return entryWriter(
                Files.newBufferedWriter(
                        output,
                        StandardCharsets.UTF_8,
                        StandardOpenOption.CREATE,
                        StandardOpenOption.APPEND
                )
        );
    }

    private static String encode(String text) {
        return URLEncoder.encode(text, StandardCharsets.UTF_8);
    }

    private static TrainingEntryWriter<String> entryWriter(BufferedWriter writer) {
        return new TrainingEntryWriter<>() {
            @Override
            public void close() throws IOException {
                writer.close();
            }

            @Override
            public void flush() throws IOException {
                writer.flush();
            }

            @Override
            public void write(TrainingEntry<String> entry) throws IOException {
                writer.write(
                        entry.sequence().map(LineTrainingData::format).orElseGet(() -> "=" + encode(entry.surface()))
                );
                writer.write('\n');
            }
        };
    }

    private static String format(TrainingSequence<String> sequence) {
        return sequence.segments()
                .stream()
                .map(segment -> Objects.requireNonNullElse(segment.tag(), "") + "=" + encode(segment.text()))
                .collect(Collectors.joining("\t"));
    }

    private static TrainingEntry<String> parse(String line) {
        List<TrainingSegment<String>> segments = new ArrayList<>();
        StringBuilder untaggedText = new StringBuilder();
        boolean hasToken = false;
        for (String segment : line.split("\t", -1)) {
            int separator = segment.indexOf('=');
            if (separator < 0) {
                throw new InvalidTrainingDataException("A segment has no '=' separator: " + line);
            }
            String tag = segment.substring(0, separator);
            String text = URLDecoder.decode(segment.substring(separator + 1), StandardCharsets.UTF_8);
            if (tag.isEmpty()) {
                untaggedText.append(text);
                if (!text.isEmpty()) {
                    segments.add(excluded(text));
                }
            } else {
                hasToken = true;
                segments.add(token(tag, text));
            }
        }
        return hasToken ? tagged(TrainingSequence.ofSegments(segments)) : untagged(untaggedText.toString());
    }

    @Override
    public Stream<TrainingEntry<String>> readEntries(InputStream input) {
        return new BufferedReader(new InputStreamReader(input, StandardCharsets.UTF_8)).lines()
                .map(LineTrainingData::parse);
    }

    @Override
    public void recover(Path output) throws IOException {
        if (!Files.exists(output)) {
            return;
        }
        byte[] content = Files.readAllBytes(output);
        int length = content.length;
        while (length > 0 && content[length - 1] != '\n') {
            length--;
        }
        // Parsing the kept lines rejects damage before anything is changed.
        try {
            new String(content, 0, length, StandardCharsets.UTF_8).lines().forEach(LineTrainingData::parse);
        } catch (InvalidTrainingDataException exception) {
            throw new InvalidTrainingDataException(
                    "Cannot append to '" + output.getFileName() + "': " + exception.getMessage()
            );
        }
        if (length < content.length) {
            try (FileChannel channel = FileChannel.open(output, StandardOpenOption.WRITE)) {
                channel.truncate(length);
            }
        }
    }

    @Override
    public TrainingEntryWriter<String> writer(OutputStream output) {
        return entryWriter(new BufferedWriter(new OutputStreamWriter(output, StandardCharsets.UTF_8)));
    }
}
