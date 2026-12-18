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


import javax.sql.DataSource;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.security.SecureRandom;
import java.sql.Connection;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.TimeZone;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import com.kingsrook.qbits.printing.PrintingTableStandardTest.Fixture;
import com.kingsrook.qqq.backend.core.actions.tables.QueryAction;
import com.kingsrook.qqq.backend.core.context.QContext;
import com.kingsrook.qqq.backend.core.model.actions.tables.query.QCriteriaOperator;
import com.kingsrook.qqq.backend.core.model.actions.tables.query.QQueryFilter;
import com.kingsrook.qqq.backend.core.model.actions.tables.query.QueryInput;
import com.kingsrook.qqq.backend.core.model.session.QSession;
import com.kingsrook.qqq.backend.core.model.session.QUser;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.jupiter.api.Test;
import static com.kingsrook.qbits.printing.PrintingTableStandardTest.action;
import static com.kingsrook.qbits.printing.PrintingTableStandardTest.execute;
import static com.kingsrook.qbits.printing.PrintingTableStandardTest.poll;
import static com.kingsrook.qbits.printing.PrintingTableStandardTest.printer;
import static com.kingsrook.qbits.printing.PrintingTableStandardTest.request;
import static com.kingsrook.qbits.printing.PrintingTableStandardTest.rows;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;


/*******************************************************************************
 ** Every comparison and sort by time runs on the date-time columns and decides
 ** what the text decided: at equal instants, below a second, across time zones,
 ** and for a row a node of the previous version wrote with its text alone.
 *******************************************************************************/
class PrintingTimeColumnsTest
{
   /** The statement with which the previous version (1.2.0-RC.5) takes the cleanup lease: the text alone. */
   private static final String PREVIOUS_ACQUIRE = "UPDATE printing_settings SET lease_token=?, lease_expires_at=? WHERE tenant_id=? AND (lease_expires_at IS NULL OR lease_expires_at<?)";



   /***************************************************************************
    ** An ISO-8601 text names one instant, whatever its offset or precision;
    ** anything else names none and is never guessed at.
    ***************************************************************************/
   @Test
   void aTextNamesOneInstantOrNone()
   {
      Instant instant = Instant.parse("2026-11-09T14:03:22.123456789Z");
      assertEquals(instant, PrintingTimes.parse("2026-11-09T14:03:22.123456789Z"));
      assertEquals(instant, PrintingTimes.parse("2026-11-09T09:03:22.123456789-05:00"));
      assertEquals(instant, PrintingTimes.parse("2026-11-09T19:33:22.123456789+05:30"));
      assertEquals(Instant.parse("2026-11-09T14:03:22Z"), PrintingTimes.parse("2026-11-09T14:03:22.000Z"));
      for(String text : new String[] {null, "", "  ", "yesterday", "2026-02-30T00:00:00Z", "2026-11-09 14:03:22", "2026-11-09", "1762696800", "2026-11-09T14:03:22"})
      {
         assertNull(PrintingTimes.parse(text), String.valueOf(text));
         assertNull(PrintingTimes.column(text), String.valueOf(text));
      }
   }



   /***************************************************************************
    ** A date-time column holds UTC at microseconds, the digits beyond dropped,
    ** whatever the time zone of the JVM: also for an hour that zone skips.
    ***************************************************************************/
   @Test
   void aColumnHoldsUtcAtMicroseconds()
   {
      assertEquals(LocalDateTime.parse("2026-11-09T14:03:22.123456"), PrintingTimes.column("2026-11-09T14:03:22.123456789Z"));
      assertEquals(LocalDateTime.parse("2026-11-09T14:03:22.123456"), PrintingTimes.column("2026-11-09T14:03:22.123456999Z"));
      assertEquals(LocalDateTime.parse("2026-11-09T14:03:22"), PrintingTimes.column("2026-11-09T14:03:22Z"));
      assertEquals(LocalDateTime.parse("2026-11-09T14:03:22.120"), PrintingTimes.column("2026-11-09T14:03:22.120Z"));
      assertEquals(LocalDateTime.parse("1969-12-31T23:59:59.999999"), PrintingTimes.column("1969-12-31T23:59:59.999999500Z"));
      assertEquals(LocalDateTime.parse("2026-11-09T14:03:22.123456"), PrintingTimes.column("2026-11-09T09:03:22.123456789-05:00"));
      TimeZone zone = TimeZone.getDefault();
      try
      {
         TimeZone.setDefault(TimeZone.getTimeZone("America/New_York"));
         assertEquals(LocalDateTime.parse("2026-03-08T02:30:00"), PrintingTimes.column("2026-03-08T02:30:00Z"));
         assertEquals(LocalDateTime.parse("2026-11-09T14:03:22.123456"), PrintingTimes.column(Instant.parse("2026-11-09T14:03:22.123456789Z")));
      }
      finally
      {
         TimeZone.setDefault(zone);
      }
   }



