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
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import com.kingsrook.qqq.backend.core.instances.QInstanceValidator;
import com.kingsrook.qqq.backend.core.model.metadata.QAuthenticationType;
import com.kingsrook.qqq.backend.core.model.metadata.QInstance;
import com.kingsrook.qqq.backend.core.model.metadata.authentication.QAuthenticationMetaData;
import com.kingsrook.qqq.backend.core.model.metadata.fields.DynamicDefaultValueBehavior;
import com.kingsrook.qqq.backend.core.model.metadata.fields.QFieldMetaData;
import com.kingsrook.qqq.backend.core.model.metadata.fields.QFieldType;
import com.kingsrook.qqq.backend.core.model.metadata.tables.QTableMetaData;
import com.kingsrook.qqq.backend.module.rdbms.model.metadata.RDBMSBackendMetaData;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;


/*******************************************************************************
 ** Every printing table carries createDate and modifyDate, and no time is kept
 ** as text alone: the metadata, the schema the service installs, and every
 ** statement the service writes a row with.
 *******************************************************************************/
class PrintingTableStandardTest
{
   private static final byte[] LABEL = "^XA^XZ".getBytes(StandardCharsets.UTF_8);



   /***************************************************************************
    ** Whatever table the producer declares has the two dates; a table added
    ** later without them fails here.
    ***************************************************************************/
   @Test
   void everyDeclaredTableHasTheTwoStandardDates() throws Exception
   {
      QInstance instance = instance(new Fixture());
      assertTrue(instance.getTables().size() >= 5, "The printing tables are declared");
      for(QTableMetaData table : instance.getTables().values())
      {
         QFieldMetaData created = table.getFields().get("createDate");
         QFieldMetaData modified = table.getFields().get("modifyDate");
         assertNotNull(created, table.getName() + " has no createDate");
         assertNotNull(modified, table.getName() + " has no modifyDate");
         assertEquals(QFieldType.DATE_TIME, created.getType(), table.getName());
         assertEquals(QFieldType.DATE_TIME, modified.getType(), table.getName());
         assertFalse(created.getIsEditable(), table.getName() + ".createDate is editable");
         assertFalse(modified.getIsEditable(), table.getName() + ".modifyDate is editable");
         assertEquals(DynamicDefaultValueBehavior.CREATE_DATE, created.getBehaviorOnlyIfSet(DynamicDefaultValueBehavior.class), table.getName());
         assertEquals(DynamicDefaultValueBehavior.MODIFY_DATE, modified.getBehaviorOnlyIfSet(DynamicDefaultValueBehavior.class), table.getName());
         assertEquals("create_date", created.getBackendName(), table.getName());
         assertEquals("modify_date", modified.getBackendName(), table.getName());
      }
   }



   /***************************************************************************
    ** A field whose name says it is a time is a date-time field, and none is
    ** named after a text column: a host that derives column names from field
    ** names never reads the ISO-8601 text as a date-time.
    ***************************************************************************/
   @Test
   void noDeclaredFieldKeepsATimeAsText() throws Exception
   {
      QInstance instance = instance(new Fixture());
      Set<String> times = new TreeSet<>();
      for(QTableMetaData table : instance.getTables().values())
      {
         for(QFieldMetaData field : table.getFields().values())
         {
            String name = field.getName();
            assertFalse(name.endsWith("_at") || name.endsWith("At"), table.getName() + "." + name + " is named after a text column");
            if(name.endsWith("_time") || name.endsWith("Time") || name.endsWith("Date") || name.endsWith("_date"))
            {
               assertEquals(QFieldType.DATE_TIME, field.getType(), table.getName() + "." + name);
               times.add(table.getName() + "." + name);
            }
         }
      }
      assertEquals(new TreeSet<>(List.of("printing_deletion.createDate", "printing_deletion.deleted_time", "printing_deletion.modifyDate",
         "printing_device.control_last_poll_time", "printing_device.createDate", "printing_device.last_seen_time", "printing_device.modifyDate", "printing_device.removed_time", "printing_device.revoked_time",
         "printing_device_command.createDate", "printing_device_command.created_time", "printing_device_command.expires_time", "printing_device_command.modifyDate",
         "printing_job.completed_time", "printing_job.createDate", "printing_job.created_time", "printing_job.modifyDate",
         "printing_printer.createDate", "printing_printer.last_seen_time", "printing_printer.modifyDate", "printing_printer.removed_time")), times);
   }



