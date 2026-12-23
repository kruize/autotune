import json
import requests
from datetime import datetime, UTC
import subprocess
import sys
import threading
import argparse
import math
import os

# --- [Constants and Global Variables remain the same] ---
# Note: The csv_headers list is left as a placeholder, though not used in the final output formatting.
csv_headers = ["timestamp","listRecommendations_count_success","listExperiments_count_success","createExperiment_count_success","updateResults_count_success","updateRecommendations_count_success","loadRecommendationsByExperimentName_count_success","loadRecommendationsByExperimentNameAndDate_count_success","loadResultsByExperimentName_count_success","loadExperimentByName_count_success","addRecommendationToDB_count_success","addResultToDB_count_success","addBulkResultsToDBAndFetchFailedResults_count_success","addExperimentToDB_count_success","addPerformanceProfileToDB_count_success","loadPerformanceProfileByName_count_success","loadAllPerformanceProfiles_count_success","listRecommendations_count_failure","listExperiments_count_failure","createExperiment_count_failure","updateResults_count_failure","updateRecommendations_count_failure","loadRecommendationsByExperimentName_count_failure","loadRecommendationsByExperimentNameAndDate_count_failure","loadResultsByExperimentName_count_failure","loadExperimentByName_count_failure","addRecommendationToDB_count_failure","addResultToDB_count_failure","addBulkResultsToDBAndFetchFailedResults_count_failure","addExperimentToDB_count_failure","addPerformanceProfileToDB_count_failure","loadPerformanceProfileByName_count_failure","loadAllPerformanceProfiles_count_failure","listRecommendations_sum_success","listExperiments_sum_success","createExperiment_sum_success","updateResults_sum_success","updateRecommendations_sum_success","loadRecommendationsByExperimentName_sum_success","loadRecommendationsByExperimentNameAndDate_sum_success","loadResultsByExperimentName_sum_success","loadExperimentByName_sum_success","addRecommendationToDB_sum_success","addResultToDB_sum_success","addBulkResultsToDBAndFetchFailedResults_sum_success","addExperimentToDB_sum_success","addPerformanceProfileToDB_sum_success","loadPerformanceProfileByName_sum_success","loadAllPerformanceProfiles_sum_success","listRecommendations_sum_failure","listExperiments_sum_failure","createExperiment_sum_failure","updateResults_sum_failure","updateRecommendations_sum_failure","loadRecommendationsByExperimentName_sum_failure","loadRecommendationsByExperimentNameAndDate_sum_failure","loadResultsByExperimentName_sum_failure","loadExperimentByName_sum_failure","loadRecommendationsByExperimentName_sum_failure","addResultToDB_sum_failure","addBulkResultsToDBAndFetchFailedResults_sum_failure","addExperimentToDB_sum_failure","addPerformanceProfileToDB_sum_failure","loadPerformanceProfileByName_sum_failure","loadAllPerformanceProfiles_sum_failure","loadAllRecommendations_sum_failure","loadAllExperiments_sum_failure","loadAllResults_sum_failure","loadAllRecommendations_sum_success","loadAllExperiments_sum_success","loadAllResults_sum_success","listRecommendations_max_success","listExperiments_max_success","createExperiment_max_success","updateResults_max_success","updateRecommendations_max_success","loadRecommendationsByExperimentName_max_success","loadRecommendationsByExperimentNameAndDate_max_success","loadResultsByExperimentName_max_success","loadExperimentByName_max_success","addRecommendationToDB_max_success","addResultToDB_max_success","addBulkResultsToDBAndFetchFailedResults_max_success","addExperimentToDB_max_success","addPerformanceProfileToDB_max_success","loadPerformanceProfileByName_max_success","loadAllPerformanceProfiles_max_success","kruizedb_cpu_max","kruizedb_memory","kruize_memory","kruize_results","db_size","updateResultsPerCall_success","updateRecommendationsPerCall_success","kruize_cpu_max","instances", "kruize_mmr_max", "kafka_lag", "aws_fss", "db_size", "total_exp"]

# Optional Thanos OAuth cookie (browser _oauth_proxy) for AWS/RDS + Kafka metrics.
thanos_cookie = None
thanos_url = "https://global-thanos-querier.app-sre.devshift.net/api/v1/query"
DEFAULT_THANOS_URL = thanos_url

THANOS_QUERIES = {
    "db_cpu_max": 'max_over_time(aws_rds_cpuutilization_average{dbinstance_identifier="rosocp-prod"}[1d] offset 10m)',
    "db_cpu_avg": 'avg_over_time(aws_rds_cpuutilization_average{dbinstance_identifier="rosocp-prod"}[1d] offset 10m)',
    "db_mem_true_max_gi": 'max_over_time(((rdsosmetrics_memory_total{exported_instance="rosocp-prod"} - rdsosmetrics_memory_free{exported_instance="rosocp-prod"} - rdsosmetrics_memory_cached{exported_instance="rosocp-prod"} - rdsosmetrics_memory_buffers{exported_instance="rosocp-prod"}) / 1024 / 1024)[24h:1m])',
    "db_mem_active_max_gi": 'max_over_time((rdsosmetrics_memory_active{exported_instance="rosocp-prod"} / 1024 / 1024)[24h:1m])',
    "db_page_cache_avg_gi": 'avg_over_time((rdsosmetrics_memory_cached{exported_instance="rosocp-prod"} / 1024 / 1024)[24h:1m])',
    # Grafana ROS OCP dashboard uses rosocp-prod free storage (not kruize-prod).
    "aws_fss_bytes": 'aws_rds_free_storage_space_average{job=~"cloudwatch-exporter.*",dbinstance_identifier="rosocp-prod"}',
    "iops_r_max": 'max_over_time(aws_rds_read_iops_average{dbinstance_identifier="rosocp-prod"}[24h] offset 10m)',
    "iops_w_max": 'max_over_time(aws_rds_write_iops_average{dbinstance_identifier="rosocp-prod"}[24h] offset 10m)',
    "io_r_max_ms": 'max_over_time(aws_rds_read_latency_average{dbinstance_identifier="rosocp-prod"}[24h] offset 10m) * 1000',
    "io_r_avg_ms": 'avg_over_time(aws_rds_read_latency_average{dbinstance_identifier="rosocp-prod"}[24h] offset 10m) * 1000',
    "io_w_max_ms": 'max_over_time(aws_rds_write_latency_average{dbinstance_identifier="rosocp-prod"}[24h] offset 10m) * 1000',
    "io_w_avg_ms": 'avg_over_time(aws_rds_write_latency_average{dbinstance_identifier="rosocp-prod"}[24h] offset 10m) * 1000',
    "disk_q_max": 'max_over_time(rdsosmetrics_diskIO_avgQueueLen{exported_instance="rosocp-prod", device="rdsdev"}[24h])',
    "disk_q_avg": 'avg_over_time(rdsosmetrics_diskIO_avgQueueLen{exported_instance="rosocp-prod", device="rdsdev"}[24h])',
    "net_rx_max": 'max_over_time(rdsosmetrics_network_rx{exported_instance="rosocp-prod"}[24h]) / 1024 / 1024',
    "net_tx_max": 'max_over_time(rdsosmetrics_network_tx{exported_instance="rosocp-prod"}[24h]) / 1024 / 1024',
    "net_rx_avg": 'avg_over_time(rdsosmetrics_network_rx{exported_instance="rosocp-prod"}[24h]) / 1024 / 1024',
    "net_tx_avg": 'avg_over_time(rdsosmetrics_network_tx{exported_instance="rosocp-prod"}[24h]) / 1024 / 1024',
    # Exact team queries (appsrep11 / Grafana).
    "kafka_events": 'sum(aws_kafka_sum_offset_lag_sum{topic=~".*hccm.ros.events", consumer_group="ros-ocp"})',
    "kafka_reco": 'sum(aws_kafka_sum_offset_lag_sum{topic=~".*rosocp.kruize.recommendations", consumer_group="ros-ocp"})',
}


