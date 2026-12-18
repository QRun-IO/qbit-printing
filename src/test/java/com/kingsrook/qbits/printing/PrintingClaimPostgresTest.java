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
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;


/***************************************************************************
 ** The claim, the acknowledgement and the connection record on real
 ** PostgreSQL, through two PrintingService instances with separate
 ** connections, as two nodes of one application use them. The row lock and
 ** the guarded updates are what make these safe across nodes, so they are
 ** proven on the production database and not on H2. Requires Docker.
 ***************************************************************************/
class PrintingClaimPostgresTest
{
   private static final String PASSWORD = "printing-fixture-only";
   private static GenericContainer<?> postgres;
   private PrintingService first;
   private PrintingService second;
   private DriverDataSource source;
   private String device;


   /** An isolated database container is required; never use an application database. */
   @BeforeAll
   static void startPostgres()
   {
      postgres = new GenericContainer<>("postgres:17-alpine").withEnv("POSTGRES_PASSWORD", PASSWORD).withExposedPorts(5432)
         .waitingFor(Wait.forLogMessage(".*database system is ready to accept connections.*", 2));
      postgres.start();
   }


   /** Stop only the database owned by this fixture. */
   @AfterAll
   static void stopPostgres()
   {
      if(postgres != null)
      {
         postgres.stop();
      }
   }


   /** A fresh schema, two services over it, one enrolled device with an approved queue. */
   @BeforeEach
   void setUp() throws Exception
   {
      source = new DriverDataSource("jdbc:postgresql://" + postgres.getHost() + ":" + postgres.getMappedPort(5432) + "/postgres", "postgres", PASSWORD);
      try(Connection connection = source.getConnection(); var sql = connection.createStatement())
      {
         sql.execute("DROP SCHEMA public CASCADE; CREATE SCHEMA public");
      }
      String tenant = "tenant-" + UUID.randomUUID();
      first = new PrintingService(source, tenant);
      first.initialize();
      second = new PrintingService(new DriverDataSource(source.url(), source.user(), source.password()), tenant);
      JSONObject enrolled = first.enrollForUser(first.createEnrollment("default", "PostgreSQL fixture").put("deviceName", "PostgreSQL fixture").put("agentVersion", "test"), "operator");
      device = enrolled.getString("deviceId");
      first.inventory(device, new JSONArray().put(new JSONObject().put("printerId", "queue").put("name", "Synthetic queue").put("status", "READY").put("formats", new JSONArray().put("ZPL"))));
      first.enablePrinter(device, "queue", true);
   }


   /** Many claims racing through both instances hand out one job, by one transition, and never the next job before the first is received. */
   @Test
   void racingClaimsThroughTwoInstancesTransitionEachJobOnce() throws Exception
   {
      try(ExecutorService pool = Executors.newFixedThreadPool(8))
      {
         for(int round = 0; round < 12; round++)
         {
            String job = first.submit(request("race-" + round)).getString("jobId");
            String next = second.submit(request("race-next-" + round)).getString("jobId");
            CountDownLatch start = new CountDownLatch(1);
            List<Future<PrintingService.ClaimAttempt>> attempts = new ArrayList<>();
            for(int index = 0; index < 8; index++)
            {
               PrintingService service = index % 2 == 0 ? first : second;
               Callable<PrintingService.ClaimAttempt> claim = () ->
               {
                  start.await();
                  return service.claimAttempt(device, null);
               };
               attempts.add(pool.submit(claim));
            }
            start.countDown();
            int transitions = 0;
            for(Future<PrintingService.ClaimAttempt> attempt : attempts)
            {
               PrintingService.ClaimAttempt result = attempt.get(30, TimeUnit.SECONDS);
               assertEquals(job, result.response().getJSONObject("job").getString("jobId"), "Every racing claim is answered with the same, oldest job");
               assertEquals("CLAIMED", result.response().getJSONObject("job").getString("status"));
               transitions += result.transitioned() ? 1 : 0;
            }
            assertEquals(1, transitions, "Exactly one claim moved the job from QUEUED to CLAIMED");
            assertEquals("QUEUED", first.getJob(next).getString("status"), "The next job is not handed out while the first is unacknowledged");

            // The acknowledgement arrives through the other instance; the job is then never handed out again by either.
            second.event(device, job, new JSONObject().put("eventId", "received-" + round).put("status", "RECEIVED"));
            PrintingService.ClaimAttempt following = first.claimAttempt(device, null);
            assertEquals(next, following.response().getJSONObject("job").getString("jobId"));
            assertTrue(following.transitioned());
            first.event(device, next, new JSONObject().put("eventId", "received-next-" + round).put("status", "RECEIVED"));
            assertTrue(second.claim(device).isNull("job"));
            assertFalse(first.claimAttempt(device, null).transitioned());
         }
      }
   }


