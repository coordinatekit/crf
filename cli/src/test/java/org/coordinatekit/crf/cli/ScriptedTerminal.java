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

import org.jline.terminal.Terminal;
import org.jline.terminal.TerminalBuilder;
import org.jline.terminal.impl.DumbTerminal;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.extension.AfterEachCallback;
import org.junit.jupiter.api.extension.ExtensionContext;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * JUnit 5 extension that stands a scripted terminal in for the system terminal that a session
 * command opens, and removes it after each test.
 *
 * <p>
 * The terminal has the {@code ansi} type, so the runner accepts it as interactive. The runner
 * closes it, so {@link #script} has to be called again before each run.
 */
@NullMarked
final class ScriptedTerminal implements AfterEachCallback {
    private final ByteArrayOutputStream written = new ByteArrayOutputStream();

    @Override
    public void afterEach(ExtensionContext context) {
        override(null);
    }

    /** Returns everything written to the terminal since the last call of {@link #script}. */
    String output() {
        return written.toString(StandardCharsets.UTF_8);
    }

    // The only call of this method in the project. JLine deprecates it to discourage its use and keeps
    // it
    // for callers that cannot pass a terminal in: a command opens its own, so a test has no other way
    // to
    // reach it.
    private static void override(@Nullable Terminal terminal) {
        TerminalBuilder.setTerminalOverride(terminal);
    }

    /** Installs a new terminal whose input is {@code input}. */
    void script(String input) throws IOException {
        written.reset();
        override(
                new DumbTerminal(
                        "test",
                        "ansi",
                        new ByteArrayInputStream(input.getBytes(StandardCharsets.UTF_8)),
                        written,
                        StandardCharsets.UTF_8
                ) {
                    // TerminalBuilder.build() would otherwise probe the terminal, and read the reply from the
                    // input, which swallows the first keys of the script.
                    @Override
                    public boolean supportsGraphemeClusterMode() {
                        return false;
                    }
                }
        );
    }
}