def _normalize_oauth_cookie(cookie_value):
    """Accept raw cookie value or `_oauth_proxy=...` / full Cookie header."""
    if not cookie_value:
        return None
    cookie_value = cookie_value.strip()
    if cookie_value.lower().startswith("cookie:"):
        cookie_value = cookie_value.split(":", 1)[1].strip()
    if "_oauth_proxy=" in cookie_value:
        # Keep only the oauth proxy pair if a full cookie string was pasted.
        parts = [p.strip() for p in cookie_value.split(";") if "_oauth_proxy=" in p]
        return parts[0] if parts else cookie_value
    return f"_oauth_proxy={cookie_value}"


def query_thanos(promql):
    """Query Thanos using browser OAuth cookie. Returns float or None."""
    if not thanos_cookie:
        return None
    cookie_header = _normalize_oauth_cookie(thanos_cookie)
    url = thanos_url or DEFAULT_THANOS_URL
    try:
        # Use POST like the browser/curl workaround (GET can drop some query chars).
        response = requests.post(
            url,
            data={"query": promql, "dedup": "true", "partial_response": "true"},
            headers={"Cookie": cookie_header},
            timeout=60,
            verify=False,
        )
        if response.status_code != 200:
            print(f"Thanos query failed ({response.status_code}): {promql[:80]}...")
            return None
        payload = response.json()
        if payload.get("status") != "success":
            print(f"Thanos query error: {payload.get('error')}")
            return None
        result = payload.get("data", {}).get("result") or []
        if not result:
            return None
        # Prefer prod identifiers when multiple series exist.
        chosen = result[0]
        for item in result:
            labels = item.get("metric") or {}
            if labels.get("dbinstance_identifier") == "rosocp-prod":
                chosen = item
                break
            if labels.get("environment") == "production" and labels.get("dbinstance_identifier") in (
                "rosocp-prod",
                "kruize-prod",
            ):
                chosen = item
        return float(chosen["value"][1])
    except Exception as exc:
        print(f"Thanos query exception: {exc}")
        return None


def fetch_thanos_metrics():
    """Fetch AWS/RDS + Kafka metrics from Thanos when cookie is provided."""
    if not thanos_cookie:
        return {}
    requests.packages.urllib3.disable_warnings(requests.packages.urllib3.exceptions.InsecureRequestWarning)
    out = {}
    for key, promql in THANOS_QUERIES.items():
        out[key] = query_thanos(promql)
    # Convert free storage bytes -> decimal GB (matches Grafana-style values ~5xx).
    if out.get("aws_fss_bytes") is not None:
        out["aws_fss"] = round(out["aws_fss_bytes"] / 1e9, 0)
    return out


def get_postgresql_metrics(namespace):
    try:
        # Note: This function relies on 'server' variable to be defined externally if not using -s
        pod_name = subprocess.check_output(["kubectl", "get", "pods", "-n", namespace, "--selector=app=postgres", "-o", "jsonpath='{.items[0].metadata.name}'"], universal_newlines=True)
        pod_name = pod_name.strip("'")
    except subprocess.CalledProcessError as e:
        return f"Error getting pod name: {e}"
    # Queries
    PG_DB = "kruizeDB"
    PG_USER = "admin"
    KRUIZE_RESULTS_QUERY = f"psql -U {PG_USER} -d {PG_DB} -c \"select count(*) from kruize_results;\""
    DB_SIZE_QUERY = f"psql -U {PG_USER} -d {PG_DB} -c \"SELECT pg_size_pretty(pg_database_size('{PG_DB}'));\""
    try:
        kruize_results = subprocess.check_output(["kubectl", "exec", "-it", pod_name, "-n", namespace, "--", "/bin/sh", "-c", KRUIZE_RESULTS_QUERY], universal_newlines=True)
        db_size = subprocess.check_output(["kubectl", "exec", "-it", pod_name, "-n", namespace, "--", "/bin/sh", "-c", DB_SIZE_QUERY], universal_newlines=True)

        kruize_results_numeric = ''.join(kruize_results.split()).split('-')[-1].split('(')[0]
        db_size_numeric = ''.join(db_size.split()).split('-')[-1].split('(')[0]
        return kruize_results_numeric,db_size_numeric
    except subprocess.CalledProcessError as e:
        return f"Error executing queries: {e}"

