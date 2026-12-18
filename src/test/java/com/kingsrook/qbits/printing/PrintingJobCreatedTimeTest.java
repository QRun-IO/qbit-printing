/*
 * Copyright (c) 2021-2025 Kingsrook, LLC
 * SPDX-License-Identifier: Apache-2.0
 */

/*
 * QQQ - Low-code Application Framework for Engineers.
 * Copyright (C) 2021-2025.  Kingsrook, LLC
 * 651 N Broad St Ste 205 # 6917 | Middletown DE 19709 | United States
 * contact@kingsrook.com
 * https://github.com/Kingsrook/
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.kingsrook.qbits.printing;


import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import com.kingsrook.qqq.backend.core.actions.tables.AggregateAction;
import com.kingsrook.qqq.backend.core.actions.tables.QueryAction;
import com.kingsrook.qqq.backend.core.context.QContext;
import com.kingsrook.qqq.backend.core.exceptions.QException;
import com.kingsrook.qqq.backend.core.instances.QInstanceValidator;
import com.kingsrook.qqq.backend.core.model.actions.tables.aggregate.Aggregate;
import com.kingsrook.qqq.backend.core.model.actions.tables.aggregate.AggregateInput;
import com.kingsrook.qqq.backend.core.model.actions.tables.aggregate.AggregateOperator;
import com.kingsrook.qqq.backend.core.model.actions.tables.aggregate.AggregateResult;
import com.kingsrook.qqq.backend.core.model.actions.tables.aggregate.DateBucket;
import com.kingsrook.qqq.backend.core.model.actions.tables.aggregate.DateBucketUnit;
import com.kingsrook.qqq.backend.core.model.actions.tables.aggregate.GroupBy;
import com.kingsrook.qqq.backend.core.model.actions.tables.query.QCriteriaOperator;
import com.kingsrook.qqq.backend.core.model.actions.tables.query.QFilterCriteria;
import com.kingsrook.qqq.backend.core.model.actions.tables.query.QFilterOrderBy;
import com.kingsrook.qqq.backend.core.model.actions.tables.query.QQueryFilter;
import com.kingsrook.qqq.backend.core.model.actions.tables.query.QueryInput;
import com.kingsrook.qqq.backend.core.model.actions.tables.query.expressions.NowWithOffset;
import com.kingsrook.qqq.backend.core.model.data.QRecord;
import com.kingsrook.qqq.backend.core.model.metadata.QAuthenticationType;
import com.kingsrook.qqq.backend.core.model.metadata.QInstance;
import com.kingsrook.qqq.backend.core.model.metadata.authentication.QAuthenticationMetaData;
import com.kingsrook.qqq.backend.core.model.metadata.fields.QFieldMetaData;
import com.kingsrook.qqq.backend.core.model.metadata.fields.QFieldType;
import com.kingsrook.qqq.backend.core.model.session.QSession;
import com.kingsrook.qqq.backend.core.model.session.QUser;
import com.kingsrook.qqq.backend.core.utils.ValueUtils;
import com.kingsrook.qqq.backend.module.rdbms.model.metadata.RDBMSBackendMetaData;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;


/*******************************************************************************
 ** Print jobs carry their creation instant as a real UTC timestamp that QQQ
 ** filters, sorts and date-buckets, beside the ISO-8601 text the queue SQL uses.
 *******************************************************************************/
class PrintingJobCreatedTimeTest
{
   /***************************************************************************
    ** A submitted job stores one instant in both columns, the timestamp in UTC.
    ***************************************************************************/
   @Test
   void submittedJobStoresTheCreationInstantAsAUtcTimestamp() throws Exception
   {
      DriverDataSource source = source();
      PrintingService service = new PrintingService(source, "tenant-a");
      service.initialize();
      String device = enroll(service);
      Instant before = Instant.now();
      String job = submit(service, device, "recent");
      Instant after = Instant.now();
      Instant text = Instant.parse(text(source, job));
      Instant timestamp = timestamp(source, job).toInstant(ZoneOffset.UTC);
      assertFalse(text.isBefore(before) || text.isAfter(after), text + " is outside " + before + " to " + after);
      assertTrue(Duration.between(text, timestamp).abs().compareTo(Duration.ofNanos(1000)) <= 0, text + " and " + timestamp + " are different instants");
   }



