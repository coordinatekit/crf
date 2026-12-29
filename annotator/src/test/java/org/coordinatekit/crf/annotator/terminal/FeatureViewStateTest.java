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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;

class FeatureViewStateTest {
    record EffectiveViewParameters(
            String name,
            FeatureView stored,
            FeatureAvailability availability,
            FeatureView expected
    ) {}

    static Stream<EffectiveViewParameters> effectiveFeatureView() {
        return Stream.of(
                new EffectiveViewParameters(
                        "key_view_with_key_only",
                        FeatureView.KEY,
                        FeatureAvailability.KEY_ONLY,
                        FeatureView.KEY
                ),
                new EffectiveViewParameters(
                        "key_view_with_both",
                        FeatureView.KEY,
                        FeatureAvailability.BOTH,
                        FeatureView.KEY
                ),
                new EffectiveViewParameters(
                        "key_view_with_none",
                        FeatureView.KEY,
                        FeatureAvailability.NONE,
                        FeatureView.NONE
                ),
                new EffectiveViewParameters(
                        "key_view_with_verbose_only",
                        FeatureView.KEY,
                        FeatureAvailability.VERBOSE_ONLY,
                        FeatureView.NONE
                ),
                new EffectiveViewParameters(
                        "all_view_with_verbose_only",
                        FeatureView.ALL,
                        FeatureAvailability.VERBOSE_ONLY,
                        FeatureView.ALL
                ),
                new EffectiveViewParameters(
                        "all_view_with_both",
                        FeatureView.ALL,
                        FeatureAvailability.BOTH,
                        FeatureView.ALL
                ),
                new EffectiveViewParameters(
                        "all_view_with_key_only",
                        FeatureView.ALL,
                        FeatureAvailability.KEY_ONLY,
                        FeatureView.KEY
                ),
                new EffectiveViewParameters(
                        "all_view_with_none",
                        FeatureView.ALL,
                        FeatureAvailability.NONE,
                        FeatureView.NONE
                ),
                new EffectiveViewParameters("none_view", FeatureView.NONE, FeatureAvailability.BOTH, FeatureView.NONE)
        );
    }

    @MethodSource
    @ParameterizedTest
    void effectiveFeatureView(EffectiveViewParameters parameters) {
        // ARRANGE //
        FeatureViewState featureViewState = new FeatureViewState();
        featureViewState.featureView(parameters.stored());

        // ACT //
        FeatureView effectiveView = featureViewState.effectiveFeatureView(parameters.availability());

        // ASSERT //
        assertEquals(parameters.expected(), effectiveView);
    }

    @Test
    void toggleAllFeatures__ignoredWhenVerboseUnavailable() {
        // ARRANGE //
        FeatureViewState featureViewState = new FeatureViewState();

        // ACT //
        featureViewState.toggleAllFeatures(FeatureAvailability.KEY_ONLY);

        // ASSERT //
        // Read with everything available, so that a change to the stored view would show.
        assertEquals(FeatureView.NONE, featureViewState.effectiveFeatureView(FeatureAvailability.BOTH));
    }

    @Test
    void toggleAllFeatures__showsThenHides() {
        // ARRANGE //
        FeatureViewState featureViewState = new FeatureViewState();

        // ACT + ASSERT //
        featureViewState.toggleAllFeatures(FeatureAvailability.BOTH);
        assertEquals(FeatureView.ALL, featureViewState.effectiveFeatureView(FeatureAvailability.BOTH));
        featureViewState.toggleAllFeatures(FeatureAvailability.BOTH);
        assertEquals(FeatureView.NONE, featureViewState.effectiveFeatureView(FeatureAvailability.BOTH));
    }

    @Test
    void toggleKeyFeatures__honorsClampFromStoredAllView() {
        // ARRANGE //
        // A stored ALL view clamps to KEY on a key-only sequence, so a single F must hide it rather than
        // perform a dead ALL -> KEY step.
        FeatureViewState featureViewState = new FeatureViewState();
        featureViewState.featureView(FeatureView.ALL);
        assertEquals(FeatureView.KEY, featureViewState.effectiveFeatureView(FeatureAvailability.KEY_ONLY));

        // ACT //
        featureViewState.toggleKeyFeatures(FeatureAvailability.KEY_ONLY);

        // ASSERT //
        assertEquals(FeatureView.NONE, featureViewState.effectiveFeatureView(FeatureAvailability.KEY_ONLY));
    }

    @Test
    void toggleKeyFeatures__ignoredWhenKeyUnavailable() {
        // ARRANGE //
        FeatureViewState featureViewState = new FeatureViewState();

        // ACT //
        featureViewState.toggleKeyFeatures(FeatureAvailability.VERBOSE_ONLY);

        // ASSERT //
        // Read with everything available, so that a change to the stored view would show.
        assertEquals(FeatureView.NONE, featureViewState.effectiveFeatureView(FeatureAvailability.BOTH));
    }

    @Test
    void toggleKeyFeatures__showsThenHides() {
        // ARRANGE //
        FeatureViewState featureViewState = new FeatureViewState();

        // ACT + ASSERT //
        featureViewState.toggleKeyFeatures(FeatureAvailability.KEY_ONLY);
        assertEquals(FeatureView.KEY, featureViewState.effectiveFeatureView(FeatureAvailability.KEY_ONLY));
        featureViewState.toggleKeyFeatures(FeatureAvailability.KEY_ONLY);
        assertEquals(FeatureView.NONE, featureViewState.effectiveFeatureView(FeatureAvailability.KEY_ONLY));
    }
}
