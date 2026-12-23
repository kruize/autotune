"""
Copyright (c) 2022, 2022 Red Hat, IBM Corporation and others.

Licensed under the Apache License, Version 2.0 (the "License");
you may not use this file except in compliance with the License.
You may obtain a copy of the License at

    http://www.apache.org/licenses/LICENSE-2.0

Unless required by applicable law or agreed to in writing, software
distributed under the License is distributed on an "AS IS" BASIS,
WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
See the License for the specific language governing permissions and
limitations under the License.
"""

import json
import time
import os
import requests
import subprocess
import pytest
import urllib3

urllib3.disable_warnings(urllib3.exceptions.InsecureRequestWarning)

# Disable SSL verification for self-signed OpenShift router certs in HTTPS test environments
if os.environ.get('KRUIZE_SCHEME', 'http') == 'https':
    _orig_request = requests.api.request
    def _request_no_verify(method, url, **kwargs):
        kwargs.setdefault('verify', False)
        return _orig_request(method, url, **kwargs)
    requests.api.request = _request_no_verify


def get_kruize_url():
    return URL


def form_kruize_url(cluster_type, SERVER_IP=None):
    global URL

    scheme = os.environ.get('KRUIZE_SCHEME', 'http')

    if cluster_type == "openshift" and scheme == "https":
        existing_tls = subprocess.run(
            ['oc get route kruize -n openshift-tuning -o jsonpath="{.spec.tls.termination}"'],
            shell=True, stdout=subprocess.PIPE, stderr=subprocess.PIPE)
        tls_value = existing_tls.stdout.decode('utf-8').strip().strip('"')
        if existing_tls.returncode == 0 and not tls_value:
            subprocess.run(['oc delete route kruize -n openshift-tuning'],
                          shell=True, stdout=subprocess.PIPE, stderr=subprocess.PIPE)
        result = subprocess.run(['oc create route edge kruize --service=kruize -n openshift-tuning'],
                      shell=True, stdout=subprocess.PIPE, stderr=subprocess.PIPE)
        if result.returncode != 0:
            verify = subprocess.run(
                ['oc get route kruize -n openshift-tuning -o jsonpath="{.spec.tls.termination}"'],
                shell=True, stdout=subprocess.PIPE, stderr=subprocess.PIPE)
            if 'edge' not in verify.stdout.decode('utf-8'):
                raise RuntimeError("Failed to create or verify edge route for kruize")

        ip = subprocess.run(
            ['oc get route kruize -n openshift-tuning -o jsonpath="{.spec.host}"'],
            shell=True, stdout=subprocess.PIPE, stderr=subprocess.PIPE)
        route_host = ip.stdout.decode('utf-8').strip().strip('"')
        if not route_host:
            raise RuntimeError("Failed to get route host for kruize edge route")
        subprocess.run(['oc annotate route kruize -n openshift-tuning --overwrite haproxy.router.openshift.io/timeout=300s'],
                       shell=True, stdout=subprocess.PIPE, stderr=subprocess.PIPE)
        URL = scheme + "://" + route_host
        print("IP = ", route_host)
        print("\nKRUIZE AUTOTUNE URL = ", URL)
        return

    if SERVER_IP is not None:
        URL = scheme + "://" + str(SERVER_IP)
        print("\nKRUIZE AUTOTUNE URL = ", URL)
        return

    if (cluster_type == "local"):
        AUTOTUNE_PORT = 8080
        SERVER_IP = '127.0.0.1'
        URL = "http://" + str(SERVER_IP) + ":" + str(AUTOTUNE_PORT)
    if (cluster_type == "minikube"):
        port = subprocess.run(
            ['kubectl -n monitoring get svc kruize --no-headers -o=custom-columns=PORT:.spec.ports[*].nodePort'],
            shell=True, stdout=subprocess.PIPE)

        AUTOTUNE_PORT = port.stdout.decode('utf-8').strip('\n')

        ip = subprocess.run(['minikube ip'], shell=True, stdout=subprocess.PIPE)
        SERVER_IP = ip.stdout.decode('utf-8').strip('\n')
        URL = "http://" + str(SERVER_IP) + ":" + str(AUTOTUNE_PORT)

    elif cluster_type == "kind":
            port = subprocess.run(
                ['kubectl get svc kruize -n monitoring -o jsonpath="{.spec.ports[0].nodePort}"'],
                shell=True, stdout=subprocess.PIPE)

            AUTOTUNE_PORT = port.stdout.decode('utf-8').strip('\n')

            ip = subprocess.run(['docker inspect kind-control-plane --format "{{range .NetworkSettings.Networks}}{{.IPAddress}}{{end}}"'],
                                shell=True, stdout=subprocess.PIPE)
            SERVER_IP = ip.stdout.decode('utf-8').strip('\n')
            URL = "http://" + str(SERVER_IP) + ":" + str(AUTOTUNE_PORT)

    elif cluster_type == "openshift":
        existing_tls = subprocess.run(
            ['oc get route kruize -n openshift-tuning -o jsonpath="{.spec.tls.termination}"'],
            shell=True, stdout=subprocess.PIPE, stderr=subprocess.PIPE)
        tls_value = existing_tls.stdout.decode('utf-8').strip().strip('"')
        if existing_tls.returncode == 0 and tls_value:
            subprocess.run(['oc delete route kruize -n openshift-tuning'],
                          shell=True, stdout=subprocess.PIPE, stderr=subprocess.PIPE)
        subprocess.run(['oc expose svc/kruize -n openshift-tuning'], shell=True, stdout=subprocess.PIPE)

        ip = subprocess.run(
            ['oc get route kruize -n openshift-tuning -o jsonpath="{.spec.host}"'],
            shell=True,
            stdout=subprocess.PIPE,
            stderr=subprocess.PIPE)
        subprocess.run(['oc annotate route kruize -n openshift-tuning --overwrite haproxy.router.openshift.io/timeout=300s'],
                       shell=True, stdout=subprocess.PIPE, stderr=subprocess.PIPE)
        SERVER_IP = ip.stdout.decode('utf-8').strip('\n').strip('"')
        if ip.returncode != 0 or not SERVER_IP:
            raise RuntimeError(
                "Unable to determine the Kruize route host: route 'kruize' not found in namespace "
                f"'openshift-tuning' (oc exit code {ip.returncode}): {ip.stderr.decode('utf-8').strip()}")
        print("IP = ", SERVER_IP)
        URL = scheme + "://" + str(SERVER_IP)

    print("\nKRUIZE AUTOTUNE URL = ", URL)


