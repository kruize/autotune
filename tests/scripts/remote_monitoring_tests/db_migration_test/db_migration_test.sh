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
### Script to run DB migration test with Kruize in remote monitoring mode ##
#

# This test does the following:
# Deploys the previous release of kruize that is specified and uploads results for 50 exps / 15 days
# Invokes updateRecommendations for all the 50 exps
# Backups DB and deploys the current release of kruize specified along with a new instance of kruize DB. 
# The backed up DB is restored and new usage metrics or results for 1 day for 50 exps is posted
# Invokes updateRecommendations for all the 50 exps

CURRENT_DIR="$(dirname "$(realpath "$0")")"
KRUIZE_REPO_PATH="${CURRENT_DIR}/../../../.."
SCALE_TEST="${CURRENT_DIR}/../scale_test"
REMOTE_MONITORING_TEST_DIR="${KRUIZE_REPO_PATH}/tests/scripts/remote_monitoring_tests"
declare -l api_version

# Source the common functions scripts
. ${CURRENT_DIR}/../../common/common_functions.sh

RESULTS_DIR=kruize_db_migration_test_results
APP_NAME=kruize
CLUSTER_TYPE=openshift
DEPLOYMENT_NAME=kruize
CONTAINER_NAME=kruize
NAMESPACE=openshift-tuning
num_exps=5
num_days_of_res=15
num_clients=10
minutes_jump=15
interval_hours=6
initial_start_date="2023-12-20T00:00:00.000Z"
query_db_interval=10
db_backup_file="./db_backup.sql"

replicas=5

target="crc"
kruize_image_prev="quay.io/kruize/autotune_operator:0.0.19.5_rm"
kruize_image_current="quay.io/kruize/autotune_operator:0.0.20.1_rm"

function usage() {
	echo
	echo "Usage: [-i Kruize image previous release] [-j kruize image current release] [-u No. of experiments (default - 5000)] [-d No. of days of results (default - 15)] [-n No. of clients (default - 20)] [-m results duration interval in mins, (default - 15)] [-t interval hours (default - 6)] [-s Initial start date (default - 2023-01-10T00:00:00.000Z)] [-q query db interval in mins, (default - 10)] [-r <resultsdir path>] [--api-version=v1|legacy]"
	echo
	echo "API Version Parameter:"
	echo "  --api-version=v1      Use NEW v1 API (/kruize/api/v1/recommendations)"
	echo "  --api-version=legacy  Use OLD/LEGACY APIs (/updateRecommendations, /generateRecommendations)"
	echo "  Default: legacy (if no parameter specified)"
	exit -1
}

while getopts r:i:j:u:d:t:n:m:s:f:q:h:-: gopts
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
	r)
		RESULTS_DIR="${OPTARG}"		
		;;
	i)
		kruize_image_prev="${OPTARG}"		
		;;
	j)
		kruize_image_current="${OPTARG}"		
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
	f)
		db_backup_file="${OPTARG}"		
		;;
	h)
		usage
		;;
	esac
done

echo "db_migration_test.sh :: api_version = ${api_version}"
# Set the API version to default if not passed on parameter
if [ -z "${api_version}" ]; then
  api_version="legacy"
fi

start_time=$(get_date)


LOG_DIR="${RESULTS_DIR}/db-migration-test-$(date +%Y%m%d%H%M)"
mkdir -p ${LOG_DIR}

LOG="${LOG_DIR}/db-migration-test.log"


PIP_INSTALL_LOG="${LOG_DIR}/pip_install.log"

install_python_requirements "${REMOTE_MONITORING_TEST_DIR}/requirements.txt" "${PIP_INSTALL_LOG}" | tee -a ${LOG}

# Enable user workload monitoring
${KRUIZE_REPO_PATH}/scripts/enable_user_workload_monitoring_openshift.sh | tee -a ${LOG}