   /***************************************************************************
    ** The job table exposes a DATE_TIME field in the default columns; the text column is not a field.
    ***************************************************************************/
   @Test
   void metadataExposesCreatedAsADateTimeField() throws Exception
   {
      QInstance instance = instance(source());
      QFieldMetaData created = instance.getTable(PrintingTables.JOB).getField("created_time");
      assertEquals(QFieldType.DATE_TIME, created.getType());
      assertEquals("Created", created.getLabel());
      assertFalse(instance.getTable(PrintingTables.JOB).getFields().containsKey("created_at"));
      var columns = (PrintingQBitProducer.DefaultColumns) instance.getTable(PrintingTables.JOB).getSupplementalMetaData("nextUi");
      assertTrue(columns.getDefaultColumns().contains("created_time"));
      assertFalse(columns.getDefaultColumns().contains("created_at"));
   }



   /***************************************************************************
    ** "Created in the last day" selects, sorts and counts by format through QQQ.
    ***************************************************************************/
   @Test
   void relativeDateCriteriaSelectRecentJobsOnly() throws Exception
   {
      DriverDataSource source = source();
      QInstance instance = instance(source);
      PrintingService service = new PrintingService(source, "tenant-a");
      String device = enroll(service);
      String recent = submit(service, device, "recent");
      String old = submit(service, device, "old");
      age(source, old, Instant.now().minus(3, ChronoUnit.DAYS));
      QContext.init(instance, viewer());
      try
      {
         QQueryFilter lastDay = new QQueryFilter(new QFilterCriteria("created_time", QCriteriaOperator.GREATER_THAN_OR_EQUALS, NowWithOffset.minus(1, ChronoUnit.DAYS)));
         List<QRecord> rows = new QueryAction().execute(new QueryInput().withTableName(PrintingTables.JOB).withFilter(lastDay)).getRecords();
         assertEquals(List.of(recent), ids(rows));
         Instant created = rows.getFirst().getValueInstant("created_time");
         assertTrue(Duration.between(created, Instant.now()).abs().compareTo(Duration.ofMinutes(5)) < 0, created + " is not the current UTC instant");
         QQueryFilter earlier = new QQueryFilter(new QFilterCriteria("created_time", QCriteriaOperator.LESS_THAN, NowWithOffset.minus(1, ChronoUnit.DAYS)));
         assertEquals(List.of(old), ids(new QueryAction().execute(new QueryInput().withTableName(PrintingTables.JOB).withFilter(earlier)).getRecords()));
         QQueryFilter newestFirst = new QQueryFilter().withOrderBy(new QFilterOrderBy("created_time", false));
         assertEquals(List.of(recent, old), ids(new QueryAction().execute(new QueryInput().withTableName(PrintingTables.JOB).withFilter(newestFirst)).getRecords()));
         Aggregate count = new Aggregate("id", AggregateOperator.COUNT);
         GroupBy format = new GroupBy(QFieldType.STRING, "format");
         List<AggregateResult> byFormat = new AggregateAction().execute(new AggregateInput(PrintingTables.JOB).withFilter(lastDay).withAggregate(count).withGroupBy(format)).getResults();
         assertEquals(1, byFormat.size());
         assertEquals("ZPL", byFormat.getFirst().getGroupByValue(format));
         assertEquals(1, ValueUtils.getValueAsInteger(byFormat.getFirst().getAggregateValue(count)));
         GroupBy day = new GroupBy(QFieldType.DATE_TIME, "created_time").withBucket(new DateBucket(DateBucketUnit.DAY));
         List<AggregateResult> byDay = new AggregateAction().execute(new AggregateInput(PrintingTables.JOB).withAggregate(count).withGroupBy(day)).getResults();
         assertEquals(2, byDay.size());
         for(AggregateResult bucket : byDay)
         {
            assertNotNull(bucket.getGroupByValue(day));
            assertEquals(1, ValueUtils.getValueAsInteger(bucket.getAggregateValue(count)));
         }
      }
      finally
      {
         QContext.clear();
      }
   }



