/*******************************************************************************
 * Copyright (c) 2024 Red Hat, IBM Corporation and others.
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

package com.autotune.analyzer.services;

import com.autotune.analyzer.adapters.DeviceDetailsAdapter;
import com.autotune.analyzer.adapters.RecommendationItemAdapter;
import com.autotune.analyzer.exceptions.InvalidValueException;
import com.autotune.analyzer.exceptions.PerformanceProfileResponse;
import com.autotune.analyzer.performanceProfiles.MetricProfileCollection;
import com.autotune.analyzer.performanceProfiles.PerformanceProfile;
import com.autotune.analyzer.performanceProfiles.utils.PerformanceProfileUtil;
import com.autotune.analyzer.serviceObjects.Converters;
import com.autotune.analyzer.utils.AnalyzerConstants;
import com.autotune.analyzer.utils.AnalyzerErrorConstants;
import com.autotune.analyzer.utils.GsonUTCDateAdapter;
import com.autotune.common.data.ValidationOutputData;
import com.autotune.common.data.metrics.Metric;
import com.autotune.common.data.result.ContainerData;
import com.autotune.common.data.system.info.device.DeviceDetails;
import com.autotune.database.dao.ExperimentDAOImpl;
import com.autotune.database.service.ExperimentDBService;
import com.autotune.utils.KruizeConstants;
import com.autotune.utils.KruizeSupportedTypes;
import com.autotune.utils.Utils;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.google.gson.*;
import org.json.JSONException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.servlet.ServletConfig;
import javax.servlet.ServletException;
import javax.servlet.annotation.WebServlet;
import javax.servlet.http.HttpServlet;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.Serial;
import java.lang.reflect.Type;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

import static com.autotune.analyzer.utils.AnalyzerConstants.ServiceConstants.CHARACTER_ENCODING;
import static com.autotune.analyzer.utils.AnalyzerConstants.ServiceConstants.JSON_CONTENT_TYPE;

/**
 * REST API to create metric profile .
 */
@WebServlet(asyncSupported = true)
public class MetricProfileService extends HttpServlet {
    @Serial
    private static final long serialVersionUID = 1L;
    private static final Logger LOGGER = LoggerFactory.getLogger(MetricProfileService.class);
    private ConcurrentHashMap<String, PerformanceProfile> metricProfilesMap;

    @Override
    public void init(ServletConfig config) throws ServletException {
        super.init(config);
        metricProfilesMap = (ConcurrentHashMap<String, PerformanceProfile>) getServletContext()
                .getAttribute(AnalyzerConstants.PerformanceProfileConstants.METRIC_PROFILE_MAP);
    }

