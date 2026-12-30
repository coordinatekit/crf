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

import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.nonInteractiveTerminal;
import static org.coordinatekit.crf.annotator.AnnotatorTestSupport.quietTerminal;
import static org.junit.jupiter.api.Assertions.assertEquals;

import org.jline.terminal.Terminal;
import org.jline.terminal.impl.DumbTerminal;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.util.stream.Stream;

class TerminalSupportTest {
    record RejectDumbTerminalParameters(
            String name,
            TerminalSupport.TerminalSupplier supplier,
            boolean expectedRejected,
            String expectedError
    ) {}

    static Stream<RejectDumbTerminalParameters> rejectDumbTerminal() {
        return Stream
                .of(
                        new RejectDumbTerminalParameters(
                                "dumb",
                                () -> nonInteractiveTerminal(),
                                true,
                                "crf review requires an interactive terminal; got terminal type: dumb"
                                        + System.lineSeparator()
                        ),
                        new RejectDumbTerminalParameters(
                                "dumb_color",
                                () -> new DumbTerminal(
                                        "test",
                                        Terminal.TYPE_DUMB_COLOR,
                                        new ByteArrayInputStream(new byte[0]),
                                        new ByteArrayOutputStream(),
                                        StandardCharsets.UTF_8
                                ),
                                true,
                                "crf review requires an interactive terminal; got terminal type: dumb-color"
                                        + System.lineSeparator()
                        ),
                        new RejectDumbTerminalParameters("interactive", () -> quietTerminal(), false, "")
                );
    }

    @MethodSource
    @ParameterizedTest
    void rejectDumbTerminal(RejectDumbTerminalParameters parameters) throws IOException {
        // ARRANGE //
        StringWriter sink = new StringWriter();
        PrintWriter err = new PrintWriter(sink);

        // ACT //
        boolean rejected;
        try (Terminal terminal = parameters.supplier().get()) {
            rejected = TerminalSupport.rejectDumbTerminal("crf review", terminal, err);
        }
        err.flush();

        // ASSERT //
        assertEquals(parameters.expectedRejected(), rejected);
        assertEquals(parameters.expectedError(), sink.toString());
    }
}