# Description: This function validates the input json and posts the experiment using createExperiment API to Kruize Autotune
# Input Parameters: experiment input json
def create_experiment(input_json_file, invalid_header=False):
    json_file = open(input_json_file, "r")
    input_json = json.loads(json_file.read())
    print("\n************************************************************")
    pretty_json_str = json.dumps(input_json, indent=4)
    print(pretty_json_str)
    print("\n************************************************************")

    # read the json
    print("\nCreating the experiment...")

    url = URL + "/createExperiment"
    print("URL = ", url)

    headers = {'content-type': 'application/xml'}
    if invalid_header:
        print("Invalid header")
        response = requests.post(url, json=input_json, headers=headers)
    else:
        response = requests.post(url, json=input_json)

    print("Response status code = ", response.status_code)
    try:
        # Parse the response content as JSON into a Python dictionary
        response_json = response.json()

        # Check if the response_json is a valid JSON object or array
        if isinstance(response_json, (dict, list)):
            # Convert the response_json back to a JSON-formatted string with double quotes and pretty print it
            pretty_response_json_str = json.dumps(response_json, indent=4)

            # Print the JSON string
            print(pretty_response_json_str)
        else:
            print("Invalid JSON format in the response.")
            print(response.text)  # Print the response text as-is
    except json.JSONDecodeError:
        print("Response content is not valid JSON.")
        print(response.text)  # Print the response text as-is
    return response


# Description: This function validates the result json and posts the experiment results using updateResults API to Kruize Autotune
# Input Parameters: experiment input json
def update_results(result_json_file, logging=True):
    # read the json
    json_file = open(result_json_file, "r")
    result_json = json.loads(json_file.read())
    if logging:
        print("\n************************************************************")
        print(result_json)
        print("\n************************************************************")

    print("\nUpdating the results...")
    url = URL + "/updateResults"
    print("URL = ", url)

    response = requests.post(url, json=result_json)
    print("Response status code = ", response.status_code)
    print(response.text)
    return response


# Description: This function generates recommendation for the given experiment_name , start time and end time .
def update_recommendations(experiment_name, startTime, endTime):
    print("\n************************************************************")
    print("\nUpdating the recommendation \n for %s for dates Start-time: %s and End-time: %s..." % (
        experiment_name, startTime, endTime))
    queryString = "?"
    if experiment_name:
        queryString = queryString + "&experiment_name=%s" % (experiment_name)
    if endTime:
        queryString = queryString + "&interval_end_time=%s" % (endTime)
    if startTime:
        queryString = queryString + "&interval_start_time=%s" % (startTime)
    print("pytest.USE_NEW_API = ", pytest.USE_NEW_API)
    if pytest.USE_NEW_API:
        url = URL + "/kruize/api/v1/recommendations?%s" % (queryString)
    else:
        url = URL + "/updateRecommendations?%s" % (queryString)
    print("URL = ", url)
    response = requests.post(url, )
    print("Response status code = ", response.status_code)
    print(response.text)
    print("\n************************************************************")
    return response


# Description: This function obtains the recommendations from Kruize Autotune using listRecommendations API
# Input Parameters: experiment name, flag indicating latest result and monitoring end time
def list_recommendations(experiment_name=None, latest=None, monitoring_end_time=None, rm=False):
    PARAMS = ""
    print("\nListing the recommendations...")

    print("pytest.USE_NEW_API = ", pytest.USE_NEW_API)
    if pytest.USE_NEW_API:
        url = URL + "/kruize/api/v1/recommendations"
    else:
        url = URL + "/listRecommendations"
    if rm:
        url += "?rm=true"
    print("URL = ", url)

    if experiment_name == None:
        if latest == None and monitoring_end_time == None:
            response = requests.get(url)
        elif latest != None:
            PARAMS = {'latest': latest}
        elif monitoring_end_time != None:
            PARAMS = {'monitoring_end_time': monitoring_end_time}
    else:
        if latest == None and monitoring_end_time == None:
            PARAMS = {'experiment_name': experiment_name}
        elif latest != None:
            PARAMS = {'experiment_name': experiment_name, 'latest': latest}
        elif monitoring_end_time != None:
            PARAMS = {'experiment_name': experiment_name, 'monitoring_end_time': monitoring_end_time}

    print("PARAMS = ", PARAMS)
    response = requests.get(url=url, params=PARAMS)

    print("Response status code = ", response.status_code)
    print("\n************************************************************")
    print(response.text)
    print("\n************************************************************")
    return response


