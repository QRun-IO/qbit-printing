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


import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import com.kingsrook.qqq.backend.core.exceptions.QAuthenticationException;
import com.kingsrook.qqq.backend.core.exceptions.QException;
import com.kingsrook.qqq.backend.core.exceptions.QPermissionDeniedException;
import com.kingsrook.qqq.backend.core.model.metadata.QInstance;
import com.kingsrook.qqq.backend.core.model.metadata.code.QCodeReference;
import com.kingsrook.qqq.backend.core.realtime.RealtimeBusInterface;
import com.kingsrook.qqq.backend.core.realtime.RealtimeMessage;
import com.kingsrook.qqq.backend.core.realtime.RealtimeMetaData;
import com.kingsrook.qqq.middleware.javalin.QApplicationLauncher;
import com.kingsrook.qqq.middleware.javalin.QApplicationLauncherConfig;
import io.javalin.Javalin;
import org.json.JSONArray;
import org.json.JSONObject;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;


/***************************************************************************
 ** Two nodes of one application in one JVM: each has its own PrintingService,
 ** its own notification bus and its own realtime route provider (so its own
 ** sockets), and they share one database and one QQQ realtime bus, as two
 ** pods do. Node A is the full QQQ server with the native HTTP routes; node B
 ** serves only the realtime socket. Sessions are real; jobs are synthetic and
 ** no printer exists.
 ***************************************************************************/
class PrintingMultiNodeTest
{
   private static final String PREFIX = "/qqq/v1" + PrintingUiApi.PREFIX;
   @TempDir
   Path directory;
   private @Nullable Nodes nodes;


   /** Every test starts with a working shared bus. */
   @BeforeEach
   void resetBus()
   {
      SwitchableBus.reset();
   }


   /** Stop both nodes even when an assertion failed. */
   @AfterEach
   void stop()
   {
      if(nodes != null)
      {
         nodes.close();
      }
   }


   /** A job accepted on the node that does not hold the device's socket wakes the device, and its claim and events are accepted on either node. */
   @Test
   void jobAcceptedOnOneNodeWakesTheDeviceAndIsClaimedThroughTheOther() throws Exception
   {
      Nodes cluster = start("wake");
      try(HttpClient http = HttpClient.newHttpClient())
      {
         String cookie = login(http, cluster.baseA);
         assertEquals(409, send(http, cluster.baseA, "/device/jobs/claim", "POST", new JSONObject(), cookie, cluster).statusCode(), "No node holds a ready connection yet");
         try(PrintingSocketFixture socket = PrintingSocketFixture.connect(http, cluster.baseB, cookie, cluster.device, cluster.proof))
         {
            socket.take("JOB_AVAILABLE");
            socket.received.clear();
            JSONObject row = cluster.deviceRow();
            assertEquals(1, row.getInt("realtime_connection_ready"));
            assertFalse(row.isNull("realtime_connection_id"));
            assertFalse(row.getString("realtime_connection_node").isBlank());

            // Accepted by node A, which holds no socket for this device: the wakeup crosses the shared bus to node B.
            String job = cluster.serviceA.submit(request(cluster.device, "accepted-on-a")).getString("jobId");
            socket.take("JOB_AVAILABLE");
            assertTrue(SwitchableBus.PUBLISHED.get() > 0, "The wakeup was handed to the application's realtime bus");

            // The claim reaches node A over HTTP. Its gate passes on the durable connection record, not on a socket of its own.
            JSONObject claimed = json(send(http, cluster.baseA, "/device/jobs/claim", "POST", new JSONObject(), cookie, cluster), 200).getJSONObject("job");
            assertEquals(job, claimed.getString("jobId"));
            assertEquals("CLAIMED", cluster.serviceB.getJob(job).getString("status"));
            assertEquals(job, json(send(http, cluster.baseA, "/device/jobs/claim", "POST", new JSONObject(), cookie, cluster), 200).getJSONObject("job").getString("jobId"),
               "An unacknowledged claim replays the same assignment on any node");

            // Acknowledged over HTTP on node A, then the identical event again over the socket on node B: one event, no error.
            JSONObject received = new JSONObject().put("eventId", "multi-node-received").put("status", "RECEIVED");
            json(send(http, cluster.baseA, "/device/jobs/" + job + "/events", "POST", received, cookie, cluster), 200);
            socket.send("JOB_EVENT", "event-multi-node-received", new JSONObject().put("jobId", job).put("event", received));
            assertEquals("event-multi-node-received", socket.take("ACK").getJSONObject("payload").getString("acknowledgedMessageId"));
            assertEquals("RECEIVED", cluster.serviceA.getJob(job).getString("status"));
            assertEquals(1, cluster.count("SELECT COUNT(*) FROM printing_event WHERE job_id=?", job));
            assertTrue(json(send(http, cluster.baseA, "/device/jobs/claim", "POST", new JSONObject(), cookie, cluster), 200).isNull("job"), "A received job is never handed out again");

            socket.send("JOB_EVENT", "event-multi-node-spooled", new JSONObject().put("jobId", job).put("event", new JSONObject().put("eventId", "multi-node-spooled").put("status", "SPOOLED")));
            socket.take("ACK");
            json(send(http, cluster.baseA, "/device/jobs/" + job + "/events", "POST", new JSONObject().put("eventId", "multi-node-spooled").put("status", "SPOOLED"), cookie, cluster), 200);
            assertEquals("SPOOLED", cluster.serviceA.getJob(job).getString("status"));
            assertEquals(2, cluster.count("SELECT COUNT(*) FROM printing_event WHERE job_id=?", job));
         }
         awaitReleased(cluster);
         assertEquals(409, send(http, cluster.baseA, "/device/jobs/claim", "POST", new JSONObject(), cookie, cluster).statusCode(), "A closed connection is not ready on any node");
      }
   }


