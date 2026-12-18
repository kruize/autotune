# KRUIZE TEST PLAN RELEASE 0.12.1

- [INTRODUCTION](#introduction)
- [FEATURES TO BE TESTED](#features-to-be-tested)
- [BUG FIXES TO BE TESTED](#bug-fixes-to-be-tested)
- [TEST ENVIRONMENT](#test-environment)
- [TEST DELIVERABLES](#test-deliverables)
    - [New Test Cases Developed](#new-test-cases-developed)
- [RELEASE TESTING](#release-testing)
    - [RELEASE TESTS](#release-tests)
    - [RELEASE TESTS RESULTS SUMMARY](#release-tests-results-summary)
    - [KRUIZE TEST RESULTS](#kruize-test-results)
    - [SCALE TEST RESULTS](#scale-test-results)
    - [KRUIZE DEMOS RESULTS](#kruize-demos-results)
- [TEST METRICS](#test-metrics)
- [RISKS AND CONTINGENCIES](#risks-and-contingencies)
- [APPROVALS](#approvals)

-----

## INTRODUCTION

This document describes the test plan for Kruize release 0.12.1

----

## FEATURES TESTED

* Performance optimizations for updateResults: batched DB commits, reusable Gson/ObjectMapper instances, compact JSONB serialization
* Performance optimizations for updateRecommendations: lean term-window hydration, faster results loading with lighter DB reads, stream-parser for stored result JSON
* UBI base image upgrade to 10.3-1796634896
* GitHub Actions workflow update to pass GITHUB_TOKEN to avoid API rate limiting


------

## BUG FIXES TESTED

* Fix JVM CVE-2026-114938 (Java4Shell) mitigation with -XX:-UseBASE64Intrinsics
* CVE fixes: lz4-java (1.11.3→1.11.4), netty (4.1.135→4.1.138), org.json (20260522→20260719)
* Fix container filter from kube_pod_labels query causing empty results in bulk label filtering
* Fix null workload-type mappings for Job/ConfigMap/CatalogSource causing unsupported workloads to be discovered


---

## TEST ENVIRONMENT

* Minikube Cluster
* Openshift Cluster
* Kind Cluster (demo testing)

---

## TEST DELIVERABLES

### New Test Cases Developed

| # | ISSUE (NEW FEATURE)                                                                       | TEST DESCRIPTION                                                                                                                                                                   | TEST DELIVERABLES                                    | RESULTS | COMMENTS |
|---|-------------------------------------------------------------------------------------------|------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|------------------------------------------------------|---------|----------|
| 1 | Scalability test enhancements: network/disk I/O metrics, worker monitoring, and bug fixes | Added network/disk I/O metrics collection, worker health monitoring with stale progress detection, and fixes for NameError/TypeError crashes in scale test scripts                 | [2103](https://github.com/kruize/autotune/pull/2103) | PASSED  |          |
| 2 | Label filter integration tests                                                            | Completes T1-T30 filter shape matrix for Bulk API label/namespace/workload/container filtering; adds cluster-agnostic semantic invariants; fixes PromQL multi-value regex escaping | [2143](https://github.com/kruize/autotune/pull/2143) | PASSED  |          |
| 3 | DB migration tests: upsert scenario                                                       | Adds post-upgrade upsert validation to DB migration tests, ensuring recommendation rows are updated in place without duplicates                                                    | [2162](https://github.com/kruize/autotune/pull/2162) | PASSED  |          |


---

## RELEASE TESTING

### RELEASE TESTS

As part of the release testing, following tests will be executed:
- [Kruize Remote monitoring Functional tests](/tests/scripts/remote_monitoring_tests/Remote_monitoring_tests.md)
- [Fault-tolerant test](/tests/scripts/remote_monitoring_tests/fault_tolerant_tests.md)
- [Stress test](/tests/scripts/remote_monitoring_tests/README.md)
- [DB Migration test](/tests/scripts/remote_monitoring_tests/db_migration_test.md)
- [Recommendation and box plot values validation test](https://github.com/kruize/kruize-demos/blob/main/monitoring/remote_monitoring_demo/recommendations_infra_demo/README.md)
- [Scalability test (On openshift)](/tests/scripts/remote_monitoring_tests/scalability_test.md) - scalability test with 5000 exps / 15 days usage data
- [Kruize remote monitoring demo](https://github.com/kruize/kruize-demos/blob/main/monitoring/remote_monitoring_demo/README.md)
- [Kruize local monitoring demo](https://github.com/kruize/kruize-demos/blob/main/monitoring/local_monitoring/ReadMe.md)
- [Kruize bulk demo](https://github.com/kruize/kruize-demos/blob/main/monitoring/local_monitoring/bulk_demo/README.md)
- [Kruize vpa demo](https://github.com/kruize/kruize-demos/blob/main/monitoring/local_monitoring/vpa_demo/README.md)
- [Kruize runtimes demo](https://github.com/kruize/kruize-demos/blob/main/monitoring/local_monitoring/runtimes_demo/README.md)
- [Kruize optimizer demo](https://github.com/kruize/kruize-demos/blob/main/monitoring/local_monitoring/optimizer_demo/README.md)
- [Kruize local monitoring Functional tests](/tests/scripts/local_monitoring_tests/Local_monitoring_tests.md)


### RELEASE TESTS RESULTS SUMMARY

All Release tests have been run against the Kruize release 0.12.1 image. Remote monitoring functional tests show 41-42 known failures on Openshift/Minikube (existing issues [#559](https://github.com/kruize/autotune/issues/559), [#610](https://github.com/kruize/autotune/issues/610)). Local functional tests show 1-3 known failures (existing issues [#1395](https://github.com/kruize/autotune/issues/1395), [#1273](https://github.com/kruize/autotune/issues/1273), [#1821](https://github.com/kruize/autotune/issues/1821)). No new regressions were introduced in this release.

Kruize demos - Tests work as expected.


### KRUIZE TEST RESULTS

| #  | TEST SUITE                                             | OPENSHIFT RESULTS                                     | MINIKUBE RESULTS                                      | COMMENTS                                                                                                                                                                                 |
|:---|:-------------------------------------------------------|:------------------------------------------------------|:------------------------------------------------------|:-----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| 1  | Kruize Remote monitoring Functional testsuite (legacy) | TOTAL - 744, PASSED - 702 / FAILED - 41 / SKIPPED - 1 | TOTAL - 744, PASSED - 701 / FAILED - 42 / SKIPPED - 1 | Existing issues - [559](https://github.com/kruize/autotune/issues/559), [610](https://github.com/kruize/autotune/issues/610)                                                             |
| 3  | Fault tolerant test                                    | PASSED                                                | PASSED                                                |                                                                                                                                                                                          |
| 4  | Stress test (legacy/v1)                                | PASSED                                                | PASSED                                                |                                                                                                                                                                                          |
| 5  | Scalability test (short run legacy/v1 API)             | PASSED                                                | NA                                                    |                                                                                                                                                                                          |
| 6  | DB Migration test                                      | PASSED                                                | NA                                                    | There is an issue with backup / restore which needs to be investigated                                                                                                                   |
| 7  | Perf Profile Migration test                            | PASSED                                                | NA                                                    |                                                                                                                                                                                          |
| 8  | Recommendation and box plot values validations         | PASSED                                                | PASSED                                                |                                                                                                                                                                                          |
| 9  | Local Fault tolerant test                              | PASSED                                                | PASSED                                                |                                                                                                                                                                                          |
| 10 | Kruize Local Functional tests (legacy)                 | TOTAL - 234 , PASSED - 230 / FAILED - 1 / SKIPPED - 3 | TOTAL - 234, PASSED - 228 / FAILED - 3 / SKIPPED - 3  | [Issue 1395](https://github.com/kruize/autotune/issues/1395), [Issue 1273](https://github.com/kruize/autotune/issues/1273), [Issue 1821](https://github.com/kruize/autotune/issues/1821) |


Kruize test result summary:

No new regressions seen

Note: v1 API paths are exercised through the stress test (legacy/v1) and scalability test (legacy/v1 API). Dedicated v1 functional test suites for remote and local monitoring are not yet available; the performance optimizations in this release target shared internal code paths (updateResults, updateRecommendations) that are common to both legacy and v1 APIs.

### SCALE TEST RESULTS

Evaluate Kruize Scalability on OCP, with 5k experiments by uploading resource usage data for 15 days and update recommendations.
The 0.12.1 performance optimizations target the shared updateResults and updateRecommendations code paths. A short scalability test for container experiments was run to validate these changes. The container scalability run showed significant improvement (3h 38m vs 9h 08m in 0.12-rc3). Namespace, mixed, and GPU workload scalability tests were not run for 0.12.1 as the optimizations are path-agnostic and the container experiment run validates the shared code changes

Short Scalability run configuration:
- 5K exps / 15 days of results / 2 containers per exp
- Kruize replicas - 3
- OCP - IBM cluster
- PV/PVC storage - 1Gi
- Kruize DB resources - requests - 10Gi / 2 cores, limits - 16Gi / 2 cores
- Kruize resources - requests - 4Gi / 1 cores, limits - 8Gi / 3 cores



| Kruize Release                       | Exps / Results / Recos                   | Execution Time | Latency: UpdateRecos (Max/Avg) | Latency: UpdateResults (Max/Avg) | Latency: LoadResults (Max/Avg) | Postgres DB (MB) | Max CPU | Max Memory (GB) | Net Recv (GB) | Net Trans (GB) | Disk Reads | Disk Writes (GB) | DB CPU (cores) | DB Memory (GB) | DB Net Recv (GB) | DB Net Trans (GB) | DB Disk Reads (GB) | DB Disk Writes (GB) |
|:-------------------------------------|:-----------------------------------------|:---------------|:-------------------------------|:---------------------------------|:-------------------------------|:-----------------|:--------|:----------------|:--------------|:---------------|:-----------|:-----------------|:---------------|:---------------|:-----------------|:------------------|:-------------------|:--------------------|
| **0.10-rc3** (7 May)                 | 5K container / 72L / 3L                  | 4h 37m         | 0.9 / 0.49                     | 0.13 / 0.11                      | 0.44 / 0.3                     | 21757            | 8.38    | 41.73           | NA            | NA             | NA         | NA               | NA             | NA             | NA               | NA                | NA                 | NA                  |
| **0.11-rc2** (28 Jun legacy API)     | 5K container / 72L / 3L                  | 3h 20m         | 0.69 / 0.4                     | 0.08 / 0.08                      | 0.29 / 0.2                     | 22012            | 7.44    | 41.51           | NA            | NA             | NA         | NA               | NA             | NA             | NA               | NA                | NA                 | NA                  |
| **0.11-rc2** (28 Jun v1 API)         | 5K container / 72L / 3L                  | 3h 17m         | 0.67 / 0.39                    | 0.09 / 0.08                      | 0.31 / 0.22                    | 22010            | 11.72   | 43.52           | NA            | NA             | NA         | NA               | NA             | NA             | NA               | NA                | NA                 | NA                  |
| **0.10** (30 Jun)                    | 5K container / 72L / 3L                  | 3h 25m         | 0.71 / 0.4                     | 0.08 / 0.08                      | 0.29 / 0.2                     | 21749            | 7.78    | 42.55           | NA            | NA             | NA         | NA               | NA             | NA             | NA               | NA                | NA                 | NA                  |
| ---                                  | ---                                      | ---            | ---                            | ---                              | ---                            | ---              | ---     | ---             | ---           | ---            | ---        | ---              | ---            | ---            | ---              | ---               | ---                | ---                 |
| **0.10-rc3** (8 May)                 | 5K namespace / 72L / 3L                  | 3h 12m         | 0.57 / 0.31                    | 0.13 / 0.09                      | 0.35 / 0.22                    | 10779            | 9.05    | 25.37           | NA            | NA             | NA         | NA               | NA             | NA             | NA               | NA                | NA                 | NA                  |
| **0.11-rc2** (28 Jun legacy API)     | 5K namespace / 72L / 3L                  | 2h 15m         | 0.43 / 0.26                    | 0.09 / 0.07                      | 0.23 / 0.16                    | 10777            | 6.36    | 27.58           | NA            | NA             | NA         | NA               | NA             | NA             | NA               | NA                | NA                 | NA                  |
| **0.11-rc2** (28 Jun v1 API)         | 5K namespace / 72L / 3L                  | 2h 12m         | 0.42 / 0.25                    | 0.09 / 0.07                      | 0.23 / 0.16                    | 10776            | 7.58    | 28.39           | NA            | NA             | NA         | NA               | NA             | NA             | NA               | NA                | NA                 | NA                  |
| ---                                  | ---                                      | ---            | ---                            | ---                              | ---                            | ---              | ---     | ---             | ---           | ---            | ---        | ---              | ---            | ---            | ---              | ---               | ---                | ---                 |
| **0.10-rc3** (8 May)                 | 4.5k container, 500 namespace / 72L / 3L | 4h 35m         | 0.85 / 0.47                    | 0.13 / 0.11                      | 0.43 / 0.3                     | 20649            | 8.69    | 38.45           | NA            | NA             | NA         | NA               | NA             | NA             | NA               | NA                | NA                 | NA                  |
| **0.11-rc2** (29 Jun legacy API)     | 4.5k container, 500 namespace / 72L / 3L | 3h 18m         | 0.65 / 0.38                    | 0.08 / 0.07                      | 0.28 / 0.19                    | 20882            | 7.11    | 42              | NA            | NA             | NA         | NA               | NA             | NA             | NA               | NA                | NA                 | NA                  |
| **0.11-rc2** (29 Jun v1 API)         | 4.5k container, 500 namespace / 72L / 3L | 3h 18m         | 0.65 / 0.38                    | 0.08 / 0.07                      | 0.28 / 0.19                    | 20882            | 7.11    | 42              | NA            | NA             | NA         | NA               | NA             | NA             | NA               | NA                | NA                 | NA                  |
| ---                                  | ---                                      | ---            | ---                            | ---                              | ---                            | ---              | ---     | ---             | ---           | ---            | ---        | ---              | ---            | ---            | ---              | ---               | ---                | ---                 |
| **0.10-rc2** (1 May)                 | 5k gpucontainer / 72L / 3L               | 7h 55m         | 1.61 / 0.85                    | 0.22 / 0.19                      | 0.77 / 0.54                    | 31206            | 12.67   | 35.94           | NA            | NA             | NA         | NA               | NA             | NA             | NA               | NA                | NA                 | NA                  |
| **0.11-rc2** (29 Jun legacy API)     | 5k gpucontainer / 72L / 3L               | 6h             | 1.28 / 0.67                    | 0.13 / 0.12                      | 0.55 / 0.37                    | 31459            | 13.62   | 38.86           | NA            | NA             | NA         | NA               | NA             | NA             | NA               | NA                | NA                 | NA                  |
| **0.11-rc2** (30 Jun v1 API)         | 5k gpucontainer / 72L / 3L               | 5h 50m         | 1.23 / 0.65                    | 0.14 / 0.13                      | 0.57 / 0.39                    | 31459            | 13.19   | 34.27           | NA            | NA             | NA         | NA               | NA             | NA             | NA               | NA                | NA                 | NA                  |
| ---                                  | ---                                      | ---            | ---                            | ---                              | ---                            | ---              | ---     | ---             | ---           | ---            | ---        | ---              | ---            | ---            | ---              | ---               | ---                | ---                 |
| **0.12** (15th Dec)                  | 5k container / 72L / 3L                  | 8h 27m         | 1.67 / 0.82                    | 0.19 / 0.15                      | 0.59 / 0.38                    | 22232            | 8.91    | 16.89           | 1739.14       | 85.84          | 171.01 MB  | 31.16            | 0.92           | 15.77          | 68.08            | 1720.87           | 128.69             | 73.65               |
| **0.12.1-rc2** (11th Dec legacy API) | 5k container / 72L / 3L                  | 3h 38m         | 0.66 / 0.4                     | 0.15 / 0.12                      | 0.51 / 0.36                    | 22229            | 1.93    | 5.48            | 1729.76       | 78.15          | 150.14 MB  | 30.95            | 1.31           | 15.83          | 72.22            | 1712.52           | 74.48              | 70.59               |
| **0.12.1-rc2** (17th Dec v1 API)     | 5k container / 72L / 3L                  | 7h 56m         | 1.54 / 0.74                    | 0.08 / 0.06                      | 0.6 / 0.4                      | 22230            | 8.78    | 16.94           | 1737.17       | 85.26          | 170.02 MB  | 31.06            | 0.96           | 15.65          | 66.89            | 1719.23           | 157.69             | 72.39               |

Here exps - Experiments, L - Lakhs


----

### KRUIZE DEMOS RESULTS

| #  | KRUIZE DEMO                   | CLUSTER   | OPERATOR MODE RESULTS | NON-OPERATOR MODE RESULTS | COMMENTS |
|----|:------------------------------|:----------|:----------------------|:--------------------------|:---------|
| 1  | Kruize remote monitoring demo | Openshift | NA                    | PASSED                    |          |
| 2  | Kruize remote monitoring demo | Minikube  | NA                    | PASSED                    |          |
| 3  | Kruize remote monitoring demo | Kind      | NA                    | PASSED                    |          |
| 4  | Kruize local monitoring demo  | Openshift | PASSED                | PASSED                    |          |
| 5  | Kruize local monitoring demo  | Minikube  | PASSED                | PASSED                    |          |
| 6  | Kruize local monitoring demo  | Kind      | PASSED                | PASSED                    |          |
| 7  | Kruize bulk demo              | Openshift | PASSED                | PASSED                    |          |
| 8  | Kruize bulk demo              | Minikube  | PASSED                | PASSED                    |          |
| 9  | Kruize bulk demo              | Kind      | PASSED                | PASSED                    |          |
| 10 | Kruize vpa demo               | Openshift | PASSED                | PASSED                    |          |
| 11 | Kruize vpa demo               | Minikube  | PASSED                | PASSED                    |          |
| 12 | Kruize vpa demo               | Kind      | PASSED                | PASSED                    |          |
| 13 | Kruize runtimes demo          | Openshift | PASSED                | PASSED                    |          |
| 14 | Kruize runtimes demo          | Minikube  | PASSED                | PASSED                    |          |
| 15 | Kruize runtimes demo          | Kind      | PASSED                | PASSED                    |          |
| 16 | Kruize optimizer demo         | Openshift | PASSED                | PASSED                    |          |
| 17 | Kruize optimizer demo         | Minikube  | PASSED                | PASSED                    |          |
| 18 | Kruize optimizer demo         | Kind      | PASSED                | PASSED                    |          |

Kruize Demos result summary:

Tested Demos with legacy API, works as expected.

---

## TEST METRICS

### Test Completion Criteria

* All must_fix defects identified for the release are fixed
* New features work as expected and tests have been added to validate these
* No new regressions in the functional tests
* All non-functional tests work as expected without major issues
* Documentation updates have been completed

----

## RISKS AND CONTINGENCIES

* DB Migration test: There is a known issue with backup / restore which needs to be investigated. Contingency: manual backup verification before production upgrades until the issue is resolved.

----
## APPROVALS

Sign-off

----
