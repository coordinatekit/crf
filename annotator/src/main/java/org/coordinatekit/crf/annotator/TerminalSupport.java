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

import org.jline.terminal.Terminal;
import org.jspecify.annotations.NullMarked;

import java.io.IOException;
import java.io.PrintWriter;

/**
 * The terminal that {@link AnnotationSessionRunner} runs against, and the check that it is
 * interactive.
 *
 * <p>
 * A JLine "dumb" terminal type signals a context without a TTY, such as a CI script, piped input,
 * or a {@code nohup} background job, where no screen can be shown. This class imports no
 * command-line parser.
 */
@NullMarked
final class TerminalSupport {
    /** Supplies the JLine {@link Terminal} an interactive command runs against. */
    @FunctionalInterface
    interface TerminalSupplier {
        /**
         * Returns a terminal to run against.
         *
         * @return the terminal
         * @throws IOException if the terminal cannot be opened
         */
        Terminal get() throws IOException;
    }

    private TerminalSupport() {
        throw new UnsupportedOperationException("TerminalSupport is a utility class and cannot be instantiated");
    }

    /**
     * Reports a JLine "dumb" terminal type, which cannot run an interactive command.
     *
     * @param commandLabel the command name that starts the message
     * @param terminal the open terminal to check
     * @param err the writer for the message
     * @return {@code true} when the terminal is rejected
     */
    static boolean rejectDumbTerminal(String commandLabel, Terminal terminal, PrintWriter err) {
        String type = terminal.getType();
        if (Terminal.TYPE_DUMB.equals(type) || Terminal.TYPE_DUMB_COLOR.equals(type)) {
            err.println(commandLabel + " requires an interactive terminal; got terminal type: " + type);
            return true;
        }
        return false;
    }
}