   /** The gate on a node without the socket follows the device row: handshake, applied revisions and the lease. */
   @Test
   void claimGateOnAnotherNodeFollowsTheDurableConnectionRecord() throws Exception
   {
      Nodes cluster = start("gate");
      try(HttpClient http = HttpClient.newHttpClient())
      {
         String cookie = login(http, cluster.baseA);
         try(PrintingSocketFixture socket = PrintingSocketFixture.open(http, cluster.baseB, cookie, cluster.device, cluster.proof))
         {
            await(() -> !cluster.deviceRow().isNull("realtime_connection_id"));
            assertEquals(409, assertThrows(PrintingException.class, () -> cluster.serviceA.requireRealtimeReady(cluster.device)).getStatus(), "Connected but nothing applied");
            socket.initialize();
            socket.take("JOB_AVAILABLE");
            cluster.serviceA.requireRealtimeReady(cluster.device);
            cluster.serviceB.requireRealtimeReady(cluster.device);

            // An administrator on node A changes the settings: no node accepts a claim until the device applies them.
            JSONObject policy = cluster.serviceA.getRealtimeSettings();
            policy.remove("revision");
            cluster.serviceA.saveRealtimeSettings(policy.put("maxCopies", 98));
            assertEquals(409, assertThrows(PrintingException.class, () -> cluster.serviceA.requireRealtimeReady(cluster.device)).getStatus());
            assertEquals(1, socket.take("SETTINGS").getJSONObject("payload").getLong("revision"));
            assertEquals(409, assertThrows(PrintingException.class, () -> cluster.serviceB.requireRealtimeReady(cluster.device)).getStatus());
            socket.apply(0, 1);
            cluster.serviceA.requireRealtimeReady(cluster.device);
            cluster.serviceB.requireRealtimeReady(cluster.device);

            // Dispatch paused on node A: the desired state reaches the device on node B, and the gate waits for it to be applied.
            cluster.serviceA.deviceAction(cluster.device, action("PAUSE_DISPATCH"), "operator");
            assertEquals(409, assertThrows(PrintingException.class, () -> cluster.serviceA.requireRealtimeReady(cluster.device)).getStatus());
            JSONObject desired = socket.take("DESIRED_STATE").getJSONObject("payload");
            assertTrue(desired.getBoolean("dispatchPaused"));
            socket.apply(desired.getLong("revision"), 1);
            cluster.serviceA.requireRealtimeReady(cluster.device);

            // A node that stopped without clearing its row is forgotten when the lease runs out; the socket's own node still answers for itself.
            cluster.update("UPDATE printing_device SET realtime_connection_expires_epoch_ms=? WHERE id=?", System.currentTimeMillis() - 1, cluster.device);
            assertEquals(409, assertThrows(PrintingException.class, () -> cluster.serviceA.requireRealtimeReady(cluster.device)).getStatus());
            cluster.serviceB.requireRealtimeReady(cluster.device);
            socket.send("PING", "renew-lease", new JSONObject());
            socket.take("PONG");
            await(() -> cluster.deviceRow().getLong("realtime_connection_expires_epoch_ms") > System.currentTimeMillis());
            cluster.serviceA.requireRealtimeReady(cluster.device);
         }
         awaitReleased(cluster);
         assertEquals(409, assertThrows(PrintingException.class, () -> cluster.serviceA.requireRealtimeReady(cluster.device)).getStatus());
         assertEquals(409, assertThrows(PrintingException.class, () -> cluster.serviceB.requireRealtimeReady(cluster.device)).getStatus());
      }
   }


