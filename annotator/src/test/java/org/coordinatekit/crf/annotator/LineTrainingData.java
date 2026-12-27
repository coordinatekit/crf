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
import org.coordinatekit.crf.core.io.TrainingDataSequencer;
import org.coordinatekit.crf.core.io.TrainingDataStreamer;
import org.coordinatekit.crf.core.io.TrainingSequenceWriter;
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
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.coordinatekit.crf.core.preprocessing.TrainingSegments.excluded;
import static org.coordinatekit.crf.core.preprocessing.TrainingSegments.token;

/**
 * A training data format with no XML and no provenance, for proving that the annotator flows accept
 * a format other than the library's own.
 *
 * <p>
 * Each line holds one sequence as tab-separated {@code tag=text} segments. The text is URL-encoded,
 * and an empty tag marks excluded text, so a sequence's surface round-trips.
 */
final class LineTrainingData
        implements TrainingDataAppender<String>, TrainingDataSequencer<String>, TrainingDataStreamer<String> {
    @Override
    public TrainingSequenceWriter<String> appendingWriter(Path output) throws IOException {
        return sequenceWriter(
                Files.newBufferedWriter(
                        output,
                        StandardCharsets.UTF_8,
                        StandardOpenOption.CREATE,
                        StandardOpenOption.APPEND
                )
        );
    }

    private static String format(TrainingSequence<String> sequence) {
        return sequence.segments()
                .stream()
                .map(
                        segment -> Objects.requireNonNullElse(segment.tag(), "") + "="
                                + URLEncoder.encode(segment.text(), StandardCharsets.UTF_8)
                )
                .collect(Collectors.joining("\t"));
    }

    private static TrainingSequence<String> parse(String line) {
        List<TrainingSegment<String>> segments = new ArrayList<>();
        for (String segment : line.split("\t", -1)) {
            int separator = segment.indexOf('=');
            if (separator < 0) {
                throw new InvalidTrainingDataException("A segment has no '=' separator: " + line);
            }
            String tag = segment.substring(0, separator);
            String text = URLDecoder.decode(segment.substring(separator + 1), StandardCharsets.UTF_8);
            segments.add(tag.isEmpty() ? excluded(text) : token(tag, text));
        }
        return TrainingSequence.ofSegments(segments);
    }

    @Override
    public Stream<TrainingSequence<String>> read(InputStream input) {
        return new BufferedReader(new InputStreamReader(input, StandardCharsets.UTF_8)).lines()
                .map(LineTrainingData::parse);
    }

    private static TrainingSequenceWriter<String> sequenceWriter(BufferedWriter writer) {
        return new TrainingSequenceWriter<>() {
            @Override
            public void close() throws IOException {
                writer.close();
            }

            @Override
            public void flush() throws IOException {
                writer.flush();
            }

            @Override
            public void write(TrainingSequence<String> sequence) throws IOException {
                writer.write(format(sequence));
                writer.write('\n');
            }
        };
    }

    @Override
    public TrainingSequenceWriter<String> writer(OutputStream output) {
        return sequenceWriter(new BufferedWriter(new OutputStreamWriter(output, StandardCharsets.UTF_8)));
    }
}
