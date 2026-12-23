#!/bin/bash
#
# Copyright (c) 2023, 2023 IBM Corporation, RedHat and others.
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
### Script to run scale test with Kruize in remote monitoring mode ##
# Usage: ./remote_monitoring_scale_test_bulk.sh [--api-version=v1|legacy]
#

CURRENT_DIR="$(dirname "$(realpath "$0")")"
KRUIZE_REPO_PATH="${CURRENT_DIR}/../../../.."


# Source the common functions scripts
. ${CURRENT_DIR}/../../common/common_functions.sh

RESULTS_DIR=kruize_scale_test_results
APP_NAME=kruize
CLUSTER_TYPE=openshift
DEPLOYMENT_NAME=kruize
CONTAINER_NAME=kruize
EXP_TYPE=container
NAMESPACE=openshift-tuning
num_exps=5000
num_days_of_res=15
num_clients=20
minutes_jump=15
interval_hours=6
initial_start_date="2023-01-10T00:00:00.000Z"
query_db_interval=10
testcase=scale_5k

kruize_setup=true
restore_db=false
db_backup_file="./db_backup.sql"

replicas=10

target="crc"
KRUIZE_IMAGE="quay.io/kruizehub/autotune-test-image:mvp_demo"
hours=6
total_results_count=0
scheme="${KRUIZE_SCHEME:-http}"

function usage() {
	echo
	echo "Usage: [-i Kruize image] [-u No. of experiments (default - 5000)] [-d No. of days of results (default - 15)] [-n No. of clients (default - 20)] [-m results duration interval in mins, (default - 15)] [-t interval hours (default - 6)] [-s Initial start date (default - 2023-01-10T00:00:00.000Z)] [-q query db interval in mins, (default - 10)] [-r <resultsdir path>] [-l restore DB (default - false)] [-f DB file path to restore (default - ./db_backup.sql)] [-b kruize setup (default - true)] [-c Experiment type [container|namespace|container_ns|gpucontainer] (default - container)] [-a Test case (default - scale_5k)] [-g No. of kruize replicas. Default - 10] [-x URL scheme http|https (default - http)] [--api-version=<v1|legacy>]"
	echo
	echo "API Version Parameter:"
	echo "  --api-version=v1      Use NEW v1 API (/kruize/api/v1/recommendations)"
	echo "  --api-version=legacy  Use OLD/LEGACY APIs (/updateRecommendations, /generateRecommendations)"
	echo "  Default: legacy (if no parameter specified)"
	echo
	echo "Examples:"
	echo "  ./remote_monitoring_scale_test_bulk.sh -u 1000 -d 7                    # Uses legacy API (default)"
	echo "  ./remote_monitoring_scale_test_bulk.sh -u 1000 -d 7 --api-version=v1  # Uses new v1 API"
	echo "  ./remote_monitoring_scale_test_bulk.sh -u 1000 -d 7 -x https          # Uses HTTPS for Kruize API"
	exit -1
}

function get_kruize_pod_log() {
	log_dir=$1

	# Fetch the kruize pod log

	echo ""
	echo "Fetch the kruize pod logs..."

	pod_list=$(kubectl get pods -n ${NAMESPACE} -l app=kruize --output=jsonpath='{.items[*].metadata.name}')
	echo $pod_list
	mkdir -p "${log_dir}/pod_logs"
	for pod in $pod_list; do
		kubectl logs -n ${NAMESPACE} $pod > "${log_dir}/pod_logs/$pod.log" 2>&1 &
	done
}

function get_kruize_service_log() {
        log=$1

        # Fetch the kruize service log

        echo ""
        echo "Fetch the kruize service logs and store in ${log}..."
        kruize_pod="svc/kruize"
        kubectl logs -f ${kruize_pod} -n ${NAMESPACE} > ${log} 2>&1 &
}

