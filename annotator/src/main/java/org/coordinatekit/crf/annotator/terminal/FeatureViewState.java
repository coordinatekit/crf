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

import org.coordinatekit.crf.annotator.FeatureAvailability;

import java.util.Objects;

/**
 * The sticky {@link FeatureView} carried across the sequences a single tagging interface presents.
 *
 * <p>
 * The chosen view persists from one sequence to the next, so this state outlives any single
 * {@code present} call. What a sequence can show depends on its {@link FeatureAvailability}, so
 * reads and toggles take one and clamp the stored view to it. A stored {@link FeatureView#ALL} view
 * shows as {@link FeatureView#KEY} on a sequence with only key features, and stays stored for the
 * next sequence.
 *
 * <p>
 * This class is deliberately mutable and not thread-safe: a tagging interface presents sequences
 * one at a time on a single thread, and one instance must not be shared across concurrent sessions
 * while a view is live.
 */
final class FeatureViewState {
    private FeatureView featureView = FeatureView.NONE;

    /**
     * Returns the view a sequence can actually show, clamping the stored view down toward
     * {@link FeatureView#NONE} when the sequence lacks the features it would require.
     *
     * @param availability which feature sources the sequence carries
     * @return the effective view
     */
    FeatureView effectiveFeatureView(FeatureAvailability availability) {
        return switch (featureView) {
            case KEY -> availability.keyAvailable() ? FeatureView.KEY : FeatureView.NONE;
            case ALL -> {
                if (availability.verboseAvailable()) {
                    yield FeatureView.ALL;
                }
                yield availability.keyAvailable() ? FeatureView.KEY : FeatureView.NONE;
            }
            case NONE -> FeatureView.NONE;
        };
    }

    /**
     * Selects {@code featureView} as the stored view.
     *
     * @param featureView the view to select, must not be null
     */
    void featureView(FeatureView featureView) {
        this.featureView = Objects.requireNonNull(featureView, "featureView must not be null");
    }

    /**
     * Shows all features, or hides them when they are already all shown. Does nothing when the sequence
     * has no verbose features.
     *
     * @param availability which feature sources the sequence carries
     */
    void toggleAllFeatures(FeatureAvailability availability) {
        if (availability.verboseAvailable()) {
            featureView(effectiveFeatureView(availability) == FeatureView.ALL ? FeatureView.NONE : FeatureView.ALL);
        }
    }

    /**
     * Shows the key features, or hides the features when only the key features are shown. Does nothing
     * when the sequence has no key features.
     *
     * @param availability which feature sources the sequence carries
     */
    void toggleKeyFeatures(FeatureAvailability availability) {
        if (availability.keyAvailable()) {
            featureView(effectiveFeatureView(availability) == FeatureView.KEY ? FeatureView.NONE : FeatureView.KEY);
        }
    }
}