    /**
     * Validate and create new Metric Profile.
     *
     * @param request
     * @param response
     * @throws IOException
     */
    @Override
    protected void doPost(HttpServletRequest request, HttpServletResponse response) throws IOException {
        try {
            Map<String, PerformanceProfile> metricProfilesMap = new ConcurrentHashMap<>();
            String inputData = request.getReader().lines().collect(Collectors.joining());
            PerformanceProfile metricProfile = Converters.KruizeObjectConverters.convertInputJSONToCreateMetricProfile(inputData);
            ValidationOutputData validationOutputData = PerformanceProfileUtil.validateAndAddMetricProfile(metricProfilesMap, metricProfile);
            if (validationOutputData.isSuccess()) {
                ValidationOutputData addedToDB = new ExperimentDBService().addMetricProfileToDB(metricProfile);
                if (addedToDB.isSuccess()) {
                    metricProfilesMap.put(String.valueOf(metricProfile.getMetadata().get("name")), metricProfile);
                    getServletContext().setAttribute(AnalyzerConstants.PerformanceProfileConstants.METRIC_PROFILE_MAP, metricProfilesMap);
                    LOGGER.debug(KruizeConstants.MetricProfileAPIMessages.ADD_METRIC_PROFILE_TO_DB_WITH_VERSION,
                            metricProfile.getMetadata().get("name").asText(), metricProfile.getProfile_version());
                    // Store metric profile in-memory collection
                    MetricProfileCollection metricProfileCollection = MetricProfileCollection.getInstance();
                    metricProfileCollection.addMetricProfile(metricProfile);

                    sendSuccessResponse(response, String.format(KruizeConstants.MetricProfileAPIMessages.CREATE_METRIC_PROFILE_SUCCESS_MSG, metricProfile.getMetadata().get("name").asText()));
                } else if (null != addedToDB.getErrorCode() && HttpServletResponse.SC_CONFLICT == addedToDB.getErrorCode()) {
                    // a unique/primary key violation on insert means the profile already exists (e.g. concurrent create)
                    sendErrorResponse(response, null, HttpServletResponse.SC_CONFLICT,
                            "Validation failed: " + AnalyzerErrorConstants.AutotuneObjectErrors.DUPLICATE_METRIC_PROFILE
                                    + metricProfile.getMetadata().get("name").asText());
                } else {
                    // a failed DB insert is a server side failure, the cause is logged but not disclosed to the client
                    LOGGER.error(KruizeConstants.MetricProfileAPIMessages.CREATE_METRIC_PROFILE_UNEXPECTED_ERROR,
                            Utils.sanitizeForLog(addedToDB.getMessage()));
                    sendErrorResponse(response, null, HttpServletResponse.SC_INTERNAL_SERVER_ERROR,
                            AnalyzerErrorConstants.INTERNAL_SERVER_ERROR_MSG);
                }
            } else {
                int errorCode = null != validationOutputData.getErrorCode()
                        ? validationOutputData.getErrorCode() : HttpServletResponse.SC_BAD_REQUEST;
                if (errorCode >= HttpServletResponse.SC_INTERNAL_SERVER_ERROR) {
                    // server side failure, the cause is logged but not disclosed to the client
                    LOGGER.error(KruizeConstants.MetricProfileAPIMessages.CREATE_METRIC_PROFILE_UNEXPECTED_ERROR,
                            Utils.sanitizeForLog(validationOutputData.getMessage()));
                    sendErrorResponse(response, null, errorCode, AnalyzerErrorConstants.INTERNAL_SERVER_ERROR_MSG);
                } else {
                    sendErrorResponse(response, null, errorCode, validationOutputData.getMessage());
                }
            }
        } catch (JSONException | JsonParseException | JsonProcessingException | InvalidValueException e) {
            // malformed or invalid input is a client error
            LOGGER.error(KruizeConstants.MetricProfileAPIMessages.CREATE_METRIC_PROFILE_INVALID_INPUT,
                    Utils.sanitizeForLog(e.getMessage()));
            sendErrorResponse(response, null, HttpServletResponse.SC_BAD_REQUEST, "Validation failed: " + e.getMessage());
        } catch (Exception e) {
            // unexpected errors are server errors, the details are logged but not disclosed to the client
            LOGGER.error(KruizeConstants.MetricProfileAPIMessages.CREATE_METRIC_PROFILE_UNEXPECTED_ERROR,
                    Utils.sanitizeForLog(e.getMessage()));
            sendErrorResponse(response, null, HttpServletResponse.SC_INTERNAL_SERVER_ERROR, AnalyzerErrorConstants.INTERNAL_SERVER_ERROR_MSG);
        }
    }

