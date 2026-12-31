package com.autotune.utils;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.binder.jvm.JvmGcMetrics;
import io.micrometer.core.instrument.binder.jvm.JvmMemoryMetrics;
import io.micrometer.core.instrument.binder.system.ProcessorMetrics;
import io.micrometer.core.instrument.config.NamingConvention;
import io.micrometer.core.instrument.Clock;
import io.micrometer.prometheusmetrics.PrometheusConfig;
import io.micrometer.prometheusmetrics.PrometheusMeterRegistry;
import io.prometheus.metrics.model.registry.PrometheusRegistry;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

public class MetricsConfig {

    public static Timer timerPOSTRecommendations, timerGETRecommendations;
    public static Timer timerListRec, timerListExp, timerCreateExp, timerUpdateResults, timerUpdateRecomendations;
    public static Timer timerLoadRecExpName, timerLoadResultsExpName, timerLoadRecommendationResultRows, timerLoadExpName, timerLoadRecExpNameDate, timerLoadBulkJobId, timerUpdateBulkJobId,  timerBoxPlots, timerUpdateExpDate;
    public static Timer timerLoadAllRec, timerLoadAllExp, timerLoadAllResults;
    public static Timer timerAddRecDB, timerAddResultsDB, timerAddExpDB, timerAddBulkResultsDB, timerSaveBulkJobDB, timerAddBulkJob;
    public static Timer timerAddPerfProfileDB, timerLoadPerfProfileName, timerLoadAllPerfProfiles;
    public static Timer timerAddMetadataProfileDB, timerLoadMetadataProfileName, timerLoadAllMetadataProfiles, timerUpdateMetadataProfileDB;
    public static Timer timerAddLayerDB, timerLoadAllLayers, timerLoadLayerByName;
    public static Timer timerImportMetadata, timerGetMetadata;
    public static Timer timerJobStatus, timerCreateBulkJob, timerGetExpMap, timerCreateBulkExp, timerGenerateBulkRec, timerRunJob;
    public static Counter timerKruizeNotifications , timerBulkJobs;
    public static Timer.Builder timerBListRec, timerBListExp, timerBCreateExp, timerBUpdateResults, timerBUpdateRecommendations, timerBUpdateExpDate;
    public static Timer.Builder timerBPOSTRecommendations, timerBGETRecommendations;
    public static Timer.Builder timerBLoadRecExpName, timerBLoadResultsExpName, timerBLoadRecommendationResultRows, timerBLoadExpName, timerBLoadRecExpNameDate, timerBBoxPlots;
    public static Timer.Builder timerBLoadAllRec, timerBLoadAllExp, timerBLoadAllResults;
    public static Timer.Builder timerBAddRecDB, timerBAddResultsDB, timerBAddExpDB, timerBAddBulkResultsDB, timerBLoadBulkJobId, timerBUpdateBulkJobId, timerBSaveBulkJobDB, timerBaddBulkJob;
    public static Timer.Builder timerBAddPerfProfileDB, timerBLoadPerfProfileName, timerBLoadAllPerfProfiles, timerBUpdatePerfProfileDB;
    public static Counter.Builder timerBKruizeNotifications, timerBBulkJobs;
    public static PrometheusMeterRegistry meterRegistry;
    public static Timer timerListDS, timerImportDSMetadata, timerListDSMetadata;
    public static Timer.Builder timerBListDS, timerBImportDSMetadata, timerBListDSMetadata;
    public static Timer.Builder timerBImportMetadata, timerBGetMetadata;
    public static Timer.Builder timerBJobStatus, timerBCreateBulkJob, timerBGetExpMap, timerBCreateBulkExp, timerBGenerateBulkRec, timerBRunJob;
    public static Timer.Builder timerBAddMetadataProfileDB, timerBLoadMetadataProfileName, timerBLoadAllMetadataProfiles, timerBUpdateMetadataProfileDB;
    public static Timer timerUpdateMetadataProfile;
    public static Timer.Builder timerBUpdateMetadataProfile;
    public static Timer timerUpdatePerfProfile;
    public static Timer.Builder timerBUpdatePerfProfile;
    public static Timer.Builder timerBAddLayerDB, timerBLoadAllLayers, timerBLoadLayerByName;

