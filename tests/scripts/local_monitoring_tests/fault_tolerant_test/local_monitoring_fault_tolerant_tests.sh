#!/bin/bash
#
# Copyright (c) 2024, 2024 IBM Corporation, RedHat and others.
#
# Licensed under the Apache License, Version 2.0 (the "License");
# you may not use this file except in compliance with the License.
# You may obtain a copy of the License at
#
#    http://www.apache.org/licenses/LICENSE-2.0
#
# Unless required by applicable law or agreed to in writing, software
# distributed under the License is distributed on an "AS IS" BASIS,
# WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
# See the License for the specific language governing permissions and
# limitations under the License.
#
### Script to run fault tolerant tests with Kruize in local monitoring mode ##
#
declare -l api_version
CURRENT_DIR="$(dirname "$(realpath "$0")")"
KRUIZE_REPO_PATH="${CURRENT_DIR}/../../../.."
METRIC_PROFILE_DIR="${KRUIZE_REPO_PATH}/manifests/autotune/performance-profiles"
LOCAL_MONITORING_TEST_DIR="${KRUIZE_REPO_PATH}/tests/scripts/local_monitoring_tests"

# Source the common functions scripts
. ${CURRENT_DIR}/../../common/common_functions.sh


RESULTS_DIR=/tmp/kruize_fault_tolerant_test_results
APP_NAME=kruize
CLUSTER_TYPE=minikube
NAMESPACE=monitoring

RESOURCE_OPTIMIZATION_JSON="${METRIC_PROFILE_DIR}/resource_optimization_local_monitoring.json"

target="crc"
KRUIZE_IMAGE="quay.io/kruize/autotune:mvp_demo"

function usage() {
	echo
	echo "Usage: -c cluster_type[minikube|openshift] [-i Kruize image] [-r <resultsdir path>] [--api-version=v1|legacy]"
	echo
  echo "API Version Parameter:"
  echo "  --api-version=v1      Use NEW v1 API (/kruize/api/v1/recommendations)"
  echo "  --api-version=legacy  Use OLD/LEGACY APIs (/updateRecommendations, /generateRecommendations)"
  echo "  Default: legacy (if no parameter specified)"
	exit -1
}

function get_kruize_pod_log() {
	log=$1

	# Fetch the kruize pod log

	echo ""
	echo "Fetch the kruize pod logs and store in ${log}..."
	kruize_pod=$(kubectl get pod -n ${NAMESPACE} | grep kruize | grep -v kruize-ui | grep -v kruize-db | cut -d " " -f1)
	kubectl logs -f ${kruize_pod} -n ${NAMESPACE} > ${log} 2>&1 &
}

while getopts c:r:i:t:h:-: gopts
do
	case ${gopts} in
	-)
    case "${OPTARG}" in
      api-version=*)
        api_version=${OPTARG#*=}
        ;;
      *)
        echo "Error: Invalid option --${OPTARG}"
        usage
        ;;
    esac
    ;;
	c)
		CLUSTER_TYPE=${OPTARG}
		;;
	r)
		RESULTS_DIR="${OPTARG}"		
		;;
	i)
		KRUIZE_IMAGE="${OPTARG}"		
		;;
	h)
		usage
		;;
	esac
done

echo "local_monitoring_fault_tolerant_tests.sh :: api_version = ${api_version}"
# Set the API version to default if not passed on parameter
if [ -z "${api_version}" ]; then
  api_version="legacy"
fi

if [ -z "${CLUSTER_TYPE}" ]; then
	usage
fi

start_time=$(get_date)
LOG_DIR="${RESULTS_DIR}/local-monitoring-fault-tolerant-test-$(date +%Y%m%d%H%M)"
mkdir -p ${LOG_DIR}

LOG="${LOG_DIR}/local-monitoring-fault-tolerant-test.log"
PIP_INSTALL_LOG="${LOG_DIR}/pip_install.log"

install_python_requirements "${LOCAL_MONITORING_TEST_DIR}/requirements.txt" "${PIP_INSTALL_LOG}" | tee -a ${LOG}

prometheus_pod_running=$(kubectl get pods --all-namespaces | grep "prometheus-k8s-0")
if [ "${prometheus_pod_running}" == "" ]; then
	echo "Install prometheus required to fetch the resource usage metrics for kruize"
	exit 1

fi

# Setup Workload
./kruize_local_cluster_setup.sh ${CLUSTER_TYPE}

KRUIZE_SETUP_LOG="${LOG_DIR}/kruize_setup.log"

# Setup kruize
echo "Setting up kruize..." | tee -a ${LOG}
pushd ${KRUIZE_REPO_PATH} > /dev/null
	MANIFESTS_FILE="./manifests/crc/default-db-included-installation/${CLUSTER_TYPE}/kruize-crc-${CLUSTER_TYPE}.yaml"
	MANIFESTS_FILE_BKUP="./manifests/crc/default-db-included-installation/${CLUSTER_TYPE}/kruize-crc-${CLUSTER_TYPE}.yaml.bkup"

	cp ${MANIFESTS_FILE} ${MANIFESTS_FILE_BKUP}
	sed -i 's/"local": "false"/"local": "true"/g' ${MANIFESTS_FILE}
	sed -i 's/"logAllHttpReqAndResp": "true"/"logAllHttpReqAndResp": "false"/g' ${MANIFESTS_FILE}
        echo "./deploy.sh -c ${CLUSTER_TYPE} -i ${KRUIZE_IMAGE} -m ${target} -t >> ${KRUIZE_SETUP_LOG}" | tee -a ${LOG}
        ./deploy.sh -c ${CLUSTER_TYPE} -i ${KRUIZE_IMAGE} -m ${target} -t >> ${KRUIZE_SETUP_LOG} 2>&1

        sleep 20
        echo "./deploy.sh -c ${CLUSTER_TYPE} -i ${KRUIZE_IMAGE} -m ${target} >> ${KRUIZE_SETUP_LOG}" | tee -a ${LOG}
        ./deploy.sh -c ${CLUSTER_TYPE} -i ${KRUIZE_IMAGE} -m ${target} >> ${KRUIZE_SETUP_LOG} 2>&1
        sleep 60

	cp ${MANIFESTS_FILE_BKUP} ${MANIFESTS_FILE}
	rm ${MANIFESTS_FILE_BKUP}