    /**
     * Get List of Metric Profiles
     *
     * @param request
     * @param response
     * @throws ServletException
     * @throws IOException
     */
    @Override
    protected void doGet(HttpServletRequest request, HttpServletResponse response) throws ServletException, IOException {
        response.setContentType(JSON_CONTENT_TYPE);
        response.setCharacterEncoding(CHARACTER_ENCODING);
        response.setStatus(HttpServletResponse.SC_OK);
        String gsonStr = "[]";

        ConcurrentHashMap<String, PerformanceProfile> metricProfilesMap = new ConcurrentHashMap<>();
        String metricProfileName = request.getParameter(AnalyzerConstants.PerformanceProfileConstants.METRIC_PROFILE_NAME);
        String verbose = request.getParameter(AnalyzerConstants.ServiceConstants.VERBOSE);
        String internalVerbose = "false";
        boolean error = false;

        // validate Query params
        Set<String> invalidParams = new HashSet<>();
        for (String param : request.getParameterMap().keySet()) {
            if (!KruizeSupportedTypes.LIST_METRIC_PROFILES_QUERY_PARAMS_SUPPORTED.contains(param)) {
                invalidParams.add(param);
            }
        }

        // Fetch metric profiles based on the query parameters using the in-memory storage collection
        try {
            if (invalidParams.isEmpty()) {
                if (null != verbose) {
                    internalVerbose = verbose;
                }

                try {
                    if (null != metricProfileName && !metricProfileName.isEmpty()) {
                        internalVerbose = "true";
                        loadMetricProfilesFromCollection(metricProfilesMap, metricProfileName);
                    } else {
                        loadAllMetricProfilesFromCollection(metricProfilesMap);
                    }

                    // Check if metric profile exists
                    if (metricProfileName != null && !metricProfilesMap.containsKey(metricProfileName)) {
                        error = true;
                        sendErrorResponse(
                                response,
                                new Exception(AnalyzerErrorConstants.APIErrors.ListMetricProfileAPI.INVALID_METRIC_PROFILE_NAME_EXCPTN),
                                HttpServletResponse.SC_BAD_REQUEST,
                                String.format(AnalyzerErrorConstants.APIErrors.ListMetricProfileAPI.INVALID_METRIC_PROFILE_NAME_MSG, metricProfileName)
                        );
                    } else if (null == metricProfileName && metricProfilesMap.isEmpty()) {
                        error = true;
                        sendErrorResponse(
                                response,
                                new Exception(AnalyzerErrorConstants.APIErrors.ListMetricProfileAPI.NO_METRIC_PROFILES_EXCPTN),
                                HttpServletResponse.SC_BAD_REQUEST,
                                AnalyzerErrorConstants.APIErrors.ListMetricProfileAPI.NO_METRIC_PROFILES
                        );
                    }

                    if (!error) {
                        Collection<PerformanceProfile> values = metricProfilesMap.values();
                        // create Gson Object
                        Gson gsonObj = createGsonObject();

                        if (internalVerbose.equals("false")) {
                            Collection<JsonObject> filteredValues = new ArrayList<>();
                            for(PerformanceProfile performanceProfile: values) {
                                JsonObject jsonObject = new JsonObject();
                                jsonObject.addProperty("name", performanceProfile.getMetadata().get("name").asText());
                                filteredValues.add(jsonObject);
                            }
                            gsonStr = gsonObj.toJson(filteredValues);
                        } else {
                            gsonStr = gsonObj.toJson(values);
                        }
                        response.getWriter().println(gsonStr);
                        response.getWriter().close();
                    }
                } catch (Exception e) {
                    LOGGER.error("Exception: {}", e.getMessage());
                    e.printStackTrace();
                    sendErrorResponse(response, e, HttpServletResponse.SC_INTERNAL_SERVER_ERROR, e.getMessage());
                }
            } else {
                sendErrorResponse(
                        response,
                        new Exception(AnalyzerErrorConstants.APIErrors.ListMetricProfileAPI.INVALID_QUERY_PARAM),
                        HttpServletResponse.SC_BAD_REQUEST,
                        String.format(AnalyzerErrorConstants.APIErrors.ListMetricProfileAPI.INVALID_QUERY_PARAM, invalidParams)
                );
            }
        } catch (Exception e) {
            LOGGER.error(KruizeConstants.MetricProfileAPIMessages.LOAD_METRIC_PROFILE_FAILURE, e.getMessage());
            sendErrorResponse(response, e, HttpServletResponse.SC_INTERNAL_SERVER_ERROR, e.getMessage());
        }
    }

    /**
     * TODO: Need to implement
     * Update Metric Profile
     *
     * @param req
     * @param resp
     * @throws ServletException
     * @throws IOException
     */
    @Override
    protected void doPut(HttpServletRequest req, HttpServletResponse resp) throws ServletException, IOException {
        super.doPut(req, resp);
    }