   /***************************************************************************
    ** The schema the service installs: every printing table has create_date and
    ** modify_date, every time kept as text has its date-time column beside it,
    ** all nullable so that the previous version can still write, and the text
    ** columns and their indexes are still there.
    ***************************************************************************/
   @Test
   void initializeInstallsTheStandardDatesAndTheDateTimeColumns() throws Exception
   {
      Fixture fixture = new Fixture();
      Map<String, Map<String, int[]>> schema = schema(fixture);
      assertEquals(new TreeSet<>(PrintingTimes.TABLES), schema.keySet());
      Set<String> texts = new TreeSet<>();
      for(Map.Entry<String, Map<String, int[]>> table : schema.entrySet())
      {
         for(String date : List.of("create_date", "modify_date"))
         {
            int[] column = table.getValue().get(date);
            assertNotNull(column, table.getKey() + " has no " + date);
            assertEquals(Types.TIMESTAMP, column[0], table.getKey() + "." + date);
            assertEquals(1, column[1], table.getKey() + "." + date + " is not nullable");
         }
         for(String name : table.getValue().keySet())
         {
            if(name.endsWith("_at"))
            {
               String stem = name.substring(0, name.length() - "_at".length());
               int[] time = table.getValue().get(stem + "_time");
               assertEquals(Types.VARCHAR, table.getValue().get(name)[0], table.getKey() + "." + name + " is still text");
               assertNotNull(time, table.getKey() + "." + name + " has no date-time column beside it");
               assertEquals(Types.TIMESTAMP, time[0], table.getKey() + "." + stem + "_time");
               assertEquals(1, time[1], table.getKey() + "." + stem + "_time is not nullable");
               texts.add(table.getKey() + "." + name);
            }
         }
      }
      Set<String> listed = new TreeSet<>();
      for(PrintingTimes.Columns columns : PrintingTimes.ALL)
      {
         columns.stems().forEach(stem -> listed.add(columns.table() + "." + stem + "_at"));
      }
      assertEquals(16, texts.size());
      assertEquals(listed, texts);
      Set<String> indexes = indexes(fixture);
      for(String index : List.of("printing_job_dispatch_idx", "printing_job_history_idx", "printing_job_retention_completed_idx", "printing_orphan_tenant_idx", "printing_device_tenant_idx",
         "printing_command_owner_idx", "printing_command_pending_idx", "printing_admission_tenant_time_idx", "printing_admission_device_time_idx",
         "printing_job_dispatch_time_idx", "printing_job_created_time_idx", "printing_job_retention_completed_time_idx", "printing_orphan_tenant_time_idx", "printing_device_tenant_time_idx",
         "printing_command_owner_time_idx", "printing_command_pending_time_idx", "printing_admission_tenant_created_idx", "printing_admission_device_created_idx"))
      {
         assertTrue(indexes.contains(index), index + " is missing");
      }
   }



   /***************************************************************************
    ** Every statement that inserts a row sets both dates, and every date-time
    ** column holds the instant of the text beside it.
    ***************************************************************************/
   @Test
   void everyRowTheServiceWritesHasBothDatesAndItsDateTimes() throws Exception
   {
      Fixture fixture = new Fixture();
      exercise(fixture);
      Set<String> populated = new HashSet<>();
      for(String table : PrintingTimes.TABLES)
      {
         for(JSONObject row : rows(fixture, "SELECT * FROM " + table))
         {
            populated.add(table);
            LocalDateTime created = (LocalDateTime) row.opt("create_date");
            LocalDateTime modified = (LocalDateTime) row.opt("modify_date");
            assertNotNull(created, table + " row without create_date: " + row.keySet());
            assertNotNull(modified, table + " row without modify_date");
            assertFalse(modified.isBefore(created), table + " row modified before it was created");
         }
      }
      assertEquals(new HashSet<>(PrintingTimes.TABLES), populated, "The scenario writes every table");
      for(PrintingTimes.Columns columns : PrintingTimes.ALL)
      {
         for(JSONObject row : rows(fixture, "SELECT * FROM " + columns.table()))
         {
            for(String stem : columns.stems())
            {
               assertEquals(PrintingTimes.column(row.optString(stem + "_at", null)), row.opt(stem + "_time"), columns.table() + "." + stem + "_time is not the instant of " + stem + "_at");
            }
         }
      }
      assertTrue(rows(fixture, "SELECT * FROM printing_job WHERE completed_time IS NOT NULL").size() > 0);
      assertTrue(rows(fixture, "SELECT * FROM printing_device WHERE revoked_time IS NOT NULL AND removed_time IS NOT NULL AND control_last_poll_time IS NOT NULL").size() > 0);
      assertTrue(rows(fixture, "SELECT * FROM printing_printer WHERE removed_time IS NOT NULL").size() > 0);
      assertTrue(rows(fixture, "SELECT * FROM printing_settings WHERE last_run_time IS NOT NULL AND lease_expires_time IS NULL AND lease_expires_at IS NULL").size() > 0);
   }



