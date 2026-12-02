/*******************************************************************************
 * Copyright (c) 2022, 2024 Red Hat, IBM Corporation and others.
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
package com.autotune.analyzer.experiment;

import com.autotune.analyzer.kruizeObject.KruizeObject;
import com.autotune.analyzer.kruizeObject.ResourceScopeSettings;
import com.autotune.analyzer.metadataProfiles.MetadataProfile;
import com.autotune.analyzer.performanceProfiles.PerformanceProfile;
import com.autotune.analyzer.recommendations.ContainerRecommendations;
import com.autotune.analyzer.recommendations.RecommendationConstants.RecommendationScope;
import com.autotune.analyzer.utils.AnalyzerConstants;
import com.autotune.analyzer.utils.AnalyzerErrorConstants;
import com.autotune.common.data.ValidationOutputData;
import com.autotune.common.data.metrics.Metric;
import com.autotune.common.data.result.ContainerData;
import com.autotune.common.data.result.NamespaceData;
import com.autotune.common.datasource.DataSourceCollection;
import com.autotune.common.datasource.DataSourceInfo;
import com.autotune.common.k8sObjects.K8sObject;
import com.autotune.database.service.ExperimentDBService;
import com.autotune.operator.KruizeDeploymentInfo;
import com.autotune.operator.KruizeOperator;
import com.autotune.utils.KruizeConstants;
import com.autotune.utils.KruizeSupportedTypes;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.servlet.http.HttpServletResponse;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.*;
import java.util.stream.Collectors;

import static com.autotune.analyzer.utils.AnalyzerErrorConstants.AutotuneObjectErrors.LOCAL_MONITORING_DATASOURCE_MANDATORY;
import static com.autotune.utils.Utils.getApproriateK8sObjectType;

/**
 * create Experiment input validation
 */
public class ExperimentValidation {
    private static final Logger LOGGER = LoggerFactory.getLogger(ExperimentValidation.class);
    private boolean success;
    private String errorMessage;
    private Map<String, KruizeObject> mainKruizeExperimentMAP;
    private Map<String, PerformanceProfile> performanceProfilesMap = new HashMap<>();
    private Map<String, MetadataProfile> metadataProfilesMap = new HashMap<>();

    //Mandatory fields
    private List<String> mandatoryFields = new ArrayList<>(Arrays.asList(
            AnalyzerConstants.NAME,
            AnalyzerConstants.MODE,
            AnalyzerConstants.TARGET_CLUSTER
//            AnalyzerConstants.NAMESPACE
    ));
    private List<String> mandatoryFieldsForLocalRemoteMonitoring = new ArrayList<>((
            List.of(AnalyzerConstants.RECOMMENDATION_SETTINGS)
    ));
    private List<String> mandatoryDeploymentSelector = new ArrayList<>(Arrays.asList(
            AnalyzerConstants.DEPLOYMENT_NAME,
            AnalyzerConstants.SELECTOR,
            AnalyzerConstants.KUBERNETES_OBJECTS
    ));

    private List<String> namespaceDeploymentNameList = new ArrayList<>();
    private boolean invalidType = false;

    public ExperimentValidation(Map<String, KruizeObject> mainKruizeExperimentMAP) {
        this.mainKruizeExperimentMAP = mainKruizeExperimentMAP;
        mainKruizeExperimentMAP.forEach((name, ko) -> ko.getKubernetes_objects().forEach(k8sObject -> {
            if (null != k8sObject.getName()) {
                namespaceDeploymentNameList.add(                                //TODO this logic should run once for new exp
                        k8sObject.getNamespace().toLowerCase() + ":" + k8sObject.getName().toLowerCase()
                );
            }
        }));
    }

