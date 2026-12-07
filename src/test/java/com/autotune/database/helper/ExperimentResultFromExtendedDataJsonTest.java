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
package com.autotune.database.helper;

import com.autotune.analyzer.recommendations.utils.RecommendationUtils;
import com.autotune.analyzer.serviceObjects.UpdateResultsAPIObject;
import com.autotune.analyzer.utils.AnalyzerConstants;
import com.autotune.common.data.metrics.AcceleratorMetricMetadata;
import com.autotune.common.data.metrics.Metric;
import com.autotune.common.data.metrics.MetricMetadataResults;
import com.autotune.common.data.metrics.MetricResults;
import com.autotune.common.data.result.ContainerData;
import com.autotune.common.data.result.ExperimentResultData;
import com.autotune.common.data.result.IntervalResults;
import com.autotune.common.data.result.NamespaceData;
import com.autotune.common.k8sObjects.K8sObject;
import com.autotune.database.table.KruizeResultsEntry;
import com.autotune.utils.MetricsConfig;
import com.google.gson.Gson;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The existing {@code RecommendationResultsLeanLoadTest} covers
 * {@code experimentResultFromResultEntry}. This PR's hydrate path reads
 * {@code extended_data} as text through {@code experimentResultFromExtendedDataJson}.
 */
class ExperimentResultFromExtendedDataJsonTest {
    private static final Gson GSON = new Gson();
    private static final String EXPERIMENT = "demo";
    private static final String CLUSTER = "cluster-a";
    private static final String CONTAINER = "tfb-server-0";
    private static final Timestamp START = Timestamp.from(Instant.parse("2026-01-15T00:00:00Z"));
    private static final Timestamp END = Timestamp.from(Instant.parse("2026-01-15T00:15:00Z"));

    @Test
    @DisplayName("container metrics from extended_data text match the old converter and the entry path")
    void containerFromExtendedDataJsonMatchesOldConverter() {
        KruizeResultsEntry stored = storedEntry(List.of(containerObject(containerWithUsageAndRequest())));
        String extendedDataJson = stored.getExtended_data().toString();

        ExperimentResultData fromJson = DBHelpers.Converters.KruizeObjectConverters
                .experimentResultFromExtendedDataJson(EXPERIMENT, CLUSTER, stored.getVersion(), START, END, extendedDataJson);
        ExperimentResultData fromEntry = DBHelpers.Converters.KruizeObjectConverters
                .experimentResultFromResultEntry(stored, CLUSTER);
        ExperimentResultData old = oldConverter(stored);

        assertNotNull(fromJson);
        assertMetric(fromJson, AnalyzerConstants.MetricName.cpuUsage, 0.12, "cores");
        assertMetric(fromJson, AnalyzerConstants.MetricName.cpuRequest, 2.1, "cores");
        assertEquals(metricAt(old, AnalyzerConstants.MetricName.cpuUsage).getAggregationInfoResult().getAvg(),
                metricAt(fromJson, AnalyzerConstants.MetricName.cpuUsage).getAggregationInfoResult().getAvg());
        assertEquals(metricAt(old, AnalyzerConstants.MetricName.cpuUsage).getAggregationInfoResult().getMin(),
                metricAt(fromJson, AnalyzerConstants.MetricName.cpuUsage).getAggregationInfoResult().getMin());
        assertEquals(metricAt(old, AnalyzerConstants.MetricName.cpuUsage).getAggregationInfoResult().getMax(),
                metricAt(fromJson, AnalyzerConstants.MetricName.cpuUsage).getAggregationInfoResult().getMax());
        assertEquals(metricAt(old, AnalyzerConstants.MetricName.cpuUsage).getAggregationInfoResult().getSum(),
                metricAt(fromJson, AnalyzerConstants.MetricName.cpuUsage).getAggregationInfoResult().getSum());
        assertEquals(metricAt(old, AnalyzerConstants.MetricName.cpuRequest).getAggregationInfoResult().getFormat(),
                metricAt(fromJson, AnalyzerConstants.MetricName.cpuRequest).getAggregationInfoResult().getFormat());
        assertEquals(metricAt(fromEntry, AnalyzerConstants.MetricName.cpuUsage).getAggregationInfoResult().getAvg(),
                metricAt(fromJson, AnalyzerConstants.MetricName.cpuUsage).getAggregationInfoResult().getAvg());
        assertEquals(EXPERIMENT, fromJson.getExperiment_name());
        assertEquals(CLUSTER, fromJson.getCluster_name());
        assertEquals(START, fromJson.getIntervalStartTime());
        assertEquals(END, fromJson.getIntervalEndTime());
    }