def run_queries(server,prometheus_url_1=None, prometheus_url_2=None):
    mmr_data, cpu_data, total_exp, db_size, aws_data = 0,0,0,0,0
    OC_AUTH_TOKEN = token
    GABI_AUTH_TOKEN = gabi_token

    # SSL verification - disabled for OpenShift clusters with self-signed certificates
    ssl_verify = False
    if cluster_type == "openshift":
        requests.packages.urllib3.disable_warnings(requests.packages.urllib3.exceptions.InsecureRequestWarning)

    headers = {'Authorization': f'Bearer {OC_AUTH_TOKEN}'}

    #####Gabi Auth tokens needed
    # Security Note: Using list with shell=False prevents command injection.
    # gabi_url and GABI_AUTH_TOKEN are from command-line arguments (trusted source).
    # nosemgrep: python.lang.security.audit.dangerous-subprocess-use-audit
    cmd1 = ["curl", "-s", gabi_url,
       "-H", "Authorization: Bearer " + GABI_AUTH_TOKEN,
       "-d", '{"query":"select count(*) from public.kruize_experiments"}']

    process1 = subprocess.Popen(cmd1, stdout=subprocess.PIPE, stderr=subprocess.PIPE, shell=False)
    stdout1, stderr1 = process1.communicate()

    try:
        response1_text = stdout1.decode().strip()
        if not response1_text:
            print(f"Error: Empty response from Gabi API for total_exp query")
            print(f"stderr: {stderr1.decode().strip()}")
            total_exp = 0
        else:
            response1_json = json.loads(response1_text)
            total_exp = response1_json['result'][1][0]
    except json.JSONDecodeError as e:
        print(f"Error parsing JSON from Gabi API (total_exp): {e}")
        print(f"Response received: {stdout1.decode().strip()}")
        print(f"stderr: {stderr1.decode().strip()}")
        total_exp = 0
    except (KeyError, IndexError) as e:
        print(f"Error accessing result data (total_exp): {e}")
        print(f"Response: {stdout1.decode().strip()}")
        total_exp = 0

    # Fast fallback when count(*) times out.
    if not total_exp:
        cmd_live = ["curl", "-s", gabi_url,
           "-H", "Authorization: Bearer " + GABI_AUTH_TOKEN,
           "-d", '{"query":"SELECT n_live_tup FROM pg_stat_user_tables WHERE relname = \'kruize_experiments\';"}']
        proc_live = subprocess.Popen(cmd_live, stdout=subprocess.PIPE, stderr=subprocess.PIPE, shell=False)
        out_live, _ = proc_live.communicate()
        try:
            live_json = json.loads(out_live.decode().strip())
            total_exp = live_json['result'][1][0]
            print(f"Using n_live_tup fallback for total_exp: {total_exp}")
        except Exception:
            pass

    # Security Note: Using list with shell=False prevents command injection.
    # gabi_url and GABI_AUTH_TOKEN are from command-line arguments (trusted source).
    # nosemgrep: python.lang.security.audit.dangerous-subprocess-use-audit
    cmd2 = ["curl", "-s", gabi_url,
       "-H","Authorization: Bearer " + GABI_AUTH_TOKEN,
       "-d", '{"query":"SELECT pg_size_pretty(pg_database_size(current_database()));"}']

    process2 = subprocess.Popen(cmd2, stdout=subprocess.PIPE, stderr=subprocess.PIPE, shell=False)
    stdout2, stderr2 = process2.communicate()

    try:
        response2_text = stdout2.decode().strip()
        if not response2_text:
            print(f"Error: Empty response from Gabi API for db_size query")
            print(f"stderr: {stderr2.decode().strip()}")
            db_size = "0"
        else:
            response2_json = json.loads(response2_text)
            db_size = response2_json['result'][1][0]
    except json.JSONDecodeError as e:
        print(f"Error parsing JSON from Gabi API (db_size): {e}")
        print(f"Response received: {stdout2.decode().strip()}")
        print(f"stderr: {stderr2.decode().strip()}")
        db_size = "0"
    except (KeyError, IndexError) as e:
        print(f"Error accessing result data (db_size): {e}")
        print(f"Response: {stdout2.decode().strip()}")
        db_size = "0"
    # print(db_size) # Removed verbose printing
    # print(total_exp) # Removed verbose printing
    params2={
        "query": 'aws_rds_free_storage_space_average{job=~"cloudwatch-exporter.*",dbinstance_identifier=~"(kruize-prod|kruize-stage)"}'
    }
    aws_response = requests.get(prometheus_url_1, headers={'Authorization': f'Bearer {OC_AUTH_TOKEN}' }, params=params2, verify=ssl_verify)

    ### Open shift Auth Tokens needed
    params = {
    "query": 'max_over_time(sum(rate(container_cpu_usage_seconds_total{container!="POD",image!="",pod=~"kruize-recommendations-[^-]*-[^-]*$"}[1m]))[24h:])'
        }
    params_cpu_avg = {
        "query": 'avg_over_time(sum(rate(container_cpu_usage_seconds_total{container!="POD",image!="",pod=~"kruize-recommendations-[^-]*-[^-]*$"}[1m]))[24h:])'
        }
    params1={
        "query": 'max_over_time(sum(container_memory_working_set_bytes{container!="POD",image!="",pod=~"kruize-recommendations-[^-]*-[^-]*$"})[24h:])/1024/1024/1024'
        }

    cpu_response = requests.get(prometheus_url_1, headers=headers, params=params, verify=ssl_verify)
    cpu_avg_response = requests.get(prometheus_url_1, headers=headers, params=params_cpu_avg, verify=ssl_verify)
    mem_response = requests.get(prometheus_url_1, headers=headers, params=params1, verify=ssl_verify)
    cpu_avg_data = None

    if cpu_response.status_code == 200:
            cpu_data = cpu_response.json()["data"]["result"][0]["value"][1]
    else:
        print("Request failed with status code:", cpu_response.status_code)

    if cpu_avg_response.status_code == 200 and cpu_avg_response.json().get("data", {}).get("result"):
            cpu_avg_data = cpu_avg_response.json()["data"]["result"][0]["value"][1]
    else:
        print("Request failed for kruize cpu avg:", cpu_avg_response.status_code)
    
    if mem_response.status_code == 200:
            mmr_data = mem_response.json()["data"]["result"][0]["value"][1]
 
    else:
            print("Request failed with status code:", mem_response.status_code)
    if aws_response.status_code == 200:
            aws_data = aws_response.json()
    else:
        print("Request failed with status code:", aws_response.status_code)
    ###########
    # print("RUNNING THE QUERIES NOW") # Removed verbose printing
    results_map = {}
    results_data = {}
    results_map["kruize_cpu_max"] = cpu_data
    results_map["kruize_cpu_avg"] = cpu_avg_data
    results_map["kruize_mmr_max"] = mmr_data
    # AWS/RDS + Kafka via Thanos cookie (preferred over p1/p2 bearer token).
    thanos_metrics = fetch_thanos_metrics()
    results_map.update(thanos_metrics)

    queries_data = queries_map.items()
    try:
        # Prefer Thanos cookie-based FSS; fall back to p1 only if missing.
        if results_map.get("aws_fss") is None:
            results_map["aws_fss"] = None
        results_map['db_size'] = db_size
        results_map['total_exp'] = total_exp
        for key, query in queries_data:
            # These are populated above (Gabi / direct queries / Thanos) — avoid overwrite.
            if key in ["db_size", "total_experiments", "total_exp", "aws_fss", "kruize_cpu_max", "kruize_mmr_max", "kafka_lag"] or not query:
                continue
            response = requests.get(prometheus_url_1, headers=headers, params={'query': query}, verify=ssl_verify)

            if response.status_code == 200:
                results_data[key] = response.json()['data']
                if "result" in results_data[key] and isinstance(results_data[key]["result"], list) and len(results_data[key]["result"]) > 0:
                    if "value" in results_data[key]["result"][0]:
                        results_map[key] = results_data[key]["result"][0]["value"][1]
            else:
                print(f"Failed to run query '{query}' with status code {response.status_code}")
        if "updateResults_sum_success" in results_map and "updateResults_count_success" in results_map:
            if results_map["updateResults_count_success"] and results_map["updateResults_sum_success"]:
                try:
                    sum_success =float(results_map["updateResults_sum_success"])
                    count_success =float(results_map["updateResults_count_success"])
                    if count_success != 0:
                        results_map["updateResultsPerCall_success"] = sum_success / count_success
                except ValueError:
                    print("Error: Unable to convert values to floats.")
        if "updateRecommendations_sum_success" in results_map and "updateRecommendations_count_success" in results_map:
            if results_map["updateRecommendations_count_success"] and results_map["updateRecommendations_sum_success"]:
                try:

                    sum_success =float(results_map["updateRecommendations_sum_success"])
                    count_success =float(results_map["updateRecommendations_count_success"])
                    if count_success != 0:
                        results_map["updateRecommendationsPerCall_success"] = sum_success / count_success
                except ValueError:
                    print("Error: Unable to convert values to floats.")

    except Exception as e:
        print(f"AN ERROR OCCURED: {e}")
        sys.exit(1) 
    # print(results_map) # Removed complex dictionary print
    return results_map


