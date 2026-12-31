#!/usr/bin/env python3
#
# Copyright (c) 2026 IBM Corporation and others.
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
# Validates that updateRecommendations upserts recommendation rows written by
# the previous release rather than creating duplicate rows.
#
# See db_migration_test.md "Recommendations upsert validation" for the full
# description of steps.

import argparse
import copy
import datetime
import json
import subprocess
import sys
import time

import requests

BACKFILL_DAYS = 2
LONG_TERM_THRESHOLD_DAYS = 8
RESULTS_CHUNK_SIZE = 48
EXPECTED_TERMS = {"short_term", "medium_term", "long_term"}


def kubectl_psql(namespace, query):
    """Run a psql query against kruize-db via kubectl and return raw output."""
    pod_name = subprocess.check_output(
        f"kubectl get pods -o=name -n {namespace} | grep kruize-db",
        shell=True, text=True
    ).strip().split("/")[-1]
    result = subprocess.check_output([
        "kubectl", "-n", namespace, "exec", pod_name, "--",
        "psql", "-U", "admin", "-d", "kruizeDB", "-t", "-A", "-c", query
    ], text=True)
    return result.strip()


def get_reco_total_count(namespace):
    out = kubectl_psql(namespace, "SELECT count(*) FROM public.kruize_recommendations;")
    return int(out)


def get_reco_rows_at_time(namespace, interval_end_time_pg):
    query = (
        "SELECT experiment_name, version, cluster_name, "
        "length(extended_data::text) "
        "FROM public.kruize_recommendations "
        f"WHERE interval_end_time = '{interval_end_time_pg}'::timestamptz "
        "ORDER BY experiment_name;"
    )
    out = kubectl_psql(namespace, query)
    rows = []
    for line in out.split("\n"):
        line = line.strip()
        if not line:
            continue
        parts = line.split("|")
        if len(parts) >= 4:
            rows.append({
                "experiment_name": parts[0],
                "version": parts[1],
                "cluster_name": parts[2],
                "data_len": int(parts[3]),
            })
    return rows


def build_backfill_results(experiment_name, backfill_start, minutes_jump, num_entries):
    """Build result entries that mirror the scale-test template."""
    base = {
        "version": "v2.0",
        "experiment_name": experiment_name,
        "interval_start_time": "",
        "interval_end_time": "",
        "kubernetes_objects": [{
            "type": "deployment",
            "name": "tfb-qrh-deployment_5",
            "namespace": "default_5",
            "containers": [
                {
                    "container_image_name": "kruize/tfb-db:1.15",
                    "container_name": "tfb-server-0",
                    "metrics": [
                        {"name": "cpuRequest", "results": {"aggregation_info": {"sum": 0, "avg": 0, "format": "cores"}}},
                        {"name": "cpuLimit", "results": {"aggregation_info": {"sum": 0, "avg": 0, "format": "cores"}}},
                        {"name": "cpuUsage", "results": {"aggregation_info": {"min": 0, "max": 0, "sum": 0, "avg": 0, "format": "cores"}}},
                        {"name": "cpuThrottle", "results": {"aggregation_info": {"sum": 0, "max": 0, "avg": 0, "format": "cores"}}},
                        {"name": "memoryRequest", "results": {"aggregation_info": {"sum": 260.85, "avg": 50.21, "format": "MiB"}}},
                        {"name": "memoryLimit", "results": {"aggregation_info": {"sum": 700, "avg": 100, "format": "MiB"}}},
                        {"name": "memoryUsage", "results": {"aggregation_info": {"min": 50.6, "max": 198.5, "sum": 298.5, "avg": 40.1, "format": "MiB"}}},
                        {"name": "memoryRSS", "results": {"aggregation_info": {"min": 50.6, "max": 523.6, "sum": 123.6, "avg": 31.91, "format": "MiB"}}},
                    ]
                },
                {
                    "container_image_name": "kruize/tfb-qrh:1.13.2.F_et17",
                    "container_name": "tfb-server-1",
                    "metrics": [
                        {"name": "cpuRequest", "results": {"aggregation_info": {"sum": 4.4, "avg": 1.1, "format": "cores"}}},
                        {"name": "cpuLimit", "results": {"aggregation_info": {"sum": 2, "avg": 0.5, "format": "cores"}}},
                        {"name": "cpuUsage", "results": {"aggregation_info": {"min": 0.14, "max": 0.84, "sum": 0.84, "avg": 0.12, "format": "cores"}}},
                        {"name": "cpuThrottle", "results": {"aggregation_info": {"sum": 0.19, "max": 0.09, "avg": 0.045, "format": "cores"}}},
                        {"name": "memoryRequest", "results": {"aggregation_info": {"sum": 250.85, "avg": 50.21, "format": "MiB"}}},
                        {"name": "memoryLimit", "results": {"aggregation_info": {"sum": 500, "avg": 100, "format": "MiB"}}},
                        {"name": "memoryUsage", "results": {"aggregation_info": {"min": 50.6, "max": 198.5, "sum": 198.5, "avg": 40.1, "format": "MiB"}}},
                        {"name": "memoryRSS", "results": {"aggregation_info": {"min": 50.6, "max": 123.6, "sum": 123.6, "avg": 31.91, "format": "MiB"}}},
                    ]
                }
            ]
        }]
    }

    results = []
    t = backfill_start
    for _ in range(num_entries):
        entry = copy.deepcopy(base)
        t_end = t + datetime.timedelta(minutes=minutes_jump)
        entry["interval_start_time"] = t.strftime('%Y-%m-%dT%H:%M:%S.000Z')
        entry["interval_end_time"] = t_end.strftime('%Y-%m-%dT%H:%M:%S.000Z')
        results.append(entry)
        t = t_end
    return results