   /***************************************************************************
    ** Rows written before the column existed receive their timestamp from the text.
    ***************************************************************************/
   @Test
   void initializeBackfillsExistingJobs() throws Exception
   {
      DriverDataSource source = source();
      PrintingService service = new PrintingService(source, "tenant-a");
      service.initialize();
      String device = enroll(service);
      String fractional = submit(service, device, "fractional");
      String whole = submit(service, device, "whole");
      dropCreatedTime(source);
      execute(source, "UPDATE printing_job SET created_at=? WHERE id=?", "2026-01-02T03:04:05.123456Z", fractional);
      execute(source, "UPDATE printing_job SET created_at=? WHERE id=?", "2025-12-31T23:59:59Z", whole);
      service.initialize();
      service.initialize();
      assertEquals(LocalDateTime.parse("2026-01-02T03:04:05.123456"), timestamp(source, fractional));
      assertEquals(LocalDateTime.parse("2025-12-31T23:59:59"), timestamp(source, whole));
      assertNotNull(timestamp(source, submit(service, device, "after")));
   }



   /***************************************************************************
    ** A host schema without the column refuses submissions and reads; no job is stored without its timestamp.
    ***************************************************************************/
   @Test
   void schemaWithoutTheColumnFailsLoudly() throws Exception
   {
      DriverDataSource source = source();
      QInstance instance = instance(source);
      PrintingService service = new PrintingService(source, "tenant-a");
      String device = enroll(service);
      dropCreatedTime(source);
      SQLException refused = assertThrows(SQLException.class, () -> submit(service, device, "refused"));
      assertTrue(String.valueOf(refused.getMessage()).toLowerCase(Locale.ROOT).contains("created_time"), String.valueOf(refused.getMessage()));
      try(Connection connection = source.getConnection(); PreparedStatement statement = connection.prepareStatement("SELECT COUNT(*) FROM printing_job"); ResultSet rows = statement.executeQuery())
      {
         assertTrue(rows.next());
         assertEquals(0, rows.getInt(1));
      }
      QContext.init(instance, viewer());
      try
      {
         assertThrows(QException.class, () -> new QueryAction().execute(new QueryInput().withTableName(PrintingTables.JOB)));
      }
      finally
      {
         QContext.clear();
      }
   }



   /***************************************************************************
    ** Independent shared-connection H2 database for each test.
    ***************************************************************************/
   private static DriverDataSource source()
   {
      return new DriverDataSource("jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1;DATABASE_TO_UPPER=FALSE", "sa", "");
   }



   /***************************************************************************
    ** A real RDBMS instance binds the QBit and service to one isolated database.
    ***************************************************************************/
   private static QInstance instance(DriverDataSource source) throws Exception
   {
      PrintingService service = new PrintingService(source, "tenant-a");
      service.initialize();
      QInstance instance = new QInstance();
      String backend = "printing-test-" + UUID.randomUUID();
      instance.withInstanceDefaultAuthentication(new QAuthenticationMetaData().withName("mock").withType(QAuthenticationType.MOCK));
      instance.addBackend(new RDBMSBackendMetaData().withName(backend).withVendor("h2").withHostName("mem").withDatabaseName("test").withUsername("sa").withPassword("").withJdbcUrl(source.url()));
      new PrintingQBitProducer().withConfig(new PrintingQBitConfig().withBackendName(backend).withService(service)).produce(instance, "printing");
      new QInstanceValidator().validate(instance);
      return instance;
   }