    /**
     * Delete Metric profile
     * Handles the DELETE request for deleting metric profile - DELETE /deleteMetricProfile
     *
     * Supported Query Parameters -
     * name	- metric profile name to be deleted(required)
     *
     * @param request
     * @param response
     * @throws ServletException
     * @throws IOException
     */
    @Override
    protected void doDelete(HttpServletRequest request, HttpServletResponse response) throws ServletException, IOException {
        response.setContentType(JSON_CONTENT_TYPE);
        response.setCharacterEncoding(CHARACTER_ENCODING);
        response.setStatus(HttpServletResponse.SC_OK);

        ConcurrentHashMap<String, PerformanceProfile> metricProfilesMap = new ConcurrentHashMap<>();
        String metricProfileName = request.getParameter(AnalyzerConstants.PerformanceProfileConstants.METRIC_PROFILE_NAME);

        if (null == metricProfileName || metricProfileName.isEmpty()) {
            sendErrorResponse(
                    response,
                    new Exception(AnalyzerErrorConstants.APIErrors.DeleteMetricProfileAPI.MISSING_METRIC_PROFILE_NAME_EXCPTN),
                    HttpServletResponse.SC_BAD_REQUEST,
                    String.format(AnalyzerErrorConstants.APIErrors.DeleteMetricProfileAPI.MISSING_METRIC_PROFILE_NAME_MSG)
            );
            return;
        }

        try {
            // load specified metric profile
            loadMetricProfilesFromCollection(metricProfilesMap, metricProfileName);

            // Check if metric profile exists
            if (!metricProfilesMap.isEmpty() && metricProfilesMap.containsKey(metricProfileName)) {
                try {
                    // Deletes database and in-memory metric profile object stored
                    deleteMetricProfile(metricProfileName);
                    metricProfilesMap.remove(metricProfileName);
                } catch (NoSuchElementException e) {
                    // the profile is not present in the DB, this is a client error
                    sendErrorResponse(
                            response,
                            null,
                            HttpServletResponse.SC_BAD_REQUEST,
                            String.format(AnalyzerErrorConstants.APIErrors.DeleteMetricProfileAPI.INVALID_METRIC_PROFILE_NAME_MSG, metricProfileName));
                    return;
                } catch (Exception e) {
                    LOGGER.error(KruizeConstants.MetricProfileAPIMessages.DELETE_METRIC_PROFILE_ERROR,
                            Utils.sanitizeForLog(e.getMessage()));
                    sendErrorResponse(
                            response,
                            null,
                            HttpServletResponse.SC_INTERNAL_SERVER_ERROR,
                            AnalyzerErrorConstants.INTERNAL_SERVER_ERROR_MSG);
                    return;
                }
            } else {
                sendErrorResponse(
                        response,
                        new Exception(AnalyzerErrorConstants.APIErrors.DeleteMetricProfileAPI.INVALID_METRIC_PROFILE_NAME_EXCPTN),
                        HttpServletResponse.SC_BAD_REQUEST,
                        String.format(AnalyzerErrorConstants.APIErrors.DeleteMetricProfileAPI.INVALID_METRIC_PROFILE_NAME_MSG, metricProfileName)
                );
                return;
            }

            sendSuccessResponse(response, String.format(KruizeConstants.MetricProfileAPIMessages.DELETE_METRIC_PROFILE_SUCCESS_MSG, metricProfileName));

        } catch (Exception e) {
            LOGGER.error(KruizeConstants.MetricProfileAPIMessages.DELETE_METRIC_PROFILE_ERROR,
                    Utils.sanitizeForLog(e.getMessage()));
            sendErrorResponse(response, null, HttpServletResponse.SC_INTERNAL_SERVER_ERROR,
                    AnalyzerErrorConstants.INTERNAL_SERVER_ERROR_MSG);
        }
    }

    /**
     * Send success response in case of no errors or exceptions.
     *
     * @param response
     * @param message
     * @throws IOException
     */
    private void sendSuccessResponse(HttpServletResponse response, String message) throws IOException {
        response.setContentType(JSON_CONTENT_TYPE);
        response.setCharacterEncoding(CHARACTER_ENCODING);
        response.setStatus(HttpServletResponse.SC_CREATED);
        PrintWriter out = response.getWriter();
        out.append(
                new Gson().toJson(
                        new PerformanceProfileResponse(message +
                                KruizeConstants.MetricProfileAPIMessages.VIEW_METRIC_PROFILES_MSG,
                                HttpServletResponse.SC_CREATED, "", "SUCCESS")
                )
        );
        out.flush();
    }

    /**
     * Send response containing corresponding error message in case of failures and exceptions
     *
     * @param response
     * @param e
     * @param httpStatusCode
     * @param errorMsg
     * @throws IOException
     */
    public void sendErrorResponse(HttpServletResponse response, Exception e, int httpStatusCode, String errorMsg) throws
            IOException {
        if (null != e) {
            LOGGER.error(Utils.sanitizeForLog(e.toString()));
            if (null == errorMsg)
                errorMsg = e.getMessage();
        }
        response.sendError(httpStatusCode, errorMsg);
    }