#
# Switch to default values for isROSEnabled & local flags in the code (isROSEnabled is true for RM)
#
function kruize_scale_test_remote_patch() {
	CRC_DIR="./manifests/crc/default-db-included-installation"
	KRUIZE_CRC_DEPLOY_MANIFEST_OPENSHIFT="${CRC_DIR}/openshift/kruize-crc-openshift.yaml"

	sed -i -E 's/"isROSEnabled": "false",?\s*//g; s/"local": "true",?\s*//g'  "${KRUIZE_CRC_DEPLOY_MANIFEST_OPENSHIFT}"
	sed -i 's/\([[:space:]]*\)\(storage:\)[[:space:]]*[0-9]\+Mi/\1\2 1Gi/' "${KRUIZE_CRC_DEPLOY_MANIFEST_OPENSHIFT}"
	if [ ${testcase} == "migration" ]; then
	        sed -i 's/\([[:space:]]*\)\(memory:\)[[:space:]]*".*"/\1\2 "2Gi"/; s/\([[:space:]]*\)\(cpu:\)[[:space:]]*".*"/\1\2 "2"/' "${KRUIZE_CRC_DEPLOY_MANIFEST_OPENSHIFT}"
	else
		# Replace memory requests and limits for Kruize to 4Gi and 8Gi respectively for scale test
		sed -i '/- name: kruize$/,/ports:/{/requests:/,/limits:/{/memory:/s/"[^"]*"/"4Gi"/}; /limits:/,/ports:/{/memory:/s/"[^"]*"/"8Gi"/}}' "${KRUIZE_CRC_DEPLOY_MANIFEST_OPENSHIFT}"

		# Replace memory requests and limits for Kruize DB to 10Gi and 30 Gi respectively for scale test
		sed -i '/- name: kruize-db$/,/ports:/{/requests:/,/limits:/{/memory:/s/"[^"]*"/"10Gi"/}; /limits:/,/ports:/{/memory:/s/"[^"]*"/"30Gi"/}}' "${KRUIZE_CRC_DEPLOY_MANIFEST_OPENSHIFT}"

                sed -i 's/\([[:space:]]*\)\(cpu:\)[[:space:]]*".*"/\1\2 "2"/' "${KRUIZE_CRC_DEPLOY_MANIFEST_OPENSHIFT}"
                cp "${KRUIZE_CRC_DEPLOY_MANIFEST_OPENSHIFT}" "${LOG_DIR}"
	fi

}

while getopts r:i:u:d:t:n:m:s:l:f:b:e:q:c:a:g:x:h:-: gopts
do
	case ${gopts} in
	-)
		case "${OPTARG}" in
			api-version=*)
				api_version=${OPTARG#*=}
				;;
			api-key=*)
				IBMCLOUD_API_KEY=${OPTARG#*=}
				;;
			oc-server=*)
				OC_SERVER_URL=${OPTARG#*=}
				;;
		esac
		;;
	r)
		RESULTS_DIR="${OPTARG}"		
		;;
	i)
		KRUIZE_IMAGE="${OPTARG}"		
		;;
	c)
		EXP_TYPE="${OPTARG}"		
		;;
	u)
		num_exps="${OPTARG}"		
		;;
	d)
		num_days_of_res="${OPTARG}"		
		;;
	n)
		num_clients="${OPTARG}"		
		;;
	m)
		minutes_jump="${OPTARG}"		
		;;
	s)
		initial_start_date="${OPTARG}"		
		;;
	t)
		interval_hours="${OPTARG}"		
		;;
	q)
		query_db_interval="${OPTARG}"		
		;;
	l)
		restore_db="${OPTARG}"		
		;;
	f)
		db_backup_file="${OPTARG}"		
		;;
	b)
		kruize_setup="${OPTARG}"
		;;
	e)
		total_results_count="${OPTARG}"
		;;
	a)
		testcase="${OPTARG}"
		;;
	g)
		replicas="${OPTARG}"
		;;
	x)
		scheme="${OPTARG}"
		;;
	h)
		usage
		;;
	esac
done

case "${scheme}" in
	http|https) ;;
	*) echo "Error: Invalid scheme '${scheme}'. Valid values are: http, https"; exit 1 ;;
esac

echo "remote_monitoring_scale_test_bulk.sh :: api_version = ${api_version}"
# Set the API version to default if not passed on parameter
if [ -z "${api_version}" ]; then
  api_version="legacy"
fi

start_time=$(get_date)
LOG_DIR="${RESULTS_DIR}/remote-monitoring-scale-test-$(date +%Y%m%d%H%M)"
mkdir -p ${LOG_DIR}