    @Test
    @DisplayName("namespace metrics from extended_data text match the old converter")
    void namespaceFromExtendedDataJsonMatchesOldConverter() {
        HashMap<AnalyzerConstants.MetricName, Metric> metrics = new HashMap<>();
        metrics.put(AnalyzerConstants.MetricName.namespaceCpuUsage, metric("""
                {"name":"namespaceCpuUsage","results":{"aggregation_info":{"sum":3.0,"avg":1.5,"format":"cores"}}}
                """));
        NamespaceData namespaceData = new NamespaceData("payments", null, metrics);
        HashMap<String, NamespaceData> namespaces = new HashMap<>();
        namespaces.put("payments", namespaceData);
        K8sObject k8sObject = new K8sObject();
        k8sObject.setNamespace("payments");
        k8sObject.setNamespaceDataMap(namespaces);

        KruizeResultsEntry stored = storedEntry(List.of(k8sObject));
        ExperimentResultData fromJson = DBHelpers.Converters.KruizeObjectConverters
                .experimentResultFromExtendedDataJson(EXPERIMENT, CLUSTER, stored.getVersion(), START, END,
                        stored.getExtended_data().toString());
        ExperimentResultData old = oldConverter(stored);

        assertNotNull(fromJson);
        MetricResults fromJsonMetric = namespaceMetric(fromJson);
        MetricResults oldMetric = namespaceMetric(old);
        assertEquals(1.5, fromJsonMetric.getAggregationInfoResult().getAvg());
        assertEquals(3.0, fromJsonMetric.getAggregationInfoResult().getSum());
        assertEquals("cores", fromJsonMetric.getAggregationInfoResult().getFormat());
        assertEquals(oldMetric.getAggregationInfoResult().getAvg(), fromJsonMetric.getAggregationInfoResult().getAvg());
        assertEquals(oldMetric.getAggregationInfoResult().getFormat(), fromJsonMetric.getAggregationInfoResult().getFormat());
    }

    @Test
    @DisplayName("unused jsonb fields are skipped and the kept metrics still parse")
    void unusedFieldsAreSkipped() {
        String json = """
                {"kubernetes_objects":[{"type":"deployment","name":"tfb-qrh-deployment","namespace":"default",
                "containers":{"tfb-server-0":{"container_name":"tfb-server-0","container_image_name":"kruize/tfb-db:1.15",
                "recommendations":{"ignored":true},"results":{"ignored":true},
                "metrics":{"cpuUsage":{"name":"cpuUsage","cycleDataMap":{},"trialSummaryResult":{},
                "results":{"aggregation_info":{"avg":0.42,"sum":0.42,"format":"cores"},
                "percentile_info":{},"percentile_results_available":false}}}}}}]}
                """;
        ExperimentResultData fromJson = DBHelpers.Converters.KruizeObjectConverters
                .experimentResultFromExtendedDataJson(EXPERIMENT, CLUSTER, "v2.0", START, END, json);
        assertMetric(fromJson, AnalyzerConstants.MetricName.cpuUsage, 0.42, "cores");
        assertEquals(0.42, metricAt(fromJson, AnalyzerConstants.MetricName.cpuUsage).getAggregationInfoResult().getSum());
    }

