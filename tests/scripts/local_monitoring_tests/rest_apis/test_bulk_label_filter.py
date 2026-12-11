"""
Copyright (c) 2026 Red Hat, IBM Corporation and others.

Licensed under the Apache License, Version 2.0 (the "License");
you may not use this file except in compliance with the License.
You may obtain a copy of the License at

http://www.apache.org/licenses/LICENSE-2.0

Unless required by applicable law or agreed to in writing, software
distributed under the License is distributed on an "AS IS" BASIS,
WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
See the License for the specific language governing permissions and
limitations under the License.

Integration tests for Bulk API label / namespace / workload / container filtering.

These encode the semantics of the canonical 30-case filter matrix (T1..T30). The tests
assert cluster-agnostic relationships and invariants, discovering real namespaces/workloads
from the datasource at runtime.
"""

import logging
import pytest

from helpers.fixtures import *
from helpers.kruize import *
from helpers.utils import *

logging.basicConfig(level=logging.INFO, format='%(asctime)s - %(levelname)s - %(message)s')
logger = logging.getLogger(__name__)

METADATA_PROFILE_NAME = "cluster-metadata-local-monitoring"
METADATA_PROFILE_CREATED = False


@pytest.fixture
def bulk_label_filter_setup(cluster_type):
    """Resolve the Kruize URL for the cluster and ensure the bulk metadata profile exists."""
    global METADATA_PROFILE_CREATED
    form_kruize_url(cluster_type)
    if not METADATA_PROFILE_CREATED:
        try:
            response = list_metadata_profiles(logging=False)
            if response.status_code == 200:
                profiles = [p.get("metadata", {}).get("name") for p in response.json()]
                if METADATA_PROFILE_NAME in profiles:
                    logger.info(f"Metadata profile {METADATA_PROFILE_NAME} already exists, skipping recreate")
                    METADATA_PROFILE_CREATED = True
                    return
        except Exception as e:
            logger.warning(f"Could not list metadata profiles: {e}")
        try:
            delete_and_create_metadata_profile()
        except Exception as e:
            logger.warning(f"Metadata profile recreation triggered an exception: {e}. Checking if profile is active anyway.")
            try:
                response = list_metadata_profiles(logging=False)
                profiles = [p.get("metadata", {}).get("name") for p in response.json()]
                if METADATA_PROFILE_NAME in profiles:
                    logger.info(f"Metadata profile {METADATA_PROFILE_NAME} is active, proceeding.")
                    METADATA_PROFILE_CREATED = True
                    return
            except Exception:
                pass
            raise e
        METADATA_PROFILE_CREATED = True