LOG="${LOG_DIR}/remote-monitoring-scale-test.log"

prometheus_pod_running=$(kubectl get pods --all-namespaces | grep "prometheus-k8s-0")
if [ "${prometheus_pod_running}" == "" ]; then
	echo "Install prometheus required to fetch the resource usage metrics for kruize"
	exit 1

fi

KRUIZE_SETUP_LOG="${LOG_DIR}/kruize_setup.log"
KRUIZE_SERVICE_LOG="${LOG_DIR}/kruize_service.log"

# Setup kruize
if [ ${kruize_setup} == true ]; then
	echo "Setting up kruize..." | tee -a ${LOG}
	echo "Removing isROSEnabled=false and local=true"
	cluster_type=${CLUSTER_TYPE}
	pushd ${KRUIZE_REPO_PATH} > /dev/null
		kruize_scale_test_remote_patch
        	echo "./deploy.sh -c ${CLUSTER_TYPE} -i ${KRUIZE_IMAGE} -m ${target} -t >> ${KRUIZE_SETUP_LOG}" | tee -a ${LOG}
		./deploy.sh -c ${CLUSTER_TYPE} -i ${KRUIZE_IMAGE} -m ${target} -t >> ${KRUIZE_SETUP_LOG} 2>&1

        	sleep 30
	        echo "./deploy.sh -c ${CLUSTER_TYPE} -i ${KRUIZE_IMAGE} -m ${target} >> ${KRUIZE_SETUP_LOG}" | tee -a ${LOG}
        	./deploy.sh -c ${CLUSTER_TYPE} -i ${KRUIZE_IMAGE} -m ${target} >> ${KRUIZE_SETUP_LOG} 2>&1 &
	        sleep 120

		# scale kruize pods
		echo "Scaling kruize replicas to ${replicas}..." | tee -a ${LOG}
		echo "kubectl scale deployments/kruize -n ${NAMESPACE} --replicas=${replicas}" | tee -a ${LOG}
		kubectl scale deployments/kruize -n ${NAMESPACE} --replicas=${replicas} | tee -a ${LOG}
		sleep 60

		echo "List the pods..." | tee -a ${LOG} | tee -a ${LOG}
		kubectl get pods -n ${NAMESPACE} | tee -a ${LOG}


	popd > /dev/null
	echo "Setting up kruize...Done" | tee -a ${LOG}
fi

if [ -z "${SERVER_IP_ADDR}" ]; then
	if [ "${scheme}" == "https" ]; then
		if oc get route kruize -n ${NAMESPACE} &>/dev/null; then
			existing_tls=$(oc get route kruize -n ${NAMESPACE} -o jsonpath='{.spec.tls.termination}' 2>/dev/null)
			if [ -z "${existing_tls}" ]; then
				oc delete route kruize -n ${NAMESPACE} 2>/dev/null || true
			fi
		fi
		oc create route edge kruize --service=kruize -n ${NAMESPACE} 2>/dev/null || true
		SERVER_IP_ADDR=$(oc get route kruize -n ${NAMESPACE} -o jsonpath='{.spec.host}')
		if [ -z "${SERVER_IP_ADDR}" ]; then
			echo "ERROR: Failed to create or verify HTTPS edge route for kruize"
			exit 1
		fi
	else
		if oc get route kruize -n ${NAMESPACE} &>/dev/null; then
			existing_tls=$(oc get route kruize -n ${NAMESPACE} -o jsonpath='{.spec.tls.termination}' 2>/dev/null)
			if [ -n "${existing_tls}" ]; then
				oc delete route kruize -n ${NAMESPACE} 2>/dev/null || true
			fi
		fi
		oc expose svc/kruize -n ${NAMESPACE} 2>/dev/null || true
		SERVER_IP_ADDR=($(oc status --namespace=${NAMESPACE} | grep "kruize" | grep port | cut -d " " -f1 | cut -d "/" -f3))
	fi
	oc annotate route kruize -n ${NAMESPACE} --overwrite haproxy.router.openshift.io/timeout=300s 2>/dev/null || true
	port=0
	echo "SERVER_IP_ADDR = ${SERVER_IP_ADDR} " | tee -a ${LOG}