# Description: This function deletes the experiment and posts the experiment using createExperiment API to Kruize Autotune
# Input Parameters: experiment input json
def delete_experiment(input_json_file, invalid_header=False, rm=True):
    json_file = open(input_json_file, "r")
    input_json = json.loads(json_file.read())

    print("\nDeleting the experiment...")
    url = URL + "/createExperiment"
    params = {'rm': str(rm).lower()}
    print("params: ", params)

    print("URL = ", url)

    experiment_name = input_json[0]['experiment_name']

    delete_json = [{
        "experiment_name": experiment_name
    }]

    headers = {'content-type': 'application/xml'}
    if invalid_header:
        print("Invalid header")
        response = requests.delete(url, json=delete_json, headers=headers, params=params)
    else:
        response = requests.delete(url, json=delete_json, params=params)

    print(response)
    print("Response status code = ", response.status_code)
    return response


# Description: This function creates a performance profile using the Kruize createPerformanceProfile API
# Input Parameters: performance profile json
def create_performance_profile(perf_profile_json_file):
    json_file = open(perf_profile_json_file, "r")
    perf_profile_json = json.loads(json_file.read())

    print("\nCreating performance profile...")
    url = URL + "/createPerformanceProfile"
    print("URL = ", url)

    response = requests.post(url, json=perf_profile_json)
    print("Response status code = ", response.status_code)
    print(response.text)
    return response


# Description: This function updates a performance profile using the Kruize updatePerformanceProfile API
# Input Parameters: performance profile json
def update_performance_profile(perf_profile_json_file):
    json_file = open(perf_profile_json_file, "r")
    perf_profile_json = json.loads(json_file.read())

    print("\nUpdating performance profile...")
    url = URL + "/updatePerformanceProfile"
    print("URL = ", url)

    response = requests.put(url, json=perf_profile_json)
    print("Response status code = ", response.status_code)
    print(response.text)
    return response

# Description: This function deletes the performance profile
# Input Parameters: performance profile input json
def delete_performance_profile(input_json_file, invalid_header=False):
    json_file = open(input_json_file, "r")
    input_json = json.loads(json_file.read())

    print("\nDeleting the performance profile...")
    url = URL + "/deletePerformanceProfile"

    try:
        performance_profile_name = input_json['name']
        query_string = f"name={performance_profile_name}"
    except KeyError:
        query_string = ""

    if query_string:
        url += "?" + query_string
    print("URL = ", url)

    headers = {'content-type': 'application/xml'}
    if invalid_header:
        print("Invalid header")
        response = requests.delete(url, headers=headers)
    else:
        response = requests.delete(url)

    print(response)
    print("Response status code = ", response.status_code)
    return response


# Description: This function lists performance profiles using the Kruize listPerformanceProfiles API
def list_performance_profiles():
    print("\nListing the Performance Profiles...")
    url = URL + "/listPerformanceProfiles"
    print("URL = ", url)
    response = requests.get(url)

    print("Response status code = ", response.status_code)
    return response


# Description: This function obtains the experiments from Kruize Autotune using listExperiments API
# Input Parameters: None
def list_experiments(results=None, recommendations=None, latest=None, experiment_name=None, rm=False):
    print("\nListing the experiments...")
    query_params = {}

    if experiment_name is not None:
        query_params['experiment_name'] = experiment_name
    if latest is not None:
        query_params['latest'] = latest
    if results is not None:
        query_params['results'] = results
    if recommendations is not None:
        query_params['recommendations'] = recommendations

    query_string = "&".join(f"{key}={value}" for key, value in query_params.items())

    url = URL + "/listExperiments"
    if rm:
        url += "?rm=true"
        if query_string:
            url += "&" + query_string
    else:
        url += "?" + query_string
    print("URL = ", url)
    response = requests.get(url)
    print("Response status code = ", response.status_code)
    return response


# Description: This function obtains the list of datasources from Kruize Autotune using datasources API
# Input Parameters: None
def list_datasources(name=None):
    print("\nListing the datasources...")
    query_params = {}

    if name is not None:
        query_params['name'] = name

    query_string = "&".join(f"{key}={value}" for key, value in query_params.items())

    url = URL + "/datasources"
    if query_string:
        url += "?" + query_string
    print("URL = ", url)
    response = requests.get(url)

    print("PARAMS = ", query_params)
    print("Response status code = ", response.status_code)
    print("\n************************************************************")
    print(response.text)
    print("\n************************************************************")
    return response


