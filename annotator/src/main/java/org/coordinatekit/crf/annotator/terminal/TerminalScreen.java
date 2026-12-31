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

import org.jline.reader.EndOfFileException;
import org.jline.reader.LineReader;
import org.jline.reader.LineReaderBuilder;
import org.jline.reader.UserInterruptException;
import org.jline.reader.Widget;
import org.jline.terminal.Terminal;
import org.jline.utils.AttributedStringBuilder;
import org.jspecify.annotations.Nullable;

import java.util.Objects;

/**
 * The terminal transport for the tagging interface: it owns the JLine {@link LineReader} and
 * {@link Terminal}, renders a screen by handing a builder to a renderer and writing the result, and
 * reads a line of input. This is the one component that touches real I/O, so isolating it keeps the
 * control loop, rendering, and tagging state terminal-free.
 *
 * <p>
 * On a system terminal, JLine delivers one Ctrl-C twice: as a signal that interrupts the reading
 * thread, and as a key that the line reader binds to its interrupt widget. When the signal ends the
 * read first, the key is left for the next read, which this class makes ignore it, so that one
 * Ctrl-C never ends two reads.
 *
 * <p>
 * The terminal supplied at construction is borrowed, not owned; this class never closes it.
 */
final class TerminalScreen {
    private static final String PROMPT = "> ";

    private boolean interruptKeyHandled;
    private boolean interruptKeyPending;
    private final LineReader lineReader;
    private final Terminal terminal;

    /**
     * Creates a screen over {@code terminal}, building a {@link LineReader} with history and event
     * expansion disabled, so that a line is read as it was typed.
     *
     * @param terminal the terminal to read from and write to, must not be null
     */
    TerminalScreen(Terminal terminal) {
        this.terminal = Objects.requireNonNull(terminal, "terminal must not be null");
        this.lineReader = LineReaderBuilder.builder()
                .terminal(terminal)
                .option(LineReader.Option.DISABLE_EVENT_EXPANSION, true)
                .variable(LineReader.HISTORY_SIZE, 0)
                .build();
        Widget interrupt = Objects.requireNonNull(lineReader.getBuiltinWidgets().get(LineReader.INTERRUPT));
        lineReader.getWidgets().put(LineReader.INTERRUPT, () -> handleInterruptKey(interrupt));
    }

    /**
     * Interrupts the current read, unless the key belongs to a Ctrl-C that already ended the previous
     * read.
     *
     * @param interrupt the JLine widget that interrupts the read
     * @return whether the key was handled
     */
    private boolean handleInterruptKey(Widget interrupt) {
        if (interruptKeyPending) {
            interruptKeyPending = false;
            return true;
        }
        interruptKeyHandled = true;
        return interrupt.apply();
    }

    /**
     * Prompts with {@code >} and reads a line from the terminal, returning null when the input stream
     * signals end-of-file or the user interrupts it, for example with Ctrl-D or Ctrl-C.
     *
     * @return the line read, or null when input ends
     */
    @Nullable
    String readLine() {
        return readLine("");
    }

    /**
     * Prompts with {@code >} and reads a line that starts out holding {@code initialText}, with the
     * cursor at its end. The line is returned as it stands when the user presses Enter.
     *
     * @param initialText the text to edit
     * @return the line read, or null when input ends or the user interrupts it
     */
    @Nullable
    String readLine(String initialText) {
        interruptKeyHandled = false;
        boolean endedBySignal = false;
        try {
            return lineReader.readLine(PROMPT, null, initialText);
        } catch (EndOfFileException exception) {
            return null;
        } catch (UserInterruptException exception) {
            endedBySignal = !interruptKeyHandled;
            return null;
        } finally {
            // A signal sent from outside the terminal has no key, so the expectation lasts for one read only.
            interruptKeyPending = endedBySignal;
        }
    }

    /**
     * Renders the sequence screen described by {@code viewModel} using {@code renderer}, wrapping the
     * feature column to the terminal's current width.
     *
     * @param renderer the sequence-screen renderer
     * @param viewModel the screen description to render
     */
    void render(SequenceScreenRenderer renderer, TaggingViewModel viewModel) {
        AttributedStringBuilder builder = new AttributedStringBuilder();
        renderer.appendTo(builder, viewModel, terminal.getSize().getColumns());
        write(builder);
    }

    /**
     * Renders the tag screen described by {@code viewModel} using {@code renderer}.
     *
     * @param renderer the tag screen renderer
     * @param viewModel the screen description to render
     */
    void render(TagScreenRenderer renderer, TagScreenViewModel viewModel) {
        AttributedStringBuilder builder = new AttributedStringBuilder();
        renderer.appendTo(builder, viewModel);
        write(builder);
    }

    /**
     * Renders the text screen described by {@code viewModel} using {@code renderer}.
     *
     * @param renderer the text screen renderer
     * @param viewModel the screen description to render
     */
    void render(TextScreenRenderer renderer, TextScreenViewModel viewModel) {
        AttributedStringBuilder builder = new AttributedStringBuilder();
        renderer.appendTo(builder, viewModel);
        write(builder);
    }

    private void write(AttributedStringBuilder builder) {
        terminal.writer().println(builder.toAttributedString().toAnsi());
        terminal.writer().flush();
    }
}
