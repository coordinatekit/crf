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

import org.jspecify.annotations.NullMarked;

/**
 * The counts of one {@link AnnotationSession} run.
 *
 * <p>
 * Every count except {@code settled} and {@code total} covers this run alone.
 *
 * @param accepted the sequences that the user accepted
 * @param changed the accepted sequences whose text or tags differ from the ones they were first
 *        shown with
 * @param failed the sequences that could not be processed
 * @param passedOver the entries that were not selected and so were written as read
 * @param settled the entries that the output now holds, including those of earlier runs
 * @param skipped the sequences that the user skipped
 * @param total the entries in the input
 * @param unsettled the failed sequences that the output does not hold, which the next run retries
 */
@NullMarked
record SessionSummary(
        int accepted,
        int changed,
        int failed,
        int passedOver,
        int settled,
        int skipped,
        int total,
        int unsettled
) {}