# Description: This function validates the input json and imports metadata using POST dsmetadata API to Kruize Autotune
# Input Parameters: datasource input json
def import_metadata(input_json_file, invalid_header=False):
    json_file = open(input_json_file, "r")
    input_json = json.loads(json_file.read())
    print("\n************************************************************")
    pretty_json_str = json.dumps(input_json, indent=4)
    print(pretty_json_str)
    print("\n************************************************************")

    # read the json
    print("\nImporting the metadata...")

    url = URL + "/dsmetadata"
    print("URL = ", url)

    headers = {'content-type': 'application/xml'}
    if invalid_header:
        print("Invalid header")
        response = requests.post(url, json=input_json, headers=headers)
    else:
        response = requests.post(url, json=input_json)

    print("Response status code = ", response.status_code)
    try:
        # Parse the response content as JSON into a Python dictionary
        response_json = response.json()

        # Check if the response_json is a valid JSON object or array
        if isinstance(response_json, (dict, list)):
            # Convert the response_json back to a JSON-formatted string with double quotes and pretty print it
            pretty_response_json_str = json.dumps(response_json, indent=4)

            # Print the JSON string
            print(pretty_response_json_str)
        else:
            print("Invalid JSON format in the response.")
            print(response.text)  # Print the response text as-is
    except json.JSONDecodeError:
        print("Response content is not valid JSON.")
        print(response.text)  # Print the response text as-is
    return response


# Description: This function deletes the metadata and posts the metadata using dsmetadata API to Kruize Autotune
# Input Parameters: datasource input json
def delete_metadata(input_json_file, invalid_header=False):
    json_file = open(input_json_file, "r")
    input_json = json.loads(json_file.read())

    print("\nDeleting the metadata...")

    url = URL + "/dsmetadata"
    print("URL = ", url)

    headers = {'content-type': 'application/xml'}
    if invalid_header:
        print("Invalid header")
        response = requests.delete(url, json=input_json, headers=headers)
    else:
        response = requests.delete(url, json=input_json)

    print(response)
    print("Response status code = ", response.status_code)
    return response


# Description: This function obtains the metadata from Kruize Autotune using GET dsmetadata API
# Input Parameters: datasource name, cluster name, namespace, verbose - flag indicating granularity of data to be listed
def list_metadata(datasource=None, cluster_name=None, namespace=None, verbose=None, logging=True):
    print("\nListing the metadata...")

    query_params = {}

    if datasource is not None:
        query_params['datasource'] = datasource
        if cluster_name is not None:
            query_params['cluster_name'] = cluster_name
        if namespace is not None:
            query_params['namespace'] = namespace
        if verbose is not None:
            query_params['verbose'] = verbose

    query_string = "&".join(f"{key}={value}" for key, value in query_params.items())

    url = URL + "/dsmetadata"
    if query_string:
        url += "?" + query_string
    print("URL = ", url)
    print("PARAMS = ", query_params)
    response = requests.get(url)

    print("Response status code = ", response.status_code)
    if logging:
        print("\n************************************************************")
        print(response.text)
        print("\n************************************************************")
    return response


# Description: This function creates a metric profile using the Kruize createMetricProfile API
# Input Parameters: metric profile json
def create_metric_profile(metric_profile_json_file):
    json_file = open(metric_profile_json_file, "r")
    metric_profile_json = json.loads(json_file.read())

    print("\nCreating metric profile...")
    url = URL + "/createMetricProfile"
    print("URL = ", url)

    response = requests.post(url, json=metric_profile_json)
    print("Response status code = ", response.status_code)
    print(response.text)
    return response


# Description: This function deletes the metric profile
# Input Parameters: metric profile input json
def delete_metric_profile(input_json_file, invalid_header=False):
    json_file = open(input_json_file, "r")
    input_json = json.loads(json_file.read())

    print("\nDeleting the metric profile...")
    url = URL + "/deleteMetricProfile"

    metric_profile_name = input_json['metadata']['name']
    query_string = f"name={metric_profile_name}"

    if query_string:
        url += "?" + query_string
    print("URL = ", url)

    headers = {'content-type': 'application/xml'}
    if invalid_header:
        print("Invalid header")
        response = requests.delete(url, headers=headers)
    else:
        response = requests.delete(url)

    print(response)
    print("Response status code = ", response.status_code)
    return response


# Description: This function lists the metric profile from Kruize Autotune using GET listMetricProfiles API
# Input Parameters: metric profile name and verbose - flag indicating granularity of data to be listed
def list_metric_profiles(name=None, verbose=None, logging=True):
    print("\nListing the metric profiles...")

    query_params = {}

    if name is not None:
        query_params['name'] = name
    if verbose is not None:
        query_params['verbose'] = verbose

    query_string = "&".join(f"{key}={value}" for key, value in query_params.items())

    url = URL + "/listMetricProfiles"
    if query_string:
        url += "?" + query_string
    print("URL = ", url)
    print("PARAMS = ", query_params)
    response = requests.get(url)

    print("Response status code = ", response.status_code)
    if logging:
        print("\n************************************************************")
        print(response.text)
        print("\n************************************************************")
    return response


# Description: This function generates recommendation for the given experiment_name
def generate_recommendations(experiment_name):
    print("\n************************************************************")
    print("\nGenerating the recommendation \n for %s..." % (
        experiment_name))
    queryString = "?"
    if experiment_name:
        queryString = queryString + "experiment_name=%s" % (experiment_name)

    if pytest.USE_NEW_API:
        url = URL + "/kruize/api/v1/recommendations%s" % (queryString)
    else:
        url = URL + "/generateRecommendations%s" % (queryString)
    print("URL = ", url)
    response = requests.post(url, )
    print("Response status code = ", response.status_code)
    print(response.text)
    print("\n************************************************************")
    return response

def log_message(message, logger=None):
 if logger:
      logger.info(message)
 else:
      print(message)

