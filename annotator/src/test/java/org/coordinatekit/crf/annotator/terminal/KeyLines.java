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

/**
 * Key lines of the sequence screen asserted across the terminal tagging tests.
 *
 * <p>
 * Each feature constant is named for the feature availability and the feature view it is rendered
 * with.
 */
final class KeyLines {
    static final String ACTION_KEY_LINE = "A accept   # change tag   S skip   U undo   X exit";
    static final String BOTH_ALL_VIEW = "F show key features   FA hide features";
    static final String BOTH_KEY_VIEW = "F hide features   FA show all features";
    static final String BOTH_NONE_VIEW = "F show key features   FA show all features";
    static final String KEY_ONLY_KEY_VIEW = "F hide features";
    static final String KEY_ONLY_NONE_VIEW = "F show key features";
    static final String VERBOSE_ONLY_ALL_VIEW = "FA hide features";
    static final String VERBOSE_ONLY_NONE_VIEW = "FA show all features";

    private KeyLines() {}
}