def _fmt_num(value, decimals=2, commas=False):
    if value is None or value == '-' or value == '':
        return '-'
    try:
        num = float(value)
        if math.isnan(num) or math.isinf(num):
            return '-'
    except (TypeError, ValueError):
        return str(value)
    if decimals == 0 or (decimals is None and abs(num - round(num)) < 1e-6):
        rendered = f"{int(round(num)):,}" if commas or abs(num) >= 1000 else str(int(round(num)))
        return rendered
    rendered = f"{num:.{decimals}f}"
    if commas and abs(num) >= 1000:
        whole, frac = rendered.split('.')
        whole = f"{int(whole):,}"
        rendered = f"{whole}.{frac}"
    return rendered


def format_metrics_for_slack(data):
    # Senior Slack layout: Resources / Database / DB I/O / Latency / API calls / Kafka
    now_ist = datetime.now()
    header_date = now_ist.strftime('%Y-%m-%d 24hrs Data Update:')

    def get_max(key):
        return data.get(key, {}).get('max', '-')

    def get_avg(key):
        return data.get(key, {}).get('avg', '-')

    def get_success(key):
        count = data.get(key, {}).get('success_count')
        return int(count) if count is not None and not (isinstance(count, float) and math.isnan(count)) else None

    def get_failure(key):
        count = data.get(key, {}).get('failure_count')
        return int(count) if count is not None and not (isinstance(count, float) and math.isnan(count)) else None

    instances = data.get('instances', '-')
    kruize_cpu_max = _fmt_num(data.get('max_cpu'), 2)
    kruize_cpu_avg = _fmt_num(data.get('avg_cpu'), 2)
    db_cpu_max = _fmt_num(data.get('db_cpu_max'), 1)
    db_cpu_avg = _fmt_num(data.get('db_cpu_avg'), 1)
    kruize_mem = _fmt_num(data.get('max_mem'), 2)
    db_mem = _fmt_num(data.get('db_mem_true_max_gi'), 2)

    db_size = data.get('db_size', '-') or '-'
    aws_fss = _fmt_num(data.get('aws_fss'), 0) if data.get('aws_fss') is not None else '-'
    total_exp = data.get('total_experiments', '-')
    if total_exp not in (None, '-', ''):
        try:
            total_exp = f"{int(float(total_exp)):,}"
        except (TypeError, ValueError):
            pass
    active_mem = _fmt_num(data.get('db_mem_active_max_gi'), 2)
    page_cache = _fmt_num(data.get('db_page_cache_avg_gi'), 2)

    iops_r = _fmt_num(data.get('iops_r_max'), 0, commas=True)
    iops_w = _fmt_num(data.get('iops_w_max'), 0, commas=True)
    io_r = f"{_fmt_num(data.get('io_r_max_ms'), 1)} / {_fmt_num(data.get('io_r_avg_ms'), 1)}"
    io_w = f"{_fmt_num(data.get('io_w_max_ms'), 1)} / {_fmt_num(data.get('io_w_avg_ms'), 1)}"
    disk_q = f"{_fmt_num(data.get('disk_q_max'), 2)} / {_fmt_num(data.get('disk_q_avg'), 2)}"
    net_rx = f"{_fmt_num(data.get('net_rx_max'), 2)} / {_fmt_num(data.get('net_rx_avg'), 2)}"
    net_tx = f"{_fmt_num(data.get('net_tx_max'), 2)} / {_fmt_num(data.get('net_tx_avg'), 2)}"

    upd_rec_max = get_max('update_recommendations')
    upd_rec_avg = get_avg('update_recommendations')
    upd_res_max = get_max('update_results')
    upd_res_avg = get_avg('update_results')
    load_res_max = get_max('load_results_by_exp_name')
    load_res_avg = get_avg('load_results_by_exp_name')

    create_exp_suc = _fmt_num(get_success('create_experiment'), 0, commas=True)
    create_exp_fail = _fmt_num(get_failure('create_experiment'), 0, commas=True)
    upd_rec_suc = _fmt_num(get_success('update_recommendations'), 0, commas=True)
    upd_rec_fail = _fmt_num(get_failure('update_recommendations'), 0, commas=True)
    upd_res_suc = _fmt_num(get_success('update_results'), 0, commas=True)
    upd_res_fail = _fmt_num(get_failure('update_results'), 0, commas=True)

    kafka_events = _fmt_num(data.get('kafka_events'), 0, commas=True)
    kafka_reco = _fmt_num(data.get('kafka_reco'), 0, commas=True)

    max_cpu_pair = f"{kruize_cpu_max}c / {db_cpu_max}%" if db_cpu_max != '-' else f"{kruize_cpu_max}c / -%"
    avg_cpu_pair = f"{kruize_cpu_avg}c / {db_cpu_avg}%" if db_cpu_avg != '-' else f"{kruize_cpu_avg}c / -%"
    max_mem_pair = f"{kruize_mem} / {db_mem} Gi" if db_mem != '-' else f"{kruize_mem} / - Gi"

    output = f"""{header_date}
:gear: Resources (Kruize / DB):
- Instances: {instances} / 1
- Max CPU: {max_cpu_pair}
- Avg CPU: {avg_cpu_pair}
- Max Mem: {max_mem_pair}
:database: Database:
- DB Size: {db_size}
- Free Storage (Avg): {aws_fss} GB
- Total Experiments: {total_exp}
- Active Mem: {active_mem} Gi
- Page Cache: {page_cache} Gi
:floppy_disk: DB I/O & Network (Max / Avg):
- IOPS Max: R {iops_r}; W {iops_w}
- IO Read (ms): {io_r}
- IO Write (ms): {io_w}
- Disk Queue: {disk_q}
- Net Rx (MiB/s): {net_rx}
- Net Tx (MiB/s): {net_tx}
:stopwatch: API Latency (s, Max / Avg):
- UpdateRecommendations: {upd_rec_max} / {upd_rec_avg}
- UpdateResults: {upd_res_max} / {upd_res_avg}
- loadResultsbyExpName: {load_res_max} / {load_res_avg}
:bar_chart: 24h API Calls (Success / Failure):
- UpdateRecommendations: {upd_rec_suc} / {upd_rec_fail}
- UpdateResults: {upd_res_suc} / {upd_res_fail}
- CreateExperiment: {create_exp_suc} / {create_exp_fail}
:chart_with_upwards_trend: ROS Metrics (Kafka lag):
- ros-events: {kafka_events}
- recommendations: {kafka_reco}
"""
    return output.strip()