   /** The same event delivered through both instances, even at the same instant, is recorded once; a different event under its id is refused. */
   @Test
   void acknowledgementThroughEitherInstanceIsRecordedOnce() throws Exception
   {
      String job = first.submit(request("acknowledge")).getString("jobId");
      assertEquals(job, first.claim(device).getJSONObject("job").getString("jobId"));
      JSONObject received = new JSONObject().put("eventId", "ack-received").put("status", "RECEIVED");
      try(ExecutorService pool = Executors.newFixedThreadPool(6))
      {
         CountDownLatch start = new CountDownLatch(1);
         List<Future<Boolean>> deliveries = new ArrayList<>();
         for(int index = 0; index < 6; index++)
         {
            PrintingService service = index % 2 == 0 ? first : second;
            Callable<Boolean> delivery = () ->
            {
               start.await();
               service.event(device, job, new JSONObject(received.toString()));
               return true;
            };
            deliveries.add(pool.submit(delivery));
         }
         start.countDown();
         for(Future<Boolean> delivery : deliveries)
         {
            assertTrue(delivery.get(30, TimeUnit.SECONDS), "A replayed acknowledgement is accepted, never an error");
         }
      }
      assertEquals(1, count("SELECT COUNT(*) FROM printing_event WHERE job_id=?", job));
      assertEquals("RECEIVED", second.getJob(job).getString("status"));
      assertEquals(409, assertThrows(PrintingException.class, () -> second.event(device, job, new JSONObject().put("eventId", "ack-received").put("status", "SPOOLED"))).getStatus());
      second.event(device, job, new JSONObject().put("eventId", "ack-submitting").put("status", "SUBMITTING"));
      first.event(device, job, new JSONObject().put("eventId", "ack-spooled").put("status", "SPOOLED").put("spoolerJobId", "17"));
      second.event(device, job, new JSONObject().put("eventId", "ack-spooled").put("status", "SPOOLED").put("spoolerJobId", "17"));
      assertEquals(409, assertThrows(PrintingException.class, () -> first.event(device, job, new JSONObject().put("eventId", "ack-late").put("status", "SUBMITTING"))).getStatus(),
         "A job cannot move backwards through another instance");
      assertEquals("SPOOLED", first.getJob(job).getString("status"));
      assertEquals(3, count("SELECT COUNT(*) FROM printing_event WHERE job_id=?", job));
      assertTrue(first.claim(device).isNull("job"));
   }


   /** The connection record: the newest connection takes the device, only the named connection can renew, mark or clear it, and readiness needs all of its parts. */
   @Test
   void connectionRecordIsGuardedAndReadinessNeedsEveryPart() throws Exception
   {
      PrintingRealtimeConnections onFirst = first.realtimeConnections();
      PrintingRealtimeConnections onSecond = second.realtimeConnections();
      long now = System.currentTimeMillis();
      assertFalse(onSecond.readyElsewhere(device, null, now), "No connection");
      onFirst.acquire(device, "connection-1", "node-a", now + 60000);
      assertFalse(onSecond.readyElsewhere(device, null, now), "Connected, nothing applied");
      first.applyRealtimeState(device, control(0), first.getRealtimeSettings().getLong("revision"));
      assertTrue(onFirst.ready(device, "connection-1", now + 60000));
      assertTrue(onSecond.readyElsewhere(device, null, now));
      assertFalse(onFirst.readyElsewhere(device, "connection-1", now), "A node does not take its own connection for one elsewhere");
      assertFalse(onSecond.readyElsewhere(device, null, now + 60001), "The lease ran out");
      assertEquals("node-a", row().getString("realtime_connection_node"));

      // Another node takes the device: the first connection can no longer renew, mark or clear the row.
      onSecond.acquire(device, "connection-2", "node-b", now + 60000);
      assertFalse(onFirst.renew(device, "connection-1", now + 120000));
      assertFalse(onFirst.ready(device, "connection-1", now + 120000));
      onFirst.release(device, "connection-1");
      assertEquals("connection-2", row().getString("realtime_connection_id"));
      assertEquals(0, row().getInt("realtime_connection_ready"), "A new connection must apply state again");
      assertFalse(onFirst.readyElsewhere(device, null, now));
      assertTrue(onSecond.ready(device, "connection-2", now + 60000));
      assertTrue(onFirst.readyElsewhere(device, "connection-1", now));
      assertTrue(onSecond.renew(device, "connection-2", now + 90000));
      assertEquals(now + 90000, row().getLong("realtime_connection_expires_epoch_ms"));

      // Newer settings, or a newer desired state, close the gate on every node until the device applies them.
      JSONObject policy = first.getRealtimeSettings();
      policy.remove("revision");
      first.saveRealtimeSettings(policy.put("maxCopies", 96));
      assertFalse(onFirst.readyElsewhere(device, null, now));
      second.applyRealtimeState(device, control(0), 1);
      assertTrue(onFirst.readyElsewhere(device, null, now));
      first.deviceAction(device, action("PAUSE_DISPATCH"), "operator");
      assertFalse(onFirst.readyElsewhere(device, null, now));
      second.applyRealtimeState(device, control(desiredRevision()), 1);
      assertTrue(onFirst.readyElsewhere(device, null, now));

      onSecond.release(device, "connection-2");
      assertTrue(row().isNull("realtime_connection_id"));
      assertTrue(row().isNull("realtime_connection_node"));
      assertTrue(row().isNull("realtime_connection_expires_epoch_ms"));
      assertFalse(onFirst.readyElsewhere(device, null, now));
   }