   /** While the shared bus loses every message, the device's next heartbeat finds the work; an idle heartbeat stays silent. */
   @Test
   void workCommittedWhileTheBusIsDownIsFoundOnTheNextHeartbeat() throws Exception
   {
      Nodes cluster = start("bus-down");
      try(HttpClient http = HttpClient.newHttpClient())
      {
         String cookie = login(http, cluster.baseA);
         try(PrintingSocketFixture socket = PrintingSocketFixture.connect(http, cluster.baseB, cookie, cluster.device, cluster.proof))
         {
            socket.take("JOB_AVAILABLE");
            socket.send("PING", "idle", new JSONObject());
            socket.take("PONG");
            assertTrue(drain(socket).isEmpty(), "A heartbeat with nothing pending sends nothing but its PONG");

            for(SwitchableBus.Mode mode : List.of(SwitchableBus.Mode.DROP, SwitchableBus.Mode.THROW))
            {
               SwitchableBus.mode = mode;
               long failures = cluster.serviceA.getRealtimeBus().getForwardFailures();
               String job = cluster.serviceA.submit(request(cluster.device, "bus-" + mode)).getString("jobId");
               assertTrue(drain(socket).isEmpty(), "The wakeup was lost with the bus (" + mode + ")");
               assertEquals("QUEUED", cluster.serviceB.getJob(job).getString("status"));
               if(mode == SwitchableBus.Mode.THROW)
               {
                  await(() -> cluster.serviceA.getRealtimeBus().getForwardFailures() > failures);
               }
               socket.send("PING", "heartbeat-" + mode, new JSONObject());
               socket.take("PONG");
               socket.take("JOB_AVAILABLE");
               assertEquals(job, json(send(http, cluster.baseA, "/device/jobs/claim", "POST", new JSONObject(), cookie, cluster), 200).getJSONObject("job").getString("jobId"));
               json(send(http, cluster.baseA, "/device/jobs/" + job + "/events", "POST", new JSONObject().put("eventId", "received-" + mode).put("status", "RECEIVED"), cookie, cluster), 200);
               socket.received.clear();
               socket.send("PING", "after-" + mode, new JSONObject());
               socket.take("PONG");
               assertTrue(drain(socket).isEmpty(), "A received job is not announced again");
            }

            // A settings change committed on node A while the bus is down also arrives with the heartbeat.
            SwitchableBus.mode = SwitchableBus.Mode.DROP;
            JSONObject policy = cluster.serviceA.getRealtimeSettings();
            policy.remove("revision");
            cluster.serviceA.saveRealtimeSettings(policy.put("maxCopies", 97));
            assertTrue(drain(socket).isEmpty());
            socket.send("PING", "settings-heartbeat", new JSONObject());
            socket.take("PONG");
            assertEquals(1, socket.take("SETTINGS").getJSONObject("payload").getLong("revision"));
            socket.apply(0, 1);
            socket.take("JOB_AVAILABLE");

            // When the transport reports a gap after it recovers, every connection reconciles at once, without waiting for a heartbeat.
            String late = cluster.serviceA.submit(request(cluster.device, "before-recovery")).getString("jobId");
            assertTrue(drain(socket).isEmpty());
            SwitchableBus.mode = SwitchableBus.Mode.UP;
            SwitchableBus.announceGap();
            socket.take("JOB_AVAILABLE");
            assertEquals(late, cluster.serviceB.claim(cluster.device).getJSONObject("job").getString("jobId"));
         }
      }
   }