   /***************************************************************************
    ** An ordinary scoped administrator, never the all-powerful system session.
    ***************************************************************************/
   private static QSession viewer()
   {
      return new QSession().withUser(new QUser().withIdReference("viewer")).withSecurityKeyValue("printing_tenant", "tenant-a").withPermission("printing_admin");
   }



   /***************************************************************************
    ** Enroll one device with an approved synthetic label queue.
    ***************************************************************************/
   private static String enroll(PrintingService service) throws Exception
   {
      JSONObject code = service.createEnrollment("warehouse", "station");
      String device = service.enroll(code.put("deviceName", "station").put("agentVersion", "test")).getString("deviceId");
      service.inventory(device, new JSONArray().put(new JSONObject().put("printerId", "labels").put("name", "Labels").put("status", "READY").put("formats", new JSONArray(List.of("ZPL")))));
      service.enablePrinter(device, "labels", true);
      return device;
   }



   /***************************************************************************
    ** Submit one synthetic label through the service; nothing leaves the test database.
    ***************************************************************************/
   private static String submit(PrintingService service, String device, String key) throws Exception
   {
      return service.submit(new JSONObject().put("deviceId", device).put("printerId", "labels").put("title", key + " job").put("format", "ZPL")
         .put("contentBase64", Base64.getEncoder().encodeToString("^XA^XZ".getBytes(StandardCharsets.UTF_8))).put("idempotencyKey", key)).getString("jobId");
   }



   /***************************************************************************
    ** Record identifiers in result order.
    ***************************************************************************/
   private static List<String> ids(List<QRecord> rows)
   {
      return rows.stream().map(row -> row.getValueString("id")).toList();
   }



   /***************************************************************************
    ** Move the creation of one job to an earlier instant in both columns.
    ***************************************************************************/
   private static void age(DriverDataSource source, String job, Instant created) throws SQLException
   {
      execute(source, "UPDATE printing_job SET created_at=?, created_time=? WHERE id=?", created.toString(), LocalDateTime.ofInstant(created, ZoneOffset.UTC), job);
   }



   /***************************************************************************
    ** Return the schema to its shape before the column was added.
    ***************************************************************************/
   private static void dropCreatedTime(DriverDataSource source) throws SQLException
   {
      execute(source, "DROP INDEX printing_job_created_time_idx");
      execute(source, "DROP INDEX printing_job_dispatch_time_idx");
      execute(source, "ALTER TABLE printing_job DROP COLUMN created_time");
   }



   /***************************************************************************
    ** The stored ISO-8601 text of one job.
    ***************************************************************************/
   private static String text(DriverDataSource source, String job) throws SQLException
   {
      try(Connection connection = source.getConnection(); PreparedStatement statement = connection.prepareStatement("SELECT created_at FROM printing_job WHERE id=?"))
      {
         statement.setString(1, job);
         try(ResultSet rows = statement.executeQuery())
         {
            assertTrue(rows.next());
            return rows.getString(1);
         }
      }
   }



   /***************************************************************************
    ** The stored timestamp of one job, without any time zone conversion.
    ***************************************************************************/
   private static LocalDateTime timestamp(DriverDataSource source, String job) throws SQLException
   {
      try(Connection connection = source.getConnection(); PreparedStatement statement = connection.prepareStatement("SELECT created_time FROM printing_job WHERE id=?"))
      {
         statement.setString(1, job);
         try(ResultSet rows = statement.executeQuery())
         {
            assertTrue(rows.next());
            return rows.getObject(1, LocalDateTime.class);
         }
      }
   }



   /***************************************************************************
    ** Run one statement with bound values.
    ***************************************************************************/
   private static void execute(DriverDataSource source, String sql, Object... values) throws SQLException
   {
      try(Connection connection = source.getConnection())
      {
         PrintingService.update(connection, sql, values);
      }
   }
}