def post_bulk_api(input_json_file, logger=None):
    msg = ("\n************************************************************")
    log_message(msg, logger)

    msg = f"Sending POST request to URL: {URL}/bulk"
    log_message(msg, logger)

    msg = logger.info(f"Request Payload: {input_json_file}")
    log_message(msg, logger)

    msg = f"curl -X POST {URL}/bulk -H 'Content-Type: application/json' -d '{json.dumps(input_json_file)}'"
    log_message(msg, logger)

    # Send the POST request
    response = requests.post(f"{URL}/bulk", json=input_json_file)

    msg = f"Response Status Code: {response.status_code}"
    log_message(msg, logger)

    msg = f"Response JSON: {response.json()}"
    log_message(msg, logger)

    return response


def get_bulk_job_status(job_id,include=None,logger=None):
    msg = "\n************************************************************"
    log_message(msg, logger)
    
    url_basic = f"{URL}/bulk?job_id={job_id}"
    url_include = f"{URL}/bulk?job_id={job_id}&include={include}"
    getJobIDURL = url_basic
    if include:
        getJobIDURL = url_include

    msg = f"Sending GET request to URL ( include={include} ): {getJobIDURL}"
    log_message(msg, logger)

    curl_command_include = f"curl -X GET '{getJobIDURL}'"

    msg = f"Equivalent cURL command : {curl_command_include}"
    log_message(msg, logger)

    response = requests.get(getJobIDURL)

    msg = f"Include GET Response Status Code: {response.status_code}"
    log_message(msg, logger)

    if logger and include == "summary" or logger == None:
         msg = f"Include GET Response JSON: {response.json()}"
         log_message(msg, logger)
    return response


# Description: This function creates a metadata profile using the Kruize createMetadataProfile API
# Input Parameters: metadata profile json
def create_metadata_profile(metadata_profile_json_file):
    json_file = open(metadata_profile_json_file, "r")
    metric_profile_json = json.loads(json_file.read())

    print("\nCreating metadata profile...")
    url = URL + "/createMetadataProfile"
    print("URL = ", url)

    response = requests.post(url, json=metric_profile_json)
    print("Response status code = ", response.status_code)
    print(response.text)
    return response


# Description: This function deletes the metadata profile
# Input Parameters: metadata profile input json
def delete_metadata_profile(metadata_profile_name=None):
    print("\nDeleting the metadata profile...")
    url = URL + "/deleteMetadataProfile"

    query_string = None

    if metadata_profile_name is not None:
        query_string = f"name={metadata_profile_name}"

    if query_string is not None:
        url += "?" + query_string
    print("URL = ", url)

    response = requests.delete(url)

    print(response)
    print("Response status code = ", response.status_code)
    return response


# Description: This function lists the metadata profile from Kruize Autotune using GET listMetadataProfiles API
# Input Parameters: metadata profile name, verbose - flag indicating granularity of data to be listed
# and logging - flag determining whether to output response data.
def list_metadata_profiles(name=None, verbose=None, logging=True):
    print("\nListing the metadata profiles...")

    query_params = {}

    if name is not None:
        query_params['name'] = name
    if verbose is not None:
        query_params['verbose'] = verbose

    query_string = "&".join(f"{key}={value}" for key, value in query_params.items())

    url = URL + "/listMetadataProfiles"
    if query_string:
        url += "?" + query_string
    print("URL = ", url)
    print("PARAMS = ", query_params)
    response = requests.get(url)

    print("Response status code = ", response.status_code)
    if logging:
        print("\n************************************************************")
        print(response.text)
        print("\n************************************************************")
    return response

# Description: This function updates a metadata profile using the Kruize updateMetadataProfile API
# Input Parameters: name and metadata profile json
def update_metadata_profile(metadata_profile_json_file, name=None, **kwargs):
    json_file = open(metadata_profile_json_file, "r")
    metric_profile_json = json.loads(json_file.read())

    parameters = {}

    if name is not None:
        parameters['name'] = name

    parameters.update(kwargs)

    print("\nUpdating metadata profile...")
    url = URL + "/updateMetadataProfile"
    print("URL = ", url)

    response = requests.put(url, params=parameters, json=metric_profile_json)
    print("Response status code = ", response.status_code)
    print(response.json())
    return response


# Description: This function creates a layer using createLayer API
# Input Parameters: layer input json file
def create_layer(layer_json_file):
    json_file = open(layer_json_file, "r")
    layer_json = json.loads(json_file.read())

    print("\nCreating layer...")
    print("\n************************************************************")
    pretty_json_str = json.dumps(layer_json, indent=4)
    print(pretty_json_str)
    print("\n************************************************************")

    url = URL + "/createLayer"
    print("URL = ", url)

    response = requests.post(url, json=layer_json)
    print("Response status code = ", response.status_code)
    print(response.text)
    return response


# Description: This function lists layers from Kruize Autotune using GET listLayers API
# Input Parameters: layer name (optional)
def list_layers(layer_name=None, logging=True):
    print("\nListing the layers...")

    query_params = {}

    if layer_name is not None:
        query_params['name'] = layer_name

    url = URL + "/listLayers"
    print("URL = ", url)
    print("PARAMS = ", query_params)
    response = requests.get(url, params=query_params)

    print("Response status code = ", response.status_code)
    if logging:
        print("\n************************************************************")
        print(response.text)
        print("\n************************************************************")
    return response