   /** The heartbeat reconciliation announces exactly what a claim would hand out, and newer state, settings or commands. */
   @Test
   void pendingWorkMatchesWhatAClaimWouldReturn() throws Exception
   {
      long settings = first.getRealtimeSettings().getLong("revision");
      first.deviceControlPoll(device, control(0));
      assertFalse(second.realtimePending(device, 0, settings), "Idle");
      String job = first.submit(request("pending")).getString("jobId");
      assertTrue(second.realtimePending(device, 0, settings), "A queued job for an approved, exposed printer");
      assertEquals(job, second.claim(device).getJSONObject("job").getString("jobId"));
      assertTrue(first.realtimePending(device, 0, settings), "A claimed job is replayed until it is received");
      first.event(device, job, new JSONObject().put("eventId", "pending-received").put("status", "RECEIVED"));
      assertFalse(second.realtimePending(device, 0, settings), "A received job is not announced");

      String waiting = first.submit(request("pending-paused")).getString("jobId");
      first.deviceAction(device, action("PAUSE_DISPATCH"), "operator");
      long paused = desiredRevision();
      assertTrue(second.realtimePending(device, 0, settings), "A newer desired state than the connection last sent");
      assertFalse(second.realtimePending(device, paused, settings), "Paused: a claim would return nothing, so nothing is announced");
      first.deviceAction(device, action("RESUME_DISPATCH"), "operator");
      long resumed = desiredRevision();
      assertTrue(second.realtimePending(device, resumed, settings));
      first.enablePrinter(device, "queue", false);
      assertFalse(second.realtimePending(device, resumed, settings), "A job for a printer that is no longer approved is not claimable");
      first.enablePrinter(device, "queue", true);

      JSONObject policy = first.getRealtimeSettings();
      policy.remove("revision");
      first.saveRealtimeSettings(policy.put("maxCopies", 95));
      first.cancel(device, waiting);
      assertTrue(second.realtimePending(device, resumed, settings), "Newer settings than the connection last sent");
      assertFalse(second.realtimePending(device, resumed, settings + 1));
      first.deviceAction(device, action("REFRESH_INVENTORY"), "operator");
      assertTrue(second.realtimePending(device, desiredRevision(), settings + 1), "A pending command");
      assertFalse(second.realtimePending(UUID.randomUUID().toString(), 0, 0), "An unknown device has nothing pending");
   }


   /** Read the device row both instances consult. */
   private JSONObject row() throws SQLException
   {
      try(Connection connection = source.getConnection())
      {
         return PrintingService.query(connection, "SELECT realtime_connection_id, realtime_connection_node, realtime_connection_ready, realtime_connection_expires_epoch_ms FROM printing_device WHERE id=?", device).getFirst();
      }
   }


   /** The desired-state revision an administrator's action left on the device. */
   private long desiredRevision() throws SQLException
   {
      try(Connection connection = source.getConnection())
      {
         return PrintingService.query(connection, "SELECT control_revision FROM printing_device WHERE id=?", device).getFirst().getLong("control_revision");
      }
   }


   /** Count rows for an assertion. */
   private long count(String sql, Object... values) throws SQLException
   {
      try(Connection connection = source.getConnection())
      {
         return ((Number) PrintingService.query(connection, sql, values).getFirst().toMap().values().iterator().next()).longValue();
      }
   }


   /** The control acknowledgement a connected device sends with its applied state. */
   private static JSONObject control(long applied)
   {
      return new JSONObject().put("controlVersion", 1).put("agentVersion", "test").put("capabilities", new JSONArray().put("REFRESH_INVENTORY").put("CANCEL_SPOOL")).put("lastAppliedRevision", applied);
   }


   /** Stable synthetic submission identity; no physical printer exists in this fixture. */
   private JSONObject request(String key)
   {
      return new JSONObject().put("deviceId", device).put("printerId", "queue").put("title", "Synthetic PostgreSQL")
         .put("format", "ZPL").put("contentBase64", Base64.getEncoder().encodeToString("^XA^XZ".getBytes(StandardCharsets.US_ASCII))).put("idempotencyKey", key);
   }


   /** Native actions retain their existing temporal replay boundary. */
   private static JSONObject action(String name)
   {
      return new JSONObject().put("action", name).put("requestId", UUID.randomUUID().toString()).put("issuedAt", Instant.now().toString());
   }
}