    @Test
    @DisplayName("a metric with no results fails the row with a clear message")
    void metricWithoutResultsFailsRow() {
        KruizeResultsEntry stored = storedEntry(List.of(containerObject(containerWithMetricWithoutResults())));
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> DBHelpers.Converters.KruizeObjectConverters.experimentResultFromExtendedDataJson(
                        EXPERIMENT, CLUSTER, stored.getVersion(), START, END, stored.getExtended_data().toString()));
        assertTrue(e.getMessage().contains("cpuUsage"), e.getMessage());
    }

    @Test
    @DisplayName("missing or empty extended_data is skipped")
    void missingExtendedDataReturnsNull() {
        assertNull(DBHelpers.Converters.KruizeObjectConverters
                .experimentResultFromExtendedDataJson(EXPERIMENT, CLUSTER, "v2.0", START, END, null));
        assertNull(DBHelpers.Converters.KruizeObjectConverters
                .experimentResultFromExtendedDataJson(EXPERIMENT, CLUSTER, "v2.0", START, END, ""));
        assertNull(DBHelpers.Converters.KruizeObjectConverters
                .experimentResultFromExtendedDataJson(EXPERIMENT, CLUSTER, "v2.0", START, END, "{}"));
    }

    @Test
    @DisplayName("an unexpected kubernetes_objects shape is not hydrated")
    void unexpectedKubernetesObjectsShapeIsNotHydrated() {
        // The stream parser falls back to Gson, which also rejects a non-array
        // kubernetes_objects value. loadRecommendationResultsOnto already catches
        // that exception and skips the row.
        String json = "{\"kubernetes_objects\":{\"not\":\"an-array\"}}";
        assertThrows(com.google.gson.JsonSyntaxException.class,
                () -> DBHelpers.Converters.KruizeObjectConverters
                        .experimentResultFromExtendedDataJson(EXPERIMENT, CLUSTER, "v2.0", START, END, json));
    }

    @Test
    @DisplayName("a non-accelerator metadata type falls back to Gson and still hydrates")
    void nonAcceleratorMetadataFallsBackToGsonAndHydrates() {
        // The stream parser only keeps accelerator metadata. Any other type is a
        // Fallback, and Gson's MetricMetadataAdapter then stores null metadata
        // while still hydrating the aggregation values.
        String json = """
                {"kubernetes_objects":[{"type":"deployment","name":"tfb-qrh-deployment","namespace":"default",
                "containers":{"tfb-server-0":{"container_name":"tfb-server-0","container_image_name":"kruize/tfb-db:1.15",
                "metrics":{"cpuUsage":{"name":"cpuUsage",
                "results":{"aggregation_info":{"avg":0.42,"sum":0.42,"format":"cores"},
                "metadata":{"type":"unknown-device","accelerator_model_name":"ignored"}}}}}}}]}
                """;
        assertThrows(ResultsExtendedDataStreamParser.Fallback.class,
                () -> ResultsExtendedDataStreamParser.parseKubernetesObjects(json));

        ExperimentResultData fromJson = DBHelpers.Converters.KruizeObjectConverters
                .experimentResultFromExtendedDataJson(EXPERIMENT, CLUSTER, "v2.0", START, END, json);
        assertNotNull(fromJson);
        assertMetric(fromJson, AnalyzerConstants.MetricName.cpuUsage, 0.42, "cores");
        assertEquals(0.42, metricAt(fromJson, AnalyzerConstants.MetricName.cpuUsage).getAggregationInfoResult().getSum());
        assertNull(metricAt(fromJson, AnalyzerConstants.MetricName.cpuUsage).getMetadata());
    }

    @Test
    @DisplayName("accelerator metadata is kept on the stream path")
    void acceleratorMetadataIsKeptOnTheStreamPath() {
        String json = """
                {"kubernetes_objects":[{"type":"deployment","name":"tfb-qrh-deployment","namespace":"default",
                "containers":{"tfb-server-0":{"container_name":"tfb-server-0","container_image_name":"kruize/tfb-db:1.15",
                "metrics":{"acceleratorCoreUsage":{"name":"acceleratorCoreUsage",
                "results":{"aggregation_info":{"avg":12.0,"max":40.0,"sum":12.0,"format":"cores"},
                "metadata":{"type":"accelerator","accelerator_model_name":"NVIDIA-A100-SXM4-40GB",
                "accelerator_profile_name":"3g.20gb","node":"node-1"}}}}}}}]}
                """;
        // parseKubernetesObjects throws Fallback when the stream path cannot
        // handle the row. No exception means this row stayed on the stream path.
        assertNotNull(ResultsExtendedDataStreamParser.parseKubernetesObjects(json));

        ExperimentResultData fromJson = DBHelpers.Converters.KruizeObjectConverters
                .experimentResultFromExtendedDataJson(EXPERIMENT, CLUSTER, "v2.0", START, END, json);
        assertNotNull(fromJson);
        assertMetric(fromJson, AnalyzerConstants.MetricName.acceleratorCoreUsage, 12.0, "cores");
        MetricResults metricResults = metricAt(fromJson, AnalyzerConstants.MetricName.acceleratorCoreUsage);
        assertTrue(metricResults.getMetadata() instanceof AcceleratorMetricMetadata);
        AcceleratorMetricMetadata metadata = (AcceleratorMetricMetadata) metricResults.getMetadata();
        assertEquals("NVIDIA-A100-SXM4-40GB", metadata.getModelName());
        assertEquals("3g.20gb", metadata.getProfileName());
        assertEquals("node-1", metadata.getNode());
        IntervalResults intervalResults = fromJson.getKubernetes_objects().get(0)
                .getContainerDataMap().get(CONTAINER).getResults().get(END);
        assertNotNull(intervalResults.getAcceleratorMetricResultHashMap());
        assertTrue(intervalResults.getAcceleratorMetricResultHashMap()
                .containsKey(AnalyzerConstants.MetricName.acceleratorCoreUsage));
    }

    @Test
    @DisplayName("an unknown metric key falls back to Gson and is not hydrated")
    void unknownMetricKeyFallsBackToGsonAndIsNotHydrated() {
        // The stream parser rejects unknown MetricName keys. Gson parses the
        // row, but attachContainerInterval then fails on MetricName.valueOf,
        // so the hydrate path does not return a result.
        String json = """
                {"kubernetes_objects":[{"type":"deployment","name":"tfb-qrh-deployment","namespace":"default",
                "containers":{"tfb-server-0":{"container_name":"tfb-server-0","container_image_name":"kruize/tfb-db:1.15",
                "metrics":{"notARealMetric":{"name":"notARealMetric",
                "results":{"aggregation_info":{"avg":0.42,"sum":0.42,"format":"cores"}}}}}}}]}
                """;
        assertThrows(ResultsExtendedDataStreamParser.Fallback.class,
                () -> ResultsExtendedDataStreamParser.parseKubernetesObjects(json));

        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class,
                () -> DBHelpers.Converters.KruizeObjectConverters
                        .experimentResultFromExtendedDataJson(EXPERIMENT, CLUSTER, "v2.0", START, END, json));
        assertTrue(exception.getMessage().contains("notARealMetric"));
    }

    @Test
    @DisplayName("a non-integer count falls back to Gson and is not hydrated")
    void nonIntegerCountFallsBackToGsonAndIsNotHydrated() {
        // readNullableCount requires an int. Gson's Integer adapter also
        // rejects 3.5, so the fallback does not hydrate the row.
        String json = """
                {"kubernetes_objects":[{"type":"deployment","name":"tfb-qrh-deployment","namespace":"default",
                "containers":{"tfb-server-0":{"container_name":"tfb-server-0","container_image_name":"kruize/tfb-db:1.15",
                "metrics":{"cpuUsage":{"name":"cpuUsage",
                "results":{"aggregation_info":{"avg":0.42,"sum":0.42,"count":3.5,"format":"cores"}}}}}}}]}
                """;
        assertThrows(ResultsExtendedDataStreamParser.Fallback.class,
                () -> ResultsExtendedDataStreamParser.parseKubernetesObjects(json));

        assertThrows(com.google.gson.JsonSyntaxException.class,
                () -> DBHelpers.Converters.KruizeObjectConverters
                        .experimentResultFromExtendedDataJson(EXPERIMENT, CLUSTER, "v2.0", START, END, json));
    }

    @Test
    @DisplayName("jvm_metadata is kept on the stream path")
    void jvmMetadataIsKeptOnTheStreamPath() {
        // RecommendationUtils.getJvmMetricMetadataFromFilteredResults reads
        // version, runtime and vendor from jvmInfo (or jvmInfoTotal) metric
        // metadata on the interval results map.
        String json = """
                {"kubernetes_objects":[{"type":"deployment","name":"tfb-qrh-deployment","namespace":"default",
                "containers":{"tfb-server-0":{"container_name":"tfb-server-0","container_image_name":"kruize/tfb-db:1.15",
                "metrics":{"jvmInfo":{"name":"jvmInfo",
                "results":{"aggregation_info":{"avg":1.0,"sum":1.0,"format":""},
                "jvm_metadata":{"version":"17.0.9","runtime":"OpenJDK Runtime Environment","vendor":"Eclipse Adoptium"}}}}}}}]}
                """;
        // parseKubernetesObjects throws Fallback when the stream path cannot
        // handle the row. No exception means this row stayed on the stream path.
        assertNotNull(ResultsExtendedDataStreamParser.parseKubernetesObjects(json));

        ExperimentResultData fromJson = DBHelpers.Converters.KruizeObjectConverters
                .experimentResultFromExtendedDataJson(EXPERIMENT, CLUSTER, "v2.0", START, END, json);
        assertNotNull(fromJson);
        IntervalResults intervalResults = fromJson.getKubernetes_objects().get(0)
                .getContainerDataMap().get(CONTAINER).getResults().get(END);
        assertNotNull(intervalResults);
        assertNotNull(intervalResults.getMetricResultsMap().get(AnalyzerConstants.MetricName.jvmInfo));

        MetricMetadataResults metadata = RecommendationUtils
                .getJvmMetricMetadataFromFilteredResults(
                        fromJson.getKubernetes_objects().get(0).getContainerDataMap().get(CONTAINER).getResults());
        assertNotNull(metadata);
        assertEquals("17.0.9", metadata.getVersion());
        assertEquals("OpenJDK Runtime Environment", metadata.getRuntime());
        assertEquals("Eclipse Adoptium", metadata.getVendor());
    }

    @AfterEach
    void resetFallbackWarnRateLimit() {
        ResultsExtendedDataStreamParser.resetWarnRateLimit();
    }

    private static double fallbackCount(String reason) {
        return MetricsConfig.streamParserFallbackCounter(reason).count();
    }

    private static double[] fallbackCounts() {
        return MetricsConfig.STREAM_PARSER_FALLBACK_REASONS.stream()
                .mapToDouble(ExperimentResultFromExtendedDataJsonTest::fallbackCount).toArray();
    }

    /** Asserts that exactly one reason counter went up by one since {@code before}. */
    private static void assertOnlyReasonIncremented(double[] before, String expectedReason) {
        double[] after = fallbackCounts();
        for (int i = 0; i < after.length; i++) {
            String reason = MetricsConfig.STREAM_PARSER_FALLBACK_REASONS.get(i);
            assertEquals(reason.equals(expectedReason) ? before[i] + 1 : before[i], after[i], "counter for " + reason);
        }
    }

    private static String cpuUsageJson(String containerNameValue, String aggregationInfo, String extraResults) {
        return """
                {"kubernetes_objects":[{"type":"deployment","name":"tfb-qrh-deployment","namespace":"default",
                "containers":{"tfb-server-0":{"container_name":%s,"container_image_name":"kruize/tfb-db:1.15",
                "metrics":{"cpuUsage":{"name":"cpuUsage",
                "results":{"aggregation_info":%s%s}}}}}}]}
                """.formatted(containerNameValue, aggregationInfo, extraResults);
    }

    @Test
    @DisplayName("an unknown metric key increments the unknown_metric counter once")
    void unknownMetricKeyIncrementsUnknownMetricCounter() {
        String json = cpuUsageJson("\"tfb-server-0\"", "{\"avg\":0.42,\"sum\":0.42,\"format\":\"cores\"}", "")
                .replace("\"cpuUsage\"", "\"notARealMetric\"");
        double[] before = fallbackCounts();
        assertThrows(IllegalArgumentException.class, () -> DBHelpers.Converters.KruizeObjectConverters
                .experimentResultFromExtendedDataJson(EXPERIMENT, CLUSTER, "v2.0", START, END, json));
        assertOnlyReasonIncremented(before, "unknown_metric");
    }

    @Test
    @DisplayName("an unsupported metadata type increments the unsupported_metadata counter once")
    void unsupportedMetadataIncrementsUnsupportedMetadataCounter() {
        String json = cpuUsageJson("\"tfb-server-0\"", "{\"avg\":0.42,\"sum\":0.42,\"format\":\"cores\"}",
                ",\"metadata\":{\"type\":\"unknown-device\"}");
        double[] before = fallbackCounts();
        assertNotNull(DBHelpers.Converters.KruizeObjectConverters
                .experimentResultFromExtendedDataJson(EXPERIMENT, CLUSTER, "v2.0", START, END, json));
        assertOnlyReasonIncremented(before, "unsupported_metadata");
    }

    @Test
    @DisplayName("a non-integer count increments the invalid_number counter once")
    void nonIntegerCountIncrementsInvalidNumberCounter() {
        String json = cpuUsageJson("\"tfb-server-0\"", "{\"avg\":0.42,\"count\":3.5,\"format\":\"cores\"}", "");
        double[] before = fallbackCounts();
        assertThrows(com.google.gson.JsonSyntaxException.class, () -> DBHelpers.Converters.KruizeObjectConverters
                .experimentResultFromExtendedDataJson(EXPERIMENT, CLUSTER, "v2.0", START, END, json));
        assertOnlyReasonIncremented(before, "invalid_number");
    }

    @Test
    @DisplayName("a quoted aggregation number increments invalid_number and Gson still hydrates it")
    void quotedAggregationNumberIncrementsInvalidNumberCounter() {
        String json = cpuUsageJson("\"tfb-server-0\"", "{\"avg\":\"0.42\",\"sum\":0.42,\"format\":\"cores\"}", "");
        double[] before = fallbackCounts();
        ExperimentResultData fromJson = DBHelpers.Converters.KruizeObjectConverters
                .experimentResultFromExtendedDataJson(EXPERIMENT, CLUSTER, "v2.0", START, END, json);
        assertNotNull(fromJson);
        assertMetric(fromJson, AnalyzerConstants.MetricName.cpuUsage, 0.42, "cores");
        assertOnlyReasonIncremented(before, "invalid_number");
    }

    @Test
    @DisplayName("an unexpected kubernetes_objects shape increments the unexpected_shape counter once")
    void unexpectedShapeIncrementsUnexpectedShapeCounter() {
        String json = "{\"kubernetes_objects\":{\"not\":\"an-array\"}}";
        double[] before = fallbackCounts();
        assertThrows(com.google.gson.JsonSyntaxException.class, () -> DBHelpers.Converters.KruizeObjectConverters
                .experimentResultFromExtendedDataJson(EXPERIMENT, CLUSTER, "v2.0", START, END, json));
        assertOnlyReasonIncremented(before, "unexpected_shape");
    }

    @Test
    @DisplayName("a non-Fallback exception inside the parser is parser_error and still falls back to Gson")
    void unexpectedParserExceptionIsParserErrorAndFallsBackToGson() {
        // JsonReader.nextString() throws IllegalStateException for a boolean token. That is not a
        // deliberate Fallback. Gson's String adapter accepts a boolean, so the row still hydrates.
        String json = cpuUsageJson("true", "{\"avg\":0.42,\"sum\":0.42,\"format\":\"cores\"}", "");
        ResultsExtendedDataStreamParser.Fallback fallback = assertThrows(ResultsExtendedDataStreamParser.Fallback.class,
                () -> ResultsExtendedDataStreamParser.parseKubernetesObjects(json));
        assertEquals(ResultsExtendedDataStreamParser.Reason.PARSER_ERROR, fallback.reason());
        assertTrue(fallback.getCause() instanceof IllegalStateException);

        double[] before = fallbackCounts();
        ExperimentResultData fromJson = DBHelpers.Converters.KruizeObjectConverters
                .experimentResultFromExtendedDataJson(EXPERIMENT, CLUSTER, "v2.0", START, END, json);
        assertNotNull(fromJson);
        assertMetric(fromJson, AnalyzerConstants.MetricName.cpuUsage, 0.42, "cores");
        assertEquals("true", fromJson.getKubernetes_objects().get(0).getContainerDataMap().get(CONTAINER).getContainer_name());
        assertOnlyReasonIncremented(before, "parser_error");
    }

    @Test
    @DisplayName("a bare NullPointerException is counted as parser_error")
    void nullPointerExceptionIsCountedAsParserError() {
        double[] before = fallbackCounts();
        ResultsExtendedDataStreamParser.recordFallback(new NullPointerException("boom"), EXPERIMENT, END);
        assertOnlyReasonIncremented(before, "parser_error");
    }

    @Test
    @DisplayName("reason tags are a fixed set and an unknown reason maps to parser_error")
    void reasonTagsAreFixedAndBounded() {
        assertEquals(5, MetricsConfig.STREAM_PARSER_FALLBACK_REASONS.size());
        for (ResultsExtendedDataStreamParser.Reason reason : ResultsExtendedDataStreamParser.Reason.values()) {
            assertTrue(MetricsConfig.STREAM_PARSER_FALLBACK_REASONS.contains(reason.tagValue()));
        }
        assertEquals(MetricsConfig.streamParserFallbackCounter("parser_error").getId(),
                MetricsConfig.streamParserFallbackCounter("raw message: /some/path 123").getId());
        assertEquals(5, MetricsConfig.meterRegistry().find(MetricsConfig.STREAM_PARSER_FALLBACK_METRIC).counters().size());
    }

    @Test
    @DisplayName("only one fallback WARN is logged per interval, using an injected clock")
    void warnIsRateLimitedPerInterval() {
        AtomicLong now = new AtomicLong(1_000_000_000L);
        ResultsExtendedDataStreamParser.resetWarnRateLimit();
        ResultsExtendedDataStreamParser.nanoClock = now::get;
        long interval = TimeUnit.MINUTES.toNanos(ResultsExtendedDataStreamParser.WARN_INTERVAL_MINUTES);
        ResultsExtendedDataStreamParser.Fallback fallback = new ResultsExtendedDataStreamParser.Fallback("x");

        assertTrue(ResultsExtendedDataStreamParser.recordFallback(fallback, EXPERIMENT, END), "first fallback warns");
        assertFalse(ResultsExtendedDataStreamParser.recordFallback(fallback, EXPERIMENT, END), "same instant is DEBUG");
        now.addAndGet(interval - 1);
        assertFalse(ResultsExtendedDataStreamParser.recordFallback(fallback, EXPERIMENT, END), "just inside the interval is DEBUG");
        now.addAndGet(1);
        assertTrue(ResultsExtendedDataStreamParser.recordFallback(fallback, EXPERIMENT, END), "interval elapsed warns again");
        now.addAndGet(1);
        assertFalse(ResultsExtendedDataStreamParser.recordFallback(fallback, EXPERIMENT, END), "window restarts after a WARN");
    }

    @Test
    @DisplayName("concurrent fallbacks in the same instant produce exactly one WARN")
    void concurrentFallbacksWarnOnce() throws Exception {
        ResultsExtendedDataStreamParser.resetWarnRateLimit();
        ResultsExtendedDataStreamParser.nanoClock = () -> 5_000_000_000L;
        int threads = 8;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch go = new CountDownLatch(1);
        AtomicInteger warned = new AtomicInteger();
        try {
            for (int i = 0; i < threads; i++) {
                pool.submit(() -> {
                    ready.countDown();
                    go.await();
                    if (ResultsExtendedDataStreamParser.recordFallback(
                            new ResultsExtendedDataStreamParser.Fallback("x"), EXPERIMENT, END)) {
                        warned.incrementAndGet();
                    }
                    return null;
                });
            }
            assertTrue(ready.await(10, TimeUnit.SECONDS));
            go.countDown();
        } finally {
            pool.shutdown();
            assertTrue(pool.awaitTermination(10, TimeUnit.SECONDS));
        }
        assertEquals(1, warned.get());
    }

    private static ExperimentResultData oldConverter(KruizeResultsEntry stored) {
        List<UpdateResultsAPIObject> apiObjects = DBHelpers.Converters.KruizeObjectConverters
                .convertResultEntryToUpdateResultsAPIObject(List.of(stored));
        UpdateResultsAPIObject apiObject = apiObjects.get(0);
        com.autotune.analyzer.kruizeObject.KruizeObject kruizeObject =
                new com.autotune.analyzer.kruizeObject.KruizeObject();
        kruizeObject.setClusterName(CLUSTER);
        apiObject.setKruizeObject(kruizeObject);
        return com.autotune.analyzer.serviceObjects.Converters.KruizeObjectConverters
                .convertUpdateResultsAPIObjToExperimentResultData(apiObject);
    }

    private static void assertMetric(ExperimentResultData data, AnalyzerConstants.MetricName name, double avg, String format) {
        MetricResults metricResults = metricAt(data, name);
        assertNotNull(metricResults);
        assertEquals(avg, metricResults.getAggregationInfoResult().getAvg());
        assertEquals(format, metricResults.getAggregationInfoResult().getFormat());
    }

    private static MetricResults metricAt(ExperimentResultData data, AnalyzerConstants.MetricName name) {
        ContainerData containerData = data.getKubernetes_objects().get(0).getContainerDataMap().get(CONTAINER);
        assertNotNull(containerData.getResults());
        IntervalResults intervalResults = containerData.getResults().get(END);
        assertNotNull(intervalResults);
        return intervalResults.getMetricResultsMap().get(name);
    }

    private static MetricResults namespaceMetric(ExperimentResultData data) {
        NamespaceData namespaceData = data.getKubernetes_objects().get(0).getNamespaceDataMap().get("payments");
        IntervalResults intervalResults = namespaceData.getResults().get(END);
        assertNotNull(intervalResults);
        return intervalResults.getMetricResultsMap().get(AnalyzerConstants.MetricName.namespaceCpuUsage);
    }

    private static KruizeResultsEntry storedEntry(List<K8sObject> kubernetesObjects) {
        ExperimentResultData experimentResultData = new ExperimentResultData();
        experimentResultData.setVersion("v2.0");
        experimentResultData.setExperiment_name(EXPERIMENT);
        experimentResultData.setCluster_name(CLUSTER);
        experimentResultData.setIntervalStartTime(START);
        experimentResultData.setIntervalEndTime(END);
        experimentResultData.setKubernetes_objects(kubernetesObjects);
        KruizeResultsEntry stored = DBHelpers.Converters.KruizeObjectConverters
                .convertExperimentResultToExperimentResultsTable(experimentResultData);
        assertNotNull(stored);
        assertNotNull(stored.getExtended_data());
        return stored;
    }

    private static ContainerData containerWithUsageAndRequest() {
        HashMap<AnalyzerConstants.MetricName, Metric> metrics = new HashMap<>();
        metrics.put(AnalyzerConstants.MetricName.cpuUsage, metric("""
                {"name":"cpuUsage","results":{"aggregation_info":{"min":0.54,"max":0.94,"sum":0.52,"avg":0.12,"format":"cores"}}}
                """));
        metrics.put(AnalyzerConstants.MetricName.cpuRequest, metric("""
                {"name":"cpuRequest","results":{"aggregation_info":{"sum":3.4,"avg":2.1,"format":"cores"}}}
                """));
        return new ContainerData(CONTAINER, "kruize/tfb-db:1.15", null, metrics);
    }

    private static ContainerData containerWithMetricWithoutResults() {
        HashMap<AnalyzerConstants.MetricName, Metric> metrics = new HashMap<>();
        metrics.put(AnalyzerConstants.MetricName.cpuUsage, metric("{\"name\":\"cpuUsage\"}"));
        return new ContainerData(CONTAINER, "kruize/tfb-db:1.15", null, metrics);
    }

    private static Metric metric(String json) {
        return GSON.fromJson(json, Metric.class);
    }

    private static K8sObject containerObject(ContainerData containerData) {
        K8sObject k8sObject = new K8sObject("tfb-qrh-deployment", "deployment", "default");
        HashMap<String, ContainerData> containers = new HashMap<>();
        containers.put(CONTAINER, containerData);
        k8sObject.setContainerDataMap(containers);
        return k8sObject;
    }
}
