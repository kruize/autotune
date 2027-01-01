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
    @DisplayName("term with no paired model -> no model is auto-paired (model settings stay null)")
    void unpairedTermDoesNotGenerateModel() throws Exception {
        RecommendationSettings result = pair(new ArrayList<>(List.of("short")), null);
        assertNull(result.getModelSettings());
    }



    /**
     * Guard: pairing only applies when exactly ONE term is given.
     * Input:  terms = [flex, short], models = none
     * Why:    with multiple terms the user's intent is ambiguous, so we must not guess a model.
     *         The "size() == 1" check in pairTermWithModel prevents auto-generation.
     * Expect: ModelSettings stays null (the downstream default models apply instead).
     */
    @Test
    @DisplayName("flex + short with no models -> no model is auto-paired (exactly one term required)")
    void flexWithOtherTermsDoesNotPair() throws Exception {
        RecommendationSettings result = pair(
                new ArrayList<>(List.of("flex", "short")), null);
        assertNull(result.getModelSettings());
    }

    /**
     * Mirror of the test above for the model -> term direction.
     * Input:  terms = none, models = [stability, cost]
     * Why:    more than one model means the user made an explicit multi-model choice,
     *         so "flex" must not be injected as a term.
     * Expect: TermSettings stays null.
     */
    @Test
    @DisplayName("stability + cost with no terms -> no term is auto-paired (exactly one model required)")
    void stabilityWithOtherModelsDoesNotPair() throws Exception {
        RecommendationSettings result = pair(
                null, new ArrayList<>(List.of("stability", "cost")));
        assertNull(result.getTermSettings());
    }

    /**
     * Guard: only models that appear in TERM_TO_PAIRED_MODEL trigger term generation.
     * Input:  terms = none, models = [cost]
     * Why:    "cost" is not the paired model of any term, so the reverse lookup finds no match.
     *         Otherwise every single-model request would get a term added.
     * Expect: TermSettings stays null.
     */
    @Test
    @DisplayName("cost-only with no terms -> no term is auto-paired (cost has no paired term)")
    void costOnlyDoesNotGenerateFlex() throws Exception {
        RecommendationSettings result = pair(null, new ArrayList<>(List.of("cost")));
        assertNull(result.getTermSettings());
    }

    /**
     * Guard: user input always wins when both sides are supplied.
     * Input:  terms = [flex], models = [stability] (the exact pair, given explicitly)
     * Why:    neither noModels nor noTerms is true, so neither branch runs. This checks the method
     *         does not duplicate the entry (e.g. [stability, stability]) or replace the lists.
     * Expect: terms == [flex] and models == [stability], unchanged.
     */
    @Test
    @DisplayName("explicit flex + stability -> left unchanged")
    void explicitFlexAndStabilityUnchanged() throws Exception {
        RecommendationSettings result = pair(
                new ArrayList<>(List.of("flex")),
                new ArrayList<>(List.of("stability")));
        assertEquals(List.of("flex"), result.getTermSettings().getTerms());
        assertEquals(List.of("stability"), result.getModelSettings().getModels());
    }

    /**
     * Guard: an experiment with no recommendation_settings at all must be a safe no-op.
     * Input:  KruizeObject.getRecommendation_settings() returns null (mocked directly, because the
     *         pair(...) helper always builds non-null settings).
     * Why:    covers the early "if (null == settings) return;" so no NPE is thrown when the
     *         experiment was created without recommendation settings.
     * Expect: no exception, and setRecommendation_settings(...) is never called.
     *         The final assertNull only confirms the stub; the verify(never()) is the real check.
     */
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