    private static MetricsConfig INSTANCE;
    public String API_METRIC_DESC = "Time taken for Kruize APIs";
    public String DB_METRIC_DESC = "Time taken for KruizeDB methods";
    public String METHOD_METRIC_DESC = "Time taken for Kruize methods";
    public static final AtomicInteger activeJobs = new AtomicInteger(0);

    /**
     * Counts rows where the extended_data stream parser fell back to Gson, tagged by a small fixed
     * set of {@code reason} values. Raw exception messages are never used as tag values.
     */
    public static final String STREAM_PARSER_FALLBACK_METRIC = "kruizeDBStreamParserFallback";
    public static final String STREAM_PARSER_FALLBACK_METRIC_DESC = "Number of kruize_results extended_data rows where the stream parser fell back to Gson";
    public static final String STREAM_PARSER_FALLBACK_REASON_UNEXPECTED_SHAPE = "unexpected_shape";
    public static final String STREAM_PARSER_FALLBACK_REASON_UNKNOWN_METRIC = "unknown_metric";
    public static final String STREAM_PARSER_FALLBACK_REASON_UNSUPPORTED_METADATA = "unsupported_metadata";
    public static final String STREAM_PARSER_FALLBACK_REASON_INVALID_NUMBER = "invalid_number";
    public static final String STREAM_PARSER_FALLBACK_REASON_PARSER_ERROR = "parser_error";
    public static final List<String> STREAM_PARSER_FALLBACK_REASONS = List.of(
            STREAM_PARSER_FALLBACK_REASON_UNEXPECTED_SHAPE,
            STREAM_PARSER_FALLBACK_REASON_UNKNOWN_METRIC,
            STREAM_PARSER_FALLBACK_REASON_UNSUPPORTED_METADATA,
            STREAM_PARSER_FALLBACK_REASON_INVALID_NUMBER,
            STREAM_PARSER_FALLBACK_REASON_PARSER_ERROR);
    private static final Map<String, Counter> STREAM_PARSER_FALLBACK_COUNTERS = new ConcurrentHashMap<>();
    public static Gauge.Builder timerBBulkRunJobs;