   /***************************************************************************
    ** A row that is written once and never changed has equal dates: a job
    ** event, an admission, a deletion. Nothing that is verified later (the
    ** event JSON a retained acceptance is checked against) holds either date.
    ***************************************************************************/
   @Test
   void rowsWrittenOnceKeepEqualDates() throws Exception
   {
      Fixture fixture = new Fixture();
      exercise(fixture);
      for(String table : List.of("printing_event", "printing_admission_event", "printing_deletion"))
      {
         List<JSONObject> rows = rows(fixture, "SELECT * FROM " + table);
         assertFalse(rows.isEmpty(), table);
         for(JSONObject row : rows)
         {
            assertEquals(row.get("create_date"), row.get("modify_date"), table);
         }
      }
      for(JSONObject row : rows(fixture, "SELECT * FROM printing_event"))
      {
         assertEquals(row.get("created_time"), row.get("create_date"));
         assertFalse(new JSONObject(row.getString("event_json")).has("create_date"));
      }
      for(JSONObject row : rows(fixture, "SELECT * FROM printing_deletion"))
      {
         assertEquals(PrintingTimes.micros(((LocalDateTime) row.get("deleted_time")).toInstant(java.time.ZoneOffset.UTC)), PrintingTimes.micros(((LocalDateTime) row.get("create_date")).toInstant(java.time.ZoneOffset.UTC)));
      }
   }



   /***************************************************************************
    ** An update moves modify_date and leaves create_date, on every table the
    ** service updates: station, printer, job, command, enrollment, settings and
    ** the usage counter.
    ***************************************************************************/
   @Test
   void anUpdateMovesModifyDateAndLeavesCreateDate() throws Exception
   {
      Fixture fixture = new Fixture();
      PrintingService service = fixture.service;
      String device = fixture.device;
      String job = fixture.submit("job");
      String code = service.createEnrollment("warehouse", "second").getString("enrollmentCode");
      service.deviceControlPoll(device, poll());
      JSONObject command = service.deviceAction(device, action("REFRESH_INVENTORY"), "admin");
      service.getRetentionSettings();

      changed(fixture, "printing_device", "id", device, () -> service.heartbeat(device, new JSONObject().put("agentVersion", "test-2")));
      changed(fixture, "printing_device", "id", device, () -> service.deviceControlPoll(device, poll()));
      changed(fixture, "printing_device", "id", device, () -> service.deviceAction(device, action("PAUSE_DISPATCH"), "admin"));
      changed(fixture, "printing_device", "id", device, () -> service.deviceAction(device, action("RESUME_DISPATCH"), "admin"));
      changed(fixture, "printing_device", "id", device, () -> service.realtimeContact(device));
      changed(fixture, "printing_device", "id", device, () -> service.authorizeAgent(device, fixture.token, "native-user", true));
      String printer = rows(fixture, "SELECT id FROM printing_printer").getFirst().getString("id");
      changed(fixture, "printing_printer", "id", printer, () -> service.enablePrinter(device, "labels", false));
      changed(fixture, "printing_printer", "id", printer, () -> service.enablePrinter(device, "labels", true));
      changed(fixture, "printing_printer", "id", printer, () -> service.inventory(device, new JSONArray().put(printer())));
      service.enablePrinter(device, "labels", true);
      changed(fixture, "printing_job", "id", job, () -> service.claim(device));
      changed(fixture, "printing_job", "id", job, () -> service.event(device, job, new JSONObject().put("eventId", "received").put("status", "RECEIVED")));
      changed(fixture, "printing_job", "id", job, () -> service.event(device, job, new JSONObject().put("eventId", "spooled").put("status", "SPOOLED").put("spoolerJobId", "7")));
      String queued = fixture.submit("queued");
      changed(fixture, "printing_job", "id", queued, () -> service.cancel(device, queued));
      changed(fixture, "printing_device_command", "id", command.getString("commandId"), () -> service.deviceControlReceipt(device, command.getString("commandId"),
         new JSONObject().put("receiptId", "receipt-1").put("outcome", "INVENTORY_REFRESHED").put("completedAt", Instant.now().toString())));
      changed(fixture, "printing_settings", "tenant_id", "tenant-a", () -> service.saveRetentionSettings(30, true));
      changed(fixture, "printing_settings", "tenant_id", "tenant-a", () -> service.saveRealtimeSettings(withoutRevision(service.getRealtimeSettings())));
      changed(fixture, "printing_settings", "tenant_id", "tenant-a", () -> service.saveAdmissionSettings(service.getAdmissionSettings()));
      changed(fixture, "printing_settings", "tenant_id", "tenant-a", service::runRetention);
      changed(fixture, "printing_resource_usage", "device_id", device, () -> fixture.submit("more"));
      String hash = rows(fixture, "SELECT code_hash FROM printing_enrollment WHERE consumed=0").getFirst().getString("code_hash");
      changed(fixture, "printing_enrollment", "code_hash", hash, () -> service.enroll(new JSONObject().put("enrollmentCode", code).put("deviceName", "second").put("agentVersion", "test")));
      changed(fixture, "printing_device", "id", device, () -> service.deviceAction(device, action("REVOKE"), "admin"));
      changed(fixture, "printing_device", "id", device, () -> service.removeDevice(device));
   }