# Description: This function deletes a layer from the database (temporary workaround until deleteLayer API is implemented)
# Input Parameters: layer name
def delete_layer_from_db(layer_name):
    """
    Helper function to delete a layer from the database.
    This is a temporary workaround until deleteLayer API is implemented.

    Args:
        layer_name: Name of the layer to delete

    Returns:
        bool: True if deletion succeeded, False otherwise
    """
    import subprocess

    # Auto-detect namespace where kruize-db-deployment is running
    try:
        namespace_cmd = [
            "kubectl", "get", "deployment", "-A",
            "-o", "custom-columns=NAMESPACE:.metadata.namespace,NAME:.metadata.name",
            "--no-headers"
        ]
        namespace_result = subprocess.run(namespace_cmd, capture_output=True, text=True, timeout=5)
        if namespace_result.returncode != 0:
            print(f"  ⚠ Warning: Could not find kruize-db-deployment namespace")
            return False

        # Parse output to find kruize-db-deployment
        namespace = None
        for line in namespace_result.stdout.strip().split('\n'):
            parts = line.split()
            if len(parts) >= 2 and parts[1] == 'kruize-db-deployment':
                namespace = parts[0]
                break

        if not namespace:
            print(f"  ⚠ Warning: Could not find kruize-db-deployment namespace")
            return False
    except Exception as e:
        print(f"  ⚠ Warning: Error detecting namespace: {e}")
        return False

    try:
        cmd = [
            "kubectl", "exec", "-n", namespace,
            "deployment/kruize-db-deployment", "--",
            "psql", "-U", "admin", "-d", "kruizeDB",
            "-c", f"DELETE FROM kruize_lm_layer WHERE layer_name='{layer_name}';"
        ]
        result = subprocess.run(cmd, capture_output=True, text=True, timeout=10)
        if result.returncode == 0:
            print(f"  ✓ Cleaned up layer '{layer_name}' from database")
            return True
        else:
            # Don't fail - just warn
            print(f"  ⚠ Warning: Could not clean up layer '{layer_name}': {result.stderr}")
            return False
    except Exception as e:
        print(f"  ⚠ Warning: Error cleaning up layer '{layer_name}': {e}")
        return False


# Description: This function creates a bulk config using the Kruize bulkConfigs API
# Input Parameters: bulk config json (can be dict or file path)
def create_bulk_config(bulk_config_json, logging=True):
    """
    Create a bulk config using POST /bulkConfigs API
    
    Args:
        bulk_config_json: Either a dict or path to JSON file
        logging: Whether to print detailed logs
    
    Returns:
        Response object from the API call
    """
    if isinstance(bulk_config_json, str):
        with open(bulk_config_json, "r") as json_file:
            config_json = json.loads(json_file.read())
    else:
        config_json = bulk_config_json

    if logging:
        print("\nCreating bulk config...")
        print("\n************************************************************")
        pretty_json_str = json.dumps(config_json, indent=4)
        print(pretty_json_str)
        print("\n************************************************************")

    url = URL + "/bulkConfigs"
    print("URL = ", url)
    
    response = requests.post(url, json=config_json)
    print("Response status code = ", response.status_code)
    if logging:
        print(response.text)
    return response


# Description: This function lists bulk configs using the Kruize bulkConfigs API
# Input Parameters: config_name (optional)
def list_bulk_configs(config_name=None, logging=True):
    """
    List bulk configs using GET /bulkConfigs API
    
    Args:
        config_name: Optional config name to filter
        logging: Whether to print detailed logs
    
    Returns:
        Response object from the API call
    """
    print("\nListing bulk configs...")
    
    query_params = {}
    if config_name is not None:
        query_params['config_name'] = config_name
    
    url = URL + "/bulkConfigs"
    if query_params:
        query_string = "&".join(f"{key}={value}" for key, value in query_params.items())
        url += "?" + query_string
    
    print("URL = ", url)
    response = requests.get(url)
    
    print("Response status code = ", response.status_code)
    if logging:
        print("\n************************************************************")
        print(response.text)
        print("\n************************************************************")
    return response


# Description: This function updates a bulk config using the Kruize bulkConfigs API
# Input Parameters: config_name, update json (can be dict or file path)
def update_bulk_config(config_name, update_json, logging=True):
    """
    Update a bulk config using PUT /bulkConfigs API
    
    Args:
        config_name: Name of the config to update
        update_json: Either a dict or path to JSON file with update data
        logging: Whether to print detailed logs
    
    Returns:
        Response object from the API call
    """
    if isinstance(update_json, str):
        with open(update_json, "r") as json_file:
            config_json = json.loads(json_file.read())
    else:
        config_json = update_json
    
    if logging:
        print(f"\nUpdating bulk config '{config_name}'...")
        print("\n************************************************************")
        pretty_json_str = json.dumps(config_json, indent=4)
        print(pretty_json_str)
        print("\n************************************************************")
    
    url = URL + f"/bulkConfigs?config_name={config_name}"
    print("URL = ", url)
    
    response = requests.put(url, json=config_json)
    print("Response status code = ", response.status_code)
    if logging:
        print(response.text)
    return response


# Description: This function deletes a bulk config using the Kruize bulkConfigs API
# Input Parameters: config_name
def delete_bulk_config(config_name, logging=True):
    """
    Delete a bulk config using DELETE /bulkConfigs API
    
    Args:
        config_name: Name of the config to delete
        logging: Whether to print detailed logs
    
    Returns:
        Response object from the API call
    """
    if logging:
        print(f"\nDeleting bulk config '{config_name}'...")
    
    url = URL + f"/bulkConfigs?config_name={config_name}"
    print("URL = ", url)
    
    response = requests.delete(url)
    print("Response status code = ", response.status_code)
    if logging:
        print(response.text)
    return response