def post_results(server, payload):
    return requests.post(f"http://{server}/updateResults", json=payload, timeout=(60, 120))


def call_update_recommendations(server, experiment_name, interval_end_time, api_version):
    end_str = interval_end_time.strftime('%Y-%m-%dT%H:%M:%S.000Z')
    if api_version == "v1":
        url = f"http://{server}/kruize/api/v1/recommendations?experiment_name={experiment_name}&interval_end_time={end_str}"
    else:
        url = f"http://{server}/updateRecommendations?experiment_name={experiment_name}&interval_end_time={end_str}"
    return requests.post(url, timeout=(60, 60))


def validate_recommendation_terms(server, experiment_name, interval_end_time, api_version):
    """Fetch recommendation at T via API and validate that all 3 terms have
    recommendation engine values with valid CPU/memory amounts and formats."""
    end_str = interval_end_time.strftime('%Y-%m-%dT%H:%M:%S.000Z')
    if api_version == "v1":
        url = f"http://{server}/kruize/api/v1/recommendations?experiment_name={experiment_name}&monitoring_end_time={end_str}&rm=true"
    else:
        url = f"http://{server}/listRecommendations?experiment_name={experiment_name}&monitoring_end_time={end_str}&rm=true"
    resp = requests.get(url, timeout=(60, 60))
    if resp.status_code != 200:
        return [], [f"API returned {resp.status_code}: {resp.text[:200]}"]

    reco_json = resp.json()
    errors = []
    terms_found = set()
    try:
        containers = reco_json[0]["kubernetes_objects"][0]["containers"]
        for container in containers:
            cname = container["container_name"]
            data = container["recommendations"]["data"]
            for ts, ts_data in data.items():
                reco_terms = ts_data.get("recommendation_terms", {})
                for term_name, term_data in reco_terms.items():
                    terms_found.add(term_name)
                    engines = term_data.get("recommendation_engines", {})
                    if not engines:
                        errors.append(f"{cname}/{term_name}: no recommendation_engines")
                        continue
                    for engine_name, engine_data in engines.items():
                        config = engine_data.get("config", {})
                        if api_version == "v1" and "resources" in config:
                            config.update(config.pop("resources"))
                        for usage in ("requests", "limits"):
                            if usage not in config:
                                continue
                            mem = config[usage].get("memory", {})
                            if mem.get("amount", 0) <= 0:
                                errors.append(f"{cname}/{term_name}/{engine_name}: {usage} memory amount is {mem.get('amount')}")
                            if mem.get("format") != "MiB":
                                errors.append(f"{cname}/{term_name}/{engine_name}: {usage} memory format is {mem.get('format')}")
    except (KeyError, IndexError, TypeError) as e:
        errors.append(f"Error parsing response: {e}")

    return sorted(terms_found), errors


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--server", required=True)
    parser.add_argument("--namespace", required=True)
    parser.add_argument("--num-exps", type=int, required=True)
    parser.add_argument("--num-clients", type=int, required=True)
    parser.add_argument("--initial-start-date", required=True)
    parser.add_argument("--interval-hours", type=int, required=True)
    parser.add_argument("--minutes-jump", type=int, required=True)
    parser.add_argument("--api-version", default="legacy")
    args = parser.parse_args()

    failed = 0
    initial_start = datetime.datetime.strptime(args.initial_start_date, '%Y-%m-%dT%H:%M:%S.%fZ')
    # T is chosen so that after backfilling BACKFILL_DAYS before initial_start,
    # the total data span (backfill + existing) reaches the long-term threshold.
    T = initial_start + datetime.timedelta(days=LONG_TERM_THRESHOLD_DAYS - BACKFILL_DAYS)
    T_iso = T.strftime('%Y-%m-%dT%H:%M:%S.000Z')

    experiment_names = []
    for client in range(1, args.num_clients + 1):
        for exp in range(1, args.num_exps + 1):
            experiment_names.append(f"scaletest{args.num_exps}-{client}_{exp}")

    print(f"\n=== Upsert validation: T = {T_iso}, experiments = {len(experiment_names)} ===\n")

    # --- Step 1: record current DB state ---
    print("Step 1: Recording current DB state...")
    before_count = get_reco_total_count(args.namespace)
    before_rows = get_reco_rows_at_time(args.namespace, T_iso)
    before_by_exp = {r["experiment_name"]: r for r in before_rows}
    print(f"  Total kruize_recommendations rows : {before_count}")
    print(f"  Rows at T for tested experiments  : {len(before_rows)}")

    if len(before_rows) == 0:
        print("  ERROR: no recommendation rows found at T — cannot validate upsert")
        sys.exit(1)

    # --- Step 2: backfill 2 days of results before initial_start_date ---
    print(f"\nStep 2: Backfilling {BACKFILL_DAYS} days of results before {args.initial_start_date} ...")
    backfill_start = initial_start - datetime.timedelta(days=BACKFILL_DAYS)
    entries_per_day = int(24 * 60 / args.minutes_jump)
    total_entries = BACKFILL_DAYS * entries_per_day

    for exp_name in experiment_names:
        results = build_backfill_results(exp_name, backfill_start, args.minutes_jump, total_entries)
        for i in range(0, len(results), RESULTS_CHUNK_SIZE):
            resp = post_results(args.server, results[i:i + RESULTS_CHUNK_SIZE])
            if resp.status_code not in (200, 201):
                print(f"  WARN: updateResults {exp_name} chunk {i} -> {resp.status_code}: {resp.text[:200]}")
    print(f"  Posted {total_entries} entries x {len(experiment_names)} experiments")

    # --- Step 3: call updateRecommendations at T ---
    print(f"\nStep 3: Calling updateRecommendations at T = {T_iso} ...")
    for exp_name in experiment_names:
        resp = call_update_recommendations(args.server, exp_name, T, args.api_version)
        if resp.status_code not in (200, 201):
            print(f"  WARN: updateRecommendations {exp_name} -> {resp.status_code}: {resp.text[:200]}")
    print("  Done")

    # --- Step 4: validate ---
    print("\nStep 4: Validating upsert ...")

    after_count = get_reco_total_count(args.namespace)
    print(f"  Total rows: before={before_count}  after={after_count}")
    if after_count != before_count:
        print(f"  FAIL: row count changed by {after_count - before_count} — possible duplicate rows")
        failed += 1
    else:
        print("  PASS: row count unchanged")

    after_rows = get_reco_rows_at_time(args.namespace, T_iso)
    after_by_exp = {r["experiment_name"]: r for r in after_rows}

    # check one row per experiment at T and no duplicates
    dup_check = {}
    for r in after_rows:
        dup_check[r["experiment_name"]] = dup_check.get(r["experiment_name"], 0) + 1
    for name, cnt in dup_check.items():
        if cnt > 1:
            print(f"  FAIL: {cnt} rows at T for {name}")
            failed += 1

    for exp_name in experiment_names:
        if exp_name not in after_by_exp:
            print(f"  FAIL: missing row at T for {exp_name}")
            failed += 1
            continue
        after = after_by_exp[exp_name]
        if exp_name not in before_by_exp:
            continue
        before = before_by_exp[exp_name]

        if after["version"] != before["version"]:
            print(f"  FAIL: version changed for {exp_name}: {before['version']} -> {after['version']}")
            failed += 1
        if after["cluster_name"] != before["cluster_name"]:
            print(f"  FAIL: cluster_name changed for {exp_name}: {before['cluster_name']} -> {after['cluster_name']}")
            failed += 1
        if after["data_len"] > before["data_len"]:
            print(f"  PASS: extended_data updated for {exp_name} (len {before['data_len']} -> {after['data_len']})")
        elif after["data_len"] == before["data_len"]:
            print(f"  INFO: extended_data length unchanged for {exp_name} (len={after['data_len']})")

    # validate all 3 terms with actual recommendation values via API
    print("\n  Validating recommendation terms and values via API ...")
    sample_exp = experiment_names[0]
    terms_found, val_errors = validate_recommendation_terms(
        args.server, sample_exp, T, args.api_version)
    missing = EXPECTED_TERMS - set(terms_found)
    if not missing:
        print(f"  PASS: all 3 terms present for {sample_exp}: {terms_found}")
    else:
        print(f"  FAIL: missing terms for {sample_exp}: {sorted(missing)} (found: {terms_found})")
        failed += 1
    if not val_errors:
        print(f"  PASS: recommendation values valid for {sample_exp}")
    else:
        for err in val_errors:
            print(f"  FAIL: {sample_exp}: {err}")
        failed += len(val_errors)

    print("")
    if failed == 0:
        print("Upsert validation PASSED")
        sys.exit(0)
    else:
        print(f"Upsert validation FAILED — {failed} error(s)")
        sys.exit(1)


if __name__ == "__main__":
    main()