   /***************************************************************************
    ** A database of the previous version: no date-time column beside the text,
    ** no dates. The schema step adds them and fills every row: the date-time
    ** from its text at microseconds, both dates from the row's creation time
    ** where it has one and from the time of the step where it has none.
    ***************************************************************************/
   @Test
   void theSchemaStepFillsTheRowsOfThePreviousVersion() throws Exception
   {
      Fixture fixture = new Fixture();
      exercise(fixture);
      String job = rows(fixture, "SELECT id FROM printing_job ORDER BY created_time").getFirst().getString("id");
      String event = rows(fixture, "SELECT id FROM printing_event").getFirst().getString("id");
      previousSchema(fixture);
      execute(fixture, "UPDATE printing_job SET completed_at=? WHERE id=?", "2026-01-02T03:04:05.123456789Z", job);
      execute(fixture, "UPDATE printing_event SET created_at=? WHERE id=?", "2026-01-02T03:04:06Z", event);
      Instant before = PrintingTimes.micros(Instant.now());
      fixture.service.initialize();
      Instant after = Instant.now();
      for(String table : PrintingTimes.TABLES)
      {
         for(JSONObject row : rows(fixture, "SELECT * FROM " + table))
         {
            LocalDateTime created = (LocalDateTime) row.opt("create_date");
            assertNotNull(created, table);
            assertEquals(created, row.opt("modify_date"), table + ": a filled row has equal dates");
            Instant instant = created.toInstant(java.time.ZoneOffset.UTC);
            if(row.has("created_at"))
            {
               assertEquals(row.get("created_time"), created, table + " is dated by its creation time");
            }
            else if(row.has("deleted_time"))
            {
               assertEquals(row.get("deleted_time"), created, table + " is dated by the deletion it records");
            }
            else
            {
               assertFalse(instant.isBefore(before) || instant.isAfter(after), table + " is dated by the time of the step");
            }
         }
      }
      for(PrintingTimes.Columns columns : PrintingTimes.ALL)
      {
         for(JSONObject row : rows(fixture, "SELECT * FROM " + columns.table()))
         {
            for(String stem : columns.stems())
            {
               assertEquals(PrintingTimes.column(row.optString(stem + "_at", null)), row.opt(stem + "_time"), columns.table() + "." + stem + "_time");
            }
         }
      }
      assertEquals(LocalDateTime.parse("2026-01-02T03:04:05.123456"), rows(fixture, "SELECT completed_time FROM printing_job WHERE id='" + job + "'").getFirst().get("completed_time"), "Digits beyond microseconds are dropped");
      JSONObject whole = rows(fixture, "SELECT created_time, create_date FROM printing_event WHERE id='" + event + "'").getFirst();
      assertEquals(LocalDateTime.parse("2026-01-02T03:04:06"), whole.get("created_time"));
      assertEquals(LocalDateTime.parse("2026-01-02T03:04:06"), whole.get("create_date"));
      Map<String, List<String>> once = snapshot(fixture);
      fixture.service.initialize();
      assertEquals(once, snapshot(fixture), "A second run of the step changes nothing");
   }