    /**
     * Validates Mode and ClusterType parameter values
     *
     * @param kruizeExptList - contains list of experiments to be validated
     */
    public void validate(List<KruizeObject> kruizeExptList) {
        for (KruizeObject kruizeObject : kruizeExptList) {
            ValidationOutputData validationOutputData = validateMandatoryFields(kruizeObject);
            if (validationOutputData.isSuccess()) {
                String expName = kruizeObject.getExperimentName();
                try {
                    if (KruizeDeploymentInfo.is_ros_enabled && kruizeObject.getTarget_cluster().equalsIgnoreCase(AnalyzerConstants.REMOTE)) { // todo call this in function and use across every where
                        new ExperimentDBService().loadExperimentFromDBByName(mainKruizeExperimentMAP, expName);
                    } else {
                        new ExperimentDBService().loadLMExperimentFromDBByName(mainKruizeExperimentMAP, expName);
                    }
                } catch (Exception e) {
                    LOGGER.error("Loading saved experiment {} failed: {} ", expName, e.getMessage());
                }

                String mode = kruizeObject.getMode();
                String target_cluster = kruizeObject.getTarget_cluster();
                boolean proceed = false;
                String errorMsg = "";
                if (null == this.mainKruizeExperimentMAP.get(expName)) {
                    // check for slo and performance profile
                    if (null != kruizeObject.getPerformanceProfile()) {
                        if (null != kruizeObject.getSloInfo()) {
                            errorMsg = AnalyzerErrorConstants.AutotuneObjectErrors.SLO_REDUNDANCY_ERROR;
                            validationOutputData.setErrorCode(HttpServletResponse.SC_BAD_REQUEST);
                        } else {
                            // fetch the Performance / Metric Profile from the DB
                            try {
                                if (KruizeDeploymentInfo.is_ros_enabled && target_cluster.equalsIgnoreCase(AnalyzerConstants.REMOTE)) { // todo call this in function and use across every where
                                    new ExperimentDBService().loadPerformanceProfileFromDBByName(performanceProfilesMap, kruizeObject.getPerformanceProfile());
                                } else {
                                    new ExperimentDBService().loadMetricProfileFromDBByName(performanceProfilesMap, kruizeObject.getPerformanceProfile());
                                }
                            } catch (Exception e) {
                                LOGGER.error("Loading saved Performance Profile {} failed: {} ", expName, e.getMessage());
                            }
                            if (null == performanceProfilesMap.get(kruizeObject.getPerformanceProfile())) {
                                errorMsg = AnalyzerErrorConstants.AutotuneObjectErrors.MISSING_PERF_PROFILE + kruizeObject.getPerformanceProfile();
                                validationOutputData.setErrorCode(HttpServletResponse.SC_BAD_REQUEST);
                            } else
                                proceed = true;
                        }
                    } else {
                        if (null == kruizeObject.getSloInfo()) {
                            errorMsg = AnalyzerErrorConstants.AutotuneObjectErrors.MISSING_SLO_DATA;
                            validationOutputData.setErrorCode(HttpServletResponse.SC_BAD_REQUEST);
                        } else {
                            String perfProfileName;
                            if (!KruizeDeploymentInfo.local) {
                                perfProfileName = KruizeOperator.setDefaultPerformanceProfile(kruizeObject.getSloInfo(), mode, target_cluster);
                            } else {
                                perfProfileName = KruizeOperator.setDefaultMetricProfile(kruizeObject.getSloInfo(), mode, target_cluster);
                            }
                            kruizeObject.setPerformanceProfile(perfProfileName);
                            proceed = true;
                        }
                    }

                    // This conditional check is required as metadata_profile field is added only for local monitoring experiments
                    // and ignoring this might break the remote monitoring production
                    if (KruizeDeploymentInfo.local && target_cluster.equalsIgnoreCase(AnalyzerConstants.LOCAL)) {
                        if (null != kruizeObject.getMetadataProfile()) {
                            String metadataProfileName = kruizeObject.getMetadataProfile();
                            // fetch the Metadata Profile from the DB
                            try {
                                new ExperimentDBService().loadMetadataProfileFromDBByName(metadataProfilesMap, metadataProfileName);
                            } catch (Exception e) {
                                LOGGER.error(String.format(AnalyzerErrorConstants.AutotuneObjectErrors.LOAD_METADATA_PROFILE_FAILURE, metadataProfileName, e.getMessage()));
                            }

                            if (null == metadataProfilesMap.get(metadataProfileName)) {
                                errorMsg = AnalyzerErrorConstants.AutotuneObjectErrors.MISSING_METADATA_PROFILE + metadataProfileName;
                                validationOutputData.setErrorCode(HttpServletResponse.SC_BAD_REQUEST);
                                proceed = false;
                            } else {
                                proceed = true;
                            }
                        } else {
                            errorMsg = AnalyzerErrorConstants.AutotuneObjectErrors.MISSING_METADATA_PROFILE_FIELD;
                            validationOutputData.setErrorCode(HttpServletResponse.SC_BAD_REQUEST);
                            proceed = false;
                        }
                        // check if the provided datasource name exists
                        DataSourceInfo dataSourceInfo = DataSourceCollection.getInstance().getDataSourcesCollection().get(kruizeObject.getDataSource());
                        if (dataSourceInfo != null) {
                            LOGGER.debug("DataSource {} exists", kruizeObject.getDataSource());
                        } else {
                            errorMsg = String.format(AnalyzerErrorConstants.APIErrors.ListDataSourcesAPI.INVALID_DATASOURCE_NAME_MSG, kruizeObject.getDataSource());
                            validationOutputData.setErrorCode(HttpServletResponse.SC_BAD_REQUEST);
                            proceed = false;
                        }
                    }

                    // validate mode and experiment type
                    if (AnalyzerConstants.AUTO.equalsIgnoreCase(mode) || AnalyzerConstants.RECREATE.equalsIgnoreCase(mode)) {
                        if (kruizeObject.isNamespaceExperiment()) {
                            errorMsg = AnalyzerErrorConstants.APIErrors.CreateExperimentAPI.INVALID_MODE_FOR_NAMESPACE_EXP;
                            validationOutputData.setErrorCode(HttpServletResponse.SC_BAD_REQUEST);
                            proceed = false;
                        } else {
                            // verifying kubernetes object type for container experiment
                            List<K8sObject> k8sObjects = kruizeObject.getKubernetes_objects();
                            for (K8sObject k8sObject : k8sObjects) {
                                if (!AnalyzerConstants.K8sObjectConstants.Types.DEPLOYMENT.equalsIgnoreCase(k8sObject.getType())) {
                                    errorMsg = AnalyzerErrorConstants.APIErrors.CreateExperimentAPI.INVALID_OBJECT_TYPE_FOR_AUTO_EXP;
                                    validationOutputData.setErrorCode(HttpServletResponse.SC_BAD_REQUEST);
                                    proceed = false;
                                }
                            }
                        }
                    }
                } else {
                    errorMsg = errorMsg.concat(String.format(AnalyzerErrorConstants.AutotuneObjectErrors.DUPLICATE_EXPERIMENT)).concat(expName);
                    validationOutputData.setErrorCode(HttpServletResponse.SC_CONFLICT);
                }
                if (!proceed) {
                    kruizeObject.setValidation_data(new ValidationOutputData(false, errorMsg, validationOutputData.getErrorCode()));
                    markFailed(errorMsg);
                    break;
                } else {
                    setSuccess(true);
                    kruizeObject.setValidation_data(new ValidationOutputData(true, AnalyzerConstants.ServiceConstants.EXPERIMENT_REGISTERED, HttpServletResponse.SC_CREATED));
                }
            } else {
                kruizeObject.setValidation_data(validationOutputData);
                markFailed(validationOutputData.getMessage());
                break;
            }
            // set Performance Profile metrics in the Kruize Object
            PerformanceProfile performanceProfile = performanceProfilesMap.get(kruizeObject.getPerformanceProfile());
            try {
                HashMap<AnalyzerConstants.MetricName, Metric> metricsMap = new HashMap<>();
                for (Metric metric : performanceProfile.getSloInfo().getFunctionVariables()) {
                    if (metric.getKubernetesObject().equals(KruizeConstants.JSONKeys.CONTAINER))
                        metricsMap.put(AnalyzerConstants.MetricName.valueOf(metric.getName()), metric);
                }
                List<K8sObject> k8sObjectList = new ArrayList<>();
                HashMap<String, ContainerData> containerDataMap = new HashMap<>();
                for (K8sObject k8sObject : kruizeObject.getKubernetes_objects()) {
                    for (ContainerData containerData : k8sObject.getContainerDataMap().values()) {
                        containerDataMap.put(containerData.getContainer_name(), new ContainerData(
                                containerData.getContainer_name(), containerData.getContainer_image_name(), new ContainerRecommendations(), metricsMap));
                    }
                    k8sObject.setContainerDataMap(containerDataMap);
                    k8sObjectList.add(k8sObject);
                }
                kruizeObject.setKubernetes_objects(k8sObjectList);
            } catch (Exception e) {
                LOGGER.error("Failed to set Performance Profile Metrics to the Kruize Object: {}", e.getMessage());
            }
        }
    }