def job(server,prometheus_url_1=None,prometheus_url_2=None):
    now_utc = datetime.now(UTC)
    timestamp_utc = now_utc.isoformat()
    
    increase_metrics = run_queries(server,prometheus_url_1,prometheus_url_2)
    increase_metrics['timestamp'] = timestamp_utc

    loadResultsByExpNameSumSuccess = float (increase_metrics.get('loadResultsByExperimentName_sum_success', 0))
    loadResultsByExpNameCountSuccess = float (increase_metrics.get('loadResultsByExperimentName_count_success', 0))

    def safe_round(value, decimals=2):
        try:
            val = float(value)
            if math.isnan(val) or math.isinf(val):
                return None
            return round(val, decimals)
        except (TypeError, ValueError):
            return None  

    data = {
    'date': increase_metrics.get('timestamp', None),
    'instances': increase_metrics.get('instances', None),
    'max_cpu': safe_round(increase_metrics.get('kruize_cpu_max', None)),
    'avg_cpu': safe_round(increase_metrics.get('kruize_cpu_avg', None)),
    'max_mem': safe_round(increase_metrics.get('kruize_mmr_max', None)),
    'db_size': increase_metrics.get('db_size', None),
    'total_experiments': increase_metrics.get('total_exp', None),
    'aws_fss': safe_round(increase_metrics.get('aws_fss', None), 1),
    'db_cpu_max': safe_round(increase_metrics.get('db_cpu_max', None), 1),
    'db_cpu_avg': safe_round(increase_metrics.get('db_cpu_avg', None), 1),
    'db_mem_true_max_gi': safe_round(increase_metrics.get('db_mem_true_max_gi', None), 2),
    'db_mem_active_max_gi': safe_round(increase_metrics.get('db_mem_active_max_gi', None), 2),
    'db_page_cache_avg_gi': safe_round(increase_metrics.get('db_page_cache_avg_gi', None), 2),
    'iops_r_max': safe_round(increase_metrics.get('iops_r_max', None), 0),
    'iops_w_max': safe_round(increase_metrics.get('iops_w_max', None), 0),
    'io_r_max_ms': safe_round(increase_metrics.get('io_r_max_ms', None), 1),
    'io_r_avg_ms': safe_round(increase_metrics.get('io_r_avg_ms', None), 1),
    'io_w_max_ms': safe_round(increase_metrics.get('io_w_max_ms', None), 1),
    'io_w_avg_ms': safe_round(increase_metrics.get('io_w_avg_ms', None), 1),
    'disk_q_max': safe_round(increase_metrics.get('disk_q_max', None), 2),
    'disk_q_avg': safe_round(increase_metrics.get('disk_q_avg', None), 2),
    'net_rx_max': safe_round(increase_metrics.get('net_rx_max', None), 2),
    'net_tx_max': safe_round(increase_metrics.get('net_tx_max', None), 2),
    'net_rx_avg': safe_round(increase_metrics.get('net_rx_avg', None), 2),
    'net_tx_avg': safe_round(increase_metrics.get('net_tx_avg', None), 2),
    'kafka_events': safe_round(increase_metrics.get('kafka_events', None), 0),
    'kafka_reco': safe_round(increase_metrics.get('kafka_reco', None), 0),
    'kafka_lag': increase_metrics.get('kafka_lag', None),
    'create_experiment': {
        'success_count': safe_round(increase_metrics.get('createExperiment_count_success', None)),
        'failure_count': safe_round(increase_metrics.get('createExperiment_count_failure', None)),
    },
    'update_recommendations': {
        'max': safe_round(increase_metrics.get('updateRecommendations_max_success', None)),
        'avg': safe_round(increase_metrics.get('updateRecommendationsPerCall_success', None)),
        'success_count': safe_round(increase_metrics.get('updateRecommendations_count_success', None)),
        'failure_count': safe_round(increase_metrics.get('updateRecommendations_count_failure', None)),
    },
    'update_results': {
        'max': safe_round(increase_metrics.get('updateResults_max_success', None)),
        'avg': safe_round(increase_metrics.get('updateResultsPerCall_success', None)),
        'success_count': safe_round(increase_metrics.get('updateResults_count_success', None)),
        'failure_count': safe_round(increase_metrics.get('updateResults_count_failure', None)),
    },
    'load_results_by_exp_name': {
        'max': safe_round(increase_metrics.get('loadResultsByExperimentName_max_success', None)),
        'avg': safe_round(loadResultsByExpNameSumSuccess/loadResultsByExpNameCountSuccess if loadResultsByExpNameCountSuccess else None),
    }
    }

    formatted_output = format_metrics_for_slack(data)
    print(formatted_output)

    return formatted_output


