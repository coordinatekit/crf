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

import org.coordinatekit.crf.core.CrfConfigurationException;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import java.io.Serial;

/**
 * Signals that a command could not be started because of a configuration problem that the user can
 * fix: its domain services could not be resolved, a model or feature configuration could not be
 * loaded, or a file named on the command line is missing, unreadable, or a directory.
 *
 * <p>
 * The message is written to standard error and the command exits {@code 1}. The {@code review}
 * command writes it verbatim, and loads its model before the interactive terminal is opened, so a
 * misconfiguration fails fast rather than corrupting output.
 *
 * <p>
 * The {@code annotate}, {@code retokenize}, and {@code revisit} commands write their name in front
 * of the message. They also load their model after the terminal is opened, so a model that fails to
 * load is reported once that terminal closes.
 */
@NullMarked
final class CrfStartupException extends RuntimeException implements CrfConfigurationException {
    @Serial
    private static final long serialVersionUID = 1L;

    CrfStartupException(String message) {
        super(message);
    }

    CrfStartupException(String message, @Nullable Throwable cause) {
        super(message, cause);
    }

    /**
     * Returns the exception for something that could not be loaded.
     *
     * @param subject what was being loaded, including where it was loaded from
     * @param cause the failure, which supplies the reason in the message
     * @return a startup exception that keeps {@code cause}
     */
    static CrfStartupException loadFailure(String subject, Exception cause) {
        return new CrfStartupException("failed to load " + subject + ": " + cause.getMessage(), cause);
    }
}