   /***************************************************************************
    ** The service writes and reads the columns the same in any JVM time zone,
    ** including a UTC time that does not exist on that zone's clock.
    ***************************************************************************/
   @Test
   void theTimeZoneOfTheJvmPlaysNoPart() throws Exception
   {
      TimeZone zone = TimeZone.getDefault();
      try
      {
         TimeZone.setDefault(TimeZone.getTimeZone("America/New_York"));
         Fixture fixture = new Fixture();
         fixture.service.heartbeat(fixture.device, new JSONObject().put("agentVersion", "test"));
         JSONObject station = rows(fixture, "SELECT last_seen_at, last_seen_time, create_date FROM printing_device WHERE id=?", fixture.device).getFirst();
         assertEquals(PrintingTimes.column(station.getString("last_seen_at")), station.get("last_seen_time"));
         assertTrue(ChronoUnit.MINUTES.between(((LocalDateTime) station.get("create_date")).toInstant(java.time.ZoneOffset.UTC), Instant.now()) < 5, "create_date is UTC");
         // 02:30 on 2026-03-08 does not exist in New York; as UTC it is an ordinary time and is stored and read as itself.
         execute(fixture, "UPDATE printing_device SET last_seen_at=? WHERE id=?", "2026-03-08T02:30:00.250Z", fixture.device);
         fixture.service.syncScreens();
         assertEquals(LocalDateTime.parse("2026-03-08T02:30:00.250"), rows(fixture, "SELECT last_seen_time FROM printing_device WHERE id=?", fixture.device).getFirst().get("last_seen_time"));
         assertEquals(Instant.parse("2026-03-08T02:30:00.250Z"), PrintingTimes.instant(rows(fixture, "SELECT last_seen_time FROM printing_device WHERE id=?", fixture.device).getFirst(), "last_seen_time"));
      }
      finally
      {
         TimeZone.setDefault(zone);
      }
   }



   /***************************************************************************
    ** An enrollment code a node of the previous version issued has its expiry
    ** as text only. It is honored until that instant and refused after it,
    ** whatever offset the text is written with; an expiry that is no time
    ** admits nobody.
    ***************************************************************************/
   @Test
   void anEnrollmentExpiresAtTheInstantItsTextNames() throws Exception
   {
      Fixture fixture = new Fixture();
      Instant now = Instant.now();
      String open = fixture.service.createEnrollment("warehouse", "open").getString("enrollmentCode");
      textOnlyExpiry(fixture, now.plusSeconds(60).toString());
      assertEquals("warehouse", fixture.service.enrollmentFacility(open));
      String offset = fixture.service.createEnrollment("warehouse", "offset").getString("enrollmentCode");
      textOnlyExpiry(fixture, offset(now.plusSeconds(60), -5));
      assertEquals("warehouse", fixture.service.enrollmentFacility(offset));
      assertFalse(fixture.service.enroll(new JSONObject().put("enrollmentCode", offset).put("deviceName", "offset").put("agentVersion", "test")).getString("deviceId").isBlank());
      String late = fixture.service.createEnrollment("warehouse", "late").getString("enrollmentCode");
      textOnlyExpiry(fixture, now.minusNanos(1000).toString());
      assertEquals(401, assertThrows(PrintingException.class, () -> fixture.service.enrollmentFacility(late)).getStatus());
      assertEquals(401, assertThrows(PrintingException.class, () -> fixture.service.enroll(new JSONObject().put("enrollmentCode", late).put("deviceName", "late").put("agentVersion", "test"))).getStatus());
      // Half an hour ago, written two hours ahead of UTC: its characters read later than now, the instant is past.
      String zoned = fixture.service.createEnrollment("warehouse", "zoned").getString("enrollmentCode");
      textOnlyExpiry(fixture, offset(now.minusSeconds(1800), 2));
      assertEquals(401, assertThrows(PrintingException.class, () -> fixture.service.enrollmentFacility(zoned)).getStatus());
      // In half an hour, written eight hours behind UTC: its characters read earlier than now, the instant is still to come.
      String behind = fixture.service.createEnrollment("warehouse", "behind").getString("enrollmentCode");
      textOnlyExpiry(fixture, offset(now.plusSeconds(1800), -8));
      assertEquals("warehouse", fixture.service.enrollmentFacility(behind));
      String unreadable = fixture.service.createEnrollment("warehouse", "unreadable").getString("enrollmentCode");
      textOnlyExpiry(fixture, "soon");
      assertEquals(401, assertThrows(PrintingException.class, () -> fixture.service.enrollmentFacility(unreadable)).getStatus());
      assertEquals(401, assertThrows(PrintingException.class, () -> fixture.service.enroll(new JSONObject().put("enrollmentCode", unreadable).put("deviceName", "unreadable").put("agentVersion", "test"))).getStatus());
      // Still valid codes are unaffected by the refusals above.
      assertEquals("warehouse", fixture.service.enrollmentFacility(open));
   }



   /***************************************************************************
    ** A prepared enrollment is replayed when it names the same instant, however
    ** that instant is spelled, and refused when the instant differs by as little
    ** as the column can hold.
    ***************************************************************************/
   @Test
   void aPreparedEnrollmentIsTheSameRequestAtTheSameInstant() throws Exception
   {
      Fixture fixture = new Fixture();
      byte[] secret = new byte[32];
      new SecureRandom().nextBytes(secret);
      String code = Base64.getUrlEncoder().withoutPadding().encodeToString(secret);
      Instant expires = Instant.now().plusSeconds(600).truncatedTo(ChronoUnit.SECONDS);
      fixture.service.createEnrollment("warehouse", "prepared", code, expires.toString());
      assertEquals(expires.toString(), fixture.service.createEnrollment("warehouse", "prepared", code, expires.toString()).getString("expiresAt"));
      // The same instant spelled with a fraction, and with an offset.
      fixture.service.createEnrollment("warehouse", "prepared", code, expires.toString().replace("Z", ".000Z"));
      fixture.service.createEnrollment("warehouse", "prepared", code, offset(expires, 2));
      // A row of the previous version: text only.
      execute(fixture, "UPDATE printing_enrollment SET expires_time=NULL WHERE expires_at=?", expires.toString());
      fixture.service.createEnrollment("warehouse", "prepared", code, expires.toString());
      assertEquals(409, assertThrows(PrintingException.class, () -> fixture.service.createEnrollment("warehouse", "prepared", code, expires.plus(1, ChronoUnit.MICROS).toString())).getStatus());
      assertEquals(409, assertThrows(PrintingException.class, () -> fixture.service.createEnrollment("warehouse", "prepared", code, expires.minus(1, ChronoUnit.MICROS).toString())).getStatus());
      assertEquals(409, assertThrows(PrintingException.class, () -> fixture.service.createEnrollment("warehouse", "other name", code, expires.toString())).getStatus());
   }