    public boolean isSuccess() {
        return success;
    }

    public void setSuccess(boolean success) {
        this.success = success;
    }

    public String getErrorMessage() {
        return errorMessage;
    }

    public void setErrorMessage(String errorMessage) {
        this.errorMessage = errorMessage;
    }

    public void markFailed(String message) {
        setSuccess(false);
        setErrorMessage(message);
    }

    /**
     * Check if all mandatory values are present.
     *
     * @param expObj - KruizeObject whose mandatory fields needs to be validated
     * @return - Returns the object containing the validation details
     */
    public ValidationOutputData validateMandatoryFields(KruizeObject expObj) {
        List<String> missingMandatoryFields = new ArrayList<>();
        ValidationOutputData validationOutputData = new ValidationOutputData(false, null, null);
        boolean missingDeploySelector = true;
        boolean missingLocalDatasource = false;
        boolean missingNamespaceData = false;

        String errorMsg = "";
        mandatoryFields.forEach(
                mField -> {
                    String methodName = "get" + mField.substring(0, 1).toUpperCase() + mField.substring(1);
                    try {
                        Method getNameMethod = expObj.getClass().getMethod(methodName);
                        if (getNameMethod.invoke(expObj) == null) {
                            missingMandatoryFields.add(mField);
                        }
                    } catch (NoSuchMethodException | IllegalAccessException | InvocationTargetException e) {
                        LOGGER.error("Method name for {} does not exist and the error is {}", mField, e.getMessage());
                    }
                }
        );
        if (missingMandatoryFields.size() == 0) {
            try {
                if (expObj.getExperiment_usecase_type().isRemote_monitoring() || expObj.getExperiment_usecase_type().isLocal_monitoring()) {
                    mandatoryFieldsForLocalRemoteMonitoring.forEach(
                            mField -> {
                                String methodName = "get" + mField.substring(0, 1).toUpperCase() + mField.substring(1);
                                try {
                                    Method getNameMethod = expObj.getClass().getMethod(methodName);
                                    if (getNameMethod.invoke(expObj) == null) {
                                        missingMandatoryFields.add(mField);
                                    }
                                } catch (NoSuchMethodException | IllegalAccessException | InvocationTargetException e) {
                                    LOGGER.error("Method name for {} does not exist and the error is {}", mField, e.getMessage());
                                }
                            }
                    );
                }

                if (!missingMandatoryFields.isEmpty()) {
                    errorMsg = String.format("Mandatory parameters missing %s ", missingMandatoryFields);
                    validationOutputData.setErrorCode(HttpServletResponse.SC_BAD_REQUEST);
                    validationOutputData.setSuccess(false);
                    validationOutputData.setMessage(errorMsg);
                    return validationOutputData;
                }

                if (AnalyzerConstants.AUTO.equalsIgnoreCase(expObj.getMode()) || AnalyzerConstants.RECREATE.equalsIgnoreCase(expObj.getMode())) {
                    // only vpa specific check for multiple term & model

                    if (expObj.getRecommendation_settings().getTermSettings() != null &&
                            expObj.getRecommendation_settings().getTermSettings().getTerms() != null &&
                            expObj.getRecommendation_settings().getTermSettings().getTerms().size() > 1) {
                        // Checks for multiple terms and throws error
                        errorMsg = AnalyzerErrorConstants.APIErrors.CreateExperimentAPI.MULTIPLE_TERMS_UNSUPPORTED;
                        validationOutputData.setErrorCode(HttpServletResponse.SC_BAD_REQUEST);
                        validationOutputData.setSuccess(false);
                        validationOutputData.setMessage(errorMsg);
                        return validationOutputData;
                    }
                    // Check for multiple models
                    if (expObj.getRecommendation_settings().getModelSettings() != null &&
                            expObj.getRecommendation_settings().getModelSettings().getModels() != null &&
                            expObj.getRecommendation_settings().getModelSettings().getModels().size() > 1) {
                        errorMsg = AnalyzerErrorConstants.APIErrors.CreateExperimentAPI.MULTIPLE_MODELS_UNSUPPORTED;
                        validationOutputData.setErrorCode(HttpServletResponse.SC_BAD_REQUEST);
                        validationOutputData.setSuccess(false);
                        validationOutputData.setMessage(errorMsg);
                        return validationOutputData;
                    }
                }

                // common check for terms and models
                if (expObj.getRecommendation_settings().getTermSettings() != null &&
                        expObj.getRecommendation_settings().getTermSettings().getTerms() != null ) {
                    Set<String> validTerms = Set.of(KruizeConstants.JSONKeys.SHORT, KruizeConstants.JSONKeys.MEDIUM, KruizeConstants.JSONKeys.LONG);

                    for(String term: expObj.getRecommendation_settings().getTermSettings().getTerms()) {
                        // Check for whitespace in terms
                        if (term == null || term.trim().isEmpty()) {
                            errorMsg = AnalyzerErrorConstants.APIErrors.CreateExperimentAPI.EMPTY_NOT_ALLOWED;
                            validationOutputData.setErrorCode(HttpServletResponse.SC_BAD_REQUEST);
                            validationOutputData.setSuccess(false);
                            validationOutputData.setMessage(errorMsg);
                            return validationOutputData;
                        }
                        // Check for correct term in terms
                        if (!validTerms.contains(term)) {
                            errorMsg = AnalyzerErrorConstants.APIErrors.CreateExperimentAPI.INVALID_TERM_NAME;
                            validationOutputData.setErrorCode(HttpServletResponse.SC_BAD_REQUEST);
                            validationOutputData.setSuccess(false);
                            validationOutputData.setMessage(errorMsg);
                            return validationOutputData;
                        }
                    }
                }

                if (expObj.getRecommendation_settings().getModelSettings() != null &&
                        expObj.getRecommendation_settings().getModelSettings().getModels() != null) {
                    Set<String> validModels = Set.of(KruizeConstants.JSONKeys.COST, KruizeConstants.JSONKeys.PERFORMANCE);

                    for (String model: expObj.getRecommendation_settings().getModelSettings().getModels()) {
                        if (model == null || model.trim().isEmpty()) {
                            errorMsg = AnalyzerErrorConstants.APIErrors.CreateExperimentAPI.EMPTY_NOT_ALLOWED;
                            validationOutputData.setErrorCode(HttpServletResponse.SC_BAD_REQUEST);
                            validationOutputData.setSuccess(false);
                            validationOutputData.setMessage(errorMsg);
                            return validationOutputData;
                        }
                        if (!validModels.contains(model)) {
                            errorMsg = AnalyzerErrorConstants.APIErrors.CreateExperimentAPI.INVALID_MODEL_NAME;
                            validationOutputData.setErrorCode(HttpServletResponse.SC_BAD_REQUEST);
                            validationOutputData.setSuccess(false);
                            validationOutputData.setMessage(errorMsg);
                            return validationOutputData;
                        }
                    }
                }

                // resource_scope_settings is optional; when absent the model default applies
                String scopeError = validateResourceScopeSettings(expObj.getRecommendation_settings().getResourceScopeSettings());
                if (scopeError != null) {
                    validationOutputData.setErrorCode(HttpServletResponse.SC_BAD_REQUEST);
                    validationOutputData.setSuccess(false);
                    validationOutputData.setMessage(scopeError);
                    return validationOutputData;
                }

                String depType = "";
                if (expObj.getExperiment_usecase_type().isRemote_monitoring()) {
                    // In case of RM, kubernetes_obj is mandatory
                    if (expObj.getExperimentType().equals(AnalyzerConstants.ExperimentType.CONTAINER)) {
                        mandatoryDeploymentSelector = Collections.singletonList(AnalyzerConstants.KUBERNETES_OBJECTS);
                        // check for valid k8stype
                        for (K8sObject k8sObject : expObj.getKubernetes_objects()) {
                            AnalyzerConstants.K8S_OBJECT_TYPES type = Arrays.stream(AnalyzerConstants.K8S_OBJECT_TYPES.values())
                                    .filter(k8sType -> k8sType.equals(getApproriateK8sObjectType(k8sObject.getType())))
                                    .findFirst()
                                    .orElse(null);
                            if (type == null) {
                                depType = k8sObject.getType();
                                invalidType = true;
                                break;
                            }
                        }
                    }
                } else if (expObj.getExperiment_usecase_type().isLocal_monitoring()) {
                    if (null == expObj.getDataSource()) {
                        errorMsg = errorMsg.concat(String.format(LOCAL_MONITORING_DATASOURCE_MANDATORY, expObj.getExperimentName()));
                        missingLocalDatasource = true;
                    }
                }
                // Namespace experiment validation for both remote and local monitoring
                if (expObj.getExperimentType().equals(AnalyzerConstants.ExperimentType.NAMESPACE)){
                    for (K8sObject k8sObject : expObj.getKubernetes_objects()) {
                        if (null == k8sObject.getNamespaceDataMap() || k8sObject.getNamespaceDataMap().isEmpty()) {
                            errorMsg = errorMsg.concat(String.format(AnalyzerErrorConstants.APIErrors.CreateExperimentAPI.MISSING_NAMESPACE_DATA, expObj.getExperimentType().toString()));
                            missingNamespaceData = true;
                        } else {
                            for (NamespaceData namespaceData : k8sObject.getNamespaceDataMap().values()) {
                                if (null == namespaceData.getNamespace_name()) {
                                    errorMsg = errorMsg.concat(String.format(AnalyzerErrorConstants.APIErrors.CreateExperimentAPI.MISSING_NAMESPACE, expObj.getExperimentType().toString()));
                                    missingNamespaceData = true;
                                    break;
                                }
                            }
                        }
                    }
                }

                for (String mField : mandatoryDeploymentSelector) {
                    String methodName = "get" + mField.substring(0, 1).toUpperCase() + mField.substring(1);
                    try {
                        Method getNameMethod = KruizeObject.class.getMethod(methodName);
                        if (getNameMethod.invoke(expObj) != null) {
                            missingDeploySelector = false;
                        }
                    } catch (NoSuchMethodException | IllegalAccessException | InvocationTargetException e) {
                        //LOGGER.warn("Method name for {} does not exist and the error is {}", mField, e.getMessage());
                    }
                }
                if (invalidType)
                    errorMsg = errorMsg.concat(String.format("Invalid deployment type: %s", depType));
                if (missingDeploySelector)
                    errorMsg = errorMsg.concat(String.format("Either parameter should be present: %s", mandatoryDeploymentSelector));
                if (invalidType || missingDeploySelector || missingLocalDatasource || missingNamespaceData) {
                    validationOutputData.setErrorCode(HttpServletResponse.SC_BAD_REQUEST);
                    validationOutputData.setSuccess(false);
                    validationOutputData.setMessage(errorMsg);
                } else {
                    validationOutputData.setSuccess(true);
                }
            } catch (Exception e) {
                validationOutputData.setErrorCode(HttpServletResponse.SC_INTERNAL_SERVER_ERROR);
                validationOutputData.setSuccess(false);
                errorMsg = errorMsg.concat(e.getMessage());
                validationOutputData.setMessage(errorMsg);
            }
        } else {
            errorMsg = errorMsg.concat(String.format("Mandatory parameters missing %s ", missingMandatoryFields));
            validationOutputData.setErrorCode(HttpServletResponse.SC_BAD_REQUEST);
            validationOutputData.setSuccess(false);
            validationOutputData.setMessage(errorMsg);
        }
        return validationOutputData;
    }