   /** A device has one connection in the whole application: connecting through another node closes the first, with or without the bus. */
   @Test
   void aConnectionThroughAnotherNodeReplacesTheFirst() throws Exception
   {
      Nodes cluster = start("replace");
      try(HttpClient http = HttpClient.newHttpClient())
      {
         String cookie = login(http, cluster.baseA);
         try(PrintingSocketFixture onA = PrintingSocketFixture.connect(http, cluster.baseA, cookie, cluster.device, cluster.proof))
         {
            onA.take("JOB_AVAILABLE");
            String first = cluster.deviceRow().getString("realtime_connection_id");
            try(PrintingSocketFixture onB = PrintingSocketFixture.connect(http, cluster.baseB, cookie, cluster.device, cluster.proof))
            {
               assertEquals(1008, onA.closed.get(10, TimeUnit.SECONDS), "The bus told node A its connection was replaced");
               onB.take("JOB_AVAILABLE");
               String second = cluster.deviceRow().getString("realtime_connection_id");
               assertFalse(first.equals(second));
               cluster.serviceA.requireRealtimeReady(cluster.device);
               await(() -> second.equals(cluster.deviceRow().optString("realtime_connection_id")));

               // With the bus down node B is not told. Its connection learns on its next frame that the row names another connection.
               SwitchableBus.mode = SwitchableBus.Mode.DROP;
               try(PrintingSocketFixture backOnA = PrintingSocketFixture.connect(http, cluster.baseA, cookie, cluster.device, cluster.proof))
               {
                  backOnA.take("JOB_AVAILABLE");
                  assertFalse(onB.closed.isDone(), "Node B has not been told");
                  onB.send("PING", "stale", new JSONObject());
                  assertEquals(1008, onB.closed.get(10, TimeUnit.SECONDS));
                  JSONObject row = cluster.deviceRow();
                  assertFalse(second.equals(row.getString("realtime_connection_id")), "The stale connection's close did not clear its replacement's row");
                  assertEquals(1, row.getInt("realtime_connection_ready"));
                  backOnA.send("PING", "current", new JSONObject());
                  backOnA.take("PONG");
               }
            }
         }
      }
   }


   /** A database failure during the upgrade is retryable; only a refused session or a denial asks for a person. */
   @Test
   void upgradeFailuresFromTheDatabaseAreRetryable()
   {
      assertEquals(503, PrintingRealtimeRoutes.upgradeStatus(new SQLException("connection refused")));
      assertEquals(503, PrintingRealtimeRoutes.upgradeStatus(new QException("lookup failed", new SQLException("pool exhausted"))));
      assertEquals(503, PrintingRealtimeRoutes.upgradeStatus(new QAuthenticationException("session lookup failed", new SQLException("failover"))));
      assertEquals(401, PrintingRealtimeRoutes.upgradeStatus(new QAuthenticationException("Session not found")));
      assertEquals(403, PrintingRealtimeRoutes.upgradeStatus(new QPermissionDeniedException("denied")));
      assertEquals(403, PrintingRealtimeRoutes.upgradeStatus(new PrintingException(404, "Device not found")));
      assertEquals(403, PrintingRealtimeRoutes.upgradeStatus(new IllegalArgumentException("bad origin")));
   }