fi

# Verify that the Kruize API is reachable via the route before starting the test
echo "Verifying Kruize API is reachable at ${scheme}://${SERVER_IP_ADDR}..." | tee -a ${LOG}
max_retries=30
retry_interval=10
route_verified=false
for ((attempt=1; attempt<=max_retries; attempt++)); do
	http_code=$(curl -s -o /dev/null -w "%{http_code}" -m 10 "${scheme}://${SERVER_IP_ADDR}/health" 2>/dev/null || echo "000")
	if [ "${http_code}" -ge 200 ] && [ "${http_code}" -lt 500 ] 2>/dev/null; then
		echo "Kruize API is reachable (HTTP ${http_code}) after ${attempt} attempt(s)" | tee -a ${LOG}
		route_verified=true
		break
	fi
	echo "Attempt ${attempt}/${max_retries}: Kruize API not reachable (HTTP ${http_code}), retrying in ${retry_interval}s..." | tee -a ${LOG}
	sleep ${retry_interval}
done

if [ "${route_verified}" != "true" ]; then
	echo "ERROR: Kruize API is not reachable at ${scheme}://${SERVER_IP_ADDR} after $((max_retries * retry_interval))s. Aborting test." | tee -a ${LOG}
	echo "Check the route, service, and pod status:" | tee -a ${LOG}
	oc get route kruize -n ${NAMESPACE} -o wide 2>&1 | tee -a ${LOG}
	oc get svc kruize -n ${NAMESPACE} -o wide 2>&1 | tee -a ${LOG}
	oc get pods -n ${NAMESPACE} 2>&1 | tee -a ${LOG}
	exit 1
fi

echo | tee -a ${LOG}

get_kruize_pod_log ${LOG_DIR}
get_kruize_service_log ${KRUIZE_SERVICE_LOG}

if [ ${restore_db} == true ]; then
	# Load DB
	DB_RESTORE_LOG="${LOG_DIR}/db_restore.log"
	restore_db ${db_backup_file} ${DB_RESTORE_LOG}
fi

# Run the scale test
echo ""
echo "Running scale test for kruize on ${CLUSTER_TYPE}" | tee -a ${LOG}
echo ""
api_key_arg=""
oc_server_arg=""
if [ -n "${IBMCLOUD_API_KEY}" ]; then
	api_key_arg="--api-key=${IBMCLOUD_API_KEY}"
fi
if [ -n "${OC_SERVER_URL}" ]; then
	oc_server_arg="--oc-server=${OC_SERVER_URL}"
fi
redacted_api_key_arg=""
if [ -n "${IBMCLOUD_API_KEY}" ]; then
	redacted_api_key_arg="--api-key=****${IBMCLOUD_API_KEY: -4}"
fi
echo "nohup ./run_bulk_scalability_test.sh -c "${CLUSTER_TYPE}" -f "${EXP_TYPE}" -a "${SERVER_IP_ADDR}" -p "${port}" -u "${num_exps}" -d "${num_days_of_res}" -n "${num_clients}" -m "${minutes_jump}" -i "${interval_hours}" -s "${initial_start_date}" -q "${query_db_interval}" -r "${LOG_DIR}" -e "${total_results_count}" --api-version="${api_version}" --scheme="${scheme}" ${redacted_api_key_arg} ${oc_server_arg} > >(tee -a ${LOG}) 2>&1 &"
nohup ./run_bulk_scalability_test.sh -c "${CLUSTER_TYPE}" -f "${EXP_TYPE}" -a "${SERVER_IP_ADDR}" -p "${port}" -u "${num_exps}" -d "${num_days_of_res}" -n "${num_clients}" -m "${minutes_jump}" -i "${interval_hours}" -s "${initial_start_date}" -q "${query_db_interval}" -r "${LOG_DIR}" -e "${total_results_count}" --api-version="${api_version}" --scheme="${scheme}" ${api_key_arg} ${oc_server_arg} > >(tee -a ${LOG}) 2>&1 &

wait $!

end_time=$(get_date)
elapsed_time=$(time_diff "${start_time}" "${end_time}")
echo ""
echo "Test took ${elapsed_time} seconds to complete" | tee -a ${LOG}