# =================================================================================================
# Grammar smoke tests — every filter shape is accepted and the job completes
# =================================================================================================
@pytest.mark.test_bulk_api_ros
@pytest.mark.sanity
@pytest.mark.parametrize(
    "include, exclude",
    [
        pytest.param({"namespace": ["default"]}, None, id="T1_include_namespace"),
        pytest.param({"namespace": ["default", "monitoring"]}, None, id="T2_include_two_namespaces"),
        pytest.param(None, {"namespace": ["default"]}, id="T3_exclude_namespace"),
        pytest.param({"labels": {"app": "kruize"}}, None, id="T4_include_single_label"),
        pytest.param(None, {"labels": {"app": "kruize"}}, id="T5_exclude_single_label"),
        pytest.param({"labels": {"app": ["kruize", "kruize-db"]}}, None, id="T6_multivalue_label_OR"),
        pytest.param({"labels": {"app": "kruize", "version": "v1"}}, None, id="T7_multikey_label_AND"),
        pytest.param(None, {"labels": {"app": "kruize", "version": "v1"}}, id="T10_exclude_multikey_label"),
        pytest.param(None, {"labels": {"app": ["kruize", "kruize-db"]}}, id="T11_exclude_multivalue_label"),
        pytest.param({"labels": {"app": "sysbench"}}, None, id="T12_label_only"),
        pytest.param({"namespace": ["default"], "labels": {"app": "sysbench"}}, None, id="T13_namespace_and_label"),
        pytest.param({"namespace": ["default"], "labels": {"app": "sysbench", "version": "v1"}}, None, id="T14_namespace_and_multikey_label"),
        pytest.param({"labels": {"app": "kruize"}}, {"namespace": ["default"]}, id="T16_include_label_exclude_ns"),
        pytest.param({"workload": ["kruize"]}, {"labels": {"app": "kruize"}}, id="T17_include_workload_exclude_label"),
        pytest.param({"workload": ["kruize"], "labels": {"app": "kruize"}}, None, id="T18_workload_and_label"),
        pytest.param({"namespace": ["default"]}, {"labels": {"app": "kruize"}}, id="T19_include_ns_exclude_label"),
        pytest.param({"namespace": ["default"]}, {"labels": {"app": ["kruize", "kruize-db"]}}, id="T20_exclude_multivalue_label"),
        pytest.param({"workload": ["kruize"]}, None, id="T21_include_workload"),
        pytest.param({"workload": ["kruize", "kruize-db"]}, None, id="T22_include_two_workloads"),
        pytest.param({"namespace": ["default"]}, {"workload": ["kruize"]}, id="T23_include_ns_exclude_workload"),
        pytest.param({"namespace": ["default"], "workload": ["sysbench"], "labels": {"app": "sysbench"}}, None, id="T24_ns_workload_label"),
        pytest.param(None, {"labels": {"app": "kruize", "version": "no-such-version-xyz"}}, id="T25_exclude_unmatched_label_key"),
        pytest.param({"containers": ["kruize"]}, None, id="T26_include_container"),
        pytest.param({"namespace": ["default"]}, {"containers": ["kruize"]}, id="T27_include_ns_exclude_container"),
        pytest.param({}, None, id="T28_no_filter"),
        pytest.param({"labels": {"app": ["kruize", "kruize-db"], "version": "v1"}}, None, id="T29_multivalue_and_multikey"),
    ],
)
def test_label_filter_shapes_complete(bulk_label_filter_setup, include, exclude, caplog):
    """Smoke test: every filter shape is accepted and the job completes."""
    with caplog.at_level(logging.INFO):
        count = experiment_count(label_filter_payload(include=include, exclude=exclude))
    assert isinstance(count, int), f"Expected int count, got {type(count)}"


# =================================================================================================
# Deterministic outcomes — hold regardless of which workloads are deployed
# =================================================================================================
@pytest.mark.test_bulk_api_ros
def test_nonexistent_label_yields_no_experiments(bulk_label_filter_setup, caplog):
    """T9 — a label value matching nothing produces zero experiments."""
    with caplog.at_level(logging.INFO):
        count = experiment_count(label_filter_payload(include={"labels": {"app": "no-such-workload-xyz"}}))
    assert count == 0, f"Expected 0 experiments for a non-existent label, got {count}"


@pytest.mark.test_bulk_api_ros
def test_multikey_label_with_missing_key_yields_no_experiments(bulk_label_filter_setup, caplog):
    """T8 / T25 — labels are ANDed across keys; requiring a key no workload has yields zero."""
    with caplog.at_level(logging.INFO):
        count = experiment_count(
            label_filter_payload(include={"labels": {"app": "kruize", "version": "no-such-version-xyz"}})
        )
    assert count == 0, f"Expected 0 experiments when a required label key is unmatched, got {count}"