def schedule_job(server,prometheus_url_1, prometheus_url_2):
    if getOneDataPoint == "true" and duration is None:
        data = job(server,prometheus_url_1,prometheus_url_2)
        # metrics_data_to_slack(data)


def main(argv):
    global duration
    global cluster_type
    global server
    global clusterResults
    global time_duration 
    global queries_map
    global getOneDataPoint
    global resultsfile
    global namespace
    global prometheus_url_1
    global prometheus_url_2
    global gabi_url
    global outputdir
    global token
    global gabi_token
    global thanos_cookie
    global thanos_url

    parser = argparse.ArgumentParser(description='kruize_metrics.py -c <cluster_type> -s <cluster_name> -p1 <prometheus_url_1> -p2 <prometheus_url_2> -t <time duration for a query in mins:Default:60m> -d <duration the script runs in hours> -q <query_type:increase/total.Default:increase> -o <single data point:Default:true> -e <results dir:Default:results')
    parser.add_argument('-c', '--cluster_type', help='Cluster type. Supported types:openshift/minikube')
    # MODIFICATION: Set default=None for -s (Cluster Name)
    parser.add_argument('-s', '--cluster_name', help='Name/IP to access the openshift/minikube cluster. Example:kruize-rm.p1.openshiftapps.com/localhost. Prometheus URL is generated using this name if prometheus_url is None', default=None)
    parser.add_argument('-p1', '--prometheus_url_1', help='Prometheus URL 1',default=None)
    parser.add_argument('-p2', '--prometheus_url_2', help='Prometheus URL 2',default=None)
    parser.add_argument('-g', '--gabi_url', help='Gabi URL',default=None)
    parser.add_argument('-t', '--time', help='Time duration for a query in mins', default='60m')
    parser.add_argument('-d', '--duration', help='Duration for the script to run:value in hours')
    parser.add_argument('-q', '--queries_type', help='Query type: increase/total', default='increase')
    parser.add_argument('-o', '--get_one_data_point', help='Single data point', default='true')
    parser.add_argument('-r', '--resultsfile', help='Results file',default='kruizemetrics.csv')
    parser.add_argument('-e', '--outputdir', help='directory to store the results', default='results')
    parser.add_argument('-tt', '--token', help='OC login Token', default=None)
    parser.add_argument('-gt', '--gabi_token', help='Gabi login Token', default=None)
    parser.add_argument('-tc', '--thanos_cookie', help='Browser _oauth_proxy cookie for Thanos (AWS/RDS/Kafka). Paste value or _oauth_proxy=...', default=None)
    parser.add_argument('-tu', '--thanos_url', help='Thanos query API URL', default=DEFAULT_THANOS_URL)

    #args = parser.parse_args()
    args, unknown = parser.parse_known_args()

    if not args.cluster_type:
        print("CLUSTER_TYPE is required.")
        parser.print_help()
        parser.exit()
    
    # Access the arguments using the dot operator
    cluster_type = args.cluster_type
    # MODIFICATION: Set server to args.cluster_name or None
    server = args.cluster_name or None
    duration = args.duration
    time_duration = args.time
    queries_type = args.queries_type
    getOneDataPoint = args.get_one_data_point
    resultsfile = args.resultsfile
    prometheus_url_1 = args.prometheus_url_1
    prometheus_url_2 = args.prometheus_url_2
    gabi_url = args.gabi_url
    outputdir = args.outputdir
    token = args.token
    gabi_token = args.gabi_token
    thanos_cookie = args.thanos_cookie or os.environ.get('THANOS_OAUTH_COOKIE')
    thanos_url = args.thanos_url or DEFAULT_THANOS_URL

    if cluster_type == "openshift":
        namespace = "openshift-tuning"
    else:
        namespace = "monitoring"

    queries_map = {
            "listRecommendations_count_success": f"sum(increase(kruizeAPI_count{{api=\"listRecommendations\",application=\"Kruize\",status=\"success\"}}[{time_duration}]))",
            "listExperiments_count_success": f"sum(increase(kruizeAPI_count{{api=\"listExperiments\",application=\"Kruize\",status=\"success\"}}[{time_duration}]))",
            "createExperiment_count_success": f"sum(increase(kruizeAPI_count{{api=\"createExperiment\",application=\"Kruize\",status=\"success\"}}[{time_duration}]))",
            "updateResults_count_success": f"sum(increase(kruizeAPI_count{{api=\"updateResults\",application=\"Kruize\",status=\"success\"}}[{time_duration}]))",
            "updateRecommendations_count_success": f"sum(increase(kruizeAPI_count{{api=\"updateRecommendations\",application=\"Kruize\",status=\"success\"}}[{time_duration}]))",
            "loadRecommendationsByExperimentName_count_success": f"sum(increase(kruizeDB_count{{method=\"loadRecommendationsByExperimentName\",application=\"Kruize\",status=\"success\"}}[{time_duration}]))",
            "loadRecommendationsByExperimentNameAndDate_count_success": f"sum(increase(kruizeDB_count{{method=\"loadRecommendationsByExperimentNameAndDate\",application=\"Kruize\",status=\"success\"}}[{time_duration}]))",
            "loadResultsByExperimentName_count_success": f"sum(increase(kruizeDB_count{{method=\"loadResultsByExperimentName\",application=\"Kruize\",status=\"success\"}}[{time_duration}]))",
            "loadExperimentByName_count_success": f"sum(increase(kruizeDB_count{{method=\"loadExperimentByName\",application=\"Kruize\",status=\"success\"}}[{time_duration}]))",
            "addRecommendationToDB_count_success": f"sum(increase(kruizeDB_count{{method=\"addRecommendationToDB\",application=\"Kruize\",status=\"success\"}}[{time_duration}]))",
            "addResultToDB_count_success": f"sum(increase(kruizeDB_count{{method=\"addResultToDB\",application=\"Kruize\",status=\"success\"}}[{time_duration}]))",
            "addBulkResultsToDBAndFetchFailedResults_count_success": f"sum(increase(kruizeDB_count{{method=\"addBulkResultsToDBAndFetchFailedResults\",application=\"Kruize\",status=\"success\"}}[{time_duration}]))",
            "addExperimentToDB_count_success": f"sum(increase(kruizeDB_count{{method=\"addExperimentToDB\",application=\"Kruize\",status=\"success\"}}[{time_duration}]))",
            "addPerformanceProfileToDB_count_success": f"sum(increase(kruizeDB_count{{method=\"addPerformanceProfileToDB\",application=\"Kruize\",status=\"success\"}}[{time_duration}]))",
            "loadPerformanceProfileByName_count_success": f"sum(increase(kruizeDB_count{{method=\"loadPerformanceProfileByName\",application=\"Kruize\",status=\"success\"}}[{time_duration}]))",
            "loadAllPerformanceProfiles_count_success": f"sum(increase(kruizeDB_count{{method=\"loadAllPerformanceProfiles\",application=\"Kruize\",status=\"success\"}}[{time_duration}]))",
            "listRecommendations_count_failure": f"sum(increase(kruizeAPI_count{{api=\"listRecommendations\",application=\"Kruize\",status=\"failure\"}}[{time_duration}]))",
            "listExperiments_count_failure": f"sum(increase(kruizeAPI_count{{api=\"listExperiments\",application=\"Kruize\",status=\"failure\"}}[{time_duration}]))",
            "createExperiment_count_failure": f"sum(increase(kruizeAPI_count{{api=\"createExperiment\",application=\"Kruize\",status=\"failure\"}}[{time_duration}]))",
            "updateResults_count_failure": f"sum(increase(kruizeAPI_count{{api=\"updateResults\",application=\"Kruize\",status=\"failure\"}}[{time_duration}]))",
            "updateRecommendations_count_failure": f"sum(increase(kruizeAPI_count{{api=\"updateRecommendations\",application=\"Kruize\",status=\"failure\"}}[{time_duration}]))",
            "loadRecommendationsByExperimentName_count_failure": f"sum(increase(kruizeDB_count{{method=\"loadRecommendationsByExperimentName\",application=\"Kruize\",status=\"failure\"}}[{time_duration}]))",
            "loadRecommendationsByExperimentNameAndDate_count_failure": f"sum(increase(kruizeDB_count{{method=\"loadRecommendationsByExperimentNameAndDate\",application=\"Kruize\",status=\"failure\"}}[{time_duration}]))",
            "loadResultsByExperimentName_count_failure": f"sum(increase(kruizeDB_count{{method=\"loadResultsByExperimentName\",application=\"Kruize\",status=\"failure\"}}[{time_duration}]))",
            "loadExperimentByName_count_failure": f"sum(increase(kruizeDB_count{{method=\"loadExperimentByName\",application=\"Kruize\",status=\"failure\"}}[{time_duration}]))",
            "addRecommendationToDB_count_failure": f"sum(increase(kruizeDB_count{{method=\"addRecommendationToDB\",application=\"Kruize\",status=\"failure\"}}[{time_duration}]))",
            "addResultToDB_count_failure": f"sum(increase(kruizeDB_count{{method=\"addResultToDB\",application=\"Kruize\",status=\"failure\"}}[{time_duration}]))",
            "addBulkResultsToDBAndFetchFailedResults_count_failure": f"sum(increase(kruizeDB_count{{method=\"addBulkResultsToDBAndFetchFailedResults\",application=\"Kruize\",status=\"failure\"}}[{time_duration}]))",
            "addExperimentToDB_count_failure": f"sum(increase(kruizeDB_count{{method=\"addExperimentToDB\",application=\"Kruize\",status=\"failure\"}}[{time_duration}]))",
            "addPerformanceProfileToDB_count_failure": f"sum(increase(kruizeDB_count{{method=\"addPerformanceProfileToDB\",application=\"Kruize\",status=\"failure\"}}[{time_duration}]))",
            "loadPerformanceProfileByName_count_failure": f"sum(increase(kruizeDB_count{{method=\"loadPerformanceProfileByName\",application=\"Kruize\",status=\"failure\"}}[{time_duration}]))",
            "loadAllPerformanceProfiles_count_failure": f"sum(increase(kruizeDB_count{{method=\"loadAllPerformanceProfiles\",application=\"Kruize\",status=\"failure\"}}[{time_duration}]))",
            "listRecommendations_sum_success": f"sum(increase(kruizeAPI_sum{{api=\"listRecommendations\",application=\"Kruize\",status=\"success\"}}[{time_duration}]))",
            "listExperiments_sum_success": f"sum(increase(kruizeAPI_sum{{api=\"listExperiments\",application=\"Kruize\",status=\"success\"}}[{time_duration}]))",
            "createExperiment_sum_success": f"sum(increase(kruizeAPI_sum{{api=\"createExperiment\",application=\"Kruize\",status=\"success\"}}[{time_duration}]))",
            "updateResults_sum_success": f"sum(increase(kruizeAPI_sum{{api=\"updateResults\",application=\"Kruize\",status=\"success\"}}[{time_duration}]))",
            "updateRecommendations_sum_success": f"sum(increase(kruizeAPI_sum{{api=\"updateRecommendations\",application=\"Kruize\",status=\"success\"}}[{time_duration}]))",
            "loadRecommendationsByExperimentName_sum_success": f"sum(increase(kruizeDB_sum{{method=\"loadRecommendationsByExperimentName\",application=\"Kruize\",status=\"success\"}}[{time_duration}]))",
            "loadRecommendationsByExperimentNameAndDate_sum_success": f"sum(increase(kruizeDB_sum{{method=\"loadRecommendationsByExperimentNameAndDate\",application=\"Kruize\",status=\"success\"}}[{time_duration}]))",
            "loadResultsByExperimentName_sum_success": f"sum(increase(kruizeDB_sum{{method=\"loadResultsByExperimentName\",application=\"Kruize\",status=\"success\"}}[{time_duration}]))",
            "loadExperimentByName_sum_success": f"sum(increase(kruizeDB_sum{{method=\"loadExperimentByName\",application=\"Kruize\",status=\"success\"}}[{time_duration}]))",
            "addRecommendationToDB_sum_success": f"sum(increase(kruizeDB_sum{{method=\"addRecommendationToDB\",application=\"Kruize\",status=\"success\"}}[{time_duration}]))",
            "addResultToDB_sum_success": f"sum(increase(kruizeDB_sum{{method=\"addResultToDB\",application=\"Kruize\",status=\"success\"}}[{time_duration}]))",
            "addBulkResultsToDBAndFetchFailedResults_sum_success": f"sum(increase(kruizeDB_sum{{method=\"addBulkResultsToDBAndFetchFailedResults\",application=\"Kruize\",status=\"success\"}}[{time_duration}]))",
            "addExperimentToDB_sum_success": f"sum(increase(kruizeDB_sum{{method=\"addExperimentToDB\",application=\"Kruize\",status=\"success\"}}[{time_duration}]))",
            "addPerformanceProfileToDB_sum_success": f"sum(increase(kruizeDB_sum{{method=\"addPerformanceProfileToDB\",application=\"Kruize\",status=\"success\"}}[{time_duration}]))",
            "loadPerformanceProfileByName_sum_success": f"sum(increase(kruizeDB_sum{{method=\"loadPerformanceProfileByName\",application=\"Kruize\",status=\"success\"}}[{time_duration}]))",
            "loadAllPerformanceProfiles_sum_success": f"sum(increase(kruizeDB_sum{{method=\"loadAllPerformanceProfiles\",application=\"Kruize\",status=\"success\"}}[{time_duration}]))",
            "listRecommendations_max_success": f"max(max_over_time(kruizeAPI_max{{api=\"listRecommendations\",application=\"Kruize\",status=\"success\"}}[{time_duration}]))",
            "listExperiments_max_success": f"max(max_over_time(kruizeAPI_max{{api=\"listExperiments\",application=\"Kruize\",status=\"success\"}}[{time_duration}]))",
            "createExperiment_max_success": f"max(max_over_time(kruizeAPI_max{{api=\"createExperiment\",application=\"Kruize\",status=\"success\"}}[{time_duration}]))",
            "updateResults_max_success": f"max(max_over_time(kruizeAPI_max{{api=\"updateResults\",application=\"Kruize\",status=\"success\"}}[{time_duration}]))",
            "updateRecommendations_max_success": f"max(max_over_time(kruizeAPI_max{{api=\"updateRecommendations\",application=\"Kruize\",status=\"success\"}}[{time_duration}]))",
            "loadRecommendationsByExperimentName_max_success": f"max(max_over_time(kruizeDB_max{{method=\"loadRecommendationsByExperimentName\",application=\"Kruize\",status=\"success\"}}[{time_duration}]))",
            "loadRecommendationsByExperimentNameAndDate_max_success": f"max(max_over_time(kruizeDB_max{{method=\"loadRecommendationsByExperimentNameAndDate\",application=\"Kruize\",status=\"success\"}}[{time_duration}]))",
            "loadResultsByExperimentName_max_success": f"max(max_over_time(kruizeDB_max{{method=\"loadResultsByExperimentName\",application=\"Kruize\",status=\"success\"}}[{time_duration}]))",
            "loadExperimentByName_max_success": f"max(max_over_time(kruizeDB_max{{method=\"loadExperimentByName\",application=\"Kruize\",status=\"success\"}}[{time_duration}]))",
            "addRecommendationToDB_max_success": f"max(max_over_time(kruizeDB_max{{method=\"addRecommendationToDB\",application=\"Kruize\",status=\"success\"}}[{time_duration}]))",
            "addResultToDB_max_success": f"max(max_over_time(kruizeDB_max{{method=\"addResultToDB\",application=\"Kruize\",status=\"success\"}}[{time_duration}]))",
            "addBulkResultsToDBAndFetchFailedResults_max_success": f"max(max_over_time(kruizeDB_max{{method=\"addBulkResultsToDBAndFetchFailedResults\",application=\"Kruize\",status=\"success\"}}[{time_duration}]))",
            "addExperimentToDB_max_success": f"max(max_over_time(kruizeDB_max{{method=\"addExperimentToDB\",application=\"Kruize\",status=\"success\"}}[{time_duration}]))",
            "addPerformanceProfileToDB_max_success": f"max(max_over_time(kruizeDB_max{{method=\"addPerformanceProfileToDB\",application=\"Kruize\",status=\"success\"}}[{time_duration}]))",
            "loadPerformanceProfileByName_max_success": f"max(max_over_time(kruizeDB_max{{method=\"loadPerformanceProfileByName\",application=\"Kruize\",status=\"success\"}}[{time_duration}]))",
            "loadAllPerformanceProfiles_max_success": f"max(max_over_time(kruizeDB_max{{method=\"loadAllPerformanceProfiles\",application=\"Kruize\",status=\"success\"}}[{time_duration}]))",
            "kruizedb_memory": "(sum(container_memory_working_set_bytes{pod=~"'"postgres-deployment-[^-]*-[^-]*$"'",container=\"postgres\"}))",
            "kruizedb_cpu_max": "max(sum(rate(container_cpu_usage_seconds_total{pod=~"'"postgres-deployment-[^-]*-[^-]*$"'",container=\"postgres\"}"f"[{time_duration}])))",
            "kruize_memory": "(sum(container_memory_working_set_bytes{pod=~"'"kruize-[^-]*-[^-]*$"'",container=\"kruize\"}))",
            "kruize_cpu_max": "max_over_time(sum(rate(container_cpu_usage_seconds_total{container!=\"POD\",image!=\"\",pod=~\"kruize-recommendations-[^-]*-[^-]*$\"}[1m]))[24h:])",
            "kafka_lag": f"sum(kafka_consumergroup_group_lag{{group=\"ros-ocp\", topic=\"hccm.ros.events\"}} > 0)",
            "instances": "count(kube_pod_info{pod=~\"kruize-recommendations-[^-]*-[^-]*$\"})",
            "kruize_mmr_max":  f"max_over_time(sum(container_memory_working_set_bytes{{container!=\"POD\",image!=\"\",pod=~\"kruize-recommendations-[^-]*-[^-]*$\"}})/1024/1024[{time_duration}])",
            "aws_fss": f"aws_rds_free_storage_space_average{{job=~\"cloudwatch-exporter.*\",dbinstance_identifier=~\"(kruize-prod|kruize-stage)\"}}/1000/1000/1000",
            "db_size": "",
            "total_exp": ""
        }
    
    job_thread = threading.Thread(target=schedule_job(server,prometheus_url_1, prometheus_url_2))
    job_thread.start()
    job_thread.join()

if __name__ == '__main__':
    main(sys.argv[1:])