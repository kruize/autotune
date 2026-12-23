## Metrics Automation

Daily production metrics for **Kruize / ROS-OCP** (resources, DB, AWS RDS I/O, API latency/calls, Kafka lag). The script prints a Slack-ready block; paste into the team channel (or use the optional Slack bot).

Target publish time: **~12:00 IST** (collect around **11:30 IST** so there is time to paste tokens and post).

---

### Auth (two credentials)

| Credential | Used for |
|---|---|
| OpenShift token (`sha256~...`) via `-tt` / `-gt` | Kruize Prometheus (`crcp01ue1`) + Gabi (DB size, experiment count) |
| Thanos `_oauth_proxy` cookie via `-tc` | AWS RDS metrics, FSS, Kafka events/reco (Thanos Querier) |

OpenShift token alone **cannot** query Thanos/appsrep11 (403). Thanos uses a browser OAuth cookie workaround (no service account available).

**Do not commit tokens or cookies into the repo.**

---

### How to get the Thanos cookie

1. Open https://global-thanos-querier.app-sre.devshift.net/ and log in.
2. DevTools → **Application** → **Cookies** → that host  
   (or Network → any `/api/v1/query` → Request Headers → Cookie).
3. Copy the **`_oauth_proxy`** value.
4. Pass it with `-tc` (raw value or `_oauth_proxy=...`).

Cookie expires; refresh from the browser when Thanos calls start failing.

Optional env var instead of `-tc`:

```bash
export THANOS_OAUTH_COOKIE='<_oauth_proxy value>'
```

---

### What the script collects

**From OpenShift token (P1 + Gabi)**

- Kruize instances, max/avg CPU, max memory  
- DB size, total experiments (`count(*)`; falls back to `n_live_tup` on timeout)  
- API latency max/avg: UpdateRecommendations, UpdateResults, loadResultsbyExpName  
- 24h API success/failure: UpdateRecommendations, UpdateResults, CreateExperiment  

**From Thanos cookie**

- DB CPU max/avg (%), true max mem, active mem, page cache  
- Free storage / FSS (`rosocp-prod`)  
- IOPS, IO read/write latency, disk queue, network rx/tx  
- Kafka lag (exact team queries):
  - events: `sum(aws_kafka_sum_offset_lag_sum{topic=~".*hccm.ros.events", consumer_group="ros-ocp"})`
  - reco: `sum(aws_kafka_sum_offset_lag_sum{topic=~".*rosocp.kruize.recommendations", consumer_group="ros-ocp"})`

With token **and** cookie you normally **do not** need to paste FSS / events / reco manually. Override only if the live value disagrees with Grafana.

---

### Usage

```text
python3 kruize_metrics_automated.py
  -c   openshift
  -t   24h
  -tt  <OpenShift token>
  -gt  <Gabi token>                    # usually same as -tt
  -p1  https://prometheus.crcp01ue1.devshift.net/api/v1/query
  -p2  https://prometheus.appsrep11ue1.devshift.net   # legacy; AWS/Kafka via -tc
  -g   https://gabi-kruize-prod.apps.crcp01ue1.o9m8.p1.openshiftapps.com/query
  -tc  <Thanos _oauth_proxy cookie>
  -tu  https://global-thanos-querier.app-sre.devshift.net/api/v1/query   # optional
```

Example:

```bash
python3 kruize_metrics_automated.py \
  -c openshift \
  -t 24h \
  -p1 https://prometheus.crcp01ue1.devshift.net/api/v1/query \
  -p2 https://prometheus.appsrep11ue1.devshift.net \
  -g https://gabi-kruize-prod.apps.crcp01ue1.o9m8.p1.openshiftapps.com/query \
  -tt "$OC_TOKEN" \
  -gt "$OC_TOKEN" \
  -tc "$THANOS_OAUTH_COOKIE"
```

VPN required for these endpoints.

---

### Slack output shape

The script prints the senior/team layout:

- Resources (Kruize / DB) — instances, CPU (cores / %), mem  
- Database — size, FSS, experiments, active mem, page cache  
- DB I/O & Network — IOPS, IO ms, disk queue, net rx/tx  
- API Latency (max / avg)  
- 24h API Calls (success / failure)  
- ROS Metrics — Kafka ros-events + recommendations  

Optional Slack bot publish: set `SLACK_BOT_TOKEN` and use `slack.py` if configured for your workspace. Daily workflow often copies the printed block to the clipboard and pastes manually.

---

### Reference dashboards / queries

| Item | Where |
|---|---|
| Kruize metrics | Prometheus `crcp01ue1` / Grafana Kruize metrics |
| AWS FSS & ROS context | https://grafana.stage.devshift.net/d/ofxxAX0nk/rosocp |
| Kafka events / reco graphs | appsrep11 Prometheus graphs using the `aws_kafka_sum_offset_lag_sum` queries above |
| Thanos Querier | https://global-thanos-querier.app-sre.devshift.net/ |

---

### Notes

- Instant Kafka lag can be **0** when the backlog has cleared; that matches the live PromQL, even if a 1h/6h graph still shows an earlier spike.  
- FSS is taken from **`rosocp-prod`** (Grafana ROS OCP), converted bytes → decimal GB.  
- Do not reuse OpenShift tokens or Thanos cookies across days if expired; always use fresh values.
