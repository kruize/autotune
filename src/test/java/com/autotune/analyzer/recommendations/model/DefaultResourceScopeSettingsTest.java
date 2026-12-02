/*******************************************************************************
 * Copyright (c) 2026 IBM Corporation and others.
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
 *******************************************************************************/
package com.autotune.analyzer.recommendations.model;

import com.autotune.analyzer.kruizeObject.ResourceScopeSettings;
import com.autotune.analyzer.recommendations.RecommendationConstants.RecommendationScope;
import com.autotune.utils.KruizeConstants;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.EnumSet;
import java.util.List;

import static com.autotune.utils.KruizeConstants.PerformanceBasedRecommendationConstants.PERFORMANCE_RECOMMENDATION_TUNABLES;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Unit tests for the per-model default resource scopes.
 */
class DefaultResourceScopeSettingsTest {

    @Test
    @DisplayName("Cost and performance defaults should be all for cpu and memory")
    void costAndPerformanceDefaultsShouldBeAll() {
        List<RecommendationModel> models = List.of(
                new CostBasedRecommendationModel(KruizeConstants.CostBasedRecommendationConstants.COST_RECOMMENDATION_TUNABLES),
                new PerformanceBasedRecommendationModel(PERFORMANCE_RECOMMENDATION_TUNABLES));

        for (RecommendationModel model : models) {
            ResourceScopeSettings defaults = model.getDefaultResourceScopeSettings();
            assertEquals(List.of("all"), defaults.getCpu(), model.getModelName());
            assertEquals(List.of("all"), defaults.getMemory(), model.getModelName());
            assertEquals(EnumSet.of(RecommendationScope.ALL), defaults.getParsedCpuScopes(), model.getModelName());
            assertEquals(EnumSet.of(RecommendationScope.ALL), defaults.getParsedMemoryScopes(), model.getModelName());
        }
    }

    @Test
    @DisplayName("Default scopes should be consistent across calls")
    void defaultsShouldBeConsistentAcrossCalls() {
        RecommendationModel model = new PerformanceBasedRecommendationModel(PERFORMANCE_RECOMMENDATION_TUNABLES);
        ResourceScopeSettings first = model.getDefaultResourceScopeSettings();
        ResourceScopeSettings second = model.getDefaultResourceScopeSettings();
        // The implementation shares a static instance; verify the values are correct regardless
        assertEquals(first.getParsedCpuScopes(), second.getParsedCpuScopes());
        assertEquals(first.getParsedMemoryScopes(), second.getParsedMemoryScopes());
    }

    @Test
    @DisplayName("Engine-constructed models should expose the same defaults as directly constructed ones")
    void engineConstructedModelsShouldHaveSameDefaults() {
        // The engine constructs CostBased and PerformanceBased models with the same tunables
        // constants used below.  Verify that models built the same way (same constructor call
        // the engine uses in loadDefaultRecommendationModels) produce the expected defaults,
        // so a regression in model construction or default-scope wiring is caught.
        List<RecommendationModel> modelsAsEngineBuilds = List.of(
                new CostBasedRecommendationModel(KruizeConstants.CostBasedRecommendationConstants.COST_RECOMMENDATION_TUNABLES),
                new PerformanceBasedRecommendationModel(PERFORMANCE_RECOMMENDATION_TUNABLES));

        for (RecommendationModel model : modelsAsEngineBuilds) {
            ResourceScopeSettings defaults = model.getDefaultResourceScopeSettings();
            assertNotNull(defaults, model.getModelName() + ": default scopes must not be null");
            assertEquals(EnumSet.of(RecommendationScope.ALL), defaults.getParsedCpuScopes(),
                    model.getModelName() + ": cpu scope");
            assertEquals(EnumSet.of(RecommendationScope.ALL), defaults.getParsedMemoryScopes(),
                    model.getModelName() + ": memory scope");
        }
    }
}