   /***************************************************************************
    ** The queue of a station is the order of creation. Jobs queued through a
    ** node of the previous version (text only) take their place by the instant
    ** their text names; equal instants keep the order of their identifiers.
    **
    ** This is the one place where the text itself ordered wrongly: a time on a
    ** whole second is written without a fraction ("...07Z") and as text sorts
    ** after every fraction of that second ("...07.500Z"), and likewise a time on
    ** a whole millisecond after its microseconds. The date-time puts them first.
    ***************************************************************************/
   @Test
   void theQueueIsClaimedInTheOrderOfCreation() throws Exception
   {
      Fixture fixture = new Fixture();
      String seed = fixture.submit("seed");
      List<String> order = List.of("2026-03-04T05:06:07Z", "2026-03-04T05:06:07.000001Z", "2026-03-04T05:06:07.500Z", "2026-03-04T05:06:07.500001Z", "2026-03-04T05:06:07.500001999Z",
         "2026-03-04T00:06:08-05:00", "2026-03-04T05:06:09Z", "2026-03-04T05:06:09Z");
      List<String> ids = new ArrayList<>();
      // Inserted newest first, so the order of insertion is no help.
      for(int index = order.size() - 1; index >= 0; index--)
      {
         ids.add(0, textOnlyJob(fixture, seed, "job-" + index, order.get(index), String.format("00000000-0000-4000-8000-%012d", index == 6 ? 7 : index == 7 ? 6 : index)));
      }
      // ...500001Z and ...500001999Z are one microsecond: the identifier decides, as it always did for equal times. So it does for the two jobs at ...09Z.
      List<String> expected = List.of(ids.get(0), ids.get(1), ids.get(2), ids.get(3), ids.get(4), ids.get(5), ids.get(7), ids.get(6), seed);
      JSONArray queued = fixture.service.queuedJobs(fixture.device);
      assertEquals(expected, queued.toList().stream().map(job -> ((java.util.Map<?, ?>) job).get("jobId")).toList());
      // The job API still answers with the text exactly as it was stored.
      assertEquals(order.get(5), queued.getJSONObject(5).getString("createdAt"));
      assertEquals(order.get(4), queued.getJSONObject(4).getString("createdAt"));
      for(String id : expected)
      {
         JSONObject job = fixture.service.claim(fixture.device).getJSONObject("job");
         assertEquals(id, job.getString("jobId"));
         fixture.service.event(fixture.device, id, new JSONObject().put("eventId", "received-" + id).put("status", "RECEIVED"));
      }
      assertTrue(fixture.service.claim(fixture.device).isNull("job"));
      assertEquals(0, rows(fixture, "SELECT id FROM printing_job WHERE created_time IS NULL").size());
   }



