/*******************************************************************************
 * Copyright (c) 2020, 2021 Red Hat, IBM Corporation and others.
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
package com.autotune.utils;


import com.autotune.analyzer.adapters.DeviceDetailsAdapter;
import com.autotune.analyzer.adapters.MetricMetadataAdapter;
import com.autotune.analyzer.adapters.RecommendationItemAdapter;
import com.autotune.analyzer.utils.AnalyzerConstants;
import com.autotune.analyzer.utils.GsonUTCDateAdapter;
import com.autotune.common.data.metrics.MetricMetadata;
import com.autotune.common.data.result.ContainerData;
import com.autotune.common.data.system.info.device.DeviceDetails;
import com.fasterxml.jackson.databind.JsonNode;
import com.google.gson.ExclusionStrategy;
import com.google.gson.FieldAttributes;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Timestamp;
import java.text.SimpleDateFormat;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Contains methods that are of general utility in the codebase
 */
public class Utils {
    private static final Logger LOGGER = LoggerFactory.getLogger(Utils.class);

    private Utils() {
    }

    /**
     * Neutralises control characters (CR, LF, tab, other ISO control characters) in a value that may be
     * attacker controlled before it is written to the logs, so that it cannot be used to forge log entries (CWE-117).
     *
     * @param value the value to be logged, may be null
     * @return the value with every control character replaced by '_', or null if the value is null
     */
    public static String sanitizeForLog(String value) {
        if (null == value) {
            return null;
        }
        StringBuilder sanitized = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            sanitized.append(Character.isISOControl(c) ? '_' : c);
        }
        return sanitized.toString();
    }

    public static String generateID(Object object) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(object.toString().getBytes(StandardCharsets.UTF_8));

            StringBuffer hexString = new StringBuffer();

            for (int i = 0; i < hash.length; i++) {
                String hex = Integer.toHexString(0xff & hash[i]);
                if (hex.length() == 1) hexString.append('0');
                hexString.append(hex);
            }

            return hexString.toString();
        } catch (Exception ex) {
            throw new RuntimeException(ex);
        }
    }

    public static AnalyzerConstants.K8S_OBJECT_TYPES getApproriateK8sObjectType(String objectType) {
        if (null == objectType)
            return null;

        if (objectType.isEmpty() || objectType.isBlank())
            return null;

        objectType = objectType.trim();

        if (objectType.equalsIgnoreCase(AnalyzerConstants.K8sObjectConstants.Types.DEPLOYMENT))
            return AnalyzerConstants.K8S_OBJECT_TYPES.DEPLOYMENT;

        if (objectType.equalsIgnoreCase(AnalyzerConstants.K8sObjectConstants.Types.DEPLOYMENT_CONFIG))
            return AnalyzerConstants.K8S_OBJECT_TYPES.DEPLOYMENT_CONFIG;

        if (objectType.equalsIgnoreCase(AnalyzerConstants.K8sObjectConstants.Types.STATEFULSET))
            return AnalyzerConstants.K8S_OBJECT_TYPES.STATEFULSET;

        if (objectType.equalsIgnoreCase(AnalyzerConstants.K8sObjectConstants.Types.REPLICASET))
            return AnalyzerConstants.K8S_OBJECT_TYPES.REPLICASET;

        if (objectType.equalsIgnoreCase(AnalyzerConstants.K8sObjectConstants.Types.REPLICATION_CONTROLLER))
            return AnalyzerConstants.K8S_OBJECT_TYPES.REPLICATION_CONTROLLER;

        if (objectType.equalsIgnoreCase(AnalyzerConstants.K8sObjectConstants.Types.DAEMONSET))
            return AnalyzerConstants.K8S_OBJECT_TYPES.DAEMONSET;
        if (objectType.equalsIgnoreCase(AnalyzerConstants.K8sObjectConstants.Types.JOB))
                    return AnalyzerConstants.K8S_OBJECT_TYPES.JOB;

        return null;
    }

    public static String getAppropriateK8sObjectTypeString(AnalyzerConstants.K8S_OBJECT_TYPES objectType) {
        if (null == objectType)
            return null;

        if (objectType == AnalyzerConstants.K8S_OBJECT_TYPES.DEPLOYMENT)
            return AnalyzerConstants.K8sObjectConstants.Types.DEPLOYMENT;

        if (objectType == AnalyzerConstants.K8S_OBJECT_TYPES.DEPLOYMENT_CONFIG)
            return AnalyzerConstants.K8sObjectConstants.Types.DEPLOYMENT_CONFIG;

        if (objectType == AnalyzerConstants.K8S_OBJECT_TYPES.STATEFULSET)
            return AnalyzerConstants.K8sObjectConstants.Types.STATEFULSET;

        if (objectType == AnalyzerConstants.K8S_OBJECT_TYPES.REPLICASET)
            return AnalyzerConstants.K8sObjectConstants.Types.REPLICASET;

        if (objectType == AnalyzerConstants.K8S_OBJECT_TYPES.REPLICATION_CONTROLLER)
            return AnalyzerConstants.K8sObjectConstants.Types.REPLICATION_CONTROLLER;

        if (objectType == AnalyzerConstants.K8S_OBJECT_TYPES.DAEMONSET)
            return AnalyzerConstants.K8sObjectConstants.Types.DAEMONSET;

        if (objectType == AnalyzerConstants.K8S_OBJECT_TYPES.JOB)
            return AnalyzerConstants.K8sObjectConstants.Types.JOB;

        if (objectType == AnalyzerConstants.K8S_OBJECT_TYPES.CONFIGMAP)
            return AnalyzerConstants.K8sObjectConstants.Types.CONFIGMAP;

        if (objectType == AnalyzerConstants.K8S_OBJECT_TYPES.CATALOGSOURCE)
            return AnalyzerConstants.K8sObjectConstants.Types.CATALOGSOURCE;

        return null;
    }

    public static AnalyzerConstants.MetricName getAppropriateMetricName(String metricName) {
        if (null == metricName)
            return null;

        if (metricName.equalsIgnoreCase(AnalyzerConstants.MetricNameConstants.CPU_REQUEST))
            return AnalyzerConstants.MetricName.cpuRequest;

        if (metricName.equalsIgnoreCase(AnalyzerConstants.MetricNameConstants.CPU_LIMIT))
            return AnalyzerConstants.MetricName.cpuLimit;

        if (metricName.equalsIgnoreCase(AnalyzerConstants.MetricNameConstants.CPU_USAGE))
            return AnalyzerConstants.MetricName.cpuUsage;

        if (metricName.equalsIgnoreCase(AnalyzerConstants.MetricNameConstants.CPU_THROTTLE))
            return AnalyzerConstants.MetricName.cpuThrottle;

        if (metricName.equalsIgnoreCase(AnalyzerConstants.MetricNameConstants.MEMORY_REQUEST))
            return AnalyzerConstants.MetricName.memoryRequest;

        if (metricName.equalsIgnoreCase(AnalyzerConstants.MetricNameConstants.MEMORY_LIMIT))
            return AnalyzerConstants.MetricName.memoryLimit;

        if (metricName.equalsIgnoreCase(AnalyzerConstants.MetricNameConstants.MEMORY_USAGE))
            return AnalyzerConstants.MetricName.memoryUsage;

        if (metricName.equalsIgnoreCase(AnalyzerConstants.MetricNameConstants.MEMORY_RSS))
            return AnalyzerConstants.MetricName.memoryRSS;

        return null;
    }

    /**
     * Get a deep copy of an object
     * <p>
     * CAUTION: Using this mechanism will have high impact on the performance. As
     * this causes performance degradation USE ONLY IF NECESSARY
     *
     * @param object
     * @return
     */
    public static <T> T getClone(T object, Class<T> classMetadata) {
        if (null == object)
            return null;
        Gson gson = new GsonBuilder()
                .disableHtmlEscaping()
                .setPrettyPrinting()
                .enableComplexMapKeySerialization()
                .registerTypeAdapter(Date.class, new GsonUTCDateAdapter())
                .registerTypeAdapter(AnalyzerConstants.RecommendationItem.class, new RecommendationItemAdapter())
                .registerTypeAdapter(DeviceDetails.class, new DeviceDetailsAdapter())
                .registerTypeAdapter(MetricMetadata.class, new MetricMetadataAdapter())
                .create();

        String serialisedString = gson.toJson(object);
        T returnObject = gson.fromJson(serialisedString, classMetadata);
        return returnObject;
    }

    public static <T> ExclusionStrategy getExclusionStrategyFor(T object) {
        if (object instanceof ContainerData) {
            ExclusionStrategy strategy = new ExclusionStrategy() {
                @Override
                public boolean shouldSkipField(FieldAttributes field) {
                    if (field.getDeclaringClass() == ContainerData.class && (field.getName().equals("results") || field.getName().equalsIgnoreCase("metrics"))) {
                        return true;
                    }
                    return false;
                }

                @Override
                public boolean shouldSkipClass(Class<?> clazz) {
                    return false;
                }
            };
            return strategy;
        }
        return null;
    }

    public static class DateUtils {
        private DateUtils() {

        }

        public static boolean isAValidDate(String format, String date) {
            try {
                if (null == format || null == date)
                    return false;
                SimpleDateFormat dateFormat = (new SimpleDateFormat(format));
                dateFormat.setLenient(false);
                Date parsedDate = dateFormat.parse(date);
                return date.equals(dateFormat.format(parsedDate));
            } catch (Exception e) {
                return false;
            }
        }

        public static Date getDateFrom(String format, String date) {
            try {
                if (null == format || null == date)
                    return null;
                Date convertedDate = (new SimpleDateFormat(format)).parse(date);
                return convertedDate;
            } catch (Exception e) {
                return null;
            }
        }

        public static Timestamp getTimeStampFrom(String format, String date) {
            try {
                if (null == format || null == date)
                    return null;
                // Parse the timestamp string to LocalDateTime
                DateTimeFormatter formatter = DateTimeFormatter.ofPattern(format);
                LocalDateTime localDateTime = LocalDateTime.parse(date, formatter);

                // Convert the timestamp to UTC
                Instant desiredInstant = localDateTime.toInstant(ZoneOffset.UTC);
                Timestamp convertedDate = Timestamp.from(desiredInstant);

                return convertedDate;

            } catch (Exception e) {
                return null;
            }
        }
    }

    // Maximum length for a single cluster name (mirrors DNS subdomain limit)
    private static final int MAX_CLUSTER_NAME_LENGTH = 253;

    /**
     * Parses a JSONB-backed JsonNode (expected to be a JSON array of strings) into a
     * {@code List<String>}.
     * <p>
     * Each element is validated before inclusion:
     * <ul>
     *   <li>Must be a non-null textual node</li>
     *   <li>Cannot be blank after trimming</li>
     *   <li>Cannot exceed {@value MAX_CLUSTER_NAME_LENGTH} characters</li>
     *   <li>Must not be a duplicate (case-sensitive; first occurrence is kept)</li>
     * </ul>
     * Invalid or duplicate entries are logged and skipped; the method never returns {@code null}.
     *
     * @param clustersNode the JsonNode stored in the {@code clusters} JSONB column
     * @return list of valid, deduplicated cluster-name strings, never {@code null}
     */
    public static List<String> parseClusterList(JsonNode clustersNode) {
        if (clustersNode == null) {
            LOGGER.warn("clusters JSONB node is null, returning empty list");
            return new ArrayList<>();
        }
        if (!clustersNode.isArray()) {
            LOGGER.warn("clusters JSONB node is not an array (was: {}), returning empty list", clustersNode.getNodeType());
            return new ArrayList<>();
        }
        // LinkedHashSet preserves insertion order while eliminating duplicates
        Set<String> clusters = new LinkedHashSet<>();
        for (JsonNode node : clustersNode) {
            if (node == null || !node.isTextual()) {
                LOGGER.warn("Skipping non-textual cluster entry: {}", node);
                continue;
            }
            String name = node.asText().trim();
            if (name.isEmpty()) {
                LOGGER.warn("Skipping blank cluster name entry");
                continue;
            }
            if (name.length() > MAX_CLUSTER_NAME_LENGTH) {
                LOGGER.warn("Skipping cluster name '{}': exceeds max length of {} characters", name, MAX_CLUSTER_NAME_LENGTH);
                continue;
            }
            if (!clusters.add(name)) {
                LOGGER.warn("Skipping duplicate cluster name: '{}'", name);
            }
        }
        return new ArrayList<>(clusters);
    }
}
