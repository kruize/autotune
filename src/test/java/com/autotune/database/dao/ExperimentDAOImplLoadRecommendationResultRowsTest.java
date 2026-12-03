/*******************************************************************************
 * Copyright (c) 2026 IBM Corporation and others.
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

import com.autotune.database.helper.RecommendationResultRow;
import com.autotune.database.init.KruizeHibernateUtil;
import com.autotune.operator.KruizeDeploymentInfo;
import com.autotune.utils.MetricsConfig;
import org.hibernate.Session;
import org.hibernate.SessionFactory;
import org.hibernate.jdbc.ReturningWork;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Calendar;
import java.util.List;
import java.util.TimeZone;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The JDBC loader used by remote-monitoring recommendations reads kruize_results timestamps in the
 * configured hibernate timezone (UTC when unset) and reports the same load timer as the old loader.
 */
public class ExperimentDAOImplLoadRecommendationResultRowsTest {

    private String savedTimeZone;

    @BeforeEach
    public void saveTimeZone() {
        savedTimeZone = KruizeDeploymentInfo.settings_hibernate_time_zone;
    }

    @AfterEach
    public void restoreTimeZone() {
        KruizeDeploymentInfo.settings_hibernate_time_zone = savedTimeZone;
    }

    @Test
    @DisplayName("resolveJdbcTimeZone uses the configured timezone and falls back to UTC")
    public void resolvesConfiguredTimeZone() {
        KruizeDeploymentInfo.settings_hibernate_time_zone = "Asia/Kolkata";
        assertEquals("Asia/Kolkata", ExperimentDAOImpl.resolveJdbcTimeZone().getID());
        KruizeDeploymentInfo.settings_hibernate_time_zone = " ";
        assertEquals("UTC", ExperimentDAOImpl.resolveJdbcTimeZone().getID());
        KruizeDeploymentInfo.settings_hibernate_time_zone = null;
        assertEquals("UTC", ExperimentDAOImpl.resolveJdbcTimeZone().getID());
    }

    @Test
    @DisplayName("binds bounds and reads timestamps with the configured timezone, and records the success timer")
    public void usesConfiguredTimeZoneAndRecordsTimer() throws Exception {
        KruizeDeploymentInfo.settings_hibernate_time_zone = "Asia/Kolkata";
        Timestamp start = Timestamp.from(Instant.parse("2024-01-01T00:00:00Z"));
        Timestamp end = Timestamp.from(Instant.parse("2024-01-02T00:00:00Z"));

        SessionFactory sessionFactory = mock(SessionFactory.class);
        Session session = mock(Session.class);
        Connection connection = mock(Connection.class);
        PreparedStatement statement = mock(PreparedStatement.class);
        ResultSet resultSet = mock(ResultSet.class);
        when(sessionFactory.openSession()).thenReturn(session);
        when(connection.prepareStatement(anyString())).thenReturn(statement);
        when(statement.executeQuery()).thenReturn(resultSet);
        when(resultSet.next()).thenReturn(true, false);
        when(resultSet.getString("experiment_name")).thenReturn("demo-exp");
        when(resultSet.getString("version")).thenReturn("1.0");
        when(resultSet.getString("extended_data")).thenReturn("{}");
        when(resultSet.getTimestamp(org.mockito.ArgumentMatchers.eq("interval_start_time"), any(Calendar.class))).thenReturn(start);
        when(resultSet.getTimestamp(org.mockito.ArgumentMatchers.eq("interval_end_time"), any(Calendar.class))).thenReturn(end);
        doAnswer(invocation -> ((ReturningWork<?>) invocation.getArgument(0)).execute(connection))
                .when(session).doReturningWork(any());

        long before = MetricsConfig.meterRegistry().find("kruizeDB").tag("method", "loadRecommendationResultRows").tag("status", "success").timers()
                .stream().mapToLong(t -> t.count()).sum();
        List<RecommendationResultRow> rows;
        try (var hibernate = mockStatic(KruizeHibernateUtil.class)) {
            hibernate.when(KruizeHibernateUtil::getSessionFactory).thenReturn(sessionFactory);
            rows = new ExperimentDAOImpl().loadRecommendationResultRows("demo-exp", null, start, end);
        }

        assertEquals(1, rows.size());
        assertEquals(start, rows.get(0).getIntervalStartTime());
        assertEquals(end, rows.get(0).getIntervalEndTime());
        ArgumentCaptor<Calendar> boundCalendar = ArgumentCaptor.forClass(Calendar.class);
        verify(statement).setTimestamp(org.mockito.ArgumentMatchers.eq(2), org.mockito.ArgumentMatchers.eq(start), boundCalendar.capture());
        assertEquals(TimeZone.getTimeZone("Asia/Kolkata"), boundCalendar.getValue().getTimeZone());
        verify(statement).setTimestamp(org.mockito.ArgumentMatchers.eq(3), org.mockito.ArgumentMatchers.eq(end), boundCalendar.capture());
        assertEquals(TimeZone.getTimeZone("Asia/Kolkata"), boundCalendar.getAllValues().get(1).getTimeZone());
        ArgumentCaptor<Calendar> readCalendar = ArgumentCaptor.forClass(Calendar.class);
        verify(resultSet).getTimestamp(org.mockito.ArgumentMatchers.eq("interval_start_time"), readCalendar.capture());
        assertEquals(TimeZone.getTimeZone("Asia/Kolkata"), readCalendar.getValue().getTimeZone());
        verify(resultSet).getTimestamp(org.mockito.ArgumentMatchers.eq("interval_end_time"), readCalendar.capture());
        assertEquals(TimeZone.getTimeZone("Asia/Kolkata"), readCalendar.getAllValues().get(1).getTimeZone());

        long after = MetricsConfig.meterRegistry().find("kruizeDB").tag("method", "loadRecommendationResultRows").tag("status", "success").timers()
                .stream().mapToLong(t -> t.count()).sum();
        assertEquals(before + 1, after);
    }

    @Test
    @DisplayName("records the failure timer and keeps the error message when the load fails")
    public void recordsFailureTimer() {
        SessionFactory sessionFactory = mock(SessionFactory.class);
        Session session = mock(Session.class);
        when(sessionFactory.openSession()).thenReturn(session);
        when(session.doReturningWork(any())).thenThrow(new RuntimeException("boom"));

        long before = MetricsConfig.meterRegistry().find("kruizeDB").tag("method", "loadRecommendationResultRows").tag("status", "failure").timers()
                .stream().mapToLong(t -> t.count()).sum();
        try (var hibernate = mockStatic(KruizeHibernateUtil.class)) {
            hibernate.when(KruizeHibernateUtil::getSessionFactory).thenReturn(sessionFactory);
            Exception e = assertThrows(Exception.class, () -> new ExperimentDAOImpl().loadRecommendationResultRows(
                    "demo-exp", null,
                    Timestamp.from(Instant.parse("2024-01-01T00:00:00Z")),
                    Timestamp.from(Instant.parse("2024-01-02T00:00:00Z"))));
            assertEquals("Error while loading results from the database due to : boom", e.getMessage());
        }
        long after = MetricsConfig.meterRegistry().find("kruizeDB").tag("method", "loadRecommendationResultRows").tag("status", "failure").timers()
                .stream().mapToLong(t -> t.count()).sum();
        assertEquals(before + 1, after);
    }
}