    private MetricsConfig() {
        meterRegistry = new PrometheusMeterRegistry(PrometheusConfig.DEFAULT, PrometheusRegistry.defaultRegistry, Clock.SYSTEM);
        meterRegistry.config().commonTags("application", "Kruize");
        meterRegistry.config().namingConvention(NamingConvention.dot);

        timerBListRec = Timer.builder("kruizeAPI").description(API_METRIC_DESC).tag("api", "listRecommendations").tag("method", "GET");
        timerBListExp = Timer.builder("kruizeAPI").description(API_METRIC_DESC).tag("api", "listExperiments").tag("method", "GET");
        timerBCreateExp = Timer.builder("kruizeAPI").description(API_METRIC_DESC).tag("api", "createExperiment").tag("method", "POST");
        timerBUpdateResults = Timer.builder("kruizeAPI").description(API_METRIC_DESC).tag("api", "updateResults").tag("method", "POST");
        timerBUpdateRecommendations = Timer.builder("kruizeAPI").description(API_METRIC_DESC).tag("api", "updateRecommendations").tag("method", "POST");

        timerBLoadRecExpName = Timer.builder("kruizeDB").description(DB_METRIC_DESC).tag("method", "loadRecommendationsByExperimentName");
        timerBLoadRecExpNameDate = Timer.builder("kruizeDB").description(DB_METRIC_DESC).tag("method", "loadRecommendationsByExperimentNameAndDate");
        timerBLoadResultsExpName = Timer.builder("kruizeDB").description(DB_METRIC_DESC).tag("method", "loadResultsByExperimentName");
        timerBLoadRecommendationResultRows = Timer.builder("kruizeDB").description(DB_METRIC_DESC).tag("method", "loadRecommendationResultRows");
        timerBLoadExpName = Timer.builder("kruizeDB").description(DB_METRIC_DESC).tag("method", "loadExperimentByName");
        timerBLoadAllRec = Timer.builder("kruizeDB").description(DB_METRIC_DESC).tag("method", "loadAllRecommendations");
        timerBLoadAllExp = Timer.builder("kruizeDB").description(DB_METRIC_DESC).tag("method", "loadAllExperiments");
        timerBLoadAllResults = Timer.builder("kruizeDB").description(DB_METRIC_DESC).tag("method", "loadAllResults");
        timerBAddRecDB = Timer.builder("kruizeDB").description(DB_METRIC_DESC).tag("method", "addRecommendationToDB");
        timerBAddResultsDB = Timer.builder("kruizeDB").description(DB_METRIC_DESC).tag("method", "addResultToDB");
        timerBAddBulkResultsDB = Timer.builder("kruizeDB").description(DB_METRIC_DESC).tag("method", "addBulkResultsToDBAndFetchFailedResults");
        timerBAddExpDB = Timer.builder("kruizeDB").description(DB_METRIC_DESC).tag("method", "addExperimentToDB");
        timerBSaveBulkJobDB = Timer.builder("kruizeDB").description(DB_METRIC_DESC).tag("method", "saveBulkJobDB");
        timerBLoadBulkJobId = Timer.builder("kruizeDB").description(DB_METRIC_DESC).tag("method", "getBulkJobDB");
        timerBUpdateBulkJobId = Timer.builder("kruizeDB").description(DB_METRIC_DESC).tag("method", "updateBulkJobDB");
        timerBUpdateExpDate = Timer.builder("kruizeDB").description(DB_METRIC_DESC).tag("method", "updateExperimentDates");

        timerBAddPerfProfileDB = Timer.builder("kruizeDB").description(DB_METRIC_DESC).tag("method", "addPerformanceProfileToDB");
        timerBLoadPerfProfileName = Timer.builder("kruizeDB").description(DB_METRIC_DESC).tag("method", "loadPerformanceProfileByName");
        timerBLoadAllPerfProfiles = Timer.builder("kruizeDB").description(DB_METRIC_DESC).tag("method", "loadAllPerformanceProfiles");
        timerBBoxPlots = Timer.builder("KruizeMethod").description(METHOD_METRIC_DESC).tag("method", "generatePlots");

        timerBListDS = Timer.builder("kruizeAPI").description(API_METRIC_DESC).tag("api", "datasources").tag("method", "GET");
        timerBImportDSMetadata = Timer.builder("kruizeAPI").description(API_METRIC_DESC).tag("api", "dsmetadata").tag("method", "POST");
        timerBListDSMetadata = Timer.builder("kruizeAPI").description(API_METRIC_DESC).tag("api", "dsmetadata").tag("method", "GET");
        timerBKruizeNotifications = Counter.builder("KruizeNotifications").description("Kruize notifications").tag("api", "updateRecommendations");

        timerBaddBulkJob = Timer.builder("kruizeDB").description(DB_METRIC_DESC).tag("method", "addBulkJobToDB");

        timerBImportMetadata = Timer.builder("kruizeAPI").description(API_METRIC_DESC).tag("api", "datasources").tag("method", "importMetadata");
        timerBGetMetadata = Timer.builder("kruizeAPI").description(API_METRIC_DESC).tag("api", "datasources").tag("method", "getMetadata");
        timerBJobStatus = Timer.builder("kruizeAPI").description(API_METRIC_DESC).tag("api", "bulk").tag("method", "jobStatus");
        timerBCreateBulkJob = Timer.builder("kruizeAPI").description(API_METRIC_DESC).tag("api", "bulk").tag("method", "createBulkJob");
        timerBGetExpMap = Timer.builder("kruizeAPI").description(API_METRIC_DESC).tag("api", "bulk").tag("method", "getExperimentMap");
        timerBRunJob = Timer.builder("kruizeAPI").description(API_METRIC_DESC).tag("api", "bulk").tag("method", "runBulkJob");
        timerBBulkRunJobs = Gauge.builder("kruizeAPI_active_jobs_count", activeJobs, AtomicInteger::get).description("No.of bulk jobs running").tags("api", "bulk", "method", "runBulkJob" , "status", "running");
        timerBBulkRunJobs.register(meterRegistry);

        timerBAddMetadataProfileDB = Timer.builder("kruizeDB").description(DB_METRIC_DESC).tag("method", "addMetadataProfileToDB");
        timerBLoadMetadataProfileName = Timer.builder("kruizeDB").description(DB_METRIC_DESC).tag("method", "loadMetadataProfileByName");
        timerBLoadAllMetadataProfiles = Timer.builder("kruizeDB").description(DB_METRIC_DESC).tag("method", "loadAllMetadataProfiles");
        timerBUpdateMetadataProfileDB = Timer.builder("kruizeDB").description(DB_METRIC_DESC).tag("method", "updateMetadataProfileToDB");

        timerBUpdateMetadataProfile = Timer.builder("kruizeAPI").description(API_METRIC_DESC).tag("api", "updateMetadataProfile").tag("method", "PUT");
        timerBUpdatePerfProfileDB = Timer.builder("kruizeDB").description(DB_METRIC_DESC).tag("method", "updatePerformanceProfileInDB");
        timerBUpdatePerfProfile = Timer.builder("kruizeAPI").description(API_METRIC_DESC).tag("api", "updatePerformanceProfile").tag("method", "PUT");
        timerBAddLayerDB = Timer.builder("kruizeDB").description(DB_METRIC_DESC).tag("method", "addLayerToDB");
        timerBLoadAllLayers = Timer.builder("kruizeDB").description(DB_METRIC_DESC).tag("method", "loadAllLayers");
        timerBLoadLayerByName = Timer.builder("kruizeDB").description(DB_METRIC_DESC).tag("method", "loadLayerByName");

        timerBPOSTRecommendations = Timer.builder("kruizeAPI").description(API_METRIC_DESC).tag("api", "recommendations").tag("method", "POST");
        timerBGETRecommendations = Timer.builder("kruizeAPI").description(API_METRIC_DESC).tag("api", "recommendations").tag("method", "GET");

        // Register every reason up front so each series exists at 0 before the first fallback.
        for (String reason : STREAM_PARSER_FALLBACK_REASONS) {
            STREAM_PARSER_FALLBACK_COUNTERS.put(reason, Counter.builder(STREAM_PARSER_FALLBACK_METRIC)
                    .description(STREAM_PARSER_FALLBACK_METRIC_DESC)
                    .tag("reason", reason)
                    .register(meterRegistry));
        }

        new ProcessorMetrics().bindTo(meterRegistry);
        new JvmGcMetrics().bindTo(meterRegistry);
        new JvmMemoryMetrics().bindTo(meterRegistry);
    }

    /**
     * Returns the stream parser fallback counter for {@code reason}. A value outside
     * {@link #STREAM_PARSER_FALLBACK_REASONS} is counted as {@code parser_error}, so the tag
     * cardinality stays fixed. Counters are registered once in the constructor, so no shared
     * builder is mutated by concurrent callers.
     */
    public static Counter streamParserFallbackCounter(String reason) {
        meterRegistry();
        String tagValue = STREAM_PARSER_FALLBACK_REASONS.contains(reason)
                ? reason : STREAM_PARSER_FALLBACK_REASON_PARSER_ERROR;
        return STREAM_PARSER_FALLBACK_COUNTERS.get(tagValue);
    }

    public static PrometheusMeterRegistry meterRegistry() {
        if (INSTANCE == null) {
            synchronized (MetricsConfig.class) {
                if (INSTANCE == null) {
                    INSTANCE = new MetricsConfig();
                }
            }
        }
        return meterRegistry;
    }

}