# =================================================================================================
# Namespace invariants
# =================================================================================================
@pytest.mark.test_bulk_api_ros
def test_namespace_union_equals_sum_of_singles(bulk_label_filter_setup, caplog):
    """T2 — namespaces are disjoint, so include[ns1,ns2] == include[ns1] + include[ns2]."""
    workloads = discover_workloads()
    namespaces = sorted(list({wl[0] for wl in workloads}))
    if len(namespaces) < 2:
        pytest.skip("Need at least two active namespaces")
    active = []
    for ns in namespaces:
        count = experiment_count(label_filter_payload(include={"namespace": [ns]}))
        if count > 0:
            active.append((ns, count))
        if len(active) == 2:
            break
    if len(active) < 2:
        pytest.skip("Need at least two namespaces with active experiments")
    ns1, ns2 = active[0][0], active[1][0]
    with caplog.at_level(logging.INFO):
        both = experiment_count(label_filter_payload(include={"namespace": [ns1, ns2]}))
        only1 = active[0][1]
        only2 = active[1][1]
    assert both == only1 + only2, \
        f"include[{ns1},{ns2}]={both} != include[{ns1}]={only1} + include[{ns2}]={only2}"


@pytest.mark.test_bulk_api_ros
def test_exclude_namespace_is_complement_of_include(bulk_label_filter_setup, caplog):
    """T3 / T28 — include(ns) + exclude(ns) == unfiltered total."""
    with caplog.at_level(logging.INFO):
        total = experiment_count(label_filter_payload())
        if total == 0:
            pytest.skip("No experiments discovered — cannot validate namespace complement")
        ns, ns_count = discover_active_namespace_with_experiments()
        if ns is None:
            pytest.skip("No namespace with active experiments found")
        assert ns_count > 0, f"Expected > 0 for active namespace {ns}"
        excluded = experiment_count(label_filter_payload(exclude={"namespace": [ns]}))
    assert ns_count + excluded == total, \
        f"include(ns={ns})={ns_count} + exclude(ns={ns})={excluded} != baseline={total}"


@pytest.mark.test_bulk_api_ros
def test_include_then_exclude_same_namespace_yields_zero(bulk_label_filter_setup, caplog):
    """T30 — excluding the same namespace that is included wins: zero experiments."""
    ns, ns_count = discover_active_namespace_with_experiments()
    if ns is None:
        pytest.skip("No namespace with active experiments found")
    with caplog.at_level(logging.INFO):
        assert ns_count > 0, f"Expected > 0 experiments when including namespace {ns}"
        both = experiment_count(label_filter_payload(include={"namespace": [ns]}, exclude={"namespace": [ns]}))
    assert both == 0, f"Expected 0 when same namespace is included and excluded, got {both}"


@pytest.mark.test_bulk_api_ros
def test_include_two_namespaces_exclude_one_equals_other(bulk_label_filter_setup, caplog):
    """T30 — include[ns1,ns2] excluding ns2 equals include[ns1]."""
    workloads = discover_workloads()
    namespaces = sorted(list({wl[0] for wl in workloads}))
    active = []
    for ns in namespaces:
        count = experiment_count(label_filter_payload(include={"namespace": [ns]}))
        if count > 0:
            active.append((ns, count))
        if len(active) == 2:
            break
    if len(active) < 2:
        pytest.skip("Need at least two namespaces with active experiments")
    ns1, ns2 = active[0][0], active[1][0]
    only1 = active[0][1]
    with caplog.at_level(logging.INFO):
        both_minus_ns2 = experiment_count(
            label_filter_payload(include={"namespace": [ns1, ns2]}, exclude={"namespace": [ns2]})
        )
    assert both_minus_ns2 == only1, \
        f"include[{ns1},{ns2}] exclude[{ns2}]={both_minus_ns2} != include[{ns1}]={only1}"


# =================================================================================================
# Workload invariants
# =================================================================================================
@pytest.mark.test_bulk_api_ros
def test_workload_union_equals_sum_of_singles(bulk_label_filter_setup, caplog):
    """T22 — include[w1,w2] == include[w1] + include[w2]."""
    workloads = sorted({wl for _, wl in discover_workloads()})
    if len(workloads) < 2:
        pytest.skip("Need at least two distinct workloads")
    active = []
    for wl in workloads:
        count = experiment_count(label_filter_payload(include={"workload": [wl]}))
        if count > 0:
            active.append((wl, count))
        if len(active) == 2:
            break
    if len(active) < 2:
        pytest.skip("Need at least two workloads with active experiments")
    w1, w2 = active[0][0], active[1][0]
    with caplog.at_level(logging.INFO):
        both = experiment_count(label_filter_payload(include={"workload": [w1, w2]}))
    assert both == active[0][1] + active[1][1], \
        f"include[{w1},{w2}]={both} != include[{w1}]={active[0][1]} + include[{w2}]={active[1][1]}"