   /** Start node A (QQQ server) and node B (socket only) on one database and one application bus, with one enrolled device and an approved queue. */
   private Nodes start(String name) throws Exception
   {
      String jdbc = "jdbc:h2:file:" + directory.resolve(name).toString().replace('\\', '/');
      PrintingLocalHost host = new SharedBusHost(new PrintingLocalSettings(jdbc, "sa", "", "demo", 0, "synthetic-management-token-long-enough", "operator", "synthetic-realtime-password-1234"));
      AtomicReference<Javalin> app = new AtomicReference<>();
      QApplicationLauncher launcher = QApplicationLauncher.run(host, new QApplicationLauncherConfig().withRegisterShutdownHook(false).withServerCustomizer(server ->
      {
         host.configure(server, false);
         server.withJavalinConfigurationCustomizer(app::set);
      }));
      PrintingService serviceA = Objects.requireNonNull(launcher.getQInstance().getQBits().values().stream().map(value -> value.getConfig()).filter(PrintingQBitConfig.class::isInstance)
         .map(PrintingQBitConfig.class::cast).findFirst().orElseThrow().getService(), "The printing service was not configured");
      DriverDataSource source = new DriverDataSource(jdbc, "sa", "");
      PrintingService serviceB = new PrintingService(source, "demo");
      PrintingRealtimeRoutes routesB = new PrintingRealtimeRoutes(serviceB);
      routesB.setQInstance(launcher.getQInstance());
      Javalin other = Javalin.create(config ->
      {
         config.jetty.host = "127.0.0.1";
         routesB.acceptJavalinConfig(config);
      }).start(0);
      JSONObject enrolled = serviceA.enrollForUser(serviceA.createEnrollment("default", "Multi-node fixture").put("deviceName", "Multi-node fixture").put("agentVersion", "test"), "operator");
      String device = enrolled.getString("deviceId");
      serviceA.inventory(device, new JSONArray().put(new JSONObject().put("printerId", "queue").put("name", "Synthetic queue").put("status", "READY").put("formats", new JSONArray().put("ZPL"))));
      serviceA.enablePrinter(device, "queue", true);
      nodes = new Nodes(launcher, other, serviceA, serviceB, source, "http://127.0.0.1:" + Objects.requireNonNull(app.get(), "Test HTTP server was not started").port(),
         "http://127.0.0.1:" + other.port(), device, enrolled.getString("deviceToken"));
      return nodes;
   }


   /** The two nodes, their services and the one device they share. */
   private record Nodes(QApplicationLauncher launcher, Javalin other, PrintingService serviceA, PrintingService serviceB, DriverDataSource source, String baseA, String baseB, String device, String proof)
   {
      /** Read the device row both nodes consult. */
      JSONObject deviceRow() throws SQLException
      {
         try(Connection connection = source.getConnection())
         {
            return PrintingService.query(connection, "SELECT realtime_connection_id, realtime_connection_node, realtime_connection_ready, realtime_connection_expires_epoch_ms FROM printing_device WHERE id=?", device).getFirst();
         }
      }


      /** Count rows for an assertion. */
      long count(String sql, Object... values) throws SQLException
      {
         try(Connection connection = source.getConnection())
         {
            return ((Number) PrintingService.query(connection, sql, values).getFirst().toMap().values().iterator().next()).longValue();
         }
      }


      /** Simulate what a stopped node leaves behind. */
      void update(String sql, Object... values) throws SQLException
      {
         try(Connection connection = source.getConnection())
         {
            PrintingService.update(connection, sql, values);
         }
      }


      /** Node B first, then the QQQ server. */
      void close()
      {
         other.stop();
         launcher.stop();
      }
   }


   /** The same local host, with the application's realtime bus replaced by one the test can switch off. */
   private static final class SharedBusHost extends PrintingLocalHost
   {
      /** Same settings as the ordinary local host. */
      SharedBusHost(PrintingLocalSettings settings) throws Exception
      {
         super(settings);
      }


      @Override
      public QInstance defineQInstance() throws QException
      {
         QInstance instance = super.defineQInstance();
         instance.withSupplementalMetaData(RealtimeMetaData.of(instance).withBus(new QCodeReference(SwitchableBus.class)));
         return instance;
      }
   }


   /***************************************************************************
    ** Stands in for the shared transport (Redis in production): it delivers a
    ** published message to every subscriber, the publisher included, and can
    ** lose messages silently or fail, as an unreachable transport does.
    ***************************************************************************/
   public static final class SwitchableBus implements RealtimeBusInterface
   {
      /** What the transport does with a published message. */
      enum Mode
      {
         UP, DROP, THROW
      }

      static final AtomicInteger PUBLISHED = new AtomicInteger();
      private static final List<Consumer<RealtimeMessage>> LISTENERS = new CopyOnWriteArrayList<>();
      static volatile Mode mode = Mode.UP;


      /** Forget the previous test's subscribers and outage. */
      static void reset()
      {
         LISTENERS.clear();
         PUBLISHED.set(0);
         mode = Mode.UP;
      }


      /** What a real transport emits locally after it reconnects or overflows. */
      static void announceGap()
      {
         LISTENERS.forEach(listener -> listener.accept(new RealtimeMessage().withChannel("instance").withEvent("resync")));
      }