# =================================================================================================
# Bulk label filter helpers (moved from test_bulk_label_filter.py)
# =================================================================================================
import logging as _logging

_label_filter_logger = _logging.getLogger("label_filter")

LABEL_FILTER_METADATA_PROFILE = "cluster-metadata-local-monitoring"
LABEL_FILTER_JOB_POLL_TIMEOUT = 120
LABEL_FILTER_JOB_POLL_INTERVAL = 5
LABEL_FILTER_MAX_RETRIES = 3
LABEL_FILTER_RETRY_BACKOFF = 10

_DISCOVERED_DATASOURCE = None
_CACHED_SYSTEM_NAMESPACES = None


def is_transient_datasource_failure(summary):
    """True when a FAILED job's notifications indicate a transient datasource connectivity error."""
    if summary.get("status") != "FAILED":
        return False
    for notification in (summary.get("notifications") or {}).values():
        message = str(notification.get("message", "")).lower()
        if notification.get("code") == 503 or "data source" in message or "connect" in message:
            return True
    return False


def get_bulk_datasource_name():
    global _DISCOVERED_DATASOURCE
    if _DISCOVERED_DATASOURCE is None:
        try:
            response = list_datasources()
            if response.status_code == 200:
                datasources = response.json()
                if isinstance(datasources, list):
                    if datasources:
                        _DISCOVERED_DATASOURCE = datasources[0].get("name", "prometheus-1")
                elif isinstance(datasources, dict):
                    ds_list = datasources.get("datasources", [])
                    if ds_list:
                        _DISCOVERED_DATASOURCE = ds_list[0].get("name", "prometheus-1")
        except Exception as e:
            _label_filter_logger.warning(f"Could not list datasources: {e}")
        if _DISCOVERED_DATASOURCE is None:
            _DISCOVERED_DATASOURCE = "prometheus-1"
    return _DISCOVERED_DATASOURCE


def get_bulk_system_namespaces():
    """Return a list of system namespaces to exclude so Kruize does not run heavy global queries on system pods."""
    global _CACHED_SYSTEM_NAMESPACES
    if _CACHED_SYSTEM_NAMESPACES is None:
        _CACHED_SYSTEM_NAMESPACES = []
        try:
            metadata = bulk_metadata({
                "datasource": get_bulk_datasource_name(),
                "metadata_profile": LABEL_FILTER_METADATA_PROFILE,
                "measurement_duration": "15mins",
                "time_range": {},
            })
            namespaces = []
            for ds in metadata.get("datasources", {}).values():
                for cluster in ds.get("clusters", {}).values():
                    namespaces.extend(cluster.get("namespaces", {}).keys())
            _CACHED_SYSTEM_NAMESPACES = [ns for ns in namespaces if ns.startswith("openshift-") or ns.startswith("kube-")]
        except Exception:
            pass
        if not _CACHED_SYSTEM_NAMESPACES:
            _CACHED_SYSTEM_NAMESPACES = ["openshift-monitoring", "openshift-kube-apiserver", "openshift-etcd",
                                         "openshift-kube-controller-manager", "openshift-apiserver"]
    return _CACHED_SYSTEM_NAMESPACES


def label_filter_payload(include=None, exclude=None):
    """Build a bulk payload with the given include/exclude filter sections merged onto an empty base."""
    payload = {
        "filter": {
            "exclude": {"namespace": list(get_bulk_system_namespaces()), "workload": [], "containers": [], "labels": {}},
            "include": {"namespace": [], "workload": [], "containers": [], "labels": {}},
        },
        "datasource": get_bulk_datasource_name(),
        "metadata_profile": LABEL_FILTER_METADATA_PROFILE,
        "measurement_duration": "15mins",
        "time_range": {},
    }
    if include is not None:
        payload["filter"]["include"].update(include)
    if exclude is not None:
        for key, value in exclude.items():
            if key == "namespace":
                payload["filter"]["exclude"]["namespace"].extend(value)
            else:
                payload["filter"]["exclude"][key] = value
    return payload


def post_bulk_job(payload):
    response = post_bulk_api(payload, _label_filter_logger)
    assert response.status_code == SUCCESS_200_STATUS_CODE, \
        f"Unexpected POST status {response.status_code}: {response.text}"
    job_id = response.json().get("job_id")
    assert job_id, f"job_id not found in POST bulk API response: {response.json()}"
    return job_id