@pytest.mark.test_bulk_api_ros
def test_namespace_and_workload_is_subset(bulk_label_filter_setup, caplog):
    """T13 / T14 / T18 / T24 — namespace + workload (AND) is a subset of each filter alone."""
    ns, ns_count = discover_active_namespace_with_experiments()
    if ns is None:
        pytest.skip("No namespace with active experiments found")
    wl, wl_count = discover_active_workload_with_experiments()
    if wl is None:
        pytest.skip("No workload with active experiments found")
    with caplog.at_level(logging.INFO):
        combined = experiment_count(label_filter_payload(include={"namespace": [ns], "workload": [wl]}))
    assert combined <= ns_count, f"ns+workload={combined} should be <= namespace-only={ns_count}"
    assert combined <= wl_count, f"ns+workload={combined} should be <= workload-only={wl_count}"
    if combined == 0:
        pytest.skip(f"No experiments for ns={ns} + workload={wl} combination — may be in different namespace")


# =================================================================================================
# Metadata reflection
# =================================================================================================
@pytest.mark.test_bulk_api_ros
def test_namespace_filter_restricts_returned_metadata(bulk_label_filter_setup, caplog):
    """T1 / T15 — including one namespace restricts the job metadata to only that namespace."""
    ns, _ = discover_active_namespace_with_experiments()
    if ns is None:
        pytest.skip("No namespace with active experiments to validate metadata restriction")
    with caplog.at_level(logging.INFO):
        metadata = bulk_metadata(label_filter_payload(include={"namespace": [ns]}))
    returned = []
    for ds_data in metadata.get("datasources", {}).values():
        for cluster_data in ds_data.get("clusters", {}).values():
            returned.extend(cluster_data.get("namespaces", {}).keys())
    assert returned and set(returned) == {ns}, \
        f"Namespace filter not honoured: expected only [{ns}], got {returned}"


# =================================================================================================
# Workload complement and exclusion
# =================================================================================================
@pytest.mark.test_bulk_api_ros
def test_exclude_workload_is_complement_of_include(bulk_label_filter_setup, caplog):
    """Exclude(wl) is complement of Include(wl)."""
    with caplog.at_level(logging.INFO):
        total = experiment_count(label_filter_payload())
        if total == 0:
            pytest.skip("No experiments discovered")
        wl, included = discover_active_workload_with_experiments()
        if not wl:
            pytest.skip("No workload with active experiments")
        assert included > 0
        excluded = experiment_count(label_filter_payload(exclude={"workload": [wl]}))
    assert included + excluded == total, \
        f"include(wl={wl})={included} + exclude(wl={wl})={excluded} != baseline={total}"


@pytest.mark.test_bulk_api_ros
def test_include_then_exclude_same_workload_yields_zero(bulk_label_filter_setup, caplog):
    """Excluding the same workload that is included wins: zero experiments."""
    wl, include_only = discover_active_workload_with_experiments()
    if not wl:
        pytest.skip("No workload with active experiments")
    assert include_only > 0
    with caplog.at_level(logging.INFO):
        both = experiment_count(label_filter_payload(include={"workload": [wl]}, exclude={"workload": [wl]}))
    assert both == 0, f"Expected 0 when same workload included and excluded, got {both}"