      @Override
      public void publish(RealtimeMessage message)
      {
         if(mode == Mode.THROW)
         {
            throw new IllegalStateException("The shared bus is unreachable");
         }
         if(mode == Mode.UP)
         {
            PUBLISHED.incrementAndGet();
            LISTENERS.forEach(listener -> listener.accept(message));
         }
      }


      @Override
      public AutoCloseable subscribe(Consumer<RealtimeMessage> listener)
      {
         LISTENERS.add(listener);
         return () -> LISTENERS.remove(listener);
      }
   }


   /** Collect whatever the server pushes in a short bounded window; this is an absence check, not a polling loop. */
   private static List<JSONObject> drain(PrintingSocketFixture socket) throws Exception
   {
      List<JSONObject> frames = new ArrayList<>();
      JSONObject next = socket.received.poll(600, TimeUnit.MILLISECONDS);
      while(next != null)
      {
         frames.add(next);
         next = socket.received.poll(200, TimeUnit.MILLISECONDS);
      }
      return frames;
   }


   /** A condition another thread completes shortly. */
   private static void await(Condition condition) throws Exception
   {
      long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
      while(!condition.met())
      {
         assertTrue(System.nanoTime() < end, "Condition was not met in time");
         Thread.sleep(20);
      }
   }


   /** The server clears the device row when it sees the socket close. */
   private static void awaitReleased(Nodes cluster) throws Exception
   {
      await(() -> cluster.deviceRow().isNull("realtime_connection_id"));
      assertNull(cluster.deviceRow().opt("realtime_connection_node"));
      assertEquals(0, cluster.deviceRow().getInt("realtime_connection_ready"));
   }


   /** A check that may read the database. */
   @FunctionalInterface
   private interface Condition
   {
      /** Whether the awaited state has been reached. */
      boolean met() throws Exception;
   }


   /** A real sign-in supplies only its own temporary test session, valid on both nodes because sessions are rows. */
   private static String login(HttpClient client, String base) throws Exception
   {
      HttpRequest request = HttpRequest.newBuilder(URI.create(base + "/qqq/v1/manageSession")).header("Origin", base)
         .header("Authorization", "Basic " + Base64.getEncoder().encodeToString("operator:synthetic-realtime-password-1234".getBytes(StandardCharsets.UTF_8)))
         .header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString("{}")).build();
      HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
      assertEquals(200, response.statusCode());
      return response.headers().allValues("set-cookie").stream().filter(value -> value.startsWith("sessionUUID=")).findFirst().orElseThrow().split(";", 2)[0];
   }


   /** A native device request as the Windows client sends it: session cookie plus device proof. */
   private static HttpResponse<String> send(HttpClient client, String base, String path, String method, @Nullable JSONObject body, String cookie, Nodes cluster) throws Exception
   {
      HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(base + PREFIX + path)).header("Origin", base).header("X-QQQ-Client", "api/qqq-print-agent")
         .header("Cookie", cookie).header(PrintingAgentAuthorization.DEVICE_HEADER, cluster.device).header(PrintingAgentAuthorization.TOKEN_HEADER, cluster.proof);
      request.method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body.toString()));
      if(body != null)
      {
         request.header("Content-Type", "application/json");
      }
      return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
   }


   /** Require a status and parse the body. */
   private static JSONObject json(HttpResponse<String> response, int status)
   {
      assertEquals(status, response.statusCode(), response.body());
      assertNotNull(response.body());
      return new JSONObject(response.body());
   }


   /** Stable synthetic submission identity; no physical printer exists in this fixture. */
   private static JSONObject request(String device, String key)
   {
      return new JSONObject().put("deviceId", device).put("printerId", "queue").put("title", "Synthetic multi-node")
         .put("format", "ZPL").put("contentBase64", Base64.getEncoder().encodeToString("^XA^XZ".getBytes(StandardCharsets.US_ASCII))).put("idempotencyKey", key);
   }


   /** Native actions retain their existing temporal replay boundary. */
   private static JSONObject action(String name)
   {
      return new JSONObject().put("action", name).put("requestId", java.util.UUID.randomUUID().toString()).put("issuedAt", java.time.Instant.now().toString());
   }
}
