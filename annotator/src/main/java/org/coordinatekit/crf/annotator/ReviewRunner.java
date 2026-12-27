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

import org.coordinatekit.crf.core.CrfException;
import org.jline.terminal.Terminal;
import org.jline.terminal.TerminalBuilder;
import org.jspecify.annotations.NullMarked;

import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Objects;

/**
 * Parser-free invocation of the review flow.
 *
 * <p>
 * This is the peer of {@link RetokenizeRunner} for the review flow, driving
 * {@link TrainingDataReviewer#review(Path, Path, int)}. A caller that parses with its own
 * command-line framework builds a {@link ReviewConfiguration} and calls
 * {@link #run(ReviewConfiguration, ReviewerFactory)}. This class performs the interactive-terminal
 * precondition, the fresh-pass precondition, and the exit-code mapping, but parses no arguments and
 * imports no command-line parser. The shared terminal glue lives in {@link TerminalSupport}.
 *
 * <p>
 * The {@code reviewerFactory} wires the typed beans (tag provider, training data format, CRF
 * tagger, feature extractor, tagging interface) into a {@link TrainingDataReviewer}. It loads the
 * tagger from {@link ReviewConfiguration#model()} and passes
 * {@link ReviewConfiguration#threshold()} to the reviewer and to the tagging interface.
 *
 * <p>
 * Exit codes:
 *
 * <ul>
 * <li>{@code 0}: review completed;</li>
 * <li>{@code 1}: the interactive-terminal precondition failed, the input and output paths or the
 * start position were rejected, or the run failed with another {@link CrfException}.</li>
 * </ul>
 */
@NullMarked
public final class ReviewRunner {
    /**
     * Factory that wires the typed beans (tag provider, training data format, CRF tagger, feature
     * extractor, tagging interface) into a {@link TrainingDataReviewer}.
     */
    @FunctionalInterface
    public interface ReviewerFactory {
        /**
         * Constructs a reviewer from the configuration and the JLine terminal opened by the runner.
         *
         * @param configuration the parser-free review configuration
         * @param terminal the JLine terminal to install on the reviewer's tagging interface; ownership
         *        remains with the runner
         * @return a configured reviewer ready to {@link TrainingDataReviewer#review(Path, Path, int)
         *         review}
         */
        TrainingDataReviewer<?> create(ReviewConfiguration configuration, Terminal terminal);
    }

    private ReviewRunner() {
        throw new UnsupportedOperationException("ReviewRunner is a utility class and cannot be instantiated");
    }

    /**
     * Validates the fresh-pass precondition <em>before</em> the factory builds the reviewer, so a bad
     * path fails before a model is loaded. Every failure propagates to
     * {@link TerminalSupport#runInTerminal}, which decides whether to report it.
     */
    private static int review(ReviewConfiguration configuration, ReviewerFactory factory, Terminal terminal)
            throws IOException {
        TrainingDataRewriter.validateFreshPass(configuration.input(), configuration.output());
        TrainingDataReviewer<?> reviewer = factory.create(configuration, terminal);
        reviewer.review(configuration.input(), configuration.output(), configuration.startAt());
        return 0;
    }

    /**
     * Opens an interactive system terminal and runs the reviewer produced by {@code factory}. Returns a
     * process exit code suitable for {@link System#exit(int)}.
     *
     * <p>
     * A rejected terminal, and a {@link CrfException} from the run, are reported on standard error and
     * returned as exit code {@code 1}. Any other exception propagates to the caller unchanged.
     *
     * @param configuration the parser-free review configuration
     * @param factory the factory that constructs the reviewer from the configuration and terminal
     * @return the process exit code
     * @throws IOException if the terminal cannot be opened or closed, the input cannot be opened, or
     *         writing the output fails
     * @throws java.io.UncheckedIOException if reading the input fails after it is opened
     */
    public static int run(ReviewConfiguration configuration, ReviewerFactory factory) throws IOException {
        Objects.requireNonNull(configuration, "configuration must not be null");
        Objects.requireNonNull(factory, "factory must not be null");

        PrintWriter err = new PrintWriter(new OutputStreamWriter(System.err, StandardCharsets.UTF_8), true);
        return TerminalSupport.runInteractive(
                "review",
                "Review",
                () -> TerminalBuilder.builder().system(true).build(),
                err,
                terminal -> review(configuration, factory, terminal)
        );
    }

    /**
     * Runs the reviewer produced by {@code factory} against the caller-owned {@code terminal},
     * enforcing the interactive-terminal precondition. This is the testable seam behind
     * {@link #run(ReviewConfiguration, ReviewerFactory)}, which opens a system terminal; the terminal
     * is not closed by this method.
     *
     * @param configuration the parser-free review configuration
     * @param factory the factory that constructs the reviewer from the configuration and terminal
     * @param terminal the JLine terminal to run against
     * @return the process exit code
     * @throws IOException if reading the input or writing the output fails
     */
    static int run(ReviewConfiguration configuration, ReviewerFactory factory, Terminal terminal) throws IOException {
        Objects.requireNonNull(configuration, "configuration must not be null");
        Objects.requireNonNull(factory, "factory must not be null");
        Objects.requireNonNull(terminal, "terminal must not be null");

        PrintWriter err = new PrintWriter(new OutputStreamWriter(System.err, StandardCharsets.UTF_8), true);
        return TerminalSupport.runInTerminal(
                "review",
                "Review",
                terminal,
                err,
                ownedTerminal -> review(configuration, factory, ownedTerminal)
        );
    }
}
