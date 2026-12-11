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
package com.autotune.analyzer.recommendations.engine;

import com.autotune.analyzer.kruizeObject.KruizeObject;
import com.autotune.analyzer.kruizeObject.ModelSettings;
import com.autotune.analyzer.kruizeObject.RecommendationSettings;
import com.autotune.analyzer.kruizeObject.TermSettings;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Unit tests for RecommendationEngine.pairTermWithModel (flex <-> stability auto-pairing).
 */
class RecommendationEnginePairTermWithModelTest {

    private RecommendationEngine engine;
    private Method pairTermWithModel;

    @BeforeEach
    void setup() throws Exception {
        engine = new RecommendationEngine("test-exp", null, null);
        pairTermWithModel = RecommendationEngine.class.getDeclaredMethod("pairTermWithModel", KruizeObject.class);
        pairTermWithModel.setAccessible(true);
    }

    private RecommendationSettings pair(List<String> terms, List<String> models) throws Exception {
        RecommendationSettings settings = new RecommendationSettings();
        if (null != terms) {
            TermSettings termSettings = new TermSettings();
            termSettings.setTerms(terms);
            settings.setTermSettings(termSettings);
        }
        if (null != models) {
            ModelSettings modelSettings = new ModelSettings();
            modelSettings.setModels(models);
            settings.setModelSettings(modelSettings);
        }
        KruizeObject kruizeObject = mock(KruizeObject.class);
        when(kruizeObject.getRecommendation_settings()).thenReturn(settings);
        pairTermWithModel.invoke(engine, kruizeObject);
        return settings;
    }

    @Test
    @DisplayName("flex term with no model settings -> stability model is generated")
    void flexWithNoModelsGeneratesStability() throws Exception {
        RecommendationSettings result = pair(new ArrayList<>(List.of("flex")), null);
        assertEquals(List.of("stability"), result.getModelSettings().getModels());
    }

    @Test
    @DisplayName("flex term with empty models list -> stability model is generated")
    void flexWithEmptyModelsGeneratesStability() throws Exception {
        RecommendationSettings result = pair(new ArrayList<>(List.of("flex")), new ArrayList<>());
        assertEquals(List.of("stability"), result.getModelSettings().getModels());
    }

    @Test
    @DisplayName("stability model with no term settings -> flex term is generated")
    void stabilityWithNoTermsGeneratesFlex() throws Exception {
        RecommendationSettings result = pair(null, new ArrayList<>(List.of("stability")));
        assertEquals(List.of("flex"), result.getTermSettings().getTerms());
    }

    @Test
    @DisplayName("stability model with empty terms list -> flex term is generated")
    void stabilityWithEmptyTermsGeneratesFlex() throws Exception {
        RecommendationSettings result = pair(new ArrayList<>(), new ArrayList<>(List.of("stability")));
        assertEquals(List.of("flex"), result.getTermSettings().getTerms());
    }

    @Test
    @DisplayName("user-specified terms and models are left untouched")
    void bothSpecifiedAreUnchanged() throws Exception {
        RecommendationSettings result = pair(new ArrayList<>(List.of("flex")), new ArrayList<>(List.of("cost")));
        assertEquals(List.of("flex"), result.getTermSettings().getTerms());
        assertEquals(List.of("cost"), result.getModelSettings().getModels());
    }

    @Test
    @DisplayName("term with no paired model -> nothing is generated")
    void unpairedTermGeneratesNothing() throws Exception {
        RecommendationSettings result = pair(new ArrayList<>(List.of("short")), null);
        assertNull(result.getModelSettings());
    }

    // Case-sensitivity coverage is tracked separately in
    // https://github.com/kruize/autotune/issues/2171

    @Test
    @DisplayName("flex + short with no models -> nothing is generated (size must be 1)")
    void flexWithOtherTermsDoesNotPair() throws Exception {
        RecommendationSettings result = pair(
                new ArrayList<>(List.of("flex", "short")), null);
        assertNull(result.getModelSettings());
    }

    @Test
    @DisplayName("stability + cost with no terms -> nothing is generated (size must be 1)")
    void stabilityWithOtherModelsDoesNotPair() throws Exception {
        RecommendationSettings result = pair(
                null, new ArrayList<>(List.of("stability", "cost")));
        assertNull(result.getTermSettings());
    }

    @Test
    @DisplayName("cost-only with no terms -> nothing is generated")
    void costOnlyDoesNotGenerateFlex() throws Exception {
        RecommendationSettings result = pair(null, new ArrayList<>(List.of("cost")));
        assertNull(result.getTermSettings());
    }

    @Test
    @DisplayName("explicit flex + stability -> left unchanged")
    void explicitFlexAndStabilityUnchanged() throws Exception {
        RecommendationSettings result = pair(
                new ArrayList<>(List.of("flex")),
                new ArrayList<>(List.of("stability")));
        assertEquals(List.of("flex"), result.getTermSettings().getTerms());
        assertEquals(List.of("stability"), result.getModelSettings().getModels());
    }

    @Test
    @DisplayName("null recommendation_settings -> no-op")
    void nullSettingsIsNoOp() throws Exception {
        KruizeObject kruizeObject = mock(KruizeObject.class);
        when(kruizeObject.getRecommendation_settings()).thenReturn(null);
        pairTermWithModel.invoke(engine, kruizeObject);
        // Getter stays stubbed to null; assert the method never mutates settings instead.
        verify(kruizeObject, never()).setRecommendation_settings(any());
        assertNull(kruizeObject.getRecommendation_settings());
    }
}