    private void loadMetricProfilesFromCollection(Map<String, PerformanceProfile> metricProfilesMap, String metricProfileName) {
        try {
            MetricProfileCollection metricProfileCollection = MetricProfileCollection.getInstance();
            if (null != metricProfileName && !metricProfileName.isEmpty()) {
                PerformanceProfile metricProfile = metricProfileCollection.getMetricProfileCollection().get(metricProfileName);
                metricProfilesMap.put(metricProfileName, metricProfile);
            }
        } catch (Exception e) {
            LOGGER.error("Failed to load saved metric profile data: {} ", e.getMessage());
        }
    }

    private void loadAllMetricProfilesFromCollection(Map<String, PerformanceProfile> metricProfilesMap) {
        try {
            MetricProfileCollection metricProfileCollection = MetricProfileCollection.getInstance();
            metricProfilesMap.putAll(metricProfileCollection.getMetricProfileCollection());
        } catch (Exception e) {
            LOGGER.error("Failed to load all the metric profiles data: {} ", e.getMessage());
        }
    }

    /**
     * Deletes the metric profile from the database and, only after a successful delete, from the in-memory collection.
     *
     * @param metricProfileName Name of the metric profile to be deleted
     * @throws NoSuchElementException if the profile is not found in the database
     * @throws IllegalStateException  if the delete from the database fails
     */
    private void deleteMetricProfile(String metricProfileName) {
        MetricProfileCollection metricCollection = MetricProfileCollection.getInstance();
        PerformanceProfile observed = metricCollection.getMetricProfileCollection().get(metricProfileName);
        // delete the metric profile from DB
        ValidationOutputData deletedMetricProfileFromDB = new ExperimentDAOImpl().deleteKruizeMetricProfileEntryByName(metricProfileName);
        if (deletedMetricProfileFromDB.isSuccess()) {
            // remove in-memory metric profile only if it is still the instance the delete observed
            if (null != observed) {
                metricCollection.getMetricProfileCollection().remove(metricProfileName, observed);
            }
            LOGGER.debug(KruizeConstants.MetricProfileAPIMessages.DELETE_METRIC_PROFILE_FROM_DB_SUCCESS_MSG);
        } else if (null != deletedMetricProfileFromDB.getErrorCode()
                && HttpServletResponse.SC_NOT_FOUND == deletedMetricProfileFromDB.getErrorCode()) {
            throw new NoSuchElementException(deletedMetricProfileFromDB.getMessage());
        } else {
            throw new IllegalStateException(deletedMetricProfileFromDB.getMessage());
        }
    }

    private Gson createGsonObject() {
        return new GsonBuilder()
                .disableHtmlEscaping()
                .setPrettyPrinting()
                .enableComplexMapKeySerialization()
                .registerTypeAdapter(Date.class, new GsonUTCDateAdapter())
                .registerTypeAdapter(AnalyzerConstants.RecommendationItem.class, new RecommendationItemAdapter())
                .registerTypeAdapter(DeviceDetails.class, new DeviceDetailsAdapter())
                // a custom serializer for serializing metadata of JsonNode type.
                .registerTypeAdapter(JsonNode.class, new JsonSerializer<JsonNode>() {
                    @Override
                    public JsonElement serialize(JsonNode jsonNode, Type typeOfSrc, JsonSerializationContext context) {
                        if (jsonNode instanceof ObjectNode) {
                            ObjectNode objectNode = (ObjectNode) jsonNode;
                            JsonObject metadataJson = new JsonObject();

                            // Extract the "name" field directly if it exists
                            if (objectNode.has("name")) {
                                metadataJson.addProperty("name", objectNode.get("name").asText());
                            }

                            return metadataJson;
                        }
                        return context.serialize(jsonNode);
                    }
                })
                .setExclusionStrategies(new ExclusionStrategy() {
                    @Override
                    public boolean shouldSkipField(FieldAttributes f) {
                        return f.getDeclaringClass() == Metric.class && (
                                f.getName().equals("trialSummaryResult")
                                        || f.getName().equals("cycleDataMap")
                        ) ||
                                f.getDeclaringClass() == ContainerData.class && (
                                        f.getName().equalsIgnoreCase("metrics")
                                );
                    }

                    @Override
                    public boolean shouldSkipClass(Class<?> aClass) {
                        return false;
                    }
                })
                .create();
    }
}