    /**
     * Validates the optional resource_scope_settings of an experiment.
     * Rejects an empty object, an empty list for a key, unknown scope strings, and 'idle' for memory.
     * 'all' combined with other scopes is accepted (the other values are redundant) and a warning is logged.
     *
     * @param settings the settings to validate, may be null (absent)
     * @return an error message if invalid, or null if valid or absent
     */
    private String validateResourceScopeSettings(ResourceScopeSettings settings) {
        if (settings == null) {
            return null;
        }
        List<String> cpuScopes = settings.getCpu();
        List<String> memoryScopes = settings.getMemory();
        if (cpuScopes == null && memoryScopes == null) {
            return AnalyzerErrorConstants.APIErrors.CreateExperimentAPI.RESOURCE_SCOPE_SETTINGS_EMPTY;
        }

        if (cpuScopes != null) {
            if (cpuScopes.isEmpty()) {
                return String.format(AnalyzerErrorConstants.APIErrors.CreateExperimentAPI.RESOURCE_SCOPE_EMPTY_LIST,
                        KruizeConstants.JSONKeys.CPU);
            }
            for (String scope : cpuScopes) {
                if (RecommendationScope.fromString(scope) == null) {
                    return String.format(AnalyzerErrorConstants.APIErrors.CreateExperimentAPI.INVALID_CPU_SCOPE, scope);
                }
            }
            warnIfAllWithOthers(KruizeConstants.JSONKeys.CPU, cpuScopes);
        }

        if (memoryScopes != null) {
            if (memoryScopes.isEmpty()) {
                return String.format(AnalyzerErrorConstants.APIErrors.CreateExperimentAPI.RESOURCE_SCOPE_EMPTY_LIST,
                        KruizeConstants.JSONKeys.MEMORY);
            }
            for (String scope : memoryScopes) {
                RecommendationScope parsed = RecommendationScope.fromString(scope);
                if (parsed == null) {
                    return String.format(AnalyzerErrorConstants.APIErrors.CreateExperimentAPI.INVALID_MEMORY_SCOPE, scope);
                }
                if (parsed == RecommendationScope.IDLE) {
                    return AnalyzerErrorConstants.APIErrors.CreateExperimentAPI.IDLE_NOT_VALID_FOR_MEMORY;
                }
            }
            warnIfAllWithOthers(KruizeConstants.JSONKeys.MEMORY, memoryScopes);
        }
        return null;
    }

    /**
     * Called only after every scope has been validated. The canonical scope values are logged, not the request
     * strings, because the request strings are accepted with surrounding whitespace or control characters
     * (e.g. CR/LF) and would otherwise allow log forging.
     */
    private void warnIfAllWithOthers(String resource, List<String> scopes) {
        List<String> canonicalScopes = scopes.stream()
                .map(s -> RecommendationScope.fromString(s).getValue())
                .collect(Collectors.toList());
        if (canonicalScopes.size() > 1 && canonicalScopes.contains(RecommendationScope.ALL.getValue())) {
            LOGGER.warn("resource_scope_settings.{} contains 'all' together with other scopes {}; 'all' already matches every state",
                    resource, canonicalScopes);
        }
    }

    @Override
    public String toString() {
        return "ExperimentValidation{" +
                "success=" + success +
                ", errorMessage='" + errorMessage + '\'' +
                '}';
    }
}