   /***************************************************************************
    ** A text that is not a time does not stop the schema step and is not
    ** guessed at: its date-time column stays empty, and the row is dated by the
    ** time of the step when the unreadable text was its creation time.
    ***************************************************************************/
   @Test
   void aTextThatIsNotATimeLeavesItsDateTimeEmpty() throws Exception
   {
      Fixture fixture = new Fixture();
      exercise(fixture);
      String job = fixture.submit("unreadable");
      String event = rows(fixture, "SELECT id FROM printing_event").getFirst().getString("id");
      String station = rows(fixture, "SELECT id FROM printing_device").getFirst().getString("id");
      previousSchema(fixture);
      execute(fixture, "UPDATE printing_job SET completed_at=? WHERE id=?", "last tuesday", job);
      execute(fixture, "UPDATE printing_event SET created_at=? WHERE id=?", "2026-02-30T00:00:00Z", event);
      execute(fixture, "UPDATE printing_device SET last_seen_at=?, removed_at=? WHERE id=?", "", "2026-13-01T00:00:00Z", station);
      Instant before = PrintingTimes.micros(Instant.now());
      fixture.service.initialize();
      assertNull(rows(fixture, "SELECT completed_time FROM printing_job WHERE id='" + job + "'").getFirst().opt("completed_time"));
      assertNotNull(rows(fixture, "SELECT created_time FROM printing_job WHERE id='" + job + "'").getFirst().opt("created_time"));
      JSONObject undated = rows(fixture, "SELECT created_time, create_date, modify_date FROM printing_event WHERE id='" + event + "'").getFirst();
      assertNull(undated.opt("created_time"));
      assertFalse(((LocalDateTime) undated.get("create_date")).toInstant(java.time.ZoneOffset.UTC).isBefore(before));
      JSONObject device = rows(fixture, "SELECT last_seen_time, removed_time, removed_at FROM printing_device WHERE id='" + station + "'").getFirst();
      assertNull(device.opt("last_seen_time"));
      assertNull(device.opt("removed_time"));
      assertEquals("2026-13-01T00:00:00Z", device.getString("removed_at"), "The text is left as it was");
      fixture.service.initialize();
      assertNull(rows(fixture, "SELECT created_time FROM printing_event WHERE id='" + event + "'").getFirst().opt("created_time"));
   }



   /***************************************************************************
    ** A host schema without the columns refuses writes loudly instead of
    ** storing a row without its dates.
    ***************************************************************************/
   @Test
   void aSchemaWithoutTheColumnsFailsLoudly() throws Exception
   {
      Fixture fixture = new Fixture();
      previousSchema(fixture);
      SQLException refused = assertThrows(SQLException.class, () -> fixture.service.heartbeat(fixture.device, new JSONObject().put("agentVersion", "test")));
      assertTrue(String.valueOf(refused.getMessage()).toLowerCase(Locale.ROOT).contains("last_seen_time"), String.valueOf(refused.getMessage()));
   }



   /***************************************************************************
    ** Run one write and require that it moved modify_date of the row and left
    ** its create_date.
    ***************************************************************************/
   private static void changed(Fixture fixture, String table, String key, String id, Write write) throws Exception
   {
      JSONObject before = rows(fixture, "SELECT create_date, modify_date FROM " + table + " WHERE " + key + "='" + id + "'").getFirst();
      Thread.sleep(2);
      write.run();
      JSONObject after = rows(fixture, "SELECT create_date, modify_date FROM " + table + " WHERE " + key + "='" + id + "'").getFirst();
      assertEquals(before.get("create_date"), after.get("create_date"), table + ": create_date moved");
      assertNotEquals(before.get("modify_date"), after.get("modify_date"), table + ": modify_date did not move");
      assertTrue(((LocalDateTime) after.get("modify_date")).isAfter((LocalDateTime) before.get("modify_date")), table + ": modify_date went back");
   }



