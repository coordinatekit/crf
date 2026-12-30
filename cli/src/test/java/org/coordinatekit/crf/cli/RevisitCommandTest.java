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

import static org.coordinatekit.crf.core.io.TrainingEntry.untagged;

import org.coordinatekit.crf.core.io.TrainingEntry;

import java.util.List;
import java.util.concurrent.Callable;

/**
 * Runs the {@link SessionCommandTestSupport} contract for the {@code revisit} subcommand, whose
 * sessions present the untagged entries of the input.
 */
class RevisitCommandTest extends SessionCommandTestSupport {
    @Override
    String commandName() {
        return "revisit";
    }

    @Override
    List<TrainingEntry<String>> inputEntries() {
        return List.of(TAGGED, untagged("123 Main"), untagged("N/A unit"));
    }

    @Override
    Callable<Integer> newCommand(ResolvedServices.Builder servicesBuilder) {
        return new RevisitCommand(servicesBuilder);
    }
}