@pytest.mark.test_bulk_api_ros
def test_include_two_workloads_exclude_one_equals_other(bulk_label_filter_setup, caplog):
    """Include[wl1,wl2] excluding wl2 equals include[wl1]."""
    workloads = sorted({wl for _, wl in discover_workloads()})
    active = []
    for wl in workloads:
        count = experiment_count(label_filter_payload(include={"workload": [wl]}))
        if count > 0:
            active.append((wl, count))
        if len(active) == 2:
            break
    if len(active) < 2:
        pytest.skip("Need at least two workloads with active experiments")
    wl1, wl2 = active[0][0], active[1][0]
    only1 = active[0][1]
    assert only1 > 0
    with caplog.at_level(logging.INFO):
        both_minus_wl2 = experiment_count(
            label_filter_payload(include={"workload": [wl1, wl2]}, exclude={"workload": [wl2]})
        )
    assert both_minus_wl2 == only1, \
        f"include[{wl1},{wl2}] exclude[{wl2}]={both_minus_wl2} != include[{wl1}]={only1}"


# =================================================================================================
# Container invariants
# =================================================================================================
@pytest.mark.test_bulk_api_ros
def test_container_union_equals_sum_of_singles(bulk_label_filter_setup, caplog):
    """T26 — containers are disjoint, so include[c1,c2] == include[c1] + include[c2]."""
    containers = discover_containers()
    active = []
    for c in containers:
        count = experiment_count(label_filter_payload(include={"containers": [c]}))
        if count > 0:
            active.append((c, count))
        if len(active) == 2:
            break
    if len(active) < 2:
        pytest.skip("Need at least two containers with active experiments")
    c1, c2 = active[0][0], active[1][0]
    with caplog.at_level(logging.INFO):
        both = experiment_count(label_filter_payload(include={"containers": [c1, c2]}))
    assert both == active[0][1] + active[1][1], \
        f"include[{c1},{c2}]={both} != include[{c1}]={active[0][1]} + include[{c2}]={active[1][1]}"


@pytest.mark.test_bulk_api_ros
def test_exclude_container_is_complement_of_include(bulk_label_filter_setup, caplog):
    """T27 / T28 — include(c) + exclude(c) == unfiltered total."""
    with caplog.at_level(logging.INFO):
        total = experiment_count(label_filter_payload())
        if total == 0:
            pytest.skip("No experiments discovered")
        c, included = discover_active_container_with_experiments()
        if not c:
            pytest.skip("No container with active experiments")
        assert included > 0
        excluded = experiment_count(label_filter_payload(exclude={"containers": [c]}))
    assert included + excluded == total, \
        f"include(container={c})={included} + exclude(container={c})={excluded} != baseline={total}"


@pytest.mark.test_bulk_api_ros
def test_include_then_exclude_same_container_yields_zero(bulk_label_filter_setup, caplog):
    """Excluding the same container that is included wins: zero experiments."""
    c, include_only = discover_active_container_with_experiments()
    if not c:
        pytest.skip("No container with active experiments")
    assert include_only > 0
    with caplog.at_level(logging.INFO):
        both = experiment_count(label_filter_payload(include={"containers": [c]}, exclude={"containers": [c]}))
    assert both == 0, f"Expected 0 when same container included and excluded, got {both}"


@pytest.mark.test_bulk_api_ros
def test_include_two_containers_exclude_one_equals_other(bulk_label_filter_setup, caplog):
    """Include[c1,c2] excluding c2 equals include[c1]."""
    containers = discover_containers()
    active = []
    for c in containers:
        count = experiment_count(label_filter_payload(include={"containers": [c]}))
        if count > 0:
            active.append((c, count))
        if len(active) == 2:
            break
    if len(active) < 2:
        pytest.skip("Need at least two containers with active experiments")
    c1, c2 = active[0][0], active[1][0]
    only1 = active[0][1]
    assert only1 > 0
    with caplog.at_level(logging.INFO):
        both_minus_c2 = experiment_count(
            label_filter_payload(include={"containers": [c1, c2]}, exclude={"containers": [c2]})
        )
    assert both_minus_c2 == only1, \
        f"include[{c1},{c2}] exclude[{c2}]={both_minus_c2} != include[{c1}]={only1}"