   /***************************************************************************
    ** One write of the service.
    ***************************************************************************/
   @FunctionalInterface
   private interface Write
   {
      /***********************************************************************
       ** Perform it.
       ***********************************************************************/
      void run() throws Exception;
   }



   /***************************************************************************
    ** Write every table through the service: enrollment, heartbeat, inventory,
    ** approval, jobs and their events, controls, an upload that fails after its
    ** reservation, retention, removal and deletion.
    ***************************************************************************/
   private static void exercise(Fixture fixture) throws Exception
   {
      PrintingService service = fixture.service;
      String device = fixture.device;
      service.heartbeat(device, new JSONObject().put("agentVersion", "test").put("profile", new JSONObject().put("name", "Packing").put("description", "Bench").put("location", "Dock")));
      String printed = fixture.submit("printed");
      service.claim(device);
      service.event(device, printed, new JSONObject().put("eventId", "event-received").put("status", "RECEIVED"));
      service.event(device, printed, new JSONObject().put("eventId", "event-spooled").put("status", "SPOOLED").put("spoolerJobId", "42"));
      service.event(device, printed, new JSONObject().put("eventId", "event-completed").put("status", "SPOOLER_COMPLETED"));
      String canceled = fixture.submit("canceled");
      service.cancel(device, canceled);
      service.deviceControlPoll(device, poll());
      JSONObject refresh = service.deviceAction(device, action("REFRESH_INVENTORY"), "admin");
      service.deviceControlReceipt(device, refresh.getString("commandId"), new JSONObject().put("receiptId", "receipt").put("outcome", "INVENTORY_REFRESHED").put("completedAt", Instant.now().toString()));
      service.deviceAction(device, action("PAUSE_DISPATCH"), "admin");
      service.deviceAction(device, action("RESUME_DISPATCH"), "admin");
      service.deviceAction(device, action("CLEAR_QUEUE"), "admin");
      service.realtimeContact(device);
      service.saveRetentionSettings(365, true);
      service.runRetention();
      // A second station: one printer archived, then the station revoked and archived; a third deleted with a queued job.
      String archived = fixture.enroll("archived");
      service.inventory(archived, new JSONArray().put(printer()));
      service.removePrinter(archived, "labels");
      service.deviceControlPoll(archived, poll());
      service.deviceAction(archived, action("REVOKE"), "admin");
      service.removeDevice(archived);
      String deleted = fixture.enroll("deleted");
      service.inventory(deleted, new JSONArray().put(printer()));
      service.enablePrinter(deleted, "labels", true);
      service.submit(request(deleted, "goes-with-its-station"));
      service.deleteDevice(deleted, "admin");
      service.createEnrollment("warehouse", "never used");
      // An upload whose acknowledgement fails leaves its reservation for cleanup.
      Uploads uploads = new Uploads();
      service.configureStorage(uploads, "printing_documents");
      uploads.fail = true;
      assertThrows(SQLException.class, () -> fixture.submit("upload-fails"));
      uploads.fail = false;
      assertEquals(1, rows(fixture, "SELECT id FROM printing_document_orphan").size());
   }



   /***************************************************************************
    ** Return the tables to the schema of the previous version: the new columns
    ** and their indexes are gone (print jobs keep created_time, which that
    ** version already had).
    ***************************************************************************/
   static void previousSchema(Fixture fixture) throws Exception
   {
      for(String index : List.of("printing_job_dispatch_time_idx", "printing_job_retention_completed_time_idx", "printing_orphan_tenant_time_idx", "printing_device_tenant_time_idx",
         "printing_command_owner_time_idx", "printing_command_pending_time_idx", "printing_admission_tenant_created_idx", "printing_admission_device_created_idx"))
      {
         execute(fixture, "DROP INDEX " + index);
      }
      for(PrintingTimes.Columns columns : PrintingTimes.ALL)
      {
         for(String stem : columns.stems())
         {
            if(!"printing_job".equals(columns.table()) || !"created".equals(stem))
            {
               execute(fixture, "ALTER TABLE " + columns.table() + " DROP COLUMN " + stem + "_time");
            }
         }
      }
      for(String table : PrintingTimes.TABLES)
      {
         execute(fixture, "ALTER TABLE " + table + " DROP COLUMN create_date");
         execute(fixture, "ALTER TABLE " + table + " DROP COLUMN modify_date");
      }
   }