# Run scalability test to load 50 exps / 15 days data and update Recommendations with previous release
pushd ${SCALE_TEST} > /dev/null
	echo "" | tee -a ${LOG}
	echo "Run scalability test to load 50 exps / 15 days data and update Recommendations with ${kruize_image_prev}" | tee -a ${LOG}
	echo "./remote_monitoring_scale_test_bulk.sh -i ${kruize_image_prev} -u ${num_exps} -d ${num_days_of_res} -n ${num_clients} -t ${interval_hours} -q ${query_db_interval} -s ${initial_start_date} -r ${LOG_DIR}/test_logs_50_15days -a migration -g ${replicas} " | tee -a ${LOG}
	./remote_monitoring_scale_test_bulk.sh -i ${kruize_image_prev} -u ${num_exps} -d ${num_days_of_res} -n ${num_clients} -t ${interval_hours} -q ${query_db_interval} -s ${initial_start_date} -r ${LOG_DIR}/test_logs_50_15days -a "migration" -g ${replicas}
popd > /dev/null 
	echo "" | tee -a ${LOG}

total_results_count=$((${num_exps} * ${num_clients} * ${num_days_of_res} * 96))

# Backup DB
echo "" | tee -a ${LOG}
echo "Backing up DB..." | tee -a ${LOG}
kruize_db_pod=$(kubectl get pods -o=name -n ${NAMESPACE} | grep kruize-db | cut -d '/' -f2)
db_backup_file="${LOG_DIR}/test_logs_50_15days/db_backup.dmp"
db_file=$(basename ${db_backup_file})
echo "kubectl -n ${NAMESPACE} exec -it `kubectl get pods -o=name -n ${NAMESPACE} | grep kruize-db` -- pg_dump -U admin -d kruizeDB -Fc -b -v -f ${db_file}" | tee -a ${LOG}
kubectl -n ${NAMESPACE} exec -it `kubectl get pods -o=name -n ${NAMESPACE} | grep kruize-db` -- pg_dump -U admin -d kruizeDB -Fc -b -v -f ${db_file} | tee -a ${LOG}
echo "kubectl cp ${NAMESPACE}/${kruize_db_pod}:${db_file} ${db_backup_file}" | tee -a ${LOG}
kubectl cp ${NAMESPACE}/${kruize_db_pod}:${db_file} ${db_backup_file} | tee -a ${LOG}
echo "Backing up DB...Done" | tee -a ${LOG}
echo "" | tee -a ${LOG}

sleep 20

# Run scalability test to load 50 exps / 1 day data and update Recommendations after restoring DB with the current release
pushd ${SCALE_TEST} > /dev/null
	echo "" | tee -a ${LOG}
	echo "Run scalability test to load 50 exps / 1 day data and update Recommendations after restoring DB with ${kruize_image_current}..." | tee -a ${LOG}

	# Start date of the results loaded with the previous release, used to validate the recommendations upsert
	reco_upsert_start_date=${initial_start_date}
	initial_start_date=$(increment_timestamp_by_days $initial_start_date $num_days_of_res)
	restore_db=true
	num_days_of_res=1

	echo "./remote_monitoring_scale_test_bulk.sh -i ${kruize_image_current} -u ${num_exps} -d ${num_days_of_res} -n ${num_clients} -t ${interval_hours} -q ${query_db_interval} -s ${initial_start_date} -l ${restore_db} -f ${db_backup_file} -r ${LOG_DIR}/test_logs_50_16days -e ${total_results_count} -a migration -g ${replicas} --api-version=${api_version}" | tee -a ${LOG}
	./remote_monitoring_scale_test_bulk.sh -i ${kruize_image_current} -u ${num_exps} -d ${num_days_of_res} -n ${num_clients} -t ${interval_hours} -q ${query_db_interval} -s ${initial_start_date} -l ${restore_db} -f ${db_backup_file} -r ${LOG_DIR}/test_logs_50_16days -e ${total_results_count} -a "migration" -g ${replicas} --api-version=${api_version}

	echo "" | tee -a ${LOG}
	echo "" | tee -a ${LOG}
popd > /dev/null


