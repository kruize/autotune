/*******************************************************************************
 * Copyright (c) 2020, 2021 Red Hat, IBM Corporation and others.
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
package com.autotune.database.dao;

import com.autotune.analyzer.kruizeObject.KruizeObject;
import com.autotune.analyzer.serviceObjects.ContainerAPIObject;
import com.autotune.analyzer.serviceObjects.KubernetesAPIObject;
import com.autotune.analyzer.utils.AnalyzerConstants;
import com.autotune.analyzer.utils.AnalyzerErrorConstants;
import com.autotune.common.data.ValidationOutputData;
import com.autotune.database.helper.DBConstants;
import com.autotune.database.helper.RecommendationResultRow;
import com.autotune.database.init.KruizeHibernateUtil;
import com.autotune.database.table.*;
import com.autotune.database.table.lm.*;
import com.autotune.operator.KruizeDeploymentInfo;
import com.autotune.utils.KruizeConstants;
import com.autotune.utils.MetricsConfig;
import com.fasterxml.jackson.databind.JsonNode;
import io.micrometer.core.instrument.Timer;
import jakarta.persistence.EntityExistsException;
import jakarta.persistence.NoResultException;
import jakarta.persistence.PersistenceException;
import org.hibernate.FlushMode;
import org.hibernate.HibernateException;
import org.hibernate.JDBCException;
import org.hibernate.NonUniqueObjectException;
import org.hibernate.PersistentObjectException;
import org.hibernate.Session;
import org.hibernate.Transaction;
import org.hibernate.exception.ConstraintViolationException;
import org.hibernate.exception.JDBCConnectionException;
import org.hibernate.query.Query;
import org.hibernate.resource.transaction.spi.TransactionStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.servlet.http.HttpServletResponse;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.SQLNonTransientConnectionException;
import java.sql.SQLTransientConnectionException;
import java.sql.Timestamp;
import java.text.SimpleDateFormat;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.stream.IntStream;

import static com.autotune.database.helper.DBConstants.DB_MESSAGES.DUPLICATE_KEY;
import static com.autotune.database.helper.DBConstants.DB_MESSAGES.DUPLICATE_KEY_ALT;
import static com.autotune.database.helper.DBConstants.DB_MESSAGES.UNABLE_TO_ACQUIRE_CONNECTION;
import static com.autotune.database.helper.DBConstants.SQLQUERY.*;
import static com.autotune.utils.KruizeConstants.JSONKeys.CLUSTER_NAME;
import static com.autotune.utils.KruizeConstants.KRUIZE_BULK_API.*;

public class ExperimentDAOImpl implements ExperimentDAO {
    private static final long serialVersionUID = 1L;
    private static final Logger LOGGER = LoggerFactory.getLogger(ExperimentDAOImpl.class);
    /**
     * JVM-local: serializes on-demand partition DDL across updateResults threads in this replica.
     * Cross-replica serialization is done in {@link #addPartitions} with a PostgreSQL advisory lock.
     */
    private static final Object PARTITION_CREATION_LOCK = new Object();

    @Override
    public synchronized ValidationOutputData addExperimentToDB(KruizeExperimentEntry kruizeExperimentEntry) {
        ValidationOutputData validationOutputData = new ValidationOutputData(false, null, null);
        Transaction tx = null;
        String statusValue = "failure";
        Timer.Sample timerAddExpDB = Timer.start(MetricsConfig.meterRegistry());
        try {
            try (Session session = KruizeHibernateUtil.getSessionFactory().openSession()) {
                try {
                    tx = session.beginTransaction();
                    session.persist(kruizeExperimentEntry);
                    tx.commit();
                    // TODO: remove native sql query and transient
                    //updateExperimentTypeInKruizeExperimentEntry(kruizeExperimentEntry);  #Todo this function no more required and see if it can applied without using update sql
                    validationOutputData.setSuccess(true);
                    statusValue = "success";
                } catch (HibernateException e) {
                    LOGGER.error("Not able to save experiment due to {}", e.getMessage());
                    if (tx != null) tx.rollback();
                    e.printStackTrace();
                    validationOutputData.setSuccess(false);
                    validationOutputData.setMessage(e.getMessage());
                    //TODO: save error to API_ERROR_LOG
                }
            }
        } catch (Exception e) {
            LOGGER.error("Not able to save experiment due to {}", e.getMessage());
            validationOutputData.setMessage(e.getMessage());
        } finally {
            if (null != timerAddExpDB) {
                MetricsConfig.timerAddExpDB = MetricsConfig.timerBAddExpDB.tag("status", statusValue).register(MetricsConfig.meterRegistry());
                timerAddExpDB.stop(MetricsConfig.timerAddExpDB);
            }
        }
        return validationOutputData;
    }

    @Override
    public ValidationOutputData addExperimentToDB(KruizeLMExperimentEntry kruizeLMExperimentEntry) {
        ValidationOutputData validationOutputData = new ValidationOutputData(false, null, null);
        Transaction tx = null;
        String statusValue = "failure";
        Timer.Sample timerAddExpDB = Timer.start(MetricsConfig.meterRegistry());
        try {
            try (Session session = KruizeHibernateUtil.getSessionFactory().openSession()) {
                try {
                    tx = session.beginTransaction();
                    session.persist(kruizeLMExperimentEntry);
                    tx.commit();
                    // TODO: remove native sql query and transient
                    //updateExperimentTypeInKruizeExperimentEntry(kruizeLMExperimentEntry);
                    validationOutputData.setSuccess(true);
                    statusValue = "success";
                } catch (HibernateException e) {
                    LOGGER.error("Not able to save experiment due to {}", e.getMessage());
                    if (tx != null) tx.rollback();
                    e.printStackTrace();
                    validationOutputData.setSuccess(false);
                    validationOutputData.setMessage(e.getMessage());
                    //TODO: save error to API_ERROR_LOG
                }
            }
        } catch (Exception e) {
            LOGGER.debug("kruizeLMExperimentEntry={}", kruizeLMExperimentEntry);
            LOGGER.error("Not able to save experiment due to {}", e.getMessage());
            validationOutputData.setMessage(e.getMessage());
        } finally {
            if (null != timerAddExpDB) {
                MetricsConfig.timerAddExpDB = MetricsConfig.timerBAddExpDB.tag("status", statusValue).register(MetricsConfig.meterRegistry());
                timerAddExpDB.stop(MetricsConfig.timerAddExpDB);
            }
        }
        return validationOutputData;
    }


    /**
     * Deletes database partitions based on a specified threshold day count.
     * <p>
     * This method iterates through all Kruize tables in the database, extracts the date part
     * from their names, and compares it with a cutoff date = currentDate - thresholdDaysCount. Tables with dates before the cutoff
     * date are eligible for deletion, and the method executes SQL statements to drop these tables.
     *
     * @param thresholdDaysCount The number of days to be used as the threshold for partition deletion.
     *                           Tables with dates older than this threshold will be deleted.
     * @throws RuntimeException if any exception occurs during the deletion process. The exception
     *                          details are logged, and the deletion process continues for other tables.
     */
    @Override
    public void deletePartitions(int thresholdDaysCount) {
        LOGGER.info("Threshold is set to {}", thresholdDaysCount);
        // Calculate the date 'daysCount' days ago
        Calendar calendar = Calendar.getInstance();
        calendar.add(Calendar.DAY_OF_YEAR, -thresholdDaysCount);
        Date cutoffDate = calendar.getTime();
        String yyyyMMdd = "yyyyMMdd";
        try (Session session = KruizeHibernateUtil.getSessionFactory().openSession()) {
            List<String> tablenames = session.createNativeQuery(SELECT_ALL_KRUIZE_TABLES).getResultList();
            for (String tableName : tablenames) {   // Since tableName cannot be null, there is no need to implement null handling; it can be skipped.
                String datePart = null;
                if (tableName.startsWith(DBConstants.TABLE_NAMES.KRUIZE_RESULTS + "_")) {
                    datePart = tableName.substring((DBConstants.TABLE_NAMES.KRUIZE_RESULTS + "_").length());
                } else if (tableName.startsWith(DBConstants.TABLE_NAMES.KRUIZE_RECOMMENDATIONS + "_")) {
                    datePart = tableName.substring((DBConstants.TABLE_NAMES.KRUIZE_RECOMMENDATIONS + "_").length());
                }
                if (null != datePart) {
                    Date tableDate = new SimpleDateFormat(yyyyMMdd).parse(datePart);
                    // Compare the date part with the cutoffDate  (cutoffDate = todaysDate - thresholdDaysCount)
                    if (tableDate.after(cutoffDate)) {
                        LOGGER.debug("Table not eligible for deletion: " + tableName);
                    } else {
                        LOGGER.debug("Table found for deletion: " + tableName);
                        try {
                            Transaction tx = session.beginTransaction();
                            session.createNativeQuery("DROP TABLE " + tableName).executeUpdate();
                            tx.commit();
                        } catch (Exception ignored) {
                            LOGGER.error("Exception occurred while deleting the partition: {}", ignored.getMessage());
                        }
                    }
                }
            }
        } catch (Exception e) {
            LOGGER.error("Exception occurred while deleting the partition: {}", e.getMessage());
        }
    }

    @Override
    public void addPartitions(String tableName, String month, String year, int dayOfTheMonth, String partitionType) {
        Transaction tx = null;
        try (Session session = KruizeHibernateUtil.getSessionFactory().openSession()) {
            try {
                tx = session.beginTransaction();
                // Serialize partition DDL across all Kruize replicas; released automatically at commit/rollback.
                // Concurrent "CREATE TABLE IF NOT EXISTS ... PARTITION OF" is not race-safe in PostgreSQL.
                // A lock timeout (SQLState 55P03) throws here and is handled like any other DDL failure below.
                session.doWork(connection -> {
                    // set_config(..., true) is SET LOCAL with a bind parameter (SET itself cannot take one).
                    try (PreparedStatement timeout = connection.prepareStatement("SELECT set_config('lock_timeout', ?, true)")) {
                        timeout.setString(1, DBConstants.PARTITION_DDL.LOCK_TIMEOUT);
                        timeout.execute();
                    }
                    try (PreparedStatement lock = connection.prepareStatement("SELECT pg_advisory_xact_lock(?)")) {
                        lock.setLong(1, DBConstants.PARTITION_DDL.ADVISORY_LOCK_KEY);
                        lock.execute();
                    }
                });
                // Create a YearMonth object
                YearMonth yearMonth = YearMonth.of(Integer.parseInt(year), Integer.parseInt(month));

                // check the partition type and create corresponding query
                if (partitionType.equalsIgnoreCase(DBConstants.PARTITION_TYPES.BY_MONTH)) {
                    // Get the last day of the month
                    int lastDayOfMonth = yearMonth.lengthOfMonth();
                    IntStream.range(dayOfTheMonth, lastDayOfMonth + 1).forEach(i -> {
                        String daterange = String.format(DB_PARTITION_DATERANGE, tableName, year, month, String.format("%02d", i), tableName,
                                year, month, String.format("%02d", i), year, month, String.format("%02d", i));
                        session.createNativeQuery(daterange).executeUpdate();
                    });
                } else if (partitionType.equalsIgnoreCase(DBConstants.PARTITION_TYPES.BY_15_DAYS)) {
                    IntStream.range(1, 16).forEach(i -> {
                        String daterange = String.format(DB_PARTITION_DATERANGE, tableName, year, month, String.format("%02d", i), tableName,
                                year, month, String.format("%02d", i), year, month, String.format("%02d", i));
                        session.createNativeQuery(daterange).executeUpdate();
                    });
                } else if (partitionType.equalsIgnoreCase(DBConstants.PARTITION_TYPES.BY_DAY)) {  //ROS not calling this condition
                    String daterange = String.format(DB_PARTITION_DATERANGE, tableName, year, month, dayOfTheMonth, tableName,
                            year, month, dayOfTheMonth, year, month, dayOfTheMonth);
                    session.createNativeQuery(daterange).executeUpdate();
                } else {
                    LOGGER.error(DBConstants.DB_MESSAGES.INVALID_PARTITION_TYPE);
                    throw new Exception(DBConstants.DB_MESSAGES.INVALID_PARTITION_TYPE);
                }

                tx.commit();
            } catch (Exception ddlException) {
                // Roll back while the session is still open, so the advisory lock is released now
                // rather than when the connection is cleaned up on close / pool check-in.
                rollbackQuietly(tx);
                throw ddlException;
            }
        } catch (Exception e) {
            // Still swallowed (CreatePartition and ExperimentDBService rely on that); a lock timeout is named
            // explicitly because the row retry that follows only reports "no partition of relation".
            if (hasSqlState(e, DBConstants.SQL_STATES.LOCK_NOT_AVAILABLE)) {
                LOGGER.error("Partition DDL lock timeout after {} for {} {}-{}: {}", DBConstants.PARTITION_DDL.LOCK_TIMEOUT,
                        tableName, year, month, e.getMessage());
            } else {
                LOGGER.error("Exception occurred while adding the partition: {}", e.getMessage());
            }
        }
    }

    @Override
    public ValidationOutputData addResultsToDB(KruizeResultsEntry resultsEntry) {
        ValidationOutputData validationOutputData = new ValidationOutputData(false, null, null);
        Transaction tx = null;
        String statusValue = "failure";
        Timer.Sample timerAddResultsDB = Timer.start(MetricsConfig.meterRegistry());
        try (Session session = KruizeHibernateUtil.getSessionFactory().openSession()) {
            try {
                tx = session.beginTransaction();
                session.persist(resultsEntry);
                tx.commit();
                validationOutputData.setSuccess(true);
                statusValue = "success";
            } catch (PersistenceException ex) {
                if (ex.getCause() instanceof org.hibernate.exception.ConstraintViolationException) {
                    validationOutputData.setSuccess(false);
                    validationOutputData.setMessage(
                            String.format(DBConstants.DB_MESSAGES.RECORD_ALREADY_EXISTS, resultsEntry.getExperiment_name(),
                                    resultsEntry.getInterval_start_time(), resultsEntry.getInterval_end_time())
                    );
                } else {
                    throw new Exception(ex.getMessage());
                }
            } catch (Exception e) {
                LOGGER.error("Not able to save experiment due to {}", e.getMessage());
                if (tx != null) tx.rollback();
                e.printStackTrace();
                validationOutputData.setSuccess(false);
                validationOutputData.setMessage(e.getMessage());
                //todo save error to API_ERROR_LOG
            }
        } catch (Exception e) {
            LOGGER.error("Not able to save experiment due to {}", e.getMessage());
        } finally {
            if (null != timerAddResultsDB) {
                MetricsConfig.timerAddResultsDB = MetricsConfig.timerBAddResultsDB.tag("status", statusValue).register(MetricsConfig.meterRegistry());
                timerAddResultsDB.stop(MetricsConfig.timerAddResultsDB);
            }
        }
        return validationOutputData;
    }


    @Override
    public List<KruizeResultsEntry> addToDBAndFetchFailedResults(List<KruizeResultsEntry> kruizeResultsEntries) {
        List<KruizeResultsEntry> failedResultsEntries = new ArrayList<>();
        String statusValue = "failure";
        Timer.Sample timerAddBulkResultsDB = Timer.start(MetricsConfig.meterRegistry());
        try {
            // Happy path: one transaction for the whole request (bounded by bulk_update_results_limit).
            BatchFailure batchFailure = persistResultsBatch(kruizeResultsEntries);
            if (null != batchFailure) {
                if (!batchFailure.atCommit() && isConnectionFailure(batchFailure.cause())) {
                    // DB unavailable: a per-row pass would only add up to N more doomed attempts.
                    throw batchFailure.cause();
                }
                // Batch was rolled back (or its commit outcome is unknown); its session is closed.
                failedResultsEntries.addAll(persistResultsPerRow(kruizeResultsEntries, batchFailure.atCommit()));
            }
            statusValue = "success";
        } catch (Exception e) {
            // Reached when the batch session cannot be opened or the DB connection is lost before
            // commit; nothing was committed in that case, so every row is reported as failed.
            LOGGER.error("Not able to save experiment due to {}", e.getMessage());
            failedResultsEntries.clear();
            failedResultsEntries.addAll(kruizeResultsEntries);
            String reason = errorMessage(e);
            failedResultsEntries.forEach((entry) -> {
                entry.setErrorReasons(List.of(reason));
            });
        } finally {
            if (null != timerAddBulkResultsDB) {
                MetricsConfig.timerAddBulkResultsDB = MetricsConfig.timerBAddBulkResultsDB.tag("status", statusValue).register(MetricsConfig.meterRegistry());
                timerAddBulkResultsDB.stop(MetricsConfig.timerAddBulkResultsDB);
            }
        }
        return failedResultsEntries;
    }

    /**
     * Why the batch did not commit. atCommit means flush succeeded and commit() threw (outcome unknown):
     * the per-row pass then still runs even for a connection error, since the DB may be reachable again,
     * and a duplicate in that pass is reconciled against the stored payload.
     */
    private record BatchFailure(Exception cause, boolean atCommit) {
    }

    /**
     * Persist all rows in one session and one transaction.
     *
     * @return null when the batch committed (a later close() failure does not change that);
     * otherwise the failure. The session is closed either way, so the caller must not reuse it.
     */
    private BatchFailure persistResultsBatch(List<KruizeResultsEntry> kruizeResultsEntries) {
        Session session = KruizeHibernateUtil.getSessionFactory().openSession();
        Transaction tx = null;
        boolean flushed = false;
        try {
            tx = session.beginTransaction();
            for (KruizeResultsEntry entry : kruizeResultsEntries) {
                session.persist(entry);
            }
            session.flush();
            flushed = true;
            tx.commit();
            return null;
        } catch (Exception batchException) {
            // PostgreSQL aborts the txn after any statement error; caller falls back to per-row.
            LOGGER.debug("Bulk insert failed, falling back to per-row commits: {}", batchException.getMessage());
            rollbackQuietly(tx);
            return new BatchFailure(batchException, flushed);
        } finally {
            closeQuietly(session);
        }
    }

    /**
     * Persist results one row / one transaction / one fresh session, so duplicate-key and other
     * row-level failures are reported without affecting successful siblings. A failed row's
     * transaction is rolled back (never committed) and its session is discarded, as Hibernate
     * requires after a persistence exception. Never throws: every failure is recorded per row.
     *
     * @param batchAtCommit the batch flushed and only its commit() threw, so it may have been stored:
     *                      a duplicate is then looked up and counted as stored only if the stored
     *                      row carries this entry's payload. No lookup runs in any other case.
     */
    private List<KruizeResultsEntry> persistResultsPerRow(List<KruizeResultsEntry> kruizeResultsEntries, boolean batchAtCommit) {
        List<KruizeResultsEntry> failedResultsEntries = new ArrayList<>();
        for (int i = 0; i < kruizeResultsEntries.size(); i++) {
            KruizeResultsEntry entry = kruizeResultsEntries.get(i);
            try {
                Exception failure = persistSingleResult(entry);
                if (null != failure && isMissingPartition(failure)) {
                    LOGGER.debug(DBConstants.DB_MESSAGES.CREATE_PARTITION_RETRY);
                    synchronized (PARTITION_CREATION_LOCK) {
                        createPartitions(entry);
                    }
                    failure = persistSingleResult(entry);
                }
                if (null == failure) {
                    continue;
                }
                if (isConnectionFailure(failure)) {
                    // DB went away mid-fallback: fail this row and the rest instead of retrying each one.
                    LOGGER.error("Per-row insert lost the DB connection, failing remaining rows: {}", failure.getMessage());
                    if (batchAtCommit) {
                        LOGGER.error("Batch commit outcome unknown for {} remaining row(s) from {} {}; they are reported failed, "
                                        + "and a retry is safe (stored rows return RESULTS_ALREADY_EXISTS)",
                                kruizeResultsEntries.size() - i, entry.getExperiment_name(), entry.getInterval_end_time());
                    }
                    String reason = errorMessage(failure);
                    for (KruizeResultsEntry remaining : kruizeResultsEntries.subList(i, kruizeResultsEntries.size())) {
                        remaining.setErrorReasons(List.of(reason));
                        failedResultsEntries.add(remaining);
                    }
                    break;
                }
                if (batchAtCommit && isDuplicate(failure) && isStoredAsSubmitted(entry)) {
                    LOGGER.debug("Row stored by the batch commit: {} {}", entry.getExperiment_name(), entry.getInterval_end_time());
                    continue;
                }
                entry.setErrorReasons(List.of(rowErrorReason(failure)));
                failedResultsEntries.add(entry);
            } catch (RuntimeException unexpected) {
                // Keep the "never throws" contract: an unexpected error fails this row only, so rows
                // already committed are not re-reported as failed by the caller's catch-all.
                LOGGER.error("Unexpected error while storing result {} {}", entry.getExperiment_name(),
                        entry.getInterval_end_time(), unexpected);
                if (!failedResultsEntries.contains(entry)) {
                    entry.setErrorReasons(List.of(errorMessage(unexpected)));
                    failedResultsEntries.add(entry);
                }
            }
        }
        return failedResultsEntries;
    }

    /**
     * Insert one row in its own session and transaction.
     *
     * @return null on commit (a later close() failure does not change that), otherwise the
     * exception (the transaction has been rolled back). If commit() itself threw after a
     * successful flush, the row is looked up once and counted as stored only when it is there
     * with this entry's payload; no extra query runs on any other path.
     */
    private Exception persistSingleResult(KruizeResultsEntry entry) {
        Session session;
        try {
            session = KruizeHibernateUtil.getSessionFactory().openSession();
        } catch (Exception openException) {
            return openException;
        }
        Transaction tx = null;
        boolean flushed = false;
        Exception failure;
        try {
            tx = session.beginTransaction();
            session.persist(entry);
            session.flush();
            flushed = true;
            tx.commit();
            return null;
        } catch (Exception e) {
            rollbackQuietly(tx);
            failure = e;
        } finally {
            closeQuietly(session);
        }
        if (flushed && isStoredAsSubmitted(entry)) {
            LOGGER.warn("Commit reported an error but the row is stored: {} {}", entry.getExperiment_name(), entry.getInterval_end_time());
            return null;
        }
        return failure;
    }

    /** Fresh-session lookup by primary key; true only if the stored row carries this entry's data. */
    private static boolean isStoredAsSubmitted(KruizeResultsEntry entry) {
        try (Session session = KruizeHibernateUtil.getSessionFactory().openSession()) {
            List<KruizeResultsEntry> stored = session.createQuery(SELECT_FROM_RESULTS_BY_EXP_NAME_AND_END_TIME, KruizeResultsEntry.class)
                    .setParameter(KruizeConstants.JSONKeys.EXPERIMENT_NAME, entry.getExperiment_name())
                    .setParameter(KruizeConstants.JSONKeys.INTERVAL_END_TIME, entry.getInterval_end_time())
                    .getResultList();
            return stored.size() == 1 && samePayload(stored.get(0), entry);
        } catch (Exception lookupEx) {
            LOGGER.warn("Could not verify the outcome of a failed commit: {}", lookupEx.getMessage());
            return false;
        }
    }

    /** Non-key columns of kruize_results; JSON numbers compare by value so jsonb round-trips match. */
    private static boolean samePayload(KruizeResultsEntry stored, KruizeResultsEntry submitted) {
        return Objects.equals(stored.getVersion(), submitted.getVersion())
                && Objects.equals(stored.getCluster_name(), submitted.getCluster_name())
                && sameInstant(stored.getInterval_start_time(), submitted.getInterval_start_time())
                && Double.compare(stored.getDuration_minutes(), submitted.getDuration_minutes()) == 0
                && sameJson(stored.getExtended_data(), submitted.getExtended_data())
                && sameJson(stored.getMeta_data(), submitted.getMeta_data());
    }

    /** Equal at the column's precision: timestamp(6) keeps microseconds and pgjdbc rounds nanos half-up. */
    private static boolean sameInstant(Timestamp a, Timestamp b) {
        return (null == a || null == b) ? a == b : toMicros(a) == toMicros(b);
    }

    private static long toMicros(Timestamp t) {
        return Math.floorDiv(t.getTime(), 1000L) * 1_000_000L + Math.round(t.getNanos() / 1000.0);
    }

    private static boolean sameJson(JsonNode a, JsonNode b) {
        if (null == a || a.isNull() || null == b || b.isNull()) {
            return (null == a || a.isNull()) && (null == b || b.isNull());
        }
        return a.equals(JSON_VALUE_COMPARATOR, b);
    }

    private static final Comparator<JsonNode> JSON_VALUE_COMPARATOR = (x, y) -> {
        if (x.isNumber() && y.isNumber()) {
            if (isNonFinite(x) || isNonFinite(y)) {
                return x.equals(y) ? 0 : 1;   // decimalValue() throws for NaN/Infinity
            }
            return x.decimalValue().compareTo(y.decimalValue());
        }
        return x.equals(y) ? 0 : 1;
    };

    private static boolean isNonFinite(JsonNode n) {
        return (n.isDouble() || n.isFloat()) && !Double.isFinite(n.doubleValue());
    }

    private static void rollbackQuietly(Transaction tx) {
        if (null == tx) {
            return;
        }
        try {
            TransactionStatus status = tx.getStatus();
            if (null != status && status.canRollback()) {
                tx.rollback();
            }
        } catch (Exception rollbackEx) {
            LOGGER.error("Rollback failed after results insert error: {}", rollbackEx.getMessage());
        }
    }

    /** close() runs after commit/rollback; its failure must not replace the transaction outcome. */
    private static void closeQuietly(Session session) {
        try {
            session.close();
        } catch (Exception closeEx) {
            LOGGER.warn("Session close failed after results insert: {}", closeEx.getMessage());
        }
    }

    /**
     * Root DB message for a persistence failure.
     * Hibernate 6.1 : PSQLException is wrapped in PersistenceException as ConstraintViolationException when partitions are missing
     * Hibernate 6.6 : PSQLException is wrapped in PersistenceException when partitions are missing
     */
    private static String persistenceMessage(Exception e) {
        String message;
        Throwable cause = e.getCause();
        if (null != cause) {
            if (cause instanceof ConstraintViolationException) {
                Throwable rootCause = cause.getCause();
                message = (null != rootCause ? rootCause.getMessage() : cause.getMessage());
            } else {
                message = cause.getMessage();
            }
        } else {
            message = e.getMessage();
        }
        return (null == message) ? "" : message;
    }

    private static boolean isMissingPartition(Exception e) {
        return (e instanceof PersistenceException)
                && persistenceMessage(e).contains(DBConstants.DB_MESSAGES.NO_PARTITION_RELATION);
    }

    /** Same error reasons the per-row path has always reported, never null. */
    private static String rowErrorReason(Exception e) {
        if (isDuplicate(e)) {
            return AnalyzerErrorConstants.APIErrors.updateResultsAPI.RESULTS_ALREADY_EXISTS;
        }
        return errorMessage(e);
    }

    /** Non-null reason for List.of(): the message, or a generic reason (class and trace logged server-side only). */
    private static String errorMessage(Exception e) {
        String message = e.getMessage();
        if (null == message || message.isBlank()) {
            LOGGER.error("Results insert failed with {} and no message", e.getClass().getName(), e);
            return AnalyzerErrorConstants.APIErrors.updateResultsAPI.GENERIC_STORE_FAILURE;
        }
        return message;
    }

    private static boolean hasSqlState(Throwable e, String sqlState) {
        int depth = 0;
        for (Throwable t = e; null != t && depth++ < DBConstants.DB_LIMITS.MAX_CAUSE_DEPTH; t = t.getCause()) {
            if ((t instanceof SQLException sqlException && sqlState.equals(sqlException.getSQLState()))
                    || (t instanceof JDBCException jdbcException && sqlState.equals(jdbcException.getSQLState()))) {
                return true;
            }
        }
        return false;
    }

    /**
     * Existing key: unique violation from PostgreSQL, or Hibernate rejecting the row before the
     * INSERT (6.6 persist() of an assigned id that is already in the DB is "detached entity
     * passed to persist", surfaced as EntityExistsException).
     */
    private static boolean isDuplicate(Throwable e) {
        int depth = 0;
        for (Throwable t = e; null != t && depth++ < DBConstants.DB_LIMITS.MAX_CAUSE_DEPTH; t = t.getCause()) {
            if (t instanceof EntityExistsException || t instanceof NonUniqueObjectException
                    || t instanceof PersistentObjectException) {
                return true;
            }
            if (t instanceof SQLException sqlException && DBConstants.SQL_STATES.UNIQUE_VIOLATION.equals(sqlException.getSQLState())) {
                return true;
            }
            String message = t.getMessage();
            if (null != message && (message.contains(DUPLICATE_KEY) || message.contains(DUPLICATE_KEY_ALT))) {
                return true;
            }
        }
        return false;
    }

    /** DB unreachable or refusing connections, as opposed to a problem with one row. */
    private static boolean isConnectionFailure(Throwable e) {
        int depth = 0;
        for (Throwable t = e; null != t && depth++ < DBConstants.DB_LIMITS.MAX_CAUSE_DEPTH; t = t.getCause()) {
            if (t instanceof JDBCConnectionException || t instanceof SQLTransientConnectionException
                    || t instanceof SQLNonTransientConnectionException) {
                return true;
            }
            if (t instanceof SQLException sqlException && null != sqlException.getSQLState()) {
                String state = sqlException.getSQLState();
                // 08xxx connection exception, 53300 too_many_connections, 57P0x server shutting down / not accepting
                if (state.startsWith("08") || state.equals("53300") || state.startsWith("57P0")) {
                    return true;
                }
            }
            if (t instanceof JDBCException && null != t.getMessage()
                    && t.getMessage().contains(UNABLE_TO_ACQUIRE_CONNECTION)) {
                return true;
            }
        }
        return false;
    }

    private void createPartitions(KruizeResultsEntry entry) {
        try {
            LocalDateTime localDateTime = entry.getInterval_end_time().toLocalDateTime();
            LocalDateTime newDateTime;
            int dayOfTheMonth = localDateTime.getDayOfMonth();
            // Subtract 15 days from the current date
            newDateTime = localDateTime.minus(DBConstants.PARTITION_TYPES.LAST_N_DAYS, ChronoUnit.DAYS);
            // Check if the start date is not within the same month and adjust the date accordingly
            if (newDateTime.getMonth() != localDateTime.getMonth()) {
                newDateTime = localDateTime.minusDays(DBConstants.PARTITION_TYPES.LAST_N_DAYS);
                LOGGER.debug("newDateTime: {}", newDateTime);
            }
            // create partition for the previous 15 days
            addPartitions(DBConstants.TABLE_NAMES.KRUIZE_RESULTS, String.format("%02d", newDateTime.getMonthValue()), String.valueOf(newDateTime.getYear()), newDateTime.getDayOfMonth(), DBConstants.PARTITION_TYPES.BY_MONTH);
            addPartitions(DBConstants.TABLE_NAMES.KRUIZE_RECOMMENDATIONS, String.format("%02d", newDateTime.getMonthValue()), String.valueOf(newDateTime.getYear()), newDateTime.getDayOfMonth(), DBConstants.PARTITION_TYPES.BY_MONTH);

            // check the dayOfTheMonth and create partitions accordingly
            if (dayOfTheMonth < DBConstants.PARTITION_TYPES.PARTITION_DAY) {
                addPartitions(DBConstants.TABLE_NAMES.KRUIZE_RESULTS, String.format("%02d", localDateTime.getMonthValue()), String.valueOf(localDateTime.getYear()), 1, DBConstants.PARTITION_TYPES.BY_MONTH);
                addPartitions(DBConstants.TABLE_NAMES.KRUIZE_RECOMMENDATIONS, String.format("%02d", localDateTime.getMonthValue()), String.valueOf(localDateTime.getYear()), 1, DBConstants.PARTITION_TYPES.BY_MONTH);
            } else {
                // create the partitions for the rest of the days for the current month
                // Fixing the partition type to 'by_month'
                addPartitions(DBConstants.TABLE_NAMES.KRUIZE_RESULTS, String.format("%02d", localDateTime.getMonthValue()), String.valueOf(localDateTime.getYear()), dayOfTheMonth, DBConstants.PARTITION_TYPES.BY_MONTH);
                addPartitions(DBConstants.TABLE_NAMES.KRUIZE_RECOMMENDATIONS, String.format("%02d", localDateTime.getMonthValue()), String.valueOf(localDateTime.getYear()), dayOfTheMonth, DBConstants.PARTITION_TYPES.BY_MONTH);

                // create the partitions for the next month
                YearMonth yearMonth = buildDateForNextMonth(YearMonth.of(localDateTime.getYear(), localDateTime.getMonthValue()));
                addPartitions(DBConstants.TABLE_NAMES.KRUIZE_RESULTS, String.format("%02d", yearMonth.getMonthValue()), String.valueOf(yearMonth.getYear()), 1, DBConstants.PARTITION_TYPES.BY_MONTH);
                addPartitions(DBConstants.TABLE_NAMES.KRUIZE_RECOMMENDATIONS, String.format("%02d", yearMonth.getMonthValue()), String.valueOf(yearMonth.getYear()), 1, DBConstants.PARTITION_TYPES.BY_MONTH);
            }
        } catch (Exception e) {
            LOGGER.error("Error occurred while creating partitions: ");
            e.printStackTrace();
        }
    }

    @Override
    public ValidationOutputData addRecommendationToDB(KruizeRecommendationEntry recommendationEntry) {
        ValidationOutputData validationOutputData = new ValidationOutputData(false, null, null);
        Transaction tx = null;
        String statusValue = "failure";
        Timer.Sample timerAddRecDB = Timer.start(MetricsConfig.meterRegistry());
        try (Session session = KruizeHibernateUtil.getSessionFactory().openSession()) {
            try {
                tx = session.beginTransaction();
                String extendedData = recommendationEntry.getExtended_data() == null
                        ? null
                        : recommendationEntry.getExtended_data().toString();
                session.createNativeQuery(UPSERT_KRUIZE_RECOMMENDATION)
                        .setParameter("version", recommendationEntry.getVersion(), String.class)
                        .setParameter("experimentName", recommendationEntry.getExperiment_name(), String.class)
                        .setParameter("clusterName", recommendationEntry.getCluster_name(), String.class)
                        .setParameter("intervalEndTime", recommendationEntry.getInterval_end_time(), Timestamp.class)
                        .setParameter("extendedData", extendedData, String.class)
                        .executeUpdate();
                tx.commit();
                validationOutputData.setSuccess(true);
                statusValue = "success";
            } catch (Exception e) {
                LOGGER.error("Not able to save recommendation due to {}", e.getMessage());
                if (tx != null) tx.rollback();
                e.printStackTrace();
                validationOutputData.setSuccess(false);
                validationOutputData.setMessage(e.getMessage());
                //todo save error to API_ERROR_LOG
            }
        } catch (Exception e) {
            LOGGER.error("Not able to save recommendation due to {}", e.getMessage());
        } finally {
            if (null != timerAddRecDB) {
                MetricsConfig.timerAddRecDB = MetricsConfig.timerBAddRecDB.tag("status", statusValue).register(MetricsConfig.meterRegistry());
                timerAddRecDB.stop(MetricsConfig.timerAddRecDB);
            }
        }
        return validationOutputData;
    }

    @Override
    public ValidationOutputData addRecommendationToDB(KruizeLMRecommendationEntry recommendationEntry) {
        ValidationOutputData validationOutputData = new ValidationOutputData(false, null, null);
        Transaction tx = null;
        String statusValue = "failure";
        Timer.Sample timerAddRecDB = Timer.start(MetricsConfig.meterRegistry());
        try (Session session = KruizeHibernateUtil.getSessionFactory().openSession()) {
            try {
                KruizeLMRecommendationEntry existingRecommendationEntry = loadLMRecommendationsByExperimentNameAndDate(recommendationEntry.getExperiment_name(), recommendationEntry.getCluster_name(), recommendationEntry.getInterval_end_time());
                if (null == existingRecommendationEntry) {
                    tx = session.beginTransaction();
                    session.persist(recommendationEntry);
                    tx.commit();
                    validationOutputData.setSuccess(true);
                    statusValue = "success";
                } else {
                    tx = session.beginTransaction();
                    existingRecommendationEntry.setExtended_data(recommendationEntry.getExtended_data());
                    session.merge(existingRecommendationEntry);
                    tx.commit();
                    validationOutputData.setSuccess(true);
                    statusValue = "success";
                }
            } catch (Exception e) {
                LOGGER.error("Not able to save recommendation due to {}", e.getMessage());
                if (tx != null) tx.rollback();
                e.printStackTrace();
                validationOutputData.setSuccess(false);
                validationOutputData.setMessage(e.getMessage());
                //todo save error to API_ERROR_LOG
            }
        } catch (Exception e) {
            LOGGER.error("Not able to save recommendation due to {}", e.getMessage());
        } finally {
            if (null != timerAddRecDB) {
                MetricsConfig.timerAddRecDB = MetricsConfig.timerBAddRecDB.tag("status", statusValue).register(MetricsConfig.meterRegistry());
                timerAddRecDB.stop(MetricsConfig.timerAddRecDB);
            }
        }
        return validationOutputData;
    }

    @Override
    public ValidationOutputData addPerformanceProfileToDB(KruizePerformanceProfileEntry kruizePerformanceProfileEntry) {
        ValidationOutputData validationOutputData = new ValidationOutputData(false, null, null);
        String statusValue = "failure";
        Timer.Sample timerAddPerfProfileDB = Timer.start(MetricsConfig.meterRegistry());
        Transaction tx = null;
        try (Session session = KruizeHibernateUtil.getSessionFactory().openSession()) {
            try {
                tx = session.beginTransaction();
                session.persist(kruizePerformanceProfileEntry);
                tx.commit();
                validationOutputData.setSuccess(true);
                statusValue = "success";
            } catch (HibernateException e) {
                LOGGER.error("Not able to save performance profile due to {}", e.getMessage());
                if (tx != null) tx.rollback();
                e.printStackTrace();
                validationOutputData.setSuccess(false);
                validationOutputData.setMessage(e.getMessage());
                //todo save error to API_ERROR_LOG
            }
        } catch (Exception e) {
            LOGGER.error("Not able to save performance profile due to {}", e.getMessage());
            validationOutputData.setMessage(e.getMessage());
        } finally {
            if (null != timerAddPerfProfileDB) {
                MetricsConfig.timerAddPerfProfileDB = MetricsConfig.timerBAddPerfProfileDB.tag("status", statusValue).register(MetricsConfig.meterRegistry());
                timerAddPerfProfileDB.stop(MetricsConfig.timerAddPerfProfileDB);
            }
        }
        return validationOutputData;
    }

    /**
     * @param kruizePerformanceProfileEntry
     * @return
     */
    @Override
    public ValidationOutputData updatePerformanceProfileInDB(KruizePerformanceProfileEntry kruizePerformanceProfileEntry) {
        ValidationOutputData validationOutputData = new ValidationOutputData(false, null, null);
        String statusValue = "failure";
        Timer.Sample timerUpdatePerfProfileDB = Timer.start(MetricsConfig.meterRegistry());
        Transaction tx = null;
        try (Session session = KruizeHibernateUtil.getSessionFactory().openSession()) {
            try {
                tx = session.beginTransaction();
                // Overwrites all the values in the DB with this entry
                session.merge(kruizePerformanceProfileEntry);

                tx.commit();
                validationOutputData.setSuccess(true);
                statusValue = "success";
            } catch (HibernateException e) {
                LOGGER.error("Not able to update performance profile due to {}", e.getMessage());
                if (tx != null) tx.rollback();
                e.printStackTrace();
                validationOutputData.setSuccess(false);
                validationOutputData.setMessage(e.getMessage());
            }
        } catch (Exception e) {
            LOGGER.error("Not able to update performance profile due to {}", e.getMessage());
            validationOutputData.setMessage(e.getMessage());
        } finally {
            if (null != timerUpdatePerfProfileDB) {
                MetricsConfig.timerUpdatePerfProfile = MetricsConfig.timerBUpdatePerfProfileDB.tag("status", statusValue).register(MetricsConfig.meterRegistry());
                timerUpdatePerfProfileDB.stop(MetricsConfig.timerUpdatePerfProfile);
            }
        }
        return validationOutputData;
    }

    /**
     * Checks whether the exception is caused by a unique or primary key constraint violation
     * (SQLState 23505), directly or through one of its causes.
     */
    static boolean isUniqueViolation(Throwable throwable) {
        for (Throwable t = throwable; null != t; t = (t.getCause() == t ? null : t.getCause())) {
            if (t instanceof ConstraintViolationException cve) {
                java.sql.SQLException sqlEx = cve.getSQLException();
                if (null != sqlEx && "23505".equals(sqlEx.getSQLState())) {
                    return true;
                }
            }
            if (t instanceof java.sql.SQLException && "23505".equals(((java.sql.SQLException) t).getSQLState())) {
                return true;
            }
        }
        return false;
    }

    /**
     * Adds MetricProfile to database
     *
     * @param kruizeMetricProfileEntry Metric Profile Database object to be added
     * @return validationOutputData contains the status of the DB insert operation
     */
    public ValidationOutputData addMetricProfileToDB(KruizeMetricProfileEntry kruizeMetricProfileEntry) {
        ValidationOutputData validationOutputData = new ValidationOutputData(false, null, null);
        String statusValue = "failure";
        Timer.Sample timerAddMetricProfileDB = Timer.start(MetricsConfig.meterRegistry());
        Transaction tx = null;
        try (Session session = KruizeHibernateUtil.getSessionFactory().openSession()) {
            try {
                tx = session.beginTransaction();
                session.persist(kruizeMetricProfileEntry);
                tx.commit();
                validationOutputData.setSuccess(true);
                statusValue = "success";
            } catch (HibernateException e) {
                LOGGER.error("Not able to save metric profile due to {}", e.getMessage());
                if (tx != null) tx.rollback();
                e.printStackTrace();
                validationOutputData.setSuccess(false);
                validationOutputData.setMessage(e.getMessage());
                // a unique/primary key violation means the profile already exists (conflict), anything else is a server error
                validationOutputData.setErrorCode(isUniqueViolation(e)
                        ? HttpServletResponse.SC_CONFLICT : HttpServletResponse.SC_INTERNAL_SERVER_ERROR);
                //todo save error to API_ERROR_LOG
            }
        } catch (Exception e) {
            LOGGER.error("Not able to save metric profile due to {}", e.getMessage());
            validationOutputData.setMessage(e.getMessage());
            validationOutputData.setErrorCode(HttpServletResponse.SC_INTERNAL_SERVER_ERROR);
        }
        return validationOutputData;
    }

    /**
     * Add MetadataProfile to database
     *
     * @param kruizeMetadataProfileEntry Metadata Profile Database object to be added
     * @return validationOutputData contains the status of the DB insert operation
     */
    @Override
    public ValidationOutputData addMetadataProfileToDB(KruizeLMMetadataProfileEntry kruizeMetadataProfileEntry) {
        ValidationOutputData validationOutputData = new ValidationOutputData(false, null, null);
        String statusValue = "failure";
        Timer.Sample timerAddMetadataProfileDB = Timer.start(MetricsConfig.meterRegistry());
        Transaction tx = null;
        try (Session session = KruizeHibernateUtil.getSessionFactory().openSession()) {
            try {
                tx = session.beginTransaction();
                session.persist(kruizeMetadataProfileEntry);
                tx.commit();
                validationOutputData.setSuccess(true);
            } catch (HibernateException e) {
                LOGGER.error("Not able to save metadata profile due to {}", e.getMessage());
                if (tx != null) tx.rollback();
                e.printStackTrace();
                validationOutputData.setSuccess(false);
                validationOutputData.setMessage(e.getMessage());
            }
        } catch (Exception e) {
            LOGGER.error("Not able to save metadata profile source due to {}", e.getMessage());
            validationOutputData.setMessage(e.getMessage());
        } finally {
            if (null != timerAddMetadataProfileDB) {
                MetricsConfig.timerAddMetadataProfileDB = MetricsConfig.timerBAddMetadataProfileDB.tag("status", statusValue).register(MetricsConfig.meterRegistry());
                timerAddMetadataProfileDB.stop(MetricsConfig.timerAddMetadataProfileDB);
            }
        }

        return validationOutputData;
    }


    /**
     * Update MetadataProfile in database
     *
     * @param kruizeMetadataProfileEntry Metadata Profile Database object to be updated
     * @return validationOutputData contains the status of the DB update operation
     */
    public ValidationOutputData updateMetadataProfileToDB(KruizeLMMetadataProfileEntry kruizeMetadataProfileEntry) {
        ValidationOutputData validationOutputData = new ValidationOutputData(false, null, null);
        String statusValue = "failure";
        Timer.Sample timerUpdateMetadataProfileDB = Timer.start(MetricsConfig.meterRegistry());
        Transaction tx = null;
        try (Session session = KruizeHibernateUtil.getSessionFactory().openSession()) {
            try {
                tx = session.beginTransaction();
                Query query = session.createQuery(UPDATE_METADATA_PROFILE_TO_DB, null);
                query.setParameter(AnalyzerConstants.MetadataProfileConstants.METADATA_PROFILE_NAME_PARAMETER, kruizeMetadataProfileEntry.getMetadata().get("name").asText());
                query.setParameter(AnalyzerConstants.API_VERSION, kruizeMetadataProfileEntry.getApi_version());
                query.setParameter(AnalyzerConstants.KIND, kruizeMetadataProfileEntry.getKind());
                query.setParameter(AnalyzerConstants.MetadataProfileConstants.METADATA, kruizeMetadataProfileEntry.getMetadata());
                query.setParameter(AnalyzerConstants.MetadataProfileConstants.METADATA_PROFILE_NAME, kruizeMetadataProfileEntry.getMetadata().get("name").asText());
                query.setParameter(AnalyzerConstants.MetadataProfileConstants.PROFILE_VERSION, kruizeMetadataProfileEntry.getProfile_version());
                query.setParameter(AnalyzerConstants.MetadataProfileConstants.K8STYPE, kruizeMetadataProfileEntry.getK8s_type());
                query.setParameter(AnalyzerConstants.MetadataProfileConstants.DATASOURCE, kruizeMetadataProfileEntry.getDatasource());
                query.setParameter(AnalyzerConstants.MetadataProfileConstants.QUERY_VARIABLES, kruizeMetadataProfileEntry.getQuery_variables());

                int updatedCount = query.executeUpdate();
                if (updatedCount == 0) {
                    validationOutputData.setSuccess(false);
                    validationOutputData.setMessage(AnalyzerErrorConstants.APIErrors.UpdateMetadataProfileAPI.UPDATE_METADATA_PROFILE_ENTRY_NOT_FOUND_WITH_NAME + kruizeMetadataProfileEntry.getMetadata().get("name").asText());
                }
                tx.commit();
                validationOutputData.setSuccess(true);
            } catch (HibernateException e) {
                LOGGER.error(AnalyzerErrorConstants.APIErrors.UpdateMetadataProfileAPI.UPDATE_METADATA_PROFILE_ERROR, e.getMessage());
                if (tx != null) tx.rollback();
                e.printStackTrace();
                validationOutputData.setSuccess(false);
                validationOutputData.setMessage(e.getMessage());
            }
        } catch (Exception e) {
            LOGGER.error(AnalyzerErrorConstants.APIErrors.UpdateMetadataProfileAPI.UPDATE_METADATA_PROFILE_ERROR, e.getMessage());
            validationOutputData.setMessage(e.getMessage());
        } finally {
            if (null != timerUpdateMetadataProfileDB) {
                MetricsConfig.timerUpdateMetadataProfileDB = MetricsConfig.timerBUpdateMetadataProfileDB.tag("status", statusValue).register(MetricsConfig.meterRegistry());
                timerUpdateMetadataProfileDB.stop(MetricsConfig.timerUpdateMetadataProfileDB);
            }
        }
        return validationOutputData;
    }

    /**
     * Add Layer to database
     *
     * @param kruizeLayerEntry Layer Database object to be added
     * @return validationOutputData contains the status of the DB insert operation
     */
    @Override
    public ValidationOutputData addLayerToDB(KruizeLMLayerEntry kruizeLayerEntry) {
        ValidationOutputData validationOutputData = new ValidationOutputData(false, null, null);
        String statusValue = "failure";
        Timer.Sample timerAddLayerDB = Timer.start(MetricsConfig.meterRegistry());
        Transaction tx = null;
        try (Session session = KruizeHibernateUtil.getSessionFactory().openSession()) {
            tx = session.beginTransaction();
            session.persist(kruizeLayerEntry);
            tx.commit();
            validationOutputData.setSuccess(true);
            statusValue = "success";
        } catch (HibernateException e) {
            LOGGER.error("Not able to save layer due to: {}", e.getMessage(), e);
            if (tx != null && tx.isActive()) tx.rollback();
            e.printStackTrace();
            validationOutputData.setSuccess(false);
            validationOutputData.setMessage(e.getMessage());
        } catch (Exception e) {
            LOGGER.error("Not able to save layer due to: {}", e.getMessage(), e);
            validationOutputData.setMessage(e.getMessage());
        } finally {
            if (null != timerAddLayerDB) {
                MetricsConfig.timerAddLayerDB = MetricsConfig.timerBAddLayerDB.tag("status", statusValue).register(MetricsConfig.meterRegistry());
                timerAddLayerDB.stop(MetricsConfig.timerAddLayerDB);
            }
        }

        return validationOutputData;
    }

    /**
     * @param kruizeDataSourceEntry
     * @param validationOutputData
     * @return validationOutputData contains the status of the DB insert operation
     */
    @Override
    public ValidationOutputData addDataSourceToDB(KruizeDataSourceEntry kruizeDataSourceEntry, ValidationOutputData validationOutputData) {
        Transaction tx = null;
        try (Session session = KruizeHibernateUtil.getSessionFactory().openSession()) {
            try {
                tx = session.beginTransaction();
                KruizeAuthenticationEntry kruizeAuthenticationEntry = session.get(KruizeAuthenticationEntry.class, validationOutputData.getAuthEntryId());
                kruizeDataSourceEntry.setKruizeAuthenticationEntry(kruizeAuthenticationEntry);
                session.persist(kruizeDataSourceEntry);
                tx.commit();
                validationOutputData.setSuccess(true);
            } catch (HibernateException e) {
                LOGGER.error("Not able to save data source due to {}", e.getMessage());
                if (tx != null) tx.rollback();
                e.printStackTrace();
                validationOutputData.setSuccess(false);
                validationOutputData.setMessage(e.getMessage());
                //todo save error to API_ERROR_LOG
            }
        } catch (Exception e) {
            LOGGER.error("Not able to save data source due to {}", e.getMessage());
            validationOutputData.setMessage(e.getMessage());
        }
        return validationOutputData;
    }

    /**
     * @param kruizeDSMetadataEntry
     * @return
     */
    @Override
    public ValidationOutputData addMetadataToDB(KruizeDSMetadataEntry kruizeDSMetadataEntry) {
        ValidationOutputData validationOutputData = new ValidationOutputData(false, null, null);
        Transaction tx = null;
        try (Session session = KruizeHibernateUtil.getSessionFactory().openSession()) {
            try {
                tx = session.beginTransaction();
                session.persist(kruizeDSMetadataEntry);
                tx.commit();
                validationOutputData.setSuccess(true);
            } catch (HibernateException e) {
                LOGGER.error("Not able to save metadata due to {}", e.getMessage());
                if (tx != null) tx.rollback();
                e.printStackTrace();
                validationOutputData.setSuccess(false);
                validationOutputData.setMessage(e.getMessage());
                //todo save error to API_ERROR_LOG
            }
        } catch (Exception e) {
            LOGGER.error("Not able to save metadata source due to {}", e.getMessage());
            validationOutputData.setMessage(e.getMessage());
        }
        return validationOutputData;
    }

    /**
     * @param kruizeAuthenticationEntry
     * @return
     */
    @Override
    public ValidationOutputData addAuthenticationDetailsToDB(KruizeAuthenticationEntry kruizeAuthenticationEntry) {
        LOGGER.info("kruizeAuthenticationEntry: {}", kruizeAuthenticationEntry);
        ValidationOutputData validationOutputData = new ValidationOutputData(false, null, null);
        Transaction tx = null;
        Long authId;
        try (Session session = KruizeHibernateUtil.getSessionFactory().openSession()) {
            try {
                tx = session.beginTransaction();
                session.persist(kruizeAuthenticationEntry);
                tx.commit();
                validationOutputData.setSuccess(true);
                validationOutputData.setAuthEntryId(kruizeAuthenticationEntry.getId());
            } catch (HibernateException e) {
                LOGGER.error("Unable to save auth details: {}", e.getMessage());
                if (tx != null) tx.rollback();
                e.printStackTrace();
                validationOutputData.setSuccess(false);
                validationOutputData.setMessage(e.getMessage());
                //todo save error to API_ERROR_LOG
            }
        } catch (Exception e) {
            e.printStackTrace();
            LOGGER.error("Unable to save auth details: {}", e.getMessage());
            validationOutputData.setMessage(e.getMessage());
        }
        return validationOutputData;
    }

    /**
     * Save/Update bulkJOB details into DB
     *
     * @param kruizeBulkJobEntry
     * @return
     */
    @Override
    public ValidationOutputData bulkJobSave(KruizeBulkJobEntry kruizeBulkJobEntry) {
        ValidationOutputData validationOutputData = new ValidationOutputData(false, null, null);
        Transaction tx = null;
        String statusValue = "failure";
        Timer.Sample timerSaveBulkJobDB = Timer.start(MetricsConfig.meterRegistry());
        try {
            try (Session session = KruizeHibernateUtil.getSessionFactory().openSession()) {
                try {
                    tx = session.beginTransaction();
                    session.saveOrUpdate(kruizeBulkJobEntry);
                    tx.commit();
                    // TODO: remove native sql query and transient
                    validationOutputData.setSuccess(true);
                    statusValue = "success";
                } catch (HibernateException e) {
                    LOGGER.error(BULK_JOB_SAVE_ERROR, e.getMessage());
                    if (tx != null) tx.rollback();
                    e.printStackTrace();
                    validationOutputData.setSuccess(false);
                    validationOutputData.setMessage(e.getMessage());
                    //TODO: save error to API_ERROR_LOG
                }
            }
        } catch (Exception e) {
            LOGGER.error(BULK_JOB_SAVE_ERROR, e.getMessage());
            validationOutputData.setMessage(e.getMessage());
        } finally {
            if (null != timerSaveBulkJobDB) {
                MetricsConfig.timerSaveBulkJobDB = MetricsConfig.timerBSaveBulkJobDB.tag("status", statusValue).register(MetricsConfig.meterRegistry());
                timerSaveBulkJobDB.stop(MetricsConfig.timerSaveBulkJobDB);
            }
        }
        return validationOutputData;
    }

    /**
     * Retrieves a {@link KruizeBulkJobEntry} object from the database based on the provided job ID.
     *
     * <p>This method queries the database for a bulk job using the given job ID. It also
     * records metrics for performance monitoring and logs any errors encountered during retrieval.</p>
     *
     * @param jobId
     * @return
     * @throws Exception
     */
    @Override
    public KruizeBulkJobEntry findBulkJobById(String jobId) throws Exception {
        KruizeBulkJobEntry kruizeBulkJobEntry = null;
        String statusValue = "failure";
        Timer.Sample timerGetBulkJobDB = Timer.start(MetricsConfig.meterRegistry());
        try (Session session = KruizeHibernateUtil.getSessionFactory().openSession()) {
            kruizeBulkJobEntry = session.createQuery(DBConstants.SQLQUERY.SELECT_FROM_BULKJOBS_BY_JOB_ID, KruizeBulkJobEntry.class)
                    .setParameter("jobId", jobId).getSingleResult();
            statusValue = "success";
        } catch (NoResultException e) {
            statusValue = "success";
        } catch (Exception e) {
            LOGGER.error(BULK_JOB_LOAD_ERROR, jobId, e.getMessage());
            throw new Exception(e.getMessage());
        } finally {
            if (null != timerGetBulkJobDB) {
                MetricsConfig.timerLoadBulkJobId = MetricsConfig.timerBLoadBulkJobId.tag("status", statusValue).register(MetricsConfig.meterRegistry());
                timerGetBulkJobDB.stop(MetricsConfig.timerLoadBulkJobId);
            }
        }
        return kruizeBulkJobEntry;
    }

    /**
     * Updates the notification and recommendation fields of a bulk job for a specific experiment.
     *
     * <p>This method performs a partial update on a bulk job's JSON fields using the jsonb_set function
     * in PostgreSQL. It updates the notification and recommendation data for a given experiment within
     * the bulk job record.</p>
     * <p>
     * updateBulkJobByExperiment is an important function that is intended to be called frequently for each experiment per job_id.
     * However,  avoid these frequent updates to the bulk job. Instead, we can leverage the kruize_lm_recommendations table
     * to derive the status of each experiment. But kept this function as of now JIC if there is any need comes up for ACM usecase
     * Current Flow:
     * When Kruize receives a bulk request, an immediate entry is created in kruize_bulkjobs.
     * A subsequent entry is added with total_experiments and metadata.
     * A final update occurs once all experiments are completed, but not for every individual experiment.
     * The kruize_lm_recommendations table contains an entry for each experiment.
     * So only three calls to kruize_bulkjob table per bulk request
     * By utilizing kruize_lm_recommendations, we can reduce the number of updates to kruize_bulkjobs.
     * <p>Performance metrics are recorded, and any errors encountered during execution are logged.</p>
     *
     * @param jobId
     * @param experimentName
     * @param notification
     * @param recommendationJson
     * @return
     * @throws Exception
     */

    @Override
    public ValidationOutputData updateBulkJobByExperiment(String jobId, String experimentName, String notification, String recommendationJson) throws Exception {
        ValidationOutputData validationOutputData = new ValidationOutputData(false, null, null);
        String statusValue = "failure";
        Timer.Sample timerGetBulkJobDB = Timer.start(MetricsConfig.meterRegistry());
        try (Session session = KruizeHibernateUtil.getSessionFactory().openSession()) {
            // Construct JSON paths for notification and recommendations fields
            String notificationPath = "{experiments,\"" + experimentName + "\",notification}";
            String recommendationPath = "{experiments,\"" + experimentName + "\",recommendations}";

            // Native SQL query using jsonb_set for partial updates
            String sql = UPDATE_BULKJOB_BY_ID;

            // Execute the query
            session.createNativeQuery(sql)
                    .setParameter("notificationPath", notificationPath)
                    .setParameter("newNotification", notification == null ? "null" : "\"" + notification + "\"") // Handle null value
                    .setParameter("recommendationPath", recommendationPath)
                    .setParameter("newRecommendation", recommendationJson)
                    .setParameter("jobId", jobId)
                    .executeUpdate();
            validationOutputData.setSuccess(true);
            statusValue = "success";
        } catch (Exception e) {
            LOGGER.error(BULK_JOB_LOAD_ERROR, jobId, e.getMessage());
            validationOutputData.setMessage(e.getMessage());
            throw new Exception(e.getMessage());
        } finally {
            if (null != timerGetBulkJobDB) {
                MetricsConfig.timerUpdateBulkJobId = MetricsConfig.timerBUpdateBulkJobId.tag("status", statusValue).register(MetricsConfig.meterRegistry());
                timerGetBulkJobDB.stop(MetricsConfig.timerLoadExpName);
            }
        }
        return validationOutputData;
    }

    @Override
    public void deleteBulkJobByID(String jobId) {
        //todo
    }

    /**
     * Updates the {@code update_date} column in the {@code kruize_experiments} table for the specified experiments.
     *
     * <p>This method executes a native SQL update query to set the {@code update_date} field for all experiments
     * whose names are provided in the {@code experimentNames} set. The update is performed using a Hibernate session
     * within a transaction.</p>
     *
     * @param experimentNames A set of experiment names to be updated.
     * @param currentTimestamp The timestamp to be set in the {@code update_date} field.
     * @return {@code true} if the update operation was executed (even if no rows were affected),
     *         {@code false} if {@code experimentNames} is {@code null} or empty.
     * @throws Exception If any exception occurs during the database update.
     */
    @Override
    public boolean updateExperimentDates(Set<String> experimentNames, Timestamp currentTimestamp) throws Exception {
        if (experimentNames == null || experimentNames.isEmpty()) {
            return false;
        }

        String statusValue = "failure";
        Timer.Sample timerUpdateExperiment = Timer.start(MetricsConfig.meterRegistry());

        try (Session session = KruizeHibernateUtil.getSessionFactory().openSession()) {

            session.beginTransaction();
            session.createNativeQuery(UPDATE_EXPERIMENTS_DATE)
                    .setParameter("updateDate", currentTimestamp)
                    .setParameterList("experimentNames", experimentNames)
                    .executeUpdate();

            session.getTransaction().commit();
            statusValue = "success";
        } catch (Exception e) {
            LOGGER.error("Failed to update update_date for experiments: {}", e.getMessage());
            throw new Exception(e.getMessage());
        } finally {
            if (null != timerUpdateExperiment) {
                MetricsConfig.timerUpdateExpDate = MetricsConfig.timerBUpdateExpDate.tag("status", statusValue).register(MetricsConfig.meterRegistry());
                timerUpdateExperiment.stop(MetricsConfig.timerUpdateExpDate);
            }
        }
        return true;
    }

    /**
     * Delete performance profile with the name performanceProfileName
     * This deletes the performance profile from kruize_performance_profiles table
     *
     * @param perfProfileName contains the name of the performance profile to be deleted
     * @return validation object containing the status
     */
    @Override
    public ValidationOutputData deletePerformanceProfileByName(String perfProfileName) {
        ValidationOutputData validationOutputData = new ValidationOutputData(false, null, null);
        Transaction tx = null;
        try (Session session = KruizeHibernateUtil.getSessionFactory().openSession()) {
            try {
                tx = session.beginTransaction();
                Query query = session.createQuery(DELETE_FROM_PERFORMANCE_PROFILE_BY_NAME, null);
                query.setParameter("perfProfileName", perfProfileName);
                int deletedCount = query.executeUpdate();
                if (deletedCount == 0) {
                    validationOutputData.setSuccess(false);
                    validationOutputData.setMessage("No performance profile found with the name: " + perfProfileName);
                    validationOutputData.setErrorCode(HttpServletResponse.SC_NOT_FOUND);
                } else {
                    validationOutputData.setSuccess(true);
                }
                tx.commit();
            } catch (HibernateException e) {
                LOGGER.error("Failed to delete performance profile {} due to {}", perfProfileName, e.getMessage());
                if (tx != null) tx.rollback();
                e.printStackTrace();
                validationOutputData.setSuccess(false);
                validationOutputData.setMessage(e.getMessage());
                validationOutputData.setErrorCode(HttpServletResponse.SC_INTERNAL_SERVER_ERROR);
                //todo save error to API_ERROR_LOG
            }
        } catch (Exception e) {
            LOGGER.error("Exception occurred while deleting performance profile {} due to {}", perfProfileName, e.getMessage());
            validationOutputData.setMessage(e.getMessage());
            validationOutputData.setErrorCode(HttpServletResponse.SC_INTERNAL_SERVER_ERROR);
        }
        return validationOutputData;
    }

    /**
     * @param perfProfileName name of the profile
     * @return list of experiment names associated with the provided profile
     */
    @Override
    public Long getExperimentsCountFromDBByProfileName(String perfProfileName) throws Exception {
        Long experimentsCount;
        String statusValue = "failure";
        Timer.Sample timerLoadExpName = Timer.start(MetricsConfig.meterRegistry());
        try (Session session = KruizeHibernateUtil.getSessionFactory().openSession()) {
            experimentsCount = session.createQuery(SELECT_COUNT_FROM_EXPERIMENTS_BY_PROFILE_NAME, Long.class)
                    .setParameter("performanceProfile", perfProfileName).uniqueResult();
            statusValue = "success";
        } catch (Exception e) {
            LOGGER.error("Not able to load experiments by profile name {} due to {}", perfProfileName, e.getMessage());
            throw new Exception("Error while loading existing experiments from database due to : " + e.getMessage());
        } finally {
            if (null != timerLoadExpName) {
                MetricsConfig.timerLoadExpName = MetricsConfig.timerBLoadExpName.tag("status", statusValue).register(MetricsConfig.meterRegistry());
                timerLoadExpName.stop(MetricsConfig.timerLoadExpName);
            }
        }
        return experimentsCount;
    }


    @Override
    public boolean updateExperimentStatus(KruizeObject kruizeObject, AnalyzerConstants.ExperimentStatus status) {
        kruizeObject.setStatus(status);
        // TODO   update into database
        return true;
    }

    /**
     * Delete an experiment with the name experimentName
     * This deletes the experiment from all three tables
     * kruize_experiments, kruize_results and kruize_recommendations
     * Delete from kruize_results and kruize_recommendations only if the delete from kruize_experiments succeeds.
     *
     * @param experimentName
     * @return
     */
    @Override
    public ValidationOutputData deleteKruizeExperimentEntryByName(String experimentName) {
        ValidationOutputData validationOutputData = new ValidationOutputData(false, null, null);
        Transaction tx = null;
        try (Session session = KruizeHibernateUtil.getSessionFactory().openSession()) {
            try {
                tx = session.beginTransaction();
                Query query = session.createQuery(DELETE_FROM_EXPERIMENTS_BY_EXP_NAME, null);
                query.setParameter("experimentName", experimentName);
                int deletedCount = query.executeUpdate();
                if (deletedCount == 0) {
                    validationOutputData.setSuccess(false);
                    validationOutputData.setMessage("KruizeExperimentEntry not found with experiment name: " + experimentName);
                    validationOutputData.setErrorCode(HttpServletResponse.SC_NOT_FOUND);
                } else {
                    // Remove the experiment from the Results table
                    Query kruizeResultsEntryquery = session.createQuery(DELETE_FROM_RESULTS_BY_EXP_NAME, null);
                    kruizeResultsEntryquery.setParameter("experimentName", experimentName);
                    kruizeResultsEntryquery.executeUpdate();

                    // Remove the experiment from the Recommendations table
                    Query kruizeRecommendationEntryquery = session.createQuery(DELETE_FROM_RECOMMENDATIONS_BY_EXP_NAME, null);
                    kruizeRecommendationEntryquery.setParameter("experimentName", experimentName);
                    kruizeRecommendationEntryquery.executeUpdate();
                    validationOutputData.setSuccess(true);
                }
                tx.commit();
            } catch (HibernateException e) {
                LOGGER.error("Not able to delete experiment {} due to {}", experimentName, e.getMessage());
                if (tx != null) tx.rollback();
                e.printStackTrace();
                validationOutputData.setSuccess(false);
                validationOutputData.setMessage(e.getMessage());
                validationOutputData.setErrorCode(HttpServletResponse.SC_INTERNAL_SERVER_ERROR);
                //todo save error to API_ERROR_LOG
            }
        } catch (Exception e) {
            LOGGER.error("Not able to delete experiment {} due to {}", experimentName, e.getMessage());
            validationOutputData.setMessage(e.getMessage());
            validationOutputData.setErrorCode(HttpServletResponse.SC_INTERNAL_SERVER_ERROR);
        }
        return validationOutputData;
    }


    /**
     * Delete an experiment with the name experimentName
     * This deletes the experiment from two tables kruize_lm_experiments, kruize_recommendations
     * Delete from kruize_recommendations only if delete from kruize_experiments succeeds.
     *
     * @param experimentName
     * @return
     */
    @Override
    public ValidationOutputData deleteKruizeLMExperimentEntryByName(String experimentName) {
        ValidationOutputData validationOutputData = new ValidationOutputData(false, null, null);
        Transaction tx = null;
        try (Session session = KruizeHibernateUtil.getSessionFactory().openSession()) {
            try {
                tx = session.beginTransaction();
                Query query = session.createQuery(DELETE_FROM_LM_EXPERIMENTS_BY_EXP_NAME, null);
                query.setParameter("experimentName", experimentName);
                int deletedCount = query.executeUpdate();
                if (deletedCount == 0) {
                    validationOutputData.setSuccess(false);
                    validationOutputData.setMessage("KruizeLMExperimentEntry not found with experiment name: " + experimentName);
                    validationOutputData.setErrorCode(HttpServletResponse.SC_NOT_FOUND);
                } else {
                    // Remove the experiment from the Recommendations table
                    Query kruizeLMRecommendationEntryquery = session.createQuery(DELETE_FROM_LM_RECOMMENDATIONS_BY_EXP_NAME, null);
                    kruizeLMRecommendationEntryquery.setParameter("experimentName", experimentName);
                    kruizeLMRecommendationEntryquery.executeUpdate();
                    validationOutputData.setSuccess(true);
                }
                tx.commit();
            } catch (HibernateException e) {
                LOGGER.error("Not able to delete experiment {} due to {}", experimentName, e.getMessage());
                if (tx != null) tx.rollback();
                e.printStackTrace();
                validationOutputData.setSuccess(false);
                validationOutputData.setMessage(e.getMessage());
                validationOutputData.setErrorCode(HttpServletResponse.SC_INTERNAL_SERVER_ERROR);
                //todo save error to API_ERROR_LOG
            }
        } catch (Exception e) {
            LOGGER.error("Not able to delete experiment {} due to {}", experimentName, e.getMessage());
            validationOutputData.setMessage(e.getMessage());
            validationOutputData.setErrorCode(HttpServletResponse.SC_INTERNAL_SERVER_ERROR);
        }
        return validationOutputData;
    }

    /**
     * Delete metadata with the name dataSourceName
     * This deletes the metadata from the KruizeDSMetadataEntry table
     *
     * @param dataSourceName
     * @return
     */
    @Override
    public ValidationOutputData deleteKruizeDSMetadataEntryByName(String dataSourceName) {
        ValidationOutputData validationOutputData = new ValidationOutputData(false, null, null);
        Transaction tx = null;
        try (Session session = KruizeHibernateUtil.getSessionFactory().openSession()) {
            try {
                tx = session.beginTransaction();
                Query query = session.createQuery(DELETE_FROM_METADATA_BY_DATASOURCE_NAME, null);
                query.setParameter("dataSourceName", dataSourceName);
                int deletedCount = query.executeUpdate();

                if (deletedCount == 0) {
                    validationOutputData.setSuccess(false);
                    validationOutputData.setMessage("KruizeDSMetadataEntry not found with datasource name: " + dataSourceName);
                    validationOutputData.setErrorCode(HttpServletResponse.SC_NOT_FOUND);
                } else {
                    validationOutputData.setSuccess(true);
                }
                tx.commit();
            } catch (HibernateException e) {
                LOGGER.error("Not able to delete metadata for datasource {} due to {}", dataSourceName, e.getMessage());
                if (tx != null) tx.rollback();
                e.printStackTrace();
                validationOutputData.setSuccess(false);
                validationOutputData.setMessage(e.getMessage());
                validationOutputData.setErrorCode(HttpServletResponse.SC_INTERNAL_SERVER_ERROR);
                //todo save error to API_ERROR_LOG
            }
        } catch (Exception e) {
            LOGGER.error("Not able to delete metadata for datasource {} due to {}", dataSourceName, e.getMessage());
            validationOutputData.setMessage(e.getMessage());
            validationOutputData.setErrorCode(HttpServletResponse.SC_INTERNAL_SERVER_ERROR);
        }
        return validationOutputData;
    }

    /**
     * Delete metric profile with specified profile name
     * This deletes the metadata from the KruizeMetricProfileEntry table
     *
     * @param metricProfileName
     * @return
     */
    @Override
    public ValidationOutputData deleteKruizeMetricProfileEntryByName(String metricProfileName) {
        ValidationOutputData validationOutputData = new ValidationOutputData(false, null, null);
        Transaction tx = null;
        try (Session session = KruizeHibernateUtil.getSessionFactory().openSession()) {
            try {
                tx = session.beginTransaction();
                Query query = session.createQuery(DELETE_FROM_METRIC_PROFILE_BY_PROFILE_NAME, null);
                query.setParameter("metricProfileName", metricProfileName);
                int deletedCount = query.executeUpdate();

                if (deletedCount == 0) {
                    validationOutputData.setSuccess(false);
                    validationOutputData.setMessage(AnalyzerErrorConstants.APIErrors.DeleteMetricProfileAPI.DELETE_METRIC_PROFILE_ENTRY_NOT_FOUND_WITH_NAME + metricProfileName);
                    validationOutputData.setErrorCode(HttpServletResponse.SC_NOT_FOUND);
                } else {
                    validationOutputData.setSuccess(true);
                }
                tx.commit();
            } catch (HibernateException e) {
                LOGGER.error(AnalyzerErrorConstants.APIErrors.DeleteMetricProfileAPI.DELETE_METRIC_PROFILE_ENTRY_ERROR_MSG, metricProfileName, e.getMessage());
                if (tx != null) tx.rollback();
                e.printStackTrace();
                validationOutputData.setSuccess(false);
                validationOutputData.setMessage(e.getMessage());
                validationOutputData.setErrorCode(HttpServletResponse.SC_INTERNAL_SERVER_ERROR);
                //todo save error to API_ERROR_LOG
            }
        } catch (Exception e) {
            LOGGER.error(AnalyzerErrorConstants.APIErrors.DeleteMetricProfileAPI.DELETE_METRIC_PROFILE_ENTRY_ERROR_MSG, metricProfileName, e.getMessage());
            validationOutputData.setMessage(e.getMessage());
            validationOutputData.setErrorCode(HttpServletResponse.SC_INTERNAL_SERVER_ERROR);
        }
        return validationOutputData;
    }

    /**
     * Delete metadata profile with specified profile name
     * This method deletes the metadata from the KruizeLMMetadataProfileEntry table
     *
     * @param metadataProfileName
     * @return
     */
    @Override
    public ValidationOutputData deleteKruizeLMMetadataProfileEntryByName(String metadataProfileName) {
        ValidationOutputData validationOutputData = new ValidationOutputData(false, null, null);
        Transaction tx = null;
        try (Session session = KruizeHibernateUtil.getSessionFactory().openSession()) {
            try {
                tx = session.beginTransaction();
                Query query = session.createQuery(DELETE_FROM_METADATA_PROFILE_BY_PROFILE_NAME, null);
                query.setParameter(AnalyzerConstants.MetadataProfileConstants.METADATA_PROFILE_NAME_PARAMETER, metadataProfileName);
                int deletedCount = query.executeUpdate();

                if (deletedCount == 0) {
                    validationOutputData.setSuccess(false);
                    validationOutputData.setMessage(AnalyzerErrorConstants.APIErrors.DeleteMetadataProfileAPI.DELETE_METADATA_PROFILE_ENTRY_NOT_FOUND_WITH_NAME + metadataProfileName);
                    validationOutputData.setErrorCode(HttpServletResponse.SC_NOT_FOUND);
                } else {
                    validationOutputData.setSuccess(true);
                }
                tx.commit();
            } catch (HibernateException e) {
                LOGGER.error(AnalyzerErrorConstants.APIErrors.DeleteMetadataProfileAPI.DELETE_METADATA_PROFILE_ENTRY_ERROR_MSG, metadataProfileName, e.getMessage());
                if (tx != null) tx.rollback();
                e.printStackTrace();
                validationOutputData.setSuccess(false);
                validationOutputData.setMessage(e.getMessage());
                validationOutputData.setErrorCode(HttpServletResponse.SC_INTERNAL_SERVER_ERROR);
                //todo save error to API_ERROR_LOG
            }
        } catch (Exception e) {
            LOGGER.error(AnalyzerErrorConstants.APIErrors.DeleteMetadataProfileAPI.DELETE_METADATA_PROFILE_ENTRY_ERROR_MSG, metadataProfileName, e.getMessage());
            validationOutputData.setMessage(e.getMessage());
            validationOutputData.setErrorCode(HttpServletResponse.SC_INTERNAL_SERVER_ERROR);
        }
        return validationOutputData;
    }

    @Override
    public List<KruizeExperimentEntry> loadAllExperiments() throws Exception {
        //todo load only experimentStatus=inprogress , playback may not require completed experiments
        List<KruizeExperimentEntry> entries = null;
        String statusValue = "failure";
        Timer.Sample timerLoadAllExp = Timer.start(MetricsConfig.meterRegistry());
        try (Session session = KruizeHibernateUtil.getSessionFactory().openSession()) {
            entries = session.createQuery(DBConstants.SQLQUERY.SELECT_FROM_EXPERIMENTS, KruizeExperimentEntry.class).list();
            statusValue = "success";
        } catch (Exception e) {
            LOGGER.error("Not able to load experiment due to {}", e.getMessage());
            throw new Exception("Error while loading exsisting experiments from database due to : " + e.getMessage());
        } finally {
            if (null != timerLoadAllExp) {
                MetricsConfig.timerLoadAllExp = MetricsConfig.timerBLoadAllExp.tag("status", statusValue).register(MetricsConfig.meterRegistry());
                timerLoadAllExp.stop(MetricsConfig.timerLoadAllExp);
            }
        }
        return entries;
    }

    @Override
    public List<KruizeLMExperimentEntry> loadAllLMExperiments() throws Exception {
        //todo load only experimentStatus=inprogress , playback may not require completed experiments
        List<KruizeLMExperimentEntry> entries = null;
        String statusValue = "failure";
        Timer.Sample timerLoadAllExp = Timer.start(MetricsConfig.meterRegistry());
        try (Session session = KruizeHibernateUtil.getSessionFactory().openSession()) {
            entries = session.createQuery(DBConstants.SQLQUERY.SELECT_FROM_LM_EXPERIMENTS, KruizeLMExperimentEntry.class).list();
            // TODO: remove native sql query and transient
            //getExperimentTypeInKruizeExperimentEntry(entries);
            statusValue = "success";
        } catch (Exception e) {
            LOGGER.error("Not able to load experiment due to {}", e.getMessage());
            throw new Exception("Error while loading exsisting experiments from database due to : " + e.getMessage());
        } finally {
            if (null != timerLoadAllExp) {
                MetricsConfig.timerLoadAllExp = MetricsConfig.timerBLoadAllExp.tag("status", statusValue).register(MetricsConfig.meterRegistry());
                timerLoadAllExp.stop(MetricsConfig.timerLoadAllExp);
            }
        }
        return entries;
    }


    @Override
    public List<KruizeResultsEntry> loadAllResults() throws Exception {
        // TODO: load only experimentStatus=inProgress , playback may not require completed experiments
        List<KruizeResultsEntry> kruizeResultsEntries = null;
        String statusValue = "failure";
        Timer.Sample timerLoadAllResults = Timer.start(MetricsConfig.meterRegistry());
        try (Session session = KruizeHibernateUtil.getSessionFactory().openSession()) {
            kruizeResultsEntries = session.createQuery(DBConstants.SQLQUERY.SELECT_FROM_RESULTS, KruizeResultsEntry.class).list();
            statusValue = "success";
        } catch (Exception e) {
            LOGGER.error("Not able to load results due to: {}", e.getMessage());
            throw new Exception("Error while loading results from the database due to : " + e.getMessage());
        } finally {
            if (null != timerLoadAllResults) {
                MetricsConfig.timerLoadAllResults = MetricsConfig.timerBLoadAllResults.tag("status", statusValue).register(MetricsConfig.meterRegistry());
                timerLoadAllResults.stop(MetricsConfig.timerLoadAllResults);
            }

        }
        return kruizeResultsEntries;
    }

    @Override
    public List<KruizeRecommendationEntry> loadAllRecommendations() throws Exception {
        List<KruizeRecommendationEntry> recommendationEntries = null;
        String statusValue = "failure";
        Timer.Sample timerLoadAllRec = Timer.start(MetricsConfig.meterRegistry());
        try (Session session = KruizeHibernateUtil.getSessionFactory().openSession()) {
            recommendationEntries = session.createQuery(
                    DBConstants.SQLQUERY.SELECT_FROM_RECOMMENDATIONS,
                    KruizeRecommendationEntry.class).list();
            statusValue = "success";
        } catch (Exception e) {
            LOGGER.error("Not able to load recommendations due to {}", e.getMessage());
            throw new Exception("Error while loading existing recommendations from database due to : " + e.getMessage());
        } finally {
            if (null != timerLoadAllRec) {
                MetricsConfig.timerLoadAllRec = MetricsConfig.timerBLoadAllRec.tag("status", statusValue).register(MetricsConfig.meterRegistry());
                timerLoadAllRec.stop(MetricsConfig.timerLoadAllRec);
            }
        }
        return recommendationEntries;
    }

    @Override
    public List<KruizeLMRecommendationEntry> loadAllLMRecommendations(String bulkJobId) throws Exception {
        List<KruizeLMRecommendationEntry> recommendationEntries = null;
        String statusValue = "failure";
        Timer.Sample timerLoadAllRec = Timer.start(MetricsConfig.meterRegistry());
        try (Session session = KruizeHibernateUtil.getSessionFactory().openSession()) {
            if (null != bulkJobId && !bulkJobId.isEmpty()) {
                recommendationEntries = session.createQuery(SELECT_FROM_LM_RECOMMENDATIONS_BY_JOB_ID,
                                KruizeLMRecommendationEntry.class)
                        .setParameter(JOB_ID, bulkJobId)
                        .list();
            } else {
                recommendationEntries = session.createQuery(
                        DBConstants.SQLQUERY.SELECT_FROM_LM_RECOMMENDATIONS,
                        KruizeLMRecommendationEntry.class).list();
            }
            statusValue = "success";
        } catch (Exception e) {
            LOGGER.error("Not able to load recommendations due to {}", e.getMessage());
            throw new Exception("Error while loading existing recommendations from database due to : " + e.getMessage());
        } finally {
            if (null != timerLoadAllRec) {
                MetricsConfig.timerLoadAllRec = MetricsConfig.timerBLoadAllRec.tag("status", statusValue).register(MetricsConfig.meterRegistry());
                timerLoadAllRec.stop(MetricsConfig.timerLoadAllRec);
            }
        }
        return recommendationEntries;
    }

    @Override
    public List<KruizePerformanceProfileEntry> loadAllPerformanceProfiles() throws Exception {
        String statusValue = "failure";
        Timer.Sample timerLoadAllPerfProfiles = Timer.start(MetricsConfig.meterRegistry());
        List<KruizePerformanceProfileEntry> entries = null;
        try (Session session = KruizeHibernateUtil.getSessionFactory().openSession()) {
            entries = session.createQuery(DBConstants.SQLQUERY.SELECT_FROM_PERFORMANCE_PROFILE, KruizePerformanceProfileEntry.class).list();
        } catch (Exception e) {
            LOGGER.error("Not able to load Performance Profile  due to {}", e.getMessage());
            throw new Exception("Error while loading existing Performance Profile from database due to : " + e.getMessage());
        } finally {
            if (null != timerLoadAllPerfProfiles) {
                MetricsConfig.timerLoadAllPerfProfiles = MetricsConfig.timerBLoadAllPerfProfiles.tag("status", statusValue).register(MetricsConfig.meterRegistry());
                timerLoadAllPerfProfiles.stop(MetricsConfig.timerLoadAllPerfProfiles);
            }
        }
        return entries;
    }

    /**
     * Fetches all the Metric Profile records from KruizeMetricProfileEntry database table
     *
     * @return List of all KruizeMetricProfileEntry database objects
     * @throws Exception
     */
    @Override
    public List<KruizeMetricProfileEntry> loadAllMetricProfiles() throws Exception {
        String statusValue = "failure";
        Timer.Sample timerLoadAllMetricProfiles = Timer.start(MetricsConfig.meterRegistry());
        List<KruizeMetricProfileEntry> entries = null;
        try (Session session = KruizeHibernateUtil.getSessionFactory().openSession()) {
            entries = session.createQuery(DBConstants.SQLQUERY.SELECT_FROM_METRIC_PROFILE, KruizeMetricProfileEntry.class).list();
        } catch (Exception e) {
            LOGGER.error("Not able to load Metric Profile  due to {}", e.getMessage());
            throw new Exception("Error while loading existing Metric Profile from database due to : " + e.getMessage());
        }
        return entries;
    }

    /**
     * Fetches all the Metadata Profile records from KruizeLMMetadataProfileEntry database table
     *
     * @return List of all KruizeLMMetadataProfileEntry database objects
     * @throws Exception
     */
    @Override
    public List<KruizeLMMetadataProfileEntry> loadAllMetadataProfiles() throws Exception {
        String statusValue = "failure";
        Timer.Sample timerLoadAllMetadataProfiles = Timer.start(MetricsConfig.meterRegistry());

        List<KruizeLMMetadataProfileEntry> entries = null;
        try (Session session = KruizeHibernateUtil.getSessionFactory().openSession()) {
            entries = session.createQuery(DBConstants.SQLQUERY.SELECT_FROM_METADATA_PROFILE, KruizeLMMetadataProfileEntry.class).list();
        } catch (Exception e) {
            LOGGER.error("Not able to load Metadata Profile  due to {}", e.getMessage());
            throw new Exception("Error while loading existing Metadata Profile from database due to : " + e.getMessage());
        } finally {
            if (null != timerLoadAllMetadataProfiles) {
                MetricsConfig.timerLoadAllMetadataProfiles = MetricsConfig.timerBLoadAllMetadataProfiles.tag("status", statusValue).register(MetricsConfig.meterRegistry());
                timerLoadAllMetadataProfiles.stop(MetricsConfig.timerLoadAllMetadataProfiles);
            }
        }
        return entries;
    }

    /**
     * Fetches all the Layer records from KruizeLMLayerEntry database table
     *
     * @return List of all KruizeLMLayerEntry database objects
     * @throws Exception
     */
    @Override
    public List<KruizeLMLayerEntry> loadAllLayers() throws Exception {
        String statusValue = "failure";
        Timer.Sample timerLoadAllLayers = Timer.start(MetricsConfig.meterRegistry());

        List<KruizeLMLayerEntry> entries = null;
        try (Session session = KruizeHibernateUtil.getSessionFactory().openSession()) {
            entries = session.createQuery(DBConstants.SQLQUERY.SELECT_FROM_LAYER, KruizeLMLayerEntry.class).list();
            statusValue = "success";
        } catch (Exception e) {
            LOGGER.error(AnalyzerErrorConstants.ConversionErrors.LayerConversionError.UNABLE_TO_LOAD_LAYERS, e.getMessage());
            throw new Exception(AnalyzerErrorConstants.ConversionErrors.LayerConversionError.ERROR_LAYER_LOAD_DB, e);
        } finally {
            if (null != timerLoadAllLayers) {
                MetricsConfig.timerLoadAllLayers = MetricsConfig.timerBLoadAllLayers.tag("status", statusValue).register(MetricsConfig.meterRegistry());
                timerLoadAllLayers.stop(MetricsConfig.timerLoadAllLayers);
            }
        }
        return entries;
    }

    /**
     * Fetches a single Layer record by layer name from KruizeLMLayerEntry database table
     *
     * @param layerName The name of the layer to retrieve
     * @return List of KruizeLMLayerEntry database objects (should contain 0 or 1 element)
     * @throws Exception
     */
    @Override
    public List<KruizeLMLayerEntry> loadLayerByName(String layerName) throws Exception {
        String statusValue = "failure";
        Timer.Sample timerLoadLayerByName = Timer.start(MetricsConfig.meterRegistry());

        List<KruizeLMLayerEntry> entries = null;
        try (Session session = KruizeHibernateUtil.getSessionFactory().openSession()) {
            entries = session.createQuery(DBConstants.SQLQUERY.SELECT_FROM_LAYER_BY_NAME, KruizeLMLayerEntry.class)
                    .setParameter("layerName", layerName).list();
            statusValue = "success";
        } catch (Exception e) {
            LOGGER.error(AnalyzerErrorConstants.ConversionErrors.LayerConversionError.UNABLE_TO_LOAD_LAYER, layerName, e.getMessage());
            throw new Exception(AnalyzerErrorConstants.ConversionErrors.LayerConversionError.ERROR_LOADING_LAYER_DB, e);
        } finally {
            if (null != timerLoadLayerByName) {
                MetricsConfig.timerLoadLayerByName = MetricsConfig.timerBLoadLayerByName.tag("status", statusValue).register(MetricsConfig.meterRegistry());
                timerLoadLayerByName.stop(MetricsConfig.timerLoadLayerByName);
            }
        }
        return entries;
    }

    @Override
    public List<KruizeLMExperimentEntry> loadLMExperimentByName(String experimentName) throws Exception {
        //todo load only experimentStatus=inprogress , playback may not require completed experiments
        List<KruizeLMExperimentEntry> entries = null;
        String statusValue = "failure";
        Timer.Sample timerLoadExpName = Timer.start(MetricsConfig.meterRegistry());
        try (Session session = KruizeHibernateUtil.getSessionFactory().openSession()) {
            entries = session.createQuery(DBConstants.SQLQUERY.SELECT_FROM_LM_EXPERIMENTS_BY_EXP_NAME, KruizeLMExperimentEntry.class)
                    .setParameter("experimentName", experimentName).list();
            // TODO: remove native sql query and transient
            //getExperimentTypeInKruizeExperimentEntry(entries);
            statusValue = "success";
        } catch (Exception e) {
            LOGGER.error("Not able to load experiment {} due to {}", experimentName, e.getMessage());
            throw new Exception("Error while loading existing experiment from database due to : " + e.getMessage());
        } finally {
            if (null != timerLoadExpName) {
                MetricsConfig.timerLoadExpName = MetricsConfig.timerBLoadExpName.tag("status", statusValue).register(MetricsConfig.meterRegistry());
                timerLoadExpName.stop(MetricsConfig.timerLoadExpName);
            }

        }
        return entries;
    }

    @Override
    public List<KruizeExperimentEntry> loadExperimentByName(String experimentName) throws Exception {
        //todo load only experimentStatus=inprogress , playback may not require completed experiments
        List<KruizeExperimentEntry> entries = null;
        String statusValue = "failure";
        Timer.Sample timerLoadExpName = Timer.start(MetricsConfig.meterRegistry());
        try (Session session = KruizeHibernateUtil.getSessionFactory().openSession()) {
            entries = session.createQuery(DBConstants.SQLQUERY.SELECT_FROM_EXPERIMENTS_BY_EXP_NAME, KruizeExperimentEntry.class)
                    .setParameter("experimentName", experimentName).list();
            // TODO: remove native sql query and transient
            //getExperimentTypeInKruizeExperimentEntry(entries);
            statusValue = "success";
        } catch (Exception e) {
            LOGGER.error("Not able to load experiment {} due to {}", experimentName, e.getMessage());
            throw new Exception("Error while loading existing experiment from database due to : " + e.getMessage());
        } finally {
            if (null != timerLoadExpName) {
                MetricsConfig.timerLoadExpName = MetricsConfig.timerBLoadExpName.tag("status", statusValue).register(MetricsConfig.meterRegistry());
                timerLoadExpName.stop(MetricsConfig.timerLoadExpName);
            }

        }
        return entries;
    }

    /**
     * @param clusterName
     * @param kubernetesAPIObject
     * @return list of experiments from the DB matching the input params
     */
    @Override
    public List<KruizeExperimentEntry> loadExperimentFromDBByInputJSON(StringBuilder clusterName, KubernetesAPIObject kubernetesAPIObject) throws Exception {
        //todo load only experimentStatus=inprogress , playback may not require completed experiments
        List<KruizeExperimentEntry> entries;
        String statusValue = "failure";
        Timer.Sample timerLoadExpName = Timer.start(MetricsConfig.meterRegistry());
        try (Session session = KruizeHibernateUtil.getSessionFactory().openSession()) {
            // assuming there will be only one container
            ContainerAPIObject containerAPIObject = kubernetesAPIObject.getContainerAPIObjects().get(0);
            // Set parameters for KubernetesObject and Container
            Query<KruizeExperimentEntry> query = session.createNativeQuery(SELECT_FROM_EXPERIMENTS_BY_INPUT_JSON, KruizeExperimentEntry.class);
            query.setParameter(CLUSTER_NAME, clusterName.toString());
            query.setParameter(KruizeConstants.JSONKeys.NAME, kubernetesAPIObject.getName());
            query.setParameter(KruizeConstants.JSONKeys.NAMESPACE, kubernetesAPIObject.getNamespace());
            query.setParameter(KruizeConstants.JSONKeys.TYPE, kubernetesAPIObject.getType());
            query.setParameter(KruizeConstants.JSONKeys.CONTAINER_NAME, containerAPIObject.getContainer_name());
            query.setParameter(KruizeConstants.JSONKeys.CONTAINER_IMAGE_NAME, containerAPIObject.getContainer_image_name());

            entries = query.getResultList();
            statusValue = "success";
        } catch (Exception e) {
            LOGGER.error("Error fetching experiment data: {}", e.getMessage());
            throw new Exception("Error while fetching experiment data from database: " + e.getMessage());
        } finally {
            if (null != timerLoadExpName) {
                MetricsConfig.timerLoadExpName = MetricsConfig.timerBLoadExpName.tag("status", statusValue).register(MetricsConfig.meterRegistry());
                timerLoadExpName.stop(MetricsConfig.timerLoadExpName);
            }
        }
        return entries;
    }

    @Override
    public List<KruizeLMExperimentEntry> loadLMExperimentFromDBByInputJSON(StringBuilder clusterName, KubernetesAPIObject kubernetesAPIObject) throws Exception {
        //todo load only experimentStatus=inprogress , playback may not require completed experiments
        List<KruizeLMExperimentEntry> entries;
        String statusValue = "failure";
        Timer.Sample timerLoadExpName = Timer.start(MetricsConfig.meterRegistry());
        try (Session session = KruizeHibernateUtil.getSessionFactory().openSession()) {
            // assuming there will be only one container
            ContainerAPIObject containerAPIObject = kubernetesAPIObject.getContainerAPIObjects().get(0);
            // Set parameters for KubernetesObject and Container
            Query<KruizeLMExperimentEntry> query = session.createNativeQuery(SELECT_FROM_LM_EXPERIMENTS_BY_INPUT_JSON, KruizeLMExperimentEntry.class);
            query.setParameter(CLUSTER_NAME, clusterName.toString());
            query.setParameter(KruizeConstants.JSONKeys.NAME, kubernetesAPIObject.getName());
            query.setParameter(KruizeConstants.JSONKeys.NAMESPACE, kubernetesAPIObject.getNamespace());
            query.setParameter(KruizeConstants.JSONKeys.TYPE, kubernetesAPIObject.getType());
            query.setParameter(KruizeConstants.JSONKeys.CONTAINER_NAME, containerAPIObject.getContainer_name());
            query.setParameter(KruizeConstants.JSONKeys.CONTAINER_IMAGE_NAME, containerAPIObject.getContainer_image_name());

            entries = query.getResultList();
            statusValue = "success";
        } catch (Exception e) {
            LOGGER.error("Error fetching experiment data: {}", e.getMessage());
            throw new Exception("Error while fetching experiment data from database: " + e.getMessage());
        } finally {
            if (null != timerLoadExpName) {
                MetricsConfig.timerLoadExpName = MetricsConfig.timerBLoadExpName.tag("status", statusValue).register(MetricsConfig.meterRegistry());
                timerLoadExpName.stop(MetricsConfig.timerLoadExpName);
            }
        }
        return entries;
    }


    @Override
    public List<KruizeResultsEntry> loadResultsByExperimentName(String experimentName, String cluster_name, Timestamp calculated_start_time, Timestamp interval_end_time) throws Exception {
        // TODO: load only experimentStatus=inProgress , playback may not require completed experiments
        List<KruizeResultsEntry> kruizeResultsEntries = null;
        String statusValue = "failure";
        String clusterCondtionSql = "";
        if (cluster_name != null)
            clusterCondtionSql = String.format(" and k.%s = :%s ", KruizeConstants.JSONKeys.CLUSTER_NAME, KruizeConstants.JSONKeys.CLUSTER_NAME);
        else
            clusterCondtionSql = String.format(" and k.%s is null ", KruizeConstants.JSONKeys.CLUSTER_NAME);
        Timer.Sample timerLoadResultsExpName = Timer.start(MetricsConfig.meterRegistry());
        LOGGER.debug("startTime : {} , endTime : {}", calculated_start_time, interval_end_time);
        try (Session session = KruizeHibernateUtil.getSessionFactory().openSession()) {
            if (null != calculated_start_time && null != interval_end_time) {
                Query<KruizeResultsEntry> kruizeResultsEntryQuery = session.createQuery(DBConstants.SQLQUERY.SELECT_FROM_RESULTS_BY_EXP_NAME_AND_DATE_RANGE_AND_LIMIT + clusterCondtionSql, KruizeResultsEntry.class)
                        .setParameter(KruizeConstants.JSONKeys.EXPERIMENT_NAME, experimentName)
                        .setParameter(KruizeConstants.JSONKeys.CALCULATED_START_TIME, calculated_start_time)
                        .setParameter(KruizeConstants.JSONKeys.INTERVAL_END_TIME, interval_end_time);
                if (cluster_name != null)
                    kruizeResultsEntryQuery.setParameter(CLUSTER_NAME, cluster_name);
                kruizeResultsEntries = kruizeResultsEntryQuery.list();
                statusValue = "success";
            } else {
                kruizeResultsEntries = session.createQuery(DBConstants.SQLQUERY.SELECT_FROM_RESULTS_BY_EXP_NAME, KruizeResultsEntry.class)
                        .setParameter("experimentName", experimentName).list();
                statusValue = "success";
            }
        } catch (Exception e) {
            LOGGER.error("Not able to load results due to: {}", e.getMessage());
            throw new Exception("Error while loading results from the database due to : " + e.getMessage());
        } finally {
            if (null != timerLoadResultsExpName) {
                MetricsConfig.timerLoadResultsExpName = MetricsConfig.timerBLoadResultsExpName.tag("status", statusValue).register(MetricsConfig.meterRegistry());
                timerLoadResultsExpName.stop(MetricsConfig.timerLoadResultsExpName);
            }
        }
        return kruizeResultsEntries;
    }

    /**
     * JDBC fetch of the columns the recommendation hydrate reads. Same predicates as
     * {@link #loadResultsByExperimentName} when both timestamps are set. A null bound
     * returns an empty list.
     */
    @Override
    public List<RecommendationResultRow> loadRecommendationResultRows(String experimentName, String cluster_name, Timestamp interval_start_time, Timestamp interval_end_time) throws Exception {
        if (interval_start_time == null || interval_end_time == null) {
            return Collections.emptyList();
        }
        String sql = DBConstants.SQLQUERY.SELECT_RECOMMENDATION_RESULT_ROWS;
        if (cluster_name != null) {
            sql = sql + DBConstants.SQLQUERY.SELECT_RECOMMENDATION_RESULT_ROWS_AND_CLUSTER_NAME;
        } else {
            sql = sql + DBConstants.SQLQUERY.SELECT_RECOMMENDATION_RESULT_ROWS_AND_CLUSTER_NAME_IS_NULL;
        }
        final String query = sql;
        String statusValue = "failure";
        Timer.Sample timerLoadRecommendationResultRows = Timer.start(MetricsConfig.meterRegistry());
        try (Session session = KruizeHibernateUtil.getSessionFactory().openSession()) {
            session.setDefaultReadOnly(true);
            session.setHibernateFlushMode(FlushMode.MANUAL);
            List<RecommendationResultRow> loadedRows = session.doReturningWork(connection -> {
                // Same timezone Hibernate uses for kruize_results timestamps (hibernate.jdbc.time_zone)
                Calendar jdbcCalendar = Calendar.getInstance(resolveJdbcTimeZone());
                List<RecommendationResultRow> rows = new ArrayList<>();
                try (PreparedStatement statement = connection.prepareStatement(query)) {
                    statement.setString(1, experimentName);
                    statement.setTimestamp(2, interval_start_time, jdbcCalendar);
                    statement.setTimestamp(3, interval_end_time, jdbcCalendar);
                    if (cluster_name != null) {
                        statement.setString(4, cluster_name);
                    }
                    try (ResultSet resultSet = statement.executeQuery()) {
                        while (resultSet.next()) {
                            rows.add(new RecommendationResultRow(
                                    resultSet.getString("experiment_name"),
                                    resultSet.getTimestamp("interval_start_time", jdbcCalendar),
                                    resultSet.getTimestamp("interval_end_time", jdbcCalendar),
                                    resultSet.getString("version"),
                                    resultSet.getString("extended_data")));
                        }
                    }
                }
                return rows;
            });
            statusValue = "success";
            return loadedRows;
        } catch (Exception e) {
            LOGGER.error("Not able to load results due to: {}", e.getMessage());
            throw new Exception("Error while loading results from the database due to : " + e.getMessage());
        } finally {
            if (null != timerLoadRecommendationResultRows) {
                MetricsConfig.timerLoadRecommendationResultRows = MetricsConfig.timerBLoadRecommendationResultRows.tag("status", statusValue).register(MetricsConfig.meterRegistry());
                timerLoadRecommendationResultRows.stop(MetricsConfig.timerLoadRecommendationResultRows);
            }
        }
    }

    /**
     * Timezone used for kruize_results timestamps: the configured hibernate timezone, UTC when it is not set.
     */
    static TimeZone resolveJdbcTimeZone() {
        String configured = KruizeDeploymentInfo.settings_hibernate_time_zone;
        if (configured == null || configured.trim().isEmpty()) {
            return TimeZone.getTimeZone("UTC");
        }
        return TimeZone.getTimeZone(configured.trim());
    }

    @Override
    public List<KruizeRecommendationEntry> loadRecommendationsByExperimentName(String experimentName) throws Exception {
        List<KruizeRecommendationEntry> recommendationEntries = null;
        String statusValue = "failure";
        Timer.Sample timerLoadRecExpName = Timer.start(MetricsConfig.meterRegistry());
        try (Session session = KruizeHibernateUtil.getSessionFactory().openSession()) {
            recommendationEntries = session.createQuery(DBConstants.SQLQUERY.SELECT_FROM_RECOMMENDATIONS_BY_EXP_NAME, KruizeRecommendationEntry.class)
                    .setParameter("experimentName", experimentName).list();
            statusValue = "success";
        } catch (Exception e) {
            LOGGER.error("Not able to load recommendations due to {}", e.getMessage());
            throw new Exception("Error while loading existing recommendations from database due to : " + e.getMessage());
        } finally {
            if (null != timerLoadRecExpName) {
                MetricsConfig.timerLoadRecExpName = MetricsConfig.timerBLoadRecExpName.tag("status", statusValue).register(MetricsConfig.meterRegistry());
                timerLoadRecExpName.stop(MetricsConfig.timerLoadRecExpName);
            }
        }
        return recommendationEntries;
    }

    @Override
    public List<KruizeLMRecommendationEntry> loadLMRecommendationsByExperimentName(String experimentName, String bulkJobId) throws Exception {
        List<KruizeLMRecommendationEntry> recommendationEntries = null;
        String statusValue = "failure";
        Timer.Sample timerLoadRecExpName = Timer.start(MetricsConfig.meterRegistry());
        try (Session session = KruizeHibernateUtil.getSessionFactory().openSession()) {
            if (null != bulkJobId) {
                recommendationEntries = session.createQuery(SELECT_FROM_LM_RECOMMENDATIONS_BY_EXP_NAME_BY_JOB_ID, KruizeLMRecommendationEntry.class)
                        .setParameter("experimentName", experimentName)
                        .setParameter(JOB_ID, bulkJobId)
                        .list();
            } else {
                recommendationEntries = session.createQuery(DBConstants.SQLQUERY.SELECT_FROM_LM_RECOMMENDATIONS_BY_EXP_NAME, KruizeLMRecommendationEntry.class)
                        .setParameter("experimentName", experimentName).list();
            }
            statusValue = "success";
        } catch (Exception e) {
            LOGGER.error("Not able to load recommendations due to {}", e.getMessage());
            throw new Exception("Error while loading existing recommendations from database due to : " + e.getMessage());
        } finally {
            if (null != timerLoadRecExpName) {
                MetricsConfig.timerLoadRecExpName = MetricsConfig.timerBLoadRecExpName.tag("status", statusValue).register(MetricsConfig.meterRegistry());
                timerLoadRecExpName.stop(MetricsConfig.timerLoadRecExpName);
            }
        }
        return recommendationEntries;
    }

    @Override
    public KruizeRecommendationEntry loadRecommendationsByExperimentNameAndDate(String experimentName, String cluster_name, Timestamp interval_end_time) throws Exception {
        KruizeRecommendationEntry recommendationEntries = null;
        String statusValue = "failure";
        String clusterCondtionSql = "";
        if (cluster_name != null)
            clusterCondtionSql = String.format(" and k.%s = :%s ", KruizeConstants.JSONKeys.CLUSTER_NAME, KruizeConstants.JSONKeys.CLUSTER_NAME);
        else
            clusterCondtionSql = String.format(" and k.%s is null ", KruizeConstants.JSONKeys.CLUSTER_NAME);

        Timer.Sample timerLoadRecExpNameDate = Timer.start(MetricsConfig.meterRegistry());
        try (Session session = KruizeHibernateUtil.getSessionFactory().openSession()) {
            Query<KruizeRecommendationEntry> kruizeRecommendationEntryQuery = session.createQuery(SELECT_FROM_RECOMMENDATIONS_BY_EXP_NAME_AND_END_TIME + clusterCondtionSql, KruizeRecommendationEntry.class)
                    .setParameter(KruizeConstants.JSONKeys.EXPERIMENT_NAME, experimentName)
                    .setParameter(KruizeConstants.JSONKeys.INTERVAL_END_TIME, interval_end_time);
            if (cluster_name != null)
                kruizeRecommendationEntryQuery.setParameter(CLUSTER_NAME, cluster_name);
            recommendationEntries = kruizeRecommendationEntryQuery.getSingleResult();
            statusValue = "success";
        } catch (NoResultException e) {
            LOGGER.debug("Generating new recommendation for Experiment name : %s interval_end_time: %S", experimentName, interval_end_time);
        } catch (Exception e) {
            LOGGER.error("Not able to load recommendations due to {}", e.getMessage());
            recommendationEntries = null;
            throw new Exception("Error while loading existing recommendations from database due to : " + e.getMessage());
        } finally {
            if (null != timerLoadRecExpNameDate) {
                MetricsConfig.timerLoadRecExpNameDate = MetricsConfig.timerBLoadRecExpNameDate.tag("status", statusValue).register(MetricsConfig.meterRegistry());
                timerLoadRecExpNameDate.stop(MetricsConfig.timerLoadRecExpNameDate);
            }
        }
        return recommendationEntries;
    }

    @Override
    public KruizeLMRecommendationEntry loadLMRecommendationsByExperimentNameAndDate(String experimentName, String cluster_name, Timestamp interval_end_time) throws Exception {
        KruizeLMRecommendationEntry recommendationEntries = null;
        String statusValue = "failure";
        String clusterCondtionSql = "";
        if (cluster_name != null)
            clusterCondtionSql = String.format(" and k.%s = :%s ", KruizeConstants.JSONKeys.CLUSTER_NAME, KruizeConstants.JSONKeys.CLUSTER_NAME);
        else
            clusterCondtionSql = String.format(" and k.%s is null ", KruizeConstants.JSONKeys.CLUSTER_NAME);

        Timer.Sample timerLoadRecExpNameDate = Timer.start(MetricsConfig.meterRegistry());
        try (Session session = KruizeHibernateUtil.getSessionFactory().openSession()) {
            Query<KruizeLMRecommendationEntry> kruizeRecommendationEntryQuery = session.createQuery(SELECT_FROM_LM_RECOMMENDATIONS_BY_EXP_NAME_AND_END_TIME + clusterCondtionSql, KruizeLMRecommendationEntry.class)
                    .setParameter(KruizeConstants.JSONKeys.EXPERIMENT_NAME, experimentName)
                    .setParameter(KruizeConstants.JSONKeys.INTERVAL_END_TIME, interval_end_time);
            if (cluster_name != null)
                kruizeRecommendationEntryQuery.setParameter(CLUSTER_NAME, cluster_name);
            recommendationEntries = kruizeRecommendationEntryQuery.getSingleResult();
            statusValue = "success";
        } catch (NoResultException e) {
            LOGGER.debug("Generating new recommendation for Experiment name : {} interval_end_time: {}", experimentName, interval_end_time);
        } catch (Exception e) {
            LOGGER.error("Not able to load recommendations due to {}", e.getMessage());
            recommendationEntries = null;
            throw new Exception("Error while loading existing recommendations from database due to : " + e.getMessage());
        } finally {
            if (null != timerLoadRecExpNameDate) {
                MetricsConfig.timerLoadRecExpNameDate = MetricsConfig.timerBLoadRecExpNameDate.tag("status", statusValue).register(MetricsConfig.meterRegistry());
                timerLoadRecExpNameDate.stop(MetricsConfig.timerLoadRecExpNameDate);
            }
        }
        return recommendationEntries;
    }


    public List<KruizePerformanceProfileEntry> loadPerformanceProfileByName(String performanceProfileName) throws Exception {
        String statusValue = "failure";
        Timer.Sample timerLoadPerfProfileName = Timer.start(MetricsConfig.meterRegistry());
        List<KruizePerformanceProfileEntry> entries = null;
        try (Session session = KruizeHibernateUtil.getSessionFactory().openSession()) {
            entries = session.createQuery(DBConstants.SQLQUERY.SELECT_FROM_PERFORMANCE_PROFILE_BY_NAME, KruizePerformanceProfileEntry.class)
                    .setParameter("name", performanceProfileName).list();
        } catch (Exception e) {
            LOGGER.error("Not able to load Performance Profile {} due to {}", performanceProfileName, e.getMessage());
            throw new Exception("Error while loading existing profile from database due to : " + e.getMessage());
        } finally {
            if (null != timerLoadPerfProfileName) {
                MetricsConfig.timerLoadPerfProfileName = MetricsConfig.timerBLoadPerfProfileName.tag("status", statusValue).register(MetricsConfig.meterRegistry());
                timerLoadPerfProfileName.stop(MetricsConfig.timerLoadPerfProfileName);
            }
        }
        return entries;
    }

    /**
     * Fetches Metric Profile by name from KruizeMetricProfileEntry database table
     *
     * @param metricProfileName Metric profile name
     * @return List of KruizeMetricProfileEntry objects
     * @throws Exception
     */
    public List<KruizeMetricProfileEntry> loadMetricProfileByName(String metricProfileName) throws Exception {
        String statusValue = "failure";
        Timer.Sample timerLoadMetricProfileName = Timer.start(MetricsConfig.meterRegistry());
        List<KruizeMetricProfileEntry> entries = null;
        try (Session session = KruizeHibernateUtil.getSessionFactory().openSession()) {
            entries = session.createQuery(DBConstants.SQLQUERY.SELECT_FROM_METRIC_PROFILE_BY_NAME, KruizeMetricProfileEntry.class)
                    .setParameter("name", metricProfileName).list();
        } catch (Exception e) {
            LOGGER.error("Not able to load Metric Profile {} due to {}", metricProfileName, e.getMessage());
            throw new Exception("Error while loading existing metric profile from database due to : " + e.getMessage());
        }
        return entries;
    }

    /**
     * Fetches Metadata Profile by name from KruizeLMMetadataProfileEntry database table
     *
     * @param metadataProfileName Metadata profile name
     * @return List of KruizeLMMetadataProfileEntry objects
     * @throws Exception
     */
    public List<KruizeLMMetadataProfileEntry> loadMetadataProfileByName(String metadataProfileName) throws Exception {
        String statusValue = "failure";
        Timer.Sample timerLoadMetadataProfileName = Timer.start(MetricsConfig.meterRegistry());
        List<KruizeLMMetadataProfileEntry> entries = null;
        try (Session session = KruizeHibernateUtil.getSessionFactory().openSession()) {
            entries = session.createQuery(DBConstants.SQLQUERY.SELECT_FROM_METADATA_PROFILE_BY_NAME, KruizeLMMetadataProfileEntry.class)
                    .setParameter("name", metadataProfileName).list();
        } catch (Exception e) {
            LOGGER.error("Not able to load Metadata Profile {} due to {}", metadataProfileName, e.getMessage());
            throw new Exception("Error while loading existing metadata profile from database due to : " + e.getMessage());
        } finally {
            if (null != timerLoadMetadataProfileName) {
                MetricsConfig.timerLoadMetadataProfileName = MetricsConfig.timerBLoadMetadataProfileName.tag("status", statusValue).register(MetricsConfig.meterRegistry());
                timerLoadMetadataProfileName.stop(MetricsConfig.timerLoadMetadataProfileName);
            }
        }
        return entries;
    }

    @Override
    public List<KruizeResultsEntry> getKruizeResultsEntry(String experiment_name, String cluster_name, Timestamp interval_start_time, Timestamp interval_end_time) throws Exception {
        List<KruizeResultsEntry> kruizeResultsEntryList = new ArrayList<>();
        String clusterCondtionSql = "";
        if (cluster_name != null)
            clusterCondtionSql = String.format(" and k.%s = :%s ", KruizeConstants.JSONKeys.CLUSTER_NAME, KruizeConstants.JSONKeys.CLUSTER_NAME);
        else
            clusterCondtionSql = String.format(" and k.%s is null ", KruizeConstants.JSONKeys.CLUSTER_NAME);
        try (Session session = KruizeHibernateUtil.getSessionFactory().openSession()) {
            Query<KruizeResultsEntry> kruizeResultsEntryQuery = null;
            if (interval_start_time != null && interval_end_time != null) {
                kruizeResultsEntryQuery = session.createQuery(SELECT_FROM_RESULTS_BY_EXP_NAME_AND_START_END_TIME + clusterCondtionSql, KruizeResultsEntry.class)
                        .setParameter(KruizeConstants.JSONKeys.EXPERIMENT_NAME, experiment_name)
                        .setParameter(KruizeConstants.JSONKeys.INTERVAL_START_TIME, interval_start_time)
                        .setParameter(KruizeConstants.JSONKeys.INTERVAL_END_TIME, interval_end_time);
            } else if (interval_end_time != null) {
                kruizeResultsEntryQuery = session.createQuery(SELECT_FROM_RESULTS_BY_EXP_NAME_AND_END_TIME + clusterCondtionSql, KruizeResultsEntry.class)
                        .setParameter(KruizeConstants.JSONKeys.EXPERIMENT_NAME, experiment_name)
                        .setParameter(KruizeConstants.JSONKeys.INTERVAL_END_TIME, interval_end_time);
            } else {
                kruizeResultsEntryQuery = session.createQuery(SELECT_FROM_RESULTS_BY_EXP_NAME_AND_MAX_END_TIME + clusterCondtionSql, KruizeResultsEntry.class)
                        .setParameter(KruizeConstants.JSONKeys.EXPERIMENT_NAME, experiment_name);
            }
            if (cluster_name != null)
                kruizeResultsEntryQuery.setParameter(CLUSTER_NAME, cluster_name);
            kruizeResultsEntryList = kruizeResultsEntryQuery.getResultList();
        } catch (NoResultException e) {
            LOGGER.error(DBConstants.DB_MESSAGES.DATA_NOT_FOUND_KRUIZE_RESULTS, experiment_name, interval_end_time);
            kruizeResultsEntryList = null;
        } catch (Exception e) {
            kruizeResultsEntryList = null;
            LOGGER.error("Not able to load results due to: {}", e.getMessage());
            throw new Exception("Error while loading results from the database due to : " + e.getMessage());
        }
        return kruizeResultsEntryList;
    }

    public YearMonth buildDateForNextMonth(YearMonth yearMonth) {
        int year = yearMonth.getYear();
        int month = yearMonth.getMonthValue() + 1; // increment by one as we need to create the partition for the next month
        if (month > 12) {
            month = 1;
            year += 1;
        }
        yearMonth = YearMonth.of(year, month);
        return yearMonth;
    }

    /**
     * @param dataSourceName
     * @return
     */
    @Override
    public List<KruizeDSMetadataEntry> loadMetadataByName(String dataSourceName) throws Exception {
        List<KruizeDSMetadataEntry> kruizeMetadataList;
        try (Session session = KruizeHibernateUtil.getSessionFactory().openSession()) {
            kruizeMetadataList = session.createQuery(SELECT_FROM_METADATA_BY_DATASOURCE_NAME, KruizeDSMetadataEntry.class)
                    .setParameter("dataSourceName", dataSourceName).list();
        } catch (Exception e) {
            LOGGER.error("Unable to load metadata with dataSourceName: {} : {}", dataSourceName, e.getMessage());
            throw new Exception("Error while loading existing metadata object from database : " + e.getMessage());
        }
        return kruizeMetadataList;
    }

    /**
     * Retrieves a list of KruizeDSMetadataEntry objects based on the specified datasource name and cluster name.
     *
     * @param dataSourceName The name of the datasource.
     * @param clusterName    The name of the cluster.
     * @return A list of KruizeDSMetadataEntry objects associated with the provided datasource and cluster name.
     * @throws Exception If there is an error while loading metadata from the database.
     */
    @Override
    public List<KruizeDSMetadataEntry> loadMetadataByClusterName(String dataSourceName, String clusterName) throws Exception {
        List<KruizeDSMetadataEntry> kruizeMetadataList;
        try (Session session = KruizeHibernateUtil.getSessionFactory().openSession()) {
            Query<KruizeDSMetadataEntry> kruizeMetadataQuery = session.createQuery(SELECT_FROM_METADATA_BY_DATASOURCE_NAME_AND_CLUSTER_NAME, KruizeDSMetadataEntry.class)
                    .setParameter("datasource_name", dataSourceName)
                    .setParameter("cluster_name", clusterName);

            kruizeMetadataList = kruizeMetadataQuery.list();
        } catch (Exception e) {
            LOGGER.error("Unable to load metadata with dataSourceName: {} and clusterName : {} : {}", dataSourceName, clusterName, e.getMessage());
            throw new Exception("Error while loading existing metadata object from database : " + e.getMessage());
        }
        return kruizeMetadataList;
    }

    /**
     * Retrieves a list of KruizeDSMetadataEntry objects based on the specified
     * datasource name, cluster name and namespace.
     *
     * @param dataSourceName The name of the datasource.
     * @param clusterName    The name of the cluster.
     * @param namespace      namespace
     * @return A list of KruizeDSMetadataEntry objects associated with the provided datasource, cluster name and namespaces.
     * @throws Exception If there is an error while loading metadata from the database.
     */
    public List<KruizeDSMetadataEntry> loadMetadataByNamespace(String dataSourceName, String clusterName, String namespace) throws Exception {
        List<KruizeDSMetadataEntry> kruizeMetadataList;
        try (Session session = KruizeHibernateUtil.getSessionFactory().openSession()) {
            Query<KruizeDSMetadataEntry> kruizeMetadataQuery = session.createQuery(SELECT_FROM_METADATA_BY_DATASOURCE_NAME_CLUSTER_NAME_AND_NAMESPACE, KruizeDSMetadataEntry.class)
                    .setParameter("datasource_name", dataSourceName)
                    .setParameter("cluster_name", clusterName)
                    .setParameter("namespace", namespace);

            kruizeMetadataList = kruizeMetadataQuery.list();
        } catch (Exception e) {
            LOGGER.error("Unable to load metadata with dataSourceName: {}, clusterName : {} and namespace : {} : {}", dataSourceName, clusterName, namespace, e.getMessage());
            throw new Exception("Error while loading existing metadata object from database : " + e.getMessage());
        }
        return kruizeMetadataList;
    }

    /**
     * @param name
     * @return single element list of datasource after fetching from the DB
     * @throws Exception
     */
    @Override
    public List<KruizeDataSourceEntry> loadDataSourceByName(String name) throws Exception {
        List<KruizeDataSourceEntry> kruizeDataSourceList;
        try (Session session = KruizeHibernateUtil.getSessionFactory().openSession()) {
            kruizeDataSourceList = session.createQuery(DBConstants.SQLQUERY.SELECT_FROM_DATASOURCE_BY_NAME, KruizeDataSourceEntry.class)
                    .setParameter("name", name).list();
        } catch (Exception e) {
            LOGGER.error("Not able to load datasource: {} : {}", name, e.getMessage());
            throw new Exception("Error while loading existing datasource from database : " + e.getMessage());
        }
        return kruizeDataSourceList;
    }

    /**
     * @return list of datasources after fetching from the DB
     */
    @Override
    public List<KruizeDataSourceEntry> loadAllDataSources() throws Exception {
        List<KruizeDataSourceEntry> entries;
        try (Session session = KruizeHibernateUtil.getSessionFactory().openSession()) {
            entries = session.createQuery(SELECT_FROM_DATASOURCE, KruizeDataSourceEntry.class).list();
        } catch (Exception e) {
            LOGGER.error("Not able to load datasource: {}", e.getMessage());
            throw new Exception("Error while loading existing datasources from database: " + e.getMessage());
        }
        return entries;
    }

   /* private void getExperimentTypeInKruizeExperimentEntry(List<KruizeExperimentEntry> entries) throws Exception {
        try (Session session = KruizeHibernateUtil.getSessionFactory().openSession()) {
            for (KruizeExperimentEntry entry : entries) {
                if (isTargetCluserLocal(entry.getTarget_cluster())) {
                    if (null == entry.getE || entry.getExperimentType().isEmpty()) {
                        String sql = DBConstants.SQLQUERY.SELECT_EXPERIMENT_EXP_TYPE;
                        Query query = session.createNativeQuery(sql);
                        query.setParameter("experiment_id", entry.getExperiment_id());
                        List<String> experimentType = query.getResultList();
                        if (null != experimentType && !experimentType.isEmpty()) {
                            entry.setExperimentType(experimentType.get(0));
                        }
                    }
                }
            }
        } catch (Exception e) {
            LOGGER.error("Not able to get experiment type from experiment entry due to {}", e.getMessage());
            throw new Exception("Error while loading experiment type from database due to : " + e.getMessage());
        }
    }*/

    /*private void updateExperimentTypeInKruizeExperimentEntry(KruizeLMExperimentEntry kruizeLMExperimentEntry) throws Exception {
        try (Session session = KruizeHibernateUtil.getSessionFactory().openSession()) {
            if (isTargetCluserLocal(kruizeLMExperimentEntry.getTarget_cluster())) {
                Transaction tx = session.beginTransaction();
                String sql = DBConstants.SQLQUERY.UPDATE_EXPERIMENT_EXP_TYPE;
                Query query = session.createNativeQuery(sql);
                query.setParameter("experiment_type", kruizeLMExperimentEntry.getExperimentType());
                query.setParameter("experiment_name", kruizeLMExperimentEntry.getExperiment_name());
                query.executeUpdate();
                tx.commit();
            }
        } catch (Exception e) {
            LOGGER.error("Not able to update experiment type in experiment entry due to {}", e.getMessage());
            throw new Exception("Error while updating experiment type to database due to : " + e.getMessage());
        }
    }

    private void updateExperimentTypeInKruizeExperimentEntry(KruizeExperimentEntry kruizeExperimentEntry) throws Exception {
        try (Session session = KruizeHibernateUtil.getSessionFactory().openSession()) {
            if (isTargetCluserLocal(kruizeExperimentEntry.getTarget_cluster())) {
                Transaction tx = session.beginTransaction();
                String sql = DBConstants.SQLQUERY.UPDATE_EXPERIMENT_EXP_TYPE;
                Query query = session.createNativeQuery(sql);
                query.setParameter("experiment_type", kruizeExperimentEntry.getExperimentType());
                query.setParameter("experiment_name", kruizeExperimentEntry.getExperiment_name());
                query.executeUpdate();
                tx.commit();
            }
        } catch (Exception e) {
            LOGGER.error("Not able to update experiment type in experiment entry due to {}", e.getMessage());
            throw new Exception("Error while updating experiment type to database due to : " + e.getMessage());
        }
    }*/


    private void getExperimentTypeInSingleKruizeRecommendationsEntry(KruizeRecommendationEntry recomEntry) throws Exception {
        List<KruizeExperimentEntry> expEntries = loadExperimentByName(recomEntry.getExperiment_name());

    }


    private boolean isTargetCluserLocal(String targetCluster) {
        if (AnalyzerConstants.LOCAL.equalsIgnoreCase(targetCluster)) {
            return true;
        }
        return false;
    }

    /**
     * Adds BulkConfig to database
     *
     * @param kruizeBulkConfigEntry Bulk Config Database object to be added
     * @return validationOutputData contains the status of the DB insert operation
     */
    @Override
    public ValidationOutputData addBulkConfigToDB(KruizeBulkConfigEntry kruizeBulkConfigEntry) {
        ValidationOutputData validationOutputData = new ValidationOutputData(false, null, null);
        Transaction tx = null;
        try (Session session = KruizeHibernateUtil.getSessionFactory().openSession()) {
            try {
                tx = session.beginTransaction();
                session.persist(kruizeBulkConfigEntry);
                tx.commit();
                validationOutputData.setSuccess(true);
            } catch (ConstraintViolationException e) {
                String errorMsg = String.format(DBConstants.BULK_CONFIG_MESSAGES.BULK_CONFIG_ALREADY_EXISTS,
                        kruizeBulkConfigEntry.getConfigName());
                LOGGER.error(errorMsg);
                if (tx != null) tx.rollback();
                validationOutputData.setSuccess(false);
                validationOutputData.setMessage(errorMsg);
                validationOutputData.setErrorCode(HttpServletResponse.SC_CONFLICT);
            } catch (HibernateException e) {
                String errorMsg = String.format(DBConstants.BULK_CONFIG_MESSAGES.ERROR_SAVING_BULK_CONFIG,
                        e.getMessage());
                LOGGER.error(errorMsg, e);
                if (tx != null) tx.rollback();
                validationOutputData.setSuccess(false);
                validationOutputData.setMessage(errorMsg);
            }
        } catch (Exception e) {
            String errorMsg = String.format(DBConstants.BULK_CONFIG_MESSAGES.ERROR_SAVING_BULK_CONFIG,
                    e.getMessage());
            LOGGER.error(errorMsg, e);
            validationOutputData.setMessage(errorMsg);
        }
        return validationOutputData;
    }

    /**
     * Load a single bulk config by name
     *
     * @param configName Name of the bulk config to load
     * @return KruizeBulkConfigEntry or null if not found
     */
    @Override
    public KruizeBulkConfigEntry loadBulkConfigByName(String configName) throws Exception {
        KruizeBulkConfigEntry kruizeBulkConfigEntry = null;
        Transaction tx = null;
        try (Session session = KruizeHibernateUtil.getSessionFactory().openSession()) {
            try {
                tx = session.beginTransaction();
                Query<KruizeBulkConfigEntry> query = session.createQuery(
                        DBConstants.SQLQUERY.SELECT_FROM_BULK_CONFIG_BY_NAME,
                        KruizeBulkConfigEntry.class);
                query.setParameter("configName", configName);
                kruizeBulkConfigEntry = query.uniqueResult();
                tx.commit();
            } catch (NoResultException e) {
                LOGGER.debug("Bulk config {} not found", configName);
                if (tx != null) tx.rollback();
            } catch (HibernateException e) {
                String errorMsg = String.format(DBConstants.BULK_CONFIG_MESSAGES.ERROR_LOADING_BULK_CONFIG,
                        e.getMessage());
                LOGGER.error(errorMsg, e);
                if (tx != null) tx.rollback();
                throw new Exception(errorMsg);
            }
        } catch (Exception e) {
            String errorMsg = String.format(DBConstants.BULK_CONFIG_MESSAGES.ERROR_LOADING_BULK_CONFIG,
                    e.getMessage());
            LOGGER.error(errorMsg, e);
            throw new Exception(errorMsg);
        }
        return kruizeBulkConfigEntry;
    }

    /**
     * Load all bulk configs
     *
     * @return List of all bulk configs
     */
    @Override
    public List<KruizeBulkConfigEntry> loadAllBulkConfigs() throws Exception {
        List<KruizeBulkConfigEntry> bulkConfigs = new ArrayList<>();
        Transaction tx = null;
        try (Session session = KruizeHibernateUtil.getSessionFactory().openSession()) {
            try {
                tx = session.beginTransaction();
                Query<KruizeBulkConfigEntry> query = session.createQuery(
                        DBConstants.SQLQUERY.SELECT_FROM_BULK_CONFIG + " k ORDER BY k.configName",
                        KruizeBulkConfigEntry.class);
                bulkConfigs = query.list();
                tx.commit();
            } catch (HibernateException e) {
                String errorMsg = String.format(DBConstants.BULK_CONFIG_MESSAGES.ERROR_LOADING_BULK_CONFIGS,
                        e.getMessage());
                LOGGER.error(errorMsg, e);
                if (tx != null) tx.rollback();
                throw new Exception(errorMsg);
            }
        } catch (Exception e) {
            String errorMsg = String.format(DBConstants.BULK_CONFIG_MESSAGES.ERROR_LOADING_BULK_CONFIGS,
                        e.getMessage());
            LOGGER.error(errorMsg, e);
            throw new Exception(errorMsg);
        }
        return bulkConfigs;
    }

    /**
     * Update an existing bulk config
     *
     * @param kruizeBulkConfigEntry Bulk Config Database object to be updated
     * @return validationOutputData contains the status of the DB update operation
     */
    @Override
    public ValidationOutputData updateBulkConfigToDB(KruizeBulkConfigEntry kruizeBulkConfigEntry) {
        ValidationOutputData validationOutputData = new ValidationOutputData(false, null, null);
        Transaction tx = null;
        try (Session session = KruizeHibernateUtil.getSessionFactory().openSession()) {
            try {
                tx = session.beginTransaction();
                session.merge(kruizeBulkConfigEntry);
                tx.commit();
                validationOutputData.setSuccess(true);
            } catch (HibernateException e) {
                String errorMsg = String.format(DBConstants.BULK_CONFIG_MESSAGES.ERROR_UPDATING_BULK_CONFIG,
                        e.getMessage());
                LOGGER.error(errorMsg, e);
                if (tx != null) tx.rollback();
                validationOutputData.setSuccess(false);
                validationOutputData.setMessage(errorMsg);
            }
        } catch (Exception e) {
            String errorMsg = String.format(DBConstants.BULK_CONFIG_MESSAGES.ERROR_UPDATING_BULK_CONFIG,
                    e.getMessage());
            LOGGER.error(errorMsg, e);
            validationOutputData.setMessage(errorMsg);
        }
        return validationOutputData;
    }

    /**
     * Delete a bulk config by name
     *
     * @param configName Name of the bulk config to delete
     * @return validationOutputData contains the status of the DB delete operation
     */
    @Override
    public ValidationOutputData deleteBulkConfigByName(String configName) {
        ValidationOutputData validationOutputData = new ValidationOutputData(false, null, null);
        Transaction tx = null;
        try (Session session = KruizeHibernateUtil.getSessionFactory().openSession()) {
            try {
                tx = session.beginTransaction();
                Query query = session.createQuery(
                        DELETE_BULK_CONFIG_BY_NAME, null);
                query.setParameter("configName", configName);
                int result = query.executeUpdate();
                tx.commit();

                if (result > 0) {
                    validationOutputData.setSuccess(true);
                } else {
                    String errorMsg = String.format(DBConstants.BULK_CONFIG_MESSAGES.BULK_CONFIG_NOT_FOUND,
                            configName);
                    validationOutputData.setSuccess(false);
                    validationOutputData.setMessage(errorMsg);
                    validationOutputData.setErrorCode(HttpServletResponse.SC_NOT_FOUND);
                }
            } catch (HibernateException e) {
                String errorMsg = String.format(DBConstants.BULK_CONFIG_MESSAGES.ERROR_DELETING_BULK_CONFIG,
                        e.getMessage());
                LOGGER.error(errorMsg, e);
                if (tx != null) tx.rollback();
                validationOutputData.setSuccess(false);
                validationOutputData.setMessage(errorMsg);
            }
        } catch (Exception e) {
            String errorMsg = String.format(DBConstants.BULK_CONFIG_MESSAGES.ERROR_DELETING_BULK_CONFIG,
                    e.getMessage());
            LOGGER.error(errorMsg, e);
            validationOutputData.setMessage(errorMsg);
        }
        return validationOutputData;
    }

    /**
     * Load all enabled bulk configs
     *
     * @return List of enabled bulk configs
     */
    @Override
    public List<KruizeBulkConfigEntry> loadEnabledBulkConfigs() throws Exception {
        List<KruizeBulkConfigEntry> bulkConfigs = new ArrayList<>();
        Transaction tx = null;
        try (Session session = KruizeHibernateUtil.getSessionFactory().openSession()) {
            try {
                tx = session.beginTransaction();
                Query<KruizeBulkConfigEntry> query = session.createQuery(
                        LOAD_ALL_ENABLED_BULK_CONFIGS,
                        KruizeBulkConfigEntry.class);
                bulkConfigs = query.list();
                tx.commit();
            } catch (HibernateException e) {
                String errorMsg = String.format(DBConstants.BULK_CONFIG_MESSAGES.ERROR_LOADING_ENABLED_BULK_CONFIGS,
                        e.getMessage());
                LOGGER.error(errorMsg, e);
                if (tx != null) tx.rollback();
                throw new Exception(errorMsg);
            }
        } catch (Exception e) {
            String errorMsg = String.format(DBConstants.BULK_CONFIG_MESSAGES.ERROR_LOADING_ENABLED_BULK_CONFIGS,
                        e.getMessage());
            LOGGER.error(errorMsg, e);
            throw new Exception(errorMsg);
        }
        return bulkConfigs;
    }
}