   /***************************************************************************
    ** Every date and date-time of every row, to compare two states.
    ***************************************************************************/
   private static Map<String, List<String>> snapshot(Fixture fixture) throws Exception
   {
      Map<String, List<String>> result = new TreeMap<>();
      for(String table : PrintingTimes.TABLES)
      {
         List<String> values = new ArrayList<>();
         for(JSONObject row : rows(fixture, "SELECT * FROM " + table))
         {
            StringBuilder line = new StringBuilder();
            for(String column : new TreeSet<>(row.keySet()))
            {
               if(column.endsWith("_time") || column.endsWith("_date"))
               {
                  line.append(column).append('=').append(row.get(column)).append(' ');
               }
            }
            values.add(line.toString());
         }
         values.sort(null);
         result.put(table, values);
      }
      return result;
   }



   /***************************************************************************
    ** Column type and nullability of every printing table, lower-case names.
    ***************************************************************************/
   private static Map<String, Map<String, int[]>> schema(Fixture fixture) throws Exception
   {
      Map<String, Map<String, int[]>> result = new TreeMap<>();
      try(Connection connection = fixture.source.getConnection(); ResultSet columns = connection.getMetaData().getColumns(null, "PUBLIC", "%", "%"))
      {
         while(columns.next())
         {
            String table = columns.getString("TABLE_NAME").toLowerCase(Locale.ROOT);
            if(table.startsWith("printing_"))
            {
               result.computeIfAbsent(table, name -> new HashMap<>()).put(columns.getString("COLUMN_NAME").toLowerCase(Locale.ROOT), new int[] {columns.getInt("DATA_TYPE"), columns.getInt("NULLABLE")});
            }
         }
      }
      return result;
   }



   /***************************************************************************
    ** The names of the indexes of the printing tables, lower-case.
    ***************************************************************************/
   private static Set<String> indexes(Fixture fixture) throws Exception
   {
      Set<String> result = new HashSet<>();
      try(Connection connection = fixture.source.getConnection())
      {
         for(String table : PrintingTimes.TABLES)
         {
            try(ResultSet indexes = connection.getMetaData().getIndexInfo(null, "PUBLIC", table, false, false))
            {
               while(indexes.next())
               {
                  result.add(String.valueOf(indexes.getString("INDEX_NAME")).toLowerCase(Locale.ROOT));
               }
            }
         }
      }
      return result;
   }



   /***************************************************************************
    ** Read rows as the service reads them: a date-time is a LocalDateTime.
    ***************************************************************************/
   static List<JSONObject> rows(Fixture fixture, String sql, Object... values) throws Exception
   {
      try(Connection connection = fixture.source.getConnection())
      {
         return PrintingService.query(connection, sql, values);
      }
   }



   /***************************************************************************
    ** Run one statement with bound values.
    ***************************************************************************/
   static void execute(Fixture fixture, String sql, Object... values) throws Exception
   {
      try(Connection connection = fixture.source.getConnection())
      {
         PrintingService.update(connection, sql, values);
      }
   }



   /***************************************************************************
    ** The realtime settings as they are saved: without their revision.
    ***************************************************************************/
   private static JSONObject withoutRevision(JSONObject settings)
   {
      settings.remove("revision");
      return settings;
   }



   /***************************************************************************
    ** One synthetic label queue.
    ***************************************************************************/
   static JSONObject printer()
   {
      return new JSONObject().put("printerId", "labels").put("name", "Labels").put("status", "READY").put("formats", new JSONArray(List.of("ZPL")));
   }



   /***************************************************************************
    ** One synthetic label for a station's queue.
    ***************************************************************************/
   static JSONObject request(String device, String key)
   {
      return new JSONObject().put("deviceId", device).put("printerId", "labels").put("title", key).put("format", "ZPL")
         .put("contentBase64", Base64.getEncoder().encodeToString(LABEL)).put("idempotencyKey", key);
   }