popd > /dev/null
echo "Setting up kruize...Done" | tee -a ${LOG}

case ${CLUSTER_TYPE} in
	minikube)
		if [ -z "${SERVER_IP_ADDR}" ]; then
			SERVER_IP_ADDR=$(minikube ip)
			echo "Port forward prometheus..." | tee -a ${LOG}
			kubectl port-forward svc/prometheus-k8s 9090:9090 -n ${NAMESPACE} > /dev/null 2>/dev/null &
			echo "Port forward prometheus...done" | tee -a ${LOG}
			port=$(kubectl -n ${NAMESPACE} get svc ${APP_NAME} --no-headers -o=custom-columns=PORT:.spec.ports[*].nodePort)
			if [ "${port}" == "" ]; then
				echo "Failed to get the Kruize port, Check if kruize is runnning!" | tee -a ${LOG}
				exit -1
			fi
			echo "SERVER_IP_ADDR = ${SERVER_IP_ADDR} port = ${port}" | tee -a ${LOG}
		fi
		;;
	openshift)
		NAMESPACE="openshift-tuning"
		scheme="${KRUIZE_SCHEME:-http}"
		if [ -z "${SERVER_IP_ADDR}" ]; then
			if [ "${scheme}" == "https" ]; then
				oc create route edge kruize --service=kruize -n ${NAMESPACE} 2>/dev/null || true
				SERVER_IP_ADDR=$(oc get route kruize -n ${NAMESPACE} -o jsonpath='{.spec.host}')
			else
				oc expose svc/kruize -n ${NAMESPACE} 2>/dev/null || true
				SERVER_IP_ADDR=($(oc status --namespace=${NAMESPACE} | grep "kruize" | grep port | cut -d " " -f1 | cut -d "/" -f3))
			fi
			oc annotate route kruize -n ${NAMESPACE} --overwrite haproxy.router.openshift.io/timeout=300s 2>/dev/null || true
			port=""
			echo "SERVER_IP_ADDR = ${SERVER_IP_ADDR}" | tee -a ${LOG}
		fi
		;;
	*)
		err_exit "Error: Cluster type ${CLUSTER_TYPE} is not supported" | tee -a ${LOG}
		;;
esac	

echo | tee -a ${LOG}


KRUIZE_POD_LOG_BEFORE="${LOG_DIR}/kruize_pod_before.log"
get_kruize_pod_log ${KRUIZE_POD_LOG_BEFORE}

# Run the test
TEST_LOG="${LOG_DIR}/kruize_pod_restart_test.log"
echo ""
echo "Running fault tolerant test for kruize on ${CLUSTER_TYPE}" | tee -a ${LOG}
if [ "${CLUSTER_TYPE}" == "openshift" ]; then
	echo "python3 kruize_pod_restart_test.py -c ${CLUSTER_TYPE} -a ${SERVER_IP_ADDR} -r ${LOG_DIR} --api-version ${api_version} | tee -a  ${TEST_LOG}" | tee -a ${LOG}
	python3 kruize_pod_restart_test.py -c ${CLUSTER_TYPE} -a ${SERVER_IP_ADDR} -r "${LOG_DIR}" --api-version "${api_version}" | tee -a  ${TEST_LOG}
	exit_code=$?
	echo "exit_code = $exit_code"

else
	echo "python3 kruize_pod_restart_test.py -c ${CLUSTER_TYPE} -r ${LOG_DIR} --api-version ${api_version} | tee -a  ${TEST_LOG}" | tee -a ${LOG}
	python3 kruize_pod_restart_test.py -c ${CLUSTER_TYPE} -r "${LOG_DIR}" --api-version "${api_version}" | tee -a  ${TEST_LOG}
	exit_code=$?
	echo "exit_code = $exit_code"
fi

KRUIZE_POD_LOG_AFTER="${LOG_DIR}/kruize_pod_after.log"
get_kruize_pod_log ${KRUIZE_POD_LOG_AFTER}

end_time=$(get_date)
elapsed_time=$(time_diff "${start_time}" "${end_time}")
echo "Test took ${elapsed_time} seconds to complete" | tee -a ${LOG}

if [ "${exit_code}" -ne 0 ]; then
	echo "Local Monitoring Fault tolerant test failed! Check the log for details" | tee -a ${LOG}
	exit 1
else
	if [[ $(grep -i "error\|exception" ${KRUIZE_POD_LOG_BEFORE}) || $(grep -i "error\|exception" ${KRUIZE_POD_LOG_AFTER}) ]]; then
		echo "Local Monitoring Fault tolerant test failed! Check the logs for details" | tee -a ${LOG}
		exit 1
	else
		echo "Local Monitoring Fault tolerant test passed!" | tee -a ${LOG}
		exit 0
	fi
fi