# Validate the recommendations json
failed=0
end_time=$(increment_timestamp_by_days $initial_start_date $num_days_of_res)
pushd ${CURRENT_DIR} > /dev/null
echo "Validating the recommendations..." | tee -a ${LOG}

for ((loop=1; loop<=num_clients; loop++));
do
	for ((j=1; j<=num_exps; j++));
	do

        	exp_name="scaletest${num_exps}-${loop}_${j}"
	        scheme="${KRUIZE_SCHEME:-http}"
	        if [ "${scheme}" == "https" ]; then
	          SERVER_IP_ADDR=$(oc get route kruize -n ${NAMESPACE} -o jsonpath='{.spec.host}')
	        else
	          SERVER_IP_ADDR=($(oc status --namespace=${NAMESPACE} | grep "kruize" | grep port | cut -d " " -f1 | cut -d "/" -f3))
	        fi
        	port=0

	        reco_json_dir="${LOG_DIR}/reco_jsons"
        	mkdir -p ${reco_json_dir}
        	if [[ "${api_version}" == "v1" ]]; then
        	  echo "curl -s ${scheme}://${SERVER_IP_ADDR}/kruize/api/v1/recommendations?experiment_name=${exp_name}&rm=true" | tee -a ${LOG}
        	  curl -s "${scheme}://${SERVER_IP_ADDR}/kruize/api/v1/recommendations?experiment_name=${exp_name}&rm=true" > ${reco_json_dir}/${exp_name}_reco.json
        	else
        	  echo "curl -s ${scheme}://${SERVER_IP_ADDR}/listRecommendations?experiment_name=${exp_name}&rm=true" | tee -a ${LOG}
	          curl -s "${scheme}://${SERVER_IP_ADDR}/listRecommendations?experiment_name=${exp_name}&rm=true" > ${reco_json_dir}/${exp_name}_reco.json
	        fi

		python3 validate_reco_json.py -f ${reco_json_dir}/${exp_name}_reco.json -e ${end_time} --api-version ${api_version}
		if [ $? != 0 ]; then
			failed=1
		fi
	done
done
popd > /dev/null

echo "Validating the recommendations...Done" | tee -a ${LOG}

# Validate that updateRecommendations upserts the row written by the previous release instead of adding a new one
echo "" | tee -a ${LOG}
echo "Validating the recommendations upsert..." | tee -a ${LOG}
SERVER_IP_ADDR=($(oc status --namespace=${NAMESPACE} | grep "kruize" | grep port | cut -d " " -f1 | cut -d "/" -f3))
echo "python3 validate_reco_upsert.py --server ${SERVER_IP_ADDR} --namespace ${NAMESPACE} --num-exps ${num_exps} --num-clients ${num_clients} --initial-start-date ${reco_upsert_start_date} --interval-hours ${interval_hours} --minutes-jump ${minutes_jump} --api-version ${api_version}" | tee -a ${LOG}
pushd ${CURRENT_DIR} > /dev/null
python3 validate_reco_upsert.py --server ${SERVER_IP_ADDR} --namespace ${NAMESPACE} --num-exps ${num_exps} --num-clients ${num_clients} --initial-start-date ${reco_upsert_start_date} --interval-hours ${interval_hours} --minutes-jump ${minutes_jump} --api-version ${api_version} 2>&1 | tee -a ${LOG}
if [ ${PIPESTATUS[0]} != 0 ]; then
	failed=1
fi
popd > /dev/null
echo "Validating the recommendations upsert...Done" | tee -a ${LOG}

end_time=$(get_date)
elapsed_time=$(time_diff "${start_time}" "${end_time}")
echo "" | tee -a ${LOG}
echo "Test took ${elapsed_time} seconds to complete" | tee -a ${LOG}

if [ ${failed} == 0 ]; then
	echo "DB Migration test - Passed!" | tee -a ${LOG}
	exit 0
else
	echo "DB Migration test - Failed! Check logs for details" | tee -a ${LOG}
	exit 1
fi
