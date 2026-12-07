/*******************************************************************************
 * Copyright (c) 2022 Red Hat, IBM Corporation and others.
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
package com.autotune.analyzer.serviceObjects;

import com.autotune.analyzer.kruizeObject.ModelSettings;
import com.autotune.analyzer.kruizeObject.ResourceScopeSettings;
import com.autotune.analyzer.kruizeObject.TermSettings;
import com.autotune.analyzer.utils.AnalyzerConstants;
import com.fasterxml.jackson.annotation.JsonIgnore;
import java.util.List;
import java.util.Map;

/**
 * Request payload object for Bulk Api service
 */
public class BulkInput {
    private FilterWrapper filter;
    private TimeRange time_range;
    private String datasource;
    private Webhook webhook;
    private String metadata_profile;
    private String measurement_duration;
    private String requestId; //TODO: to be used for the Kafka consumer case to map requestID with jobID

    /**
     * Cluster name to use for all experiments in this bulk job.
     * If provided, overrides cluster name from datasource metadata.
     * If not provided, cluster name from metadata will be used.
     */
    private String cluster_name;

    /**
     * Optional model settings to customize which recommendation models to generate.
     * If not provided, all models will be generated.
     */
    private ModelSettings model_settings;

    /**
     * Optional term settings to customize which recommendation terms to generate.
     * If not provided, all terms will be generated.
     */
    private TermSettings term_settings;

    /**
     * Optional resource scope settings to filter recommendations by CPU/memory provisioning state.
     * If not provided, the model default applies (all/all for cost and performance).
     */
    private ResourceScopeSettings resource_scope_settings;

    /**
     * Experiment types to create in this bulk job (e.g. CONTAINER, NAMESPACE).
     * If provided, only experiments of the specified type(s) will be created.
     * If not provided or empty, defaults to container experiments.
     */
    private List<AnalyzerConstants.ExperimentType> experiment_types;

    // Getters and Setters

    public String getRequestId() {
        return requestId;
    }

    public void setRequestId(String requestId) {
        this.requestId = requestId;
    }

    public BulkInput() {
    }

    @JsonIgnore
    public boolean isEmpty() {
        return (filter == null && time_range == null && measurement_duration == null && metadata_profile == null
                && datasource == null && cluster_name == null && model_settings == null && term_settings == null
                && resource_scope_settings == null && experiment_types == null);
    }

    public TimeRange getTime_range() {
        return time_range;
    }

    public void setTime_range(TimeRange time_range) {
        this.time_range = time_range;
    }

    public String getDatasource() {
        return datasource;
    }

    public void setDatasource(String datasource) {
        this.datasource = datasource;
    }

    public FilterWrapper getFilter() {
        return filter;
    }

    public void setFilter(FilterWrapper filter) {
        this.filter = filter;
    }

    public Webhook getWebhook() {
        return webhook;
    }

    public void setWebhook(Webhook webhook) {
        this.webhook = webhook;
    }

    public String getMetadata_profile() { return metadata_profile;}

    public void setMetadata_profile(String metadata_profile) { this.metadata_profile = metadata_profile;}

    public String getMeasurement_duration() {return measurement_duration;}

    public void setMeasurement_duration(String measurement_duration) {this.measurement_duration = measurement_duration;}

    public String getCluster_name() {
        return cluster_name;
    }

    public void setCluster_name(String cluster_name) {
        this.cluster_name = cluster_name;
    }

    public ModelSettings getModel_settings() {
        return model_settings;
    }

    public void setModel_settings(ModelSettings model_settings) {
        this.model_settings = model_settings;
    }

    public TermSettings getTerm_settings() {
        return term_settings;
    }

    public void setTerm_settings(TermSettings term_settings) {
        this.term_settings = term_settings;
    }

    public ResourceScopeSettings getResource_scope_settings() {
        return resource_scope_settings;
    }

    public void setResource_scope_settings(ResourceScopeSettings resource_scope_settings) {
        this.resource_scope_settings = resource_scope_settings;
    }

    public List<AnalyzerConstants.ExperimentType> getExperiment_types() {
        return experiment_types;
    }

    public void setExperiment_types(List<AnalyzerConstants.ExperimentType> experiment_types) {
        if (experiment_types != null && !experiment_types.isEmpty()) {
            this.experiment_types = experiment_types;
        }
    }

    // Nested class for FilterWrapper that contains 'exclude' and 'include'
    public static class FilterWrapper {
        private Filter exclude;
        private Filter include;

        // Getters and Setters
        public Filter getExclude() {
            return exclude;
        }

        public void setExclude(Filter exclude) {
            this.exclude = exclude;
        }

        public Filter getInclude() {
            return include;
        }

        public void setInclude(Filter include) {
            this.include = include;
        }
    }

    public static class Filter {
        private List<String> namespace;
        private List<String> workload;
        private List<String> containers;
        private Map<String, Object> labels;

        // Getters and Setters
        public List<String> getNamespace() {
            return namespace;
        }

        public void setNamespace(List<String> namespace) {
            this.namespace = namespace;
        }

        public List<String> getWorkload() {
            return workload;
        }

        public void setWorkload(List<String> workload) {
            this.workload = workload;
        }

        public List<String> getContainers() {
            return containers;
        }

        public void setContainers(List<String> containers) {
            this.containers = containers;
        }

        public Map<String, Object> getLabels() {
            return labels;
        }

        public void setLabels(Map<String, Object> labels) {
            this.labels = labels;
        }
    }

    public static class TimeRange {
        private String start;
        private String end;

        // Getters and Setters
        public String getStart() {
            return start;
        }

        public void setStart(String start) {
            this.start = start;
        }

        public String getEnd() {
            return end;
        }

        public void setEnd(String end) {
            this.end = end;
        }

        @JsonIgnore
        public boolean isEmpty() {
            return (start == null && end == null);
        }

        @Override
        public String toString() {
            return "TimeRange{" +
                    "start='" + start + '\'' +
                    ", end='" + end + '\'' +
                    '}';
        }
    }

    public static class Webhook {
        private String url;

        public String getUrl() {
            return url;
        }

        public void setUrl(String url) {
            this.url = url;
        }
    }

  
}