def experiment_count(payload):
    """
    POST a bulk request and return summary.total_experiments once it is finalized.
    Waits for COMPLETED or total_experiments > 0 (not just IN_PROGRESS with total_experiments: 0).
    """
    summary = {}
    for attempt in range(1, LABEL_FILTER_MAX_RETRIES + 1):
        job_id = post_bulk_job(payload)
        deadline = time.time() + LABEL_FILTER_JOB_POLL_TIMEOUT
        while time.time() < deadline:
            status_response = get_bulk_job_status(job_id, include="summary,experiments", logger=_label_filter_logger)
            assert status_response.status_code == SUCCESS_200_STATUS_CODE
            summary = status_response.json().get("summary", {})
            status = summary.get("status")
            # total_experiments is 0 until discovery finishes, so IN_PROGRESS alone is not enough.
            if status == "COMPLETED" or (status == "IN_PROGRESS" and summary.get("total_experiments", 0) > 0):
                return summary.get("total_experiments", 0)
            if status == "FAILED":
                break
            time.sleep(LABEL_FILTER_JOB_POLL_INTERVAL)
        if is_transient_datasource_failure(summary):
            if attempt < LABEL_FILTER_MAX_RETRIES:
                _label_filter_logger.warning(f"Transient datasource failure, retrying ({attempt}/{LABEL_FILTER_MAX_RETRIES})")
                time.sleep(LABEL_FILTER_RETRY_BACKOFF)
                continue
            import pytest
            pytest.skip(f"Datasource unavailable after {LABEL_FILTER_MAX_RETRIES} attempts: {summary.get('notifications')}")
        assert summary.get("status") != "FAILED", f"Bulk job FAILED: {summary}"
        raise AssertionError(
            f"Bulk job {job_id} did not reach a counted state within {LABEL_FILTER_JOB_POLL_TIMEOUT}s "
            f"(last status={summary.get('status')}, summary={summary})")


def bulk_metadata(payload):
    """POST a bulk request and poll the metadata view until datasources are populated."""
    summary = {}
    metadata = {}
    for attempt in range(1, LABEL_FILTER_MAX_RETRIES + 1):
        job_id = post_bulk_job(payload)
        metadata = {}
        deadline = time.time() + LABEL_FILTER_JOB_POLL_TIMEOUT
        while time.time() < deadline:
            get_response = get_bulk_job_status(job_id, include="summary,metadata", logger=_label_filter_logger)
            assert get_response.status_code == SUCCESS_200_STATUS_CODE
            body = get_response.json()
            metadata = body.get("metadata", {})
            summary = body.get("summary", {})
            if metadata.get("datasources"):
                return metadata
            if summary.get("status") in ("COMPLETED", "FAILED"):
                break
            time.sleep(LABEL_FILTER_JOB_POLL_INTERVAL)
        if is_transient_datasource_failure(summary):
            if attempt < LABEL_FILTER_MAX_RETRIES:
                _label_filter_logger.warning(f"Transient datasource failure (metadata), retrying ({attempt}/{LABEL_FILTER_MAX_RETRIES})")
                time.sleep(LABEL_FILTER_RETRY_BACKOFF)
                continue
            import pytest
            pytest.skip(f"Datasource unavailable after {LABEL_FILTER_MAX_RETRIES} attempts: {summary.get('notifications')}")
        assert summary.get("status") != "FAILED", f"Bulk metadata job FAILED: {summary}"
        raise AssertionError(
            f"Bulk metadata job {job_id} returned no datasources (last status={summary.get('status')}, "
            f"metadata={metadata}, summary={summary})")


def discover_namespaces():
    metadata = bulk_metadata(label_filter_payload())
    namespaces = []
    for ds in metadata.get("datasources", {}).values():
        for cluster in ds.get("clusters", {}).values():
            namespaces.extend(cluster.get("namespaces", {}).keys())
    return namespaces


def discover_workloads():
    """Return a list of (namespace, workload) pairs discovered from the datasource."""
    metadata = bulk_metadata(label_filter_payload())
    workloads = []
    for ds in metadata.get("datasources", {}).values():
        for cluster in ds.get("clusters", {}).values():
            for ns_name, ns_data in cluster.get("namespaces", {}).items():
                for wl_name in ns_data.get("workloads", {}).keys():
                    workloads.append((ns_name, wl_name))
    return workloads


def discover_containers():
    """Return a list of container names discovered from the datasource."""
    metadata = bulk_metadata(label_filter_payload())
    containers = set()
    for ds in metadata.get("datasources", {}).values():
        for cluster in ds.get("clusters", {}).values():
            for ns_data in cluster.get("namespaces", {}).values():
                for wl_data in ns_data.get("workloads", {}).values():
                    containers.update(wl_data.get("containers", {}).keys())
    return sorted(list(containers))


def discover_active_namespace_with_experiments():
    """Return (namespace, count) for a namespace that has at least one experiment."""
    workloads = discover_workloads()
    namespaces = sorted(list({wl[0] for wl in workloads}))
    for prio in ["openshift-tuning", "default"]:
        if prio in namespaces:
            namespaces.remove(prio)
            namespaces.insert(0, prio)
    for ns in namespaces:
        count = experiment_count(label_filter_payload(include={"namespace": [ns]}))
        if count > 0:
            return ns, count
    return None, 0


def discover_active_workload_with_experiments():
    """Return (workload, count) for a workload that has at least one experiment."""
    workloads = sorted({wl[1] for wl in discover_workloads()})
    for wl in ["sysbench", "kruize", "quarkus-perf"]:
        if wl in workloads:
            workloads.remove(wl)
            workloads.insert(0, wl)
    for wl in workloads:
        count = experiment_count(label_filter_payload(include={"workload": [wl]}))
        if count > 0:
            return wl, count
    return None, 0


def discover_active_container_with_experiments():
    """Return (container, count) for a container that has at least one experiment."""
    containers = discover_containers()
    for c in ["sysbench", "kruize", "quarkus-perf"]:
        if c in containers:
            containers.remove(c)
            containers.insert(0, c)
    for c in containers:
        count = experiment_count(label_filter_payload(include={"containers": [c]}))
        if count > 0:
            return c, count
    return None, 0