   /***************************************************************************
    ** A control poll of a connector that supports every remote command.
    ***************************************************************************/
   static JSONObject poll()
   {
      return new JSONObject().put("controlVersion", 1).put("agentVersion", "test").put("capabilities", new JSONArray(List.of("REFRESH_INVENTORY", "CANCEL_SPOOL"))).put("lastAppliedRevision", 0);
   }



   /***************************************************************************
    ** One administrator action issued now.
    ***************************************************************************/
   static JSONObject action(String name)
   {
      return new JSONObject().put("requestId", UUID.randomUUID().toString()).put("issuedAt", Instant.now().toString()).put("action", name);
   }



   /***************************************************************************
    ** The QBit's own tables on a real RDBMS backend over the fixture database.
    ***************************************************************************/
   static QInstance instance(Fixture fixture) throws Exception
   {
      QInstance instance = new QInstance();
      String backend = "printing-test-" + UUID.randomUUID();
      instance.withInstanceDefaultAuthentication(new QAuthenticationMetaData().withName("mock").withType(QAuthenticationType.MOCK));
      instance.addBackend(new RDBMSBackendMetaData().withName(backend).withVendor("h2").withHostName("mem").withDatabaseName("test").withUsername("sa").withPassword("").withJdbcUrl(fixture.source.url()));
      new PrintingQBitProducer().withConfig(new PrintingQBitConfig().withBackendName(backend).withService(fixture.service)).produce(instance, "printing");
      new QInstanceValidator().validate(instance);
      return instance;
   }



   /***************************************************************************
    ** One isolated database with an enrolled station and an approved queue.
    ***************************************************************************/
   static final class Fixture
   {
      final DriverDataSource source = new DriverDataSource("jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1;DATABASE_TO_UPPER=FALSE", "sa", "");
      final PrintingService service = new PrintingService(source, "tenant-a");
      final String device;
      final String token;



      /***********************************************************************
       ** Install the schema and pair the first station.
       ***********************************************************************/
      Fixture() throws Exception
      {
         service.initialize();
         JSONObject enrolled = service.enroll(service.createEnrollment("warehouse", "station").put("deviceName", "station").put("agentVersion", "test"));
         device = enrolled.getString("deviceId");
         token = enrolled.getString("deviceToken");
         service.inventory(device, new JSONArray().put(printer()));
         service.enablePrinter(device, "labels", true);
      }



      /***********************************************************************
       ** Pair another station.
       ***********************************************************************/
      String enroll(String name) throws Exception
      {
         return service.enroll(service.createEnrollment("warehouse", name).put("deviceName", name).put("agentVersion", "test")).getString("deviceId");
      }



      /***********************************************************************
       ** Queue one label on the first station.
       ***********************************************************************/
      String submit(String key) throws Exception
      {
         return service.submit(request(device, key)).getString("jobId");
      }
   }



   /***************************************************************************
    ** Document storage in memory whose acknowledgement can be made to fail.
    ***************************************************************************/
   static final class Uploads extends PrintingDocumentStorage
   {
      private final Map<String, byte[]> objects = new HashMap<>();
      boolean fail;



      /***********************************************************************
       ** The same tenant prefix as production references.
       ***********************************************************************/
      Uploads()
      {
         super(new QInstance(), "tenant-a", true);
      }



      /***********************************************************************
       ** No storage metadata is validated here.
       ***********************************************************************/
      @Override
      public String binding(String table)
      {
         return "standard-fixture";
      }



      /***********************************************************************
       ** Keep the object; optionally fail after it was written.
       ***********************************************************************/
      @Override
      public void put(String table, String reference, String format, byte[] content) throws SQLException
      {
         objects.put(reference, content.clone());
         if(fail)
         {
            throw new SQLException("Synthetic upload acknowledgement failure");
         }
      }



      /***********************************************************************
       ** Read the synthetic object.
       ***********************************************************************/
      @Override
      public byte[] get(String table, String reference, int maximum) throws SQLException
      {
         byte[] content = objects.get(reference);
         if(content == null)
         {
            throw new SQLException("Synthetic object was removed");
         }
         return content.clone();
      }



      /***********************************************************************
       ** Deletion fails while uploads fail, so the reservation stays.
       ***********************************************************************/
      @Override
      public void delete(String table, String reference) throws SQLException
      {
         if(fail)
         {
            throw new SQLException("Synthetic delete failure");
         }
         objects.remove(reference);
      }
   }
}