   /***************************************************************************
    ** Job history pages newest first by the creation date-time and continues
    ** from its cursor without skipping or repeating a job, across equal
    ** instants, across jobs within one microsecond, and across jobs a node of
    ** the previous version wrote with text alone.
    ***************************************************************************/
   @Test
   void historyPagesInTheOrderOfCreation() throws Exception
   {
      Fixture fixture = new Fixture();
      String seed = fixture.submit("seed");
      List<String> texts = List.of("2026-03-04T05:06:07Z", "2026-03-04T05:06:07.500Z", "2026-03-04T05:06:07.500001Z", "2026-03-04T05:06:07.500001Z", "2026-03-04T05:06:07.500001700Z", "2026-03-04T05:06:08Z");
      List<String> ids = new ArrayList<>();
      for(int index = 0; index < texts.size(); index++)
      {
         ids.add(textOnlyJob(fixture, seed, "history-" + index, texts.get(index), String.format("00000000-0000-4000-8000-%012d", index)));
      }
      List<String> expected = List.of(seed, ids.get(5), ids.get(4), ids.get(3), ids.get(2), ids.get(1), ids.get(0));
      for(int size : new int[] {1, 2, 3, 200})
      {
         List<String> read = new ArrayList<>();
         String cursor = null;
         do
         {
            JSONObject page = fixture.service.jobsPage(size, cursor);
            page.getJSONArray("jobs").forEach(job -> read.add(((JSONObject) job).getString("jobId")));
            cursor = page.isNull("nextCursor") ? null : page.getString("nextCursor");
         }
         while(cursor != null);
         assertEquals(expected, read, "page size " + size);
      }
      // The cursor is what it always was: the creation text and identifier of the last job of the page.
      JSONObject cursor = new JSONObject(new String(Base64.getUrlDecoder().decode(fixture.service.jobsPage(2, null).getString("nextCursor")), java.nio.charset.StandardCharsets.UTF_8));
      assertEquals(texts.get(5), cursor.getString("createdAt"));
      assertEquals(ids.get(5), cursor.getString("jobId"));
      assertEquals(java.util.Set.of("createdAt", "jobId"), cursor.keySet());
      // A cursor whose job is not there continues after the cursor's own time.
      String foreign = Base64.getUrlEncoder().withoutPadding().encodeToString(new JSONObject().put("createdAt", "2026-03-04T05:06:07.500001Z").put("jobId", "ffffffff-ffff-4fff-8fff-ffffffffffff").toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
      assertEquals(List.of(ids.get(4), ids.get(3), ids.get(2), ids.get(1), ids.get(0)), fixture.service.jobsPage(200, foreign).getJSONArray("jobs").toList().stream().map(job -> ((java.util.Map<?, ?>) job).get("jobId")).toList());
   }



   /***************************************************************************
    ** A command a node of the previous version recorded (text only) is
    ** delivered in the order of creation until the instant its expiry names,
    ** and expires after it; its receipt is cleaned up a week after it expired.
    ***************************************************************************/
   @Test
   void commandsExpireAndAreOrderedByTheirDateTimes() throws Exception
   {
      Fixture fixture = new Fixture();
      fixture.service.deviceControlPoll(fixture.device, poll());
      Instant now = Instant.now();
      String second = textOnlyCommand(fixture, "PENDING", now.minusSeconds(10).truncatedTo(ChronoUnit.SECONDS).plusMillis(500).toString(), now.plusSeconds(600).toString());
      String first = textOnlyCommand(fixture, "PENDING", now.minusSeconds(10).truncatedTo(ChronoUnit.SECONDS).toString(), now.plusSeconds(600).toString());
      String expired = textOnlyCommand(fixture, "PENDING", now.minusSeconds(1000).toString(), now.minusNanos(1000).toString());
      String old = textOnlyCommand(fixture, "SUCCEEDED", now.minusSeconds(8 * 86400).toString(), now.minusSeconds(8 * 86400 - 900).toString());
      String recent = textOnlyCommand(fixture, "SUCCEEDED", now.minusSeconds(6 * 86400).toString(), now.minusSeconds(6 * 86400 - 900).toString());
      // Read before anything else has touched the rows: the status is decided on the expiry, the texts are the stored texts.
      assertEquals("EXPIRED", fixture.service.getDeviceCommand(fixture.device, expired).getString("status"));
      assertEquals("PENDING", fixture.service.getDeviceCommand(fixture.device, first).getString("status"));
      assertEquals(now.minusNanos(1000).toString(), fixture.service.getDeviceCommand(fixture.device, expired).getString("expiresAt"));
      JSONArray delivered = fixture.service.deviceControlPoll(fixture.device, poll()).getJSONArray("commands");
      assertEquals(List.of(first, second), delivered.toList().stream().map(command -> ((java.util.Map<?, ?>) command).get("commandId")).toList());
      assertEquals("EXPIRED", rows(fixture, "SELECT status FROM printing_device_command WHERE id=?", expired).getFirst().getString("status"));
      assertEquals(List.of(second, first, expired, recent, old), fixture.service.deviceCommandsPage(fixture.device, 50, null).getJSONArray("commands").toList().stream().map(command -> ((java.util.Map<?, ?>) command).get("commandId")).toList());
      assertEquals(List.of(first, expired), fixture.service.deviceCommandsPage(fixture.device, 2, second).getJSONArray("commands").toList().stream().map(command -> ((java.util.Map<?, ?>) command).get("commandId")).toList());
      assertEquals(0, rows(fixture, "SELECT id FROM printing_device_command WHERE created_time IS NULL OR expires_time IS NULL").size());
      // The next action cleans up receipts that are a week old and expired, and only those.
      fixture.service.deviceAction(fixture.device, action("PAUSE_DISPATCH"), "admin");
      assertEquals(0, rows(fixture, "SELECT id FROM printing_device_command WHERE id=?", old).size());
      assertEquals(1, rows(fixture, "SELECT id FROM printing_device_command WHERE id=?", recent).size());
   }



   /***************************************************************************
    ** The hourly admission limit counts the admissions of the last hour by
    ** their date-time: one a node of the previous version recorded counts while
    ** its text is inside the hour and is dropped once it is outside.
    ***************************************************************************/
   @Test
   void theHourlyLimitCountsAdmissionsByTheirDateTime() throws Exception
   {
      Fixture fixture = new Fixture();
      fixture.service.withAdmissionLimits(new PrintingAdmissionLimits(100, 200, 100_000, 200_000, 100_000, 200_000, 2, 200, 10, 20));
      Instant now = Instant.now();
      execute(fixture, "DELETE FROM printing_admission_event");
      textOnlyAdmission(fixture, now.minusSeconds(3600 - 60).toString());
      textOnlyAdmission(fixture, offset(now.minusSeconds(60), 9));
      assertEquals(429, assertThrows(PrintingException.class, () -> fixture.submit("over the limit")).getStatus());
      execute(fixture, "DELETE FROM printing_admission_event");
      textOnlyAdmission(fixture, now.minusSeconds(3600 + 60).toString());
      textOnlyAdmission(fixture, now.minusSeconds(7200).toString());
      assertFalse(fixture.submit("under the limit").isBlank());
      assertEquals(1, rows(fixture, "SELECT id FROM printing_admission_event").size(), "Admissions older than the hour are dropped");
      assertFalse(fixture.submit("second in the hour").isBlank());
      assertEquals(429, assertThrows(PrintingException.class, () -> fixture.submit("third in the hour")).getStatus());
   }



   /***************************************************************************
    ** The cleanup lease is contended on its expiry date-time. A lease a node of
    ** the previous version holds is known by its text only: it is respected
    ** until that instant and taken over after it.
    ***************************************************************************/
   @Test
   void theCleanupLeaseIsHeldUntilTheInstantItsTextNames() throws Exception
   {
      Fixture fixture = new Fixture();
      fixture.service.getRetentionSettings();
      execute(fixture, "UPDATE printing_settings SET lease_token='previous', lease_expires_at=?, lease_expires_time=NULL", Instant.now().plusSeconds(600).toString());
      assertEquals(0, fixture.service.runRetention());
      JSONObject held = rows(fixture, "SELECT * FROM printing_settings").getFirst();
      assertEquals("previous", held.getString("lease_token"));
      assertFalse(held.has("last_run_at"), "A cleanup that could not take the lease did not run");
      // The previous version renews its lease: the text moves, the date-time is brought up to it.
      String renewed = Instant.now().plusSeconds(1200).toString();
      execute(fixture, "UPDATE printing_settings SET lease_expires_at=?", renewed);
      assertEquals(0, fixture.service.runRetention());
      assertEquals(PrintingTimes.column(renewed), rows(fixture, "SELECT lease_expires_time FROM printing_settings").getFirst().get("lease_expires_time"));
      // Its lease runs out.
      execute(fixture, "UPDATE printing_settings SET lease_expires_at=?", Instant.now().minusNanos(1000).toString());
      fixture.service.runRetention();
      JSONObject taken = rows(fixture, "SELECT * FROM printing_settings").getFirst();
      assertFalse(taken.has("lease_token"));
      assertFalse(taken.has("lease_expires_at"));
      assertFalse(taken.has("lease_expires_time"));
      assertEquals(PrintingTimes.column(taken.getString("last_run_at")), taken.get("last_run_time"));
      assertEquals(taken.getString("last_run_at"), fixture.service.getRetentionSettings().getString("lastRunAt"));
   }



   /***************************************************************************
    ** Whether a station is connected is its last contact within 90 seconds, on
    ** the date-time columns. A station that reports through a node of the
    ** previous version moves its text alone and is connected all the same; one
    ** whose text is old is not.
    ***************************************************************************/
   @Test
   void aStationIsConnectedByItsLastContact() throws Exception
   {
      Fixture fixture = new Fixture();
      String job = fixture.submit("in hand");
      fixture.service.claim(fixture.device);
      // Last contact long ago in the date-time column; the previous version has since recorded a heartbeat as text.
      execute(fixture, "UPDATE printing_device SET last_seen_time=?, last_seen_at=?, control_last_poll_at=NULL, control_last_poll_time=NULL", PrintingTimes.column(Instant.now().minusSeconds(600)), Instant.now().toString());
      assertTrue(fixture.service.deviceDeletionPlan(fixture.device).has("refusal"));
      assertEquals(409, assertThrows(PrintingException.class, () -> fixture.service.deleteDevice(fixture.device, "admin")).getStatus());
      // 89 seconds is connected, 91 is not.
      execute(fixture, "UPDATE printing_device SET last_seen_at=?", Instant.now().minusSeconds(89).toString());
      assertTrue(fixture.service.deviceDeletionPlan(fixture.device).has("refusal"));
      execute(fixture, "UPDATE printing_device SET last_seen_at=?", Instant.now().minusSeconds(91).toString());
      assertFalse(fixture.service.deviceDeletionPlan(fixture.device).has("refusal"));
      // A control poll is contact too, text only.
      execute(fixture, "UPDATE printing_device SET control_last_poll_at=?", offset(Instant.now().minusSeconds(5), -8));
      assertTrue(fixture.service.deviceDeletionPlan(fixture.device).has("refusal"));
      execute(fixture, "UPDATE printing_device SET control_last_poll_at=NULL");
      assertEquals(1, fixture.service.deleteDevice(fixture.device, "admin").getInt("unknownJobs"));
      assertEquals("OUTCOME_UNKNOWN", fixture.service.getJob(job).getString("status"));
   }



   /***************************************************************************
    ** Retention purges a document a set number of days after its completion
    ** date-time. A completion a node of the previous version recorded (text
    ** only) counts from the instant its text names; and when that node records
    ** a later completion of a job this version had completed, the later one
    ** counts.
    ***************************************************************************/
   @Test
   void retentionCountsFromTheCompletionDateTime() throws Exception
   {
      Fixture fixture = new Fixture();
      Instant now = Instant.now();
      String old = fixture.submit("old");
      String young = fixture.submit("young");
      String again = fixture.submit("completed again");
      String offset = fixture.submit("offset");
      // Text only, as the previous version completed them: 366 days ago, 364 days ago, and 366 days ago written five hours behind UTC.
      execute(fixture, "UPDATE printing_job SET status='SPOOLED', completed_at=? WHERE id=?", now.minusSeconds(366L * 86400).toString(), old);
      execute(fixture, "UPDATE printing_job SET status='SPOOLED', completed_at=? WHERE id=?", now.minusSeconds(364L * 86400).toString(), young);
      execute(fixture, "UPDATE printing_job SET status='SPOOLED', completed_at=? WHERE id=?", offset(now.minusSeconds(366L * 86400), -5), offset);
      // Completed 400 days ago by this version, then completed again just now through the previous one.
      execute(fixture, "UPDATE printing_job SET status='SPOOLER_COMPLETED', completed_at=?, completed_time=? WHERE id=?", now.toString(), PrintingTimes.column(now.minusSeconds(400L * 86400)), again);
      assertEquals(2, fixture.service.purgeCompletedContent(new PrintingRetentionPolicy(true, 365, 200)));
      assertEquals(List.of(offset, old).stream().sorted().toList(), rows(fixture, "SELECT id FROM printing_job WHERE content_available=0 ORDER BY id").stream().map(row -> row.getString("id")).toList());
      assertEquals(PrintingTimes.column(now), rows(fixture, "SELECT completed_time FROM printing_job WHERE id=?", again).getFirst().get("completed_time"), "The later completion is what the column holds now");
      assertEquals(0, fixture.service.getRetentionSettings().getLong("eligibleBacklog"));
   }



   /***************************************************************************
    ** Cleanup hard-deletes archived printers nobody references, oldest removal
    ** first. Whether a printer is archived is what the text says, which every
    ** running version keeps: one a node of the previous version archived (text
    ** only) is purged, and one it has since shared again (text emptied, the
    ** date-time still set) is not.
    ***************************************************************************/
   @Test
   void cleanupPurgesWhatTheTextSaysIsRemoved() throws Exception
   {
      Fixture fixture = new Fixture();
      fixture.service.inventory(fixture.device, new JSONArray().put(printer()).put(printer().put("printerId", "second").put("name", "Second")).put(printer().put("printerId", "third").put("name", "Third")));
      fixture.service.removePrinter(fixture.device, "labels");
      // The previous version shares "labels" again and archives "second".
      execute(fixture, "UPDATE printing_printer SET removed_at=NULL WHERE printer_id='labels'");
      execute(fixture, "UPDATE printing_printer SET removed_at=?, enabled=0, available=0 WHERE printer_id='second'", Instant.now().minusSeconds(30).toString());
      fixture.service.getRetentionSettings();
      assertEquals(1, fixture.service.runRetention());
      assertEquals(List.of("labels", "third"), rows(fixture, "SELECT printer_id FROM printing_printer ORDER BY printer_id").stream().map(row -> row.getString("printer_id")).toList());
      assertFalse(rows(fixture, "SELECT * FROM printing_printer WHERE printer_id='labels'").getFirst().has("removed_time"), "The date-time follows the text");
   }



   /***************************************************************************
    ** A row a node of the previous version inserts has its times as text and no
    ** dates. The first read that compares it gives it its date-time and both
    ** dates: its creation time where it has one, otherwise the present. A text
    ** that has since been made something that is not a time empties the
    ** date-time, and the row is then outside every window.
    ***************************************************************************/
   @Test
   void aRowOfThePreviousVersionGetsItsDateTimesAndDatesWhenItIsRead() throws Exception
   {
      Fixture fixture = new Fixture();
      String seed = fixture.submit("seed");
      String job = textOnlyJob(fixture, seed, "previous", "2026-03-04T05:06:07.123456789Z", "00000000-0000-4000-8000-000000000001");
      assertEquals(2, fixture.service.queuedJobs(fixture.device).length());
      JSONObject read = rows(fixture, "SELECT created_time, create_date, modify_date FROM printing_job WHERE id=?", job).getFirst();
      assertEquals(LocalDateTime.parse("2026-03-04T05:06:07.123456"), read.get("created_time"));
      assertEquals(read.get("created_time"), read.get("create_date"));
      assertEquals(read.get("created_time"), read.get("modify_date"));
      // A station as the previous version enrolled it: no dates, its last contact as text.
      Instant before = PrintingTimes.micros(Instant.now());
      execute(fixture, "UPDATE printing_device SET create_date=NULL, modify_date=NULL, last_seen_time=NULL");
      fixture.service.deviceDeletionPlan(fixture.device);
      JSONObject station = rows(fixture, "SELECT last_seen_at, last_seen_time, create_date, modify_date FROM printing_device").getFirst();
      assertEquals(PrintingTimes.column(station.getString("last_seen_at")), station.get("last_seen_time"));
      assertFalse(((LocalDateTime) station.get("create_date")).toInstant(java.time.ZoneOffset.UTC).isBefore(before));
      assertEquals(station.get("create_date"), station.get("modify_date"));
      // Its text is made something that is not a time: the date-time is emptied, the station is not counted as connected.
      fixture.service.claim(fixture.device);
      execute(fixture, "UPDATE printing_device SET last_seen_at='soon', control_last_poll_at=NULL");
      assertFalse(fixture.service.deviceDeletionPlan(fixture.device).has("refusal"));
      assertNull(rows(fixture, "SELECT last_seen_time FROM printing_device").getFirst().opt("last_seen_time"));
      assertEquals("soon", rows(fixture, "SELECT last_seen_at FROM printing_device").getFirst().getString("last_seen_at"));
   }



   /***************************************************************************
    ** The cleanup lease is taken only while the text is still the text the
    ** date-time was brought up to. A node of the previous version that takes the
    ** lease in between, with its own statement that writes the text alone, keeps
    ** it: wherever its statement lands, this version does not take a live lease.
    ***************************************************************************/
   @Test
   void aLeaseThePreviousVersionTakesInBetweenIsNotTakenAgain() throws Exception
   {
      // Just before this version's acquiring statement, and just before it brings the date-time up to the text.
      for(String moment : List.of("UPDATE printing_settings SET lease_token=?, lease_expires_at=?, lease_expires_time=?", "SELECT tenant_id, create_date, modify_date, last_run_at"))
      {
         Fixture fixture = new Fixture();
         fixture.service.getRetentionSettings();
         AtomicInteger taken = new AtomicInteger(-1);
         PrintingService service = new PrintingService(interleaving(fixture, moment, taken), "tenant-a");
         assertEquals(0, service.runRetention(), moment);
         assertEquals(1, taken.get(), "The previous version took the lease at: " + moment);
         JSONObject lease = rows(fixture, "SELECT * FROM printing_settings").getFirst();
         assertEquals("previous", lease.optString("lease_token"), moment);
         assertFalse(lease.has("last_run_at"), "A cleanup ran beside that of the previous version: " + moment);
         // Another node of the previous version is refused as well: the text it reads is that of the holder.
         execute(fixture, PREVIOUS_ACQUIRE, "previous-2", Instant.now().plusSeconds(3600).toString(), "tenant-a", Instant.now().toString());
         assertEquals("previous", rows(fixture, "SELECT lease_token FROM printing_settings").getFirst().getString("lease_token"));
         // Once the holder releases it (its own statement), this version takes it and runs.
         execute(fixture, "UPDATE printing_settings SET lease_token=NULL, lease_expires_at=NULL WHERE tenant_id=? AND lease_token=?", "tenant-a", "previous");
         fixture.service.runRetention();
         assertTrue(rows(fixture, "SELECT * FROM printing_settings").getFirst().has("last_run_at"), moment);
      }
   }



   /***************************************************************************
    ** The screens select by the removal date-time. A printer a node of the
    ** previous version shared again (text emptied, date-time still set) and a
    ** station it revoked and archived (text set, no date-time) are brought up to
    ** their text when the Printing home is prepared, so a live printer is listed
    ** and an archived station is not.
    ***************************************************************************/
   @Test
   void theScreensFollowWhatThePreviousVersionArchivedAndSharedAgain() throws Exception
   {
      Fixture fixture = new Fixture();
      fixture.service.removePrinter(fixture.device, "labels");
      // The inventory statements of the previous version for an archived queue that is shared again, then an approval.
      execute(fixture, "UPDATE printing_printer SET removed_at=NULL, enabled=0 WHERE device_id=? AND printer_id=? AND removed_at IS NOT NULL", fixture.device, "labels");
      execute(fixture, "UPDATE printing_printer SET last_seen_at=?, available=1 WHERE device_id=? AND printer_id=?", Instant.now().toString(), fixture.device, "labels");
      execute(fixture, "UPDATE printing_printer SET enabled=1 WHERE device_id=? AND printer_id=? AND removed_at IS NULL", fixture.device, "labels");
      // Another station, revoked and archived through the previous version.
      String archived = fixture.enroll("archived");
      String when = Instant.now().toString();
      execute(fixture, "UPDATE printing_device SET enabled=0, revoked_at=?, removed_at=? WHERE id=?", when, when, archived);
      fixture.service.syncScreens();
      JSONObject printer = rows(fixture, "SELECT removed_at, removed_time, last_seen_at, last_seen_time FROM printing_printer WHERE device_id=?", fixture.device).getFirst();
      assertFalse(printer.has("removed_time"), "The printer is shared again and still carries a removal date-time");
      assertEquals(PrintingTimes.column(printer.getString("last_seen_at")), printer.get("last_seen_time"));
      JSONObject station = rows(fixture, "SELECT revoked_time, removed_time FROM printing_device WHERE id=?", archived).getFirst();
      assertEquals(PrintingTimes.column(when), station.get("revoked_time"));
      assertEquals(PrintingTimes.column(when), station.get("removed_time"));
      QContext.init(PrintingTableStandardTest.instance(fixture), new QSession().withUser(new QUser().withIdReference("viewer")).withSecurityKeyValue("printing_tenant", "tenant-a").withPermission("printing_admin"));
      try
      {
         QQueryFilter present = new QQueryFilter().withCriteria("removed_time", QCriteriaOperator.IS_BLANK);
         assertEquals(List.of("labels"), new QueryAction().execute(new QueryInput().withTableName(PrintingTables.PRINTER).withFilter(present)).getRecords().stream().map(row -> row.getValueString("printer_id")).toList());
         assertEquals(List.of(fixture.device), new QueryAction().execute(new QueryInput().withTableName(PrintingTables.DEVICE).withFilter(present)).getRecords().stream().map(row -> row.getValueString("id")).toList());
      }
      finally
      {
         QContext.clear();
      }
   }



   /***************************************************************************
    ** A row that has no creation time of its own and was written before it was
    ** dated (a station the previous version enrolled, then a heartbeat through
    ** this version) is created no later than it was last modified: by a read
    ** that brings it up to date, and by the schema step on a later start.
    ***************************************************************************/
   @Test
   void aRowIsNeverModifiedBeforeItWasCreated() throws Exception
   {
      for(boolean step : new boolean[] {false, true})
      {
         Fixture fixture = new Fixture();
         fixture.submit("counted");
         // As the INSERT of the previous version leaves the rows: no dates; the last contact of the station as text.
         execute(fixture, "UPDATE printing_device SET last_seen_time=NULL, create_date=NULL, modify_date=NULL");
         execute(fixture, "UPDATE printing_printer SET create_date=NULL, modify_date=NULL");
         execute(fixture, "UPDATE printing_settings SET create_date=NULL, modify_date=NULL");
         execute(fixture, "UPDATE printing_resource_usage SET create_date=NULL, modify_date=NULL");
         // This version writes each of them.
         fixture.service.heartbeat(fixture.device, new JSONObject().put("agentVersion", "test"));
         fixture.service.enablePrinter(fixture.device, "labels", true);
         fixture.service.saveRetentionSettings(30, true);
         fixture.submit("counted again");
         String code = fixture.service.createEnrollment("warehouse", "later").getString("enrollmentCode");
         execute(fixture, "UPDATE printing_enrollment SET create_date=NULL, modify_date=NULL");
         fixture.service.enroll(new JSONObject().put("enrollmentCode", code).put("deviceName", "later").put("agentVersion", "test"));
         Thread.sleep(20);
         if(step)
         {
            fixture.service.initialize();
         }
         else
         {
            fixture.service.syncScreens();
         }
         for(String table : step ? List.of("printing_device", "printing_printer", "printing_settings", "printing_resource_usage", "printing_enrollment") : List.of("printing_device"))
         {
            List<JSONObject> dated = rows(fixture, "SELECT create_date, modify_date FROM " + table);
            assertFalse(dated.isEmpty(), table);
            for(JSONObject row : dated)
            {
               LocalDateTime created = (LocalDateTime) row.get("create_date");
               LocalDateTime modified = (LocalDateTime) row.get("modify_date");
               assertFalse(modified.isBefore(created), table + (step ? " after the schema step" : " after a read") + ": modified " + modified + " before created " + created);
            }
         }
      }
   }



   /***************************************************************************
    ** A data source on the database of the fixture that runs the lease
    ** statement of the previous version, once, on another connection, just
    ** before this version prepares the statement that begins with the given
    ** text.
    ***************************************************************************/
   private static DataSource interleaving(Fixture fixture, String moment, AtomicInteger taken)
   {
      return (DataSource) Proxy.newProxyInstance(PrintingTimeColumnsTest.class.getClassLoader(), new Class<?>[] {DataSource.class}, (proxy, method, arguments) ->
      {
         Object result = invoke(fixture.source, method, arguments);
         if(!"getConnection".equals(method.getName()))
         {
            return result;
         }
         return Proxy.newProxyInstance(PrintingTimeColumnsTest.class.getClassLoader(), new Class<?>[] {Connection.class}, (connectionProxy, connectionMethod, connectionArguments) ->
         {
            if("prepareStatement".equals(connectionMethod.getName()) && String.valueOf(connectionArguments[0]).startsWith(moment) && taken.get() < 0)
            {
               try(Connection other = fixture.source.getConnection())
               {
                  Instant now = Instant.now();
                  taken.set(PrintingService.update(other, PREVIOUS_ACQUIRE, "previous", now.plusSeconds(3600).toString(), "tenant-a", now.toString()));
               }
            }
            return invoke(result, connectionMethod, connectionArguments);
         });
      });
   }



   /***************************************************************************
    ** Reflective call that rethrows the real exception.
    ***************************************************************************/
   private static Object invoke(Object target, Method method, Object[] arguments) throws Throwable
   {
      try
      {
         return method.invoke(target, arguments);
      }
      catch(InvocationTargetException exception)
      {
         throw exception.getCause();
      }
   }



   /***************************************************************************
    ** An instant written with a zone offset, seconds always present.
    ***************************************************************************/
   private static String offset(Instant instant, int hours)
   {
      return java.time.format.DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(instant.atOffset(java.time.ZoneOffset.ofHours(hours)));
   }



   /***************************************************************************
    ** Leave the newest enrollment as a node of the previous version wrote it:
    ** its expiry as this text, no date-time.
    ***************************************************************************/
   private static void textOnlyExpiry(Fixture fixture, String expires) throws Exception
   {
      execute(fixture, "UPDATE printing_enrollment SET expires_at=?, expires_time=NULL WHERE consumed=0 AND create_date=(SELECT MAX(create_date) FROM printing_enrollment)", expires);
   }



   /***************************************************************************
    ** A queued job as a node of the previous version inserted it: the creation
    ** time as text, no date-time and no dates.
    ***************************************************************************/
   private static String textOnlyJob(Fixture fixture, String seed, String key, String created, String id) throws Exception
   {
      execute(fixture, "INSERT INTO printing_job (id, tenant_id, device_id, printer_id, title, format, content_hash, content_base64, content_length, options_json, idempotency_key, created_at, status, printer_row_id) "
         + "SELECT ?, tenant_id, device_id, printer_id, ?, format, content_hash, content_base64, content_length, options_json, ?, ?, 'QUEUED', printer_row_id FROM printing_job WHERE id=?", id, key, key, created, seed);
      return id;
   }



   /***************************************************************************
    ** A command as a node of the previous version recorded it: creation and
    ** expiry as text.
    ***************************************************************************/
   private static String textOnlyCommand(Fixture fixture, String status, String created, String expires) throws Exception
   {
      String id = UUID.randomUUID().toString();
      JSONObject request = new JSONObject().put("requestId", "request-" + id).put("issuedAt", created).put("action", "REFRESH_INVENTORY");
      execute(fixture, "INSERT INTO printing_device_command (id,tenant_id,device_id,request_id,action,actor,request_json,status,created_at,expires_at) VALUES (?,?,?,?,?,?,?,?,?,?)",
         id, "tenant-a", fixture.device, "request-" + id, "REFRESH_INVENTORY", "admin", request.toString(), status, created, expires);
      return id;
   }



   /***************************************************************************
    ** An admission as a node of the previous version recorded it.
    ***************************************************************************/
   private static void textOnlyAdmission(Fixture fixture, String created) throws Exception
   {
      execute(fixture, "INSERT INTO printing_admission_event (id, tenant_id, device_id, created_at) VALUES (?,?,?,?)", UUID.randomUUID().toString(), "tenant-a", fixture.device, created);
   }
}
