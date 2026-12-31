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
package org.coordinatekit.crf.annotator.terminal;

import org.jline.terminal.Attributes;
import org.jline.terminal.Size;
import org.jline.terminal.Terminal;
import org.jline.terminal.impl.DumbTerminal;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class TerminalScreenTest {
    /**
     * Input whose first byte is a Ctrl-C that JLine delivers as a signal before it delivers the key.
     * The key is held back until {@link #releaseKey()}, which makes the signal end the read every time.
     */
    private static final class SignalFirstInput extends FilterInputStream {
        private boolean first = true;
        private final CountDownLatch keyReleased = new CountDownLatch(1);
        private @Nullable Terminal terminal;

        private SignalFirstInput(String input) {
            super(new ByteArrayInputStream(input.getBytes(StandardCharsets.UTF_8)));
        }

        @Override
        public int read() throws IOException {
            if (first && terminal != null) {
                first = false;
                terminal.raise(Terminal.Signal.INT);
                try {
                    keyReleased.await();
                } catch (InterruptedException exception) {
                    throw new InterruptedIOException();
                }
            }
            return super.read();
        }

        @Override
        public int read(byte[] buffer, int offset, int length) throws IOException {
            if (length == 0) {
                return 0;
            }
            int value = read();
            if (value < 0) {
                return -1;
            }
            buffer[offset] = (byte) value;
            return 1;
        }

        private void releaseKey() {
            keyReleased.countDown();
        }
    }

    record ReadLineSignalBeforeKeyParameters(String name, String input, List<@Nullable String> expectedLines) {}

    static Stream<ReadLineSignalBeforeKeyParameters> readLine__signalBeforeKey() {
        return Stream.of(
                new ReadLineSignalBeforeKeyParameters(
                        "one_interrupt_ends_one_read",
                        "\u0003hello\r",
                        Arrays.asList(null, "hello")
                ),
                new ReadLineSignalBeforeKeyParameters(
                        "second_interrupt_ends_next_read",
                        "\u0003\u0003hello\r",
                        Arrays.asList(null, null, "hello")
                ),
                new ReadLineSignalBeforeKeyParameters(
                        "later_interrupt_ends_later_read",
                        "\u0003hello\r\u0003bye\r",
                        Arrays.asList(null, "hello", null, "bye")
                )
        );
    }

    @MethodSource
    @ParameterizedTest
    @Timeout(30)
    void readLine__signalBeforeKey(ReadLineSignalBeforeKeyParameters parameters) throws Exception {
        // ARRANGE //
        SignalFirstInput input = new SignalFirstInput(parameters.input());
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        List<@Nullable String> actual = new ArrayList<>();
        try (Terminal terminal = new DumbTerminal("test", "ansi", input, output, StandardCharsets.UTF_8)) {
            terminal.setSize(Size.of(120, 40));
            // A dumb terminal defines no interrupt character, so JLine would not bind Ctrl-C.
            Attributes attributes = terminal.getAttributes();
            attributes.setControlChar(Attributes.ControlChar.VINTR, 3);
            terminal.setAttributes(attributes);
            input.terminal = terminal;
            TerminalScreen screen = new TerminalScreen(terminal);

            // ACT //
            actual.add(screen.readLine());
            input.releaseKey();
            while (actual.size() < parameters.expectedLines().size()) {
                actual.add(screen.readLine());
            }
        }

        // ASSERT //
        assertEquals(parameters.expectedLines(), actual);
        // JLine rings the bell when a widget reports that it did not handle its key.
        assertFalse(output.toString(StandardCharsets.UTF_8).contains("\u0007"), "the terminal bell rang");
    }
}
