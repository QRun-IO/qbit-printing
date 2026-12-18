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
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import com.kingsrook.qqq.backend.core.context.QContext;
import com.kingsrook.qqq.backend.core.exceptions.QAuthenticationException;
import com.kingsrook.qqq.backend.core.exceptions.QException;
import com.kingsrook.qqq.backend.core.model.actions.processes.RunBackendStepInput;
import com.kingsrook.qqq.backend.core.model.actions.processes.RunBackendStepOutput;
import com.kingsrook.qqq.backend.core.model.actions.tables.insert.InsertInput;
import com.kingsrook.qqq.backend.core.model.metadata.QInstance;
import com.kingsrook.qqq.backend.core.model.metadata.code.QCodeReference;
import com.kingsrook.qqq.backend.core.model.session.QSession;
import com.kingsrook.qqq.backend.core.model.session.QUser;
import com.kingsrook.qqq.middleware.javalin.QApplicationLauncher;
import com.kingsrook.qqq.middleware.javalin.QApplicationLauncherConfig;
import io.javalin.Javalin;
import org.json.JSONArray;
import org.json.JSONObject;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;


/***************************************************************************
 ** A print station authenticates as its own identity, is confined to the one
 ** device it enrolled, and holds no administrator authority. Real QQQ, H2,
 ** HTTP and WebSocket; the identity provider is a recording stand-in.
 ***************************************************************************/
class PrintingStationTest
{
   private static final String PASSWORD = "synthetic-station-test-password-1234";

   @TempDir
   Path directory;


   /** Each test owns its native context. */
   @AfterEach
   void clearContext()
   {
      QContext.clear();
   }


   /** A station code creates exactly one identity and one device; nothing else redeems it, and a failure leaves no credential behind. */
   @Test
   void stationCodeIssuesOneIdentityBoundToOneDevice() throws Exception
   {
      var f = PrintingProcessesTest.fixture();
      Identities identities = new Identities();
      assertEquals(503, status(() -> f.service().createStationEnrollment("warehouse", "Dock PC", "dock-1")), "No issuer: no station code");
      assertEquals(503, status(() -> f.service().enrollStation(request(f.service().createEnrollment("warehouse", "Person")))), "No issuer: no redemption");
      f.service().withStationIdentities(identities);
      for(String invalid : new String[] { "Dock 1", "1dock", "", "dock_1", "d".repeat(64) })
      {
         assertEquals(400, status(() -> f.service().createStationEnrollment("warehouse", "Dock PC", invalid)));
      }
      JSONObject code = request(f.service().createStationEnrollment("warehouse", "Dock PC", "dock-1"));

      // A station code never pairs a device to a person, to the legacy bearer protocol, or to nobody.
      assertEquals(401, status(() -> f.service().enrollForUser(code, "operator")));
      assertEquals(401, status(() -> f.service().enroll(code)));
      assertEquals(401, status(() -> f.service().enrollmentFacility(code.getString("enrollmentCode"))));
      // A person's pairing code never creates a station.
      JSONObject personCode = request(f.service().createEnrollment("warehouse", "Person"));
      assertEquals(401, status(() -> f.service().enrollStation(personCode)));
      assertEquals(401, status(() -> f.service().enrollStation(request(new JSONObject().put("enrollmentCode", "unknown-code")))));
      assertEquals(List.of(), identities.issued);

      // The provider being unavailable consumes nothing: the same code works when it is back.
      identities.failIssue = true;
      assertEquals(503, status(() -> f.service().enrollStation(code)));
      identities.failIssue = false;
      JSONObject enrolled = f.service().enrollStation(code);
      String device = enrolled.getString("deviceId");
      String proof = enrolled.getString("deviceToken");
      JSONObject identity = enrolled.getJSONObject("station");
      assertEquals("station:dock-1", identity.getString("principalId"));
      assertEquals("svc-print-dock-1", identity.getString("username"));
      assertEquals(identities.secrets.getLast(), identity.getString("secret"));
      assertEquals("2099-01-01T00:00:00Z", identity.getString("expiresAt"));
      assertEquals(List.of("dock-1"), identities.issued);
      assertEquals(401, status(() -> f.service().enrollStation(code)), "A station code is used once");

      // The device is bound to the station identity: nobody else proves it, and the station proves nothing else.
      f.service().authorizeStation(device, proof, "station:dock-1");
      assertEquals(403, status(() -> f.service().authorizeStation(device, proof, "station:dock-2")));
      assertEquals(403, status(() -> f.service().authorizeStation(device, "wrong-proof", "station:dock-1")));
      assertEquals(403, status(() -> f.service().authorizeAgent(device, proof, "station:dock-1", false)), "A station device is not a person's device");
      assertEquals(403, status(() -> f.service().authorizeAgent(device, proof, "operator", true)), "A person cannot bind a station device");
      JSONObject paired = f.service().enrollForUser(personCode, "station:dock-1");
      assertEquals(403, status(() -> f.service().authorizeStation(paired.getString("deviceId"), paired.getString("deviceToken"), "station:dock-1")), "A station identity cannot use a person's device");

      // One station, one device: a second enrollment of a live station is refused before anything is issued or revoked.
      JSONObject again = request(f.service().createStationEnrollment("warehouse", "Dock PC replacement", "dock-1"));
      assertEquals(409, status(() -> f.service().enrollStation(again)));
      assertEquals(List.of("dock-1"), identities.issued);
      assertEquals(List.of(), identities.revoked);
      f.service().authorizeStation(device, proof, "station:dock-1");

      // An identity the issuer hands out twice is refused, and the live device's identity is left alone.
      identities.fixedPrincipal = "station:dock-1";
      assertEquals(409, status(() -> f.service().enrollStation(request(f.service().createStationEnrollment("warehouse", "Dock 2", "dock-2")))));
      assertEquals(List.of(), identities.revoked);
      identities.fixedPrincipal = null;

      // A failure after the identity was created ends that identity: no credential outlives a failed enrollment.
      JSONObject broken = request(f.service().createStationEnrollment("warehouse", "Dock 3", "dock-3")).put("agentVersion", "v".repeat(101));
      assertEquals(400, status(() -> f.service().enrollStation(broken)), "Invalid input is refused before the provider is asked");
      assertEquals(List.of("dock-1", "dock-2"), identities.issued);
      try(var connection = new DriverDataSource(jdbc(f), "sa", "").getConnection())
      {
         // Make the database refuse this one device, after its identity was issued.
         PrintingService.update(connection, "ALTER TABLE printing_device ADD CONSTRAINT synthetic_refusal CHECK (station_name <> 'dock-3')");
      }
      assertThrows(Exception.class, () -> f.service().enrollStation(broken.put("agentVersion", "test")));
      assertEquals(List.of("station:dock-3"), identities.revoked);
   }


   /** The station permission alone opens nothing; with its device proved, the station reads and reports only for that device. */
   @Test
   void stationIsConfinedToItsOwnDeviceAndHoldsNoAdministratorAuthority() throws Exception
   {
      var f = PrintingProcessesTest.fixture();
      QSession administrator = QContext.getQSession();
      Identities identities = new Identities();
      f.service().withStationIdentities(identities);
      JSONObject enrolled = f.service().enrollStation(request(f.service().createStationEnrollment("warehouse", "Dock PC", "dock-1")));
      String device = enrolled.getString("deviceId");
      String proof = enrolled.getString("deviceToken");
      f.service().inventory(device, new JSONArray().put(new JSONObject().put("printerId", "laser").put("name", "Dock laser").put("formats", new JSONArray(List.of("PDF")))));
      f.service().enablePrinter(device, "laser", true);
      String job = submit(f.service(), device, "station job");
      String otherJob = submit(f.service(), f.device(), "another device's job");

      QSession station = station("station:dock-1", "tenant-a");
      QContext.setQSession(station);
      assertTrue(PrintingStationAuthorization.isStation());
      assertNull(PrintingStationAuthorization.provedDevice());

      // Without a proved device the permission is worth nothing: no principal, no row, no table, no process.
      assertThrows(QException.class, PrintingControlAuthorization::principal);
      assertThrows(QException.class, () -> PrintingControlAuthorization.record(PrintingTables.DEVICE, device));
      assertThrows(QException.class, () -> PrintingControlAuthorization.table(PrintingTables.JOB));
      assertThrows(QException.class, () -> new PrintingReadPermission().checkPermissionsThrowing(new com.kingsrook.qqq.backend.core.model.actions.tables.query.QueryInput(), f.instance().getTable(PrintingTables.JOB)));
      assertThrows(QException.class, () -> new PrintingProcesses().run(new RunBackendStepInput().withProcessName("printingEnrollStation"), new RunBackendStepOutput()));

      // The proof is the device token, of the station's own device, and it never binds.
      assertEquals(403, status(() -> PrintingAgentAuthorization.device(device, "wrong-proof", false)));
      assertThrows(QException.class, () -> PrintingAgentAuthorization.device(device, proof, true));
      assertThrows(QException.class, () -> PrintingStationAuthorization.device(device, null, false));
      assertThrows(QException.class, () -> PrintingStationAuthorization.device(null, proof, false));
      assertEquals(403, status(() -> PrintingAgentAuthorization.device(f.device(), proof, false)));
      assertNull(PrintingStationAuthorization.provedDevice());

      assertEquals(device, PrintingAgentAuthorization.device(device, proof, false));
      assertEquals(device, PrintingStationAuthorization.provedDevice());
      assertEquals("station:dock-1", PrintingControlAuthorization.principal());

      // Its own rows, and only those.
      PrintingControlAuthorization.job(device, job);
      PrintingControlAuthorization.table(PrintingTables.JOB);
      assertEquals(1, PrintingAgentAuthorization.inventory(device).size());
      assertThrows(QException.class, () -> PrintingControlAuthorization.record(PrintingTables.JOB, otherJob));
      assertThrows(QException.class, () -> PrintingControlAuthorization.job(f.device(), otherJob));
      assertThrows(QException.class, () -> PrintingControlAuthorization.record(PrintingTables.DEVICE, f.device()));
      assertThrows(QException.class, () -> PrintingControlAuthorization.record(PrintingTables.PRINTER, f.printerId()));
      assertThrows(QException.class, () -> PrintingControlAuthorization.record(PrintingTables.DEVICE, f.foreignDevice()));

      // No management action, even on its own device, and no generic write.
      assertThrows(QException.class, () -> PrintingControlAuthorization.process("printingEnrollDevice"));
      assertThrows(QException.class, () -> PrintingControlAuthorization.process(PrintingJobProcesses.CANCEL));
      assertThrows(QException.class, () -> PrintingControlAuthorization.deviceAction(device, action("REVOKE")));
      assertThrows(QException.class, () -> new PrintingReadPermission().checkPermissionsThrowing(new InsertInput(), f.instance().getTable(PrintingTables.JOB)));

      // It claims and acknowledges its own job.
      assertEquals(job, PrintingAgentAuthorization.claim(device).getJSONObject("job").getString("jobId"));
      f.service().event(device, job, new JSONObject().put("eventId", "station-received").put("status", "RECEIVED"));
      assertEquals("RECEIVED", f.service().getJob(job).getString("status"));
      assertEquals("QUEUED", f.service().getJob(otherJob).getString("status"));

      // The proof belongs to the session that made it: an identical session in the same thread starts with nothing.
      QContext.setQSession(station("station:dock-1", "tenant-a"));
      assertNull(PrintingStationAuthorization.provedDevice());
      assertThrows(QException.class, PrintingControlAuthorization::principal);
      // Another tenant's key, another identity, or no user at all prove nothing.
      QContext.setQSession(station("station:dock-1", "tenant-b"));
      assertThrows(QException.class, () -> PrintingAgentAuthorization.device(device, proof, false));
      QContext.setQSession(station("station:dock-9", "tenant-a"));
      assertEquals(403, status(() -> PrintingAgentAuthorization.device(device, proof, false)));
      QContext.setQSession(new QSession().withPermissions(PrintingStationAuthorization.PERMISSION).withSecurityKeyValue("printing_tenant", "tenant-a"));
      assertThrows(QAuthenticationException.class, () -> PrintingAgentAuthorization.device(device, proof, false));

      // An administrator who also holds the station permission is an administrator, under the administrator's rules.
      QContext.setQSession(new QSession().withUser(new QUser().withIdReference("operator")).withPermissions("printing_admin", PrintingStationAuthorization.PERMISSION).withSecurityKeyValue("printing_tenant", "tenant-a"));
      assertFalse(PrintingStationAuthorization.isStation());
      assertEquals(403, status(() -> PrintingAgentAuthorization.device(device, proof, false)), "A person never takes over a station's device");

      // Revoking the device ends the identity at the provider too, and the station is refused at once.
      QContext.setQSession(administrator);
      PrintingControlAuthorization.deviceAction(device, action("REVOKE"));
      assertEquals(List.of("station:dock-1"), identities.revoked);
      QContext.setQSession(station);
      assertEquals(403, status(() -> PrintingAgentAuthorization.device(device, proof, false)));
   }


   /** A provider that cannot be reached is reported, the device stays revoked, and repeating the action finishes the job. */
   @Test
   void revokeIsRepeatedUntilTheProviderConfirmsAndTheStationCanEnrollAgain() throws Exception
   {
      var f = PrintingProcessesTest.fixture();
      Identities identities = new Identities();
      f.service().withStationIdentities(identities);
      JSONObject enrolled = f.service().enrollStation(request(f.service().createStationEnrollment("warehouse", "Dock PC", "dock-1")));
      String device = enrolled.getString("deviceId");
      String proof = enrolled.getString("deviceToken");

      // Revoking a person's device does not touch any identity.
      f.service().deviceAction(f.device(), action("REVOKE"), "administrator");
      assertEquals(List.of(), identities.revoked);

      identities.failRevoke = true;
      JSONObject revoke = action("REVOKE");
      assertEquals(502, status(() -> f.service().deviceAction(device, revoke, "administrator")));
      assertEquals(403, status(() -> f.service().authorizeStation(device, proof, "station:dock-1")), "The device is revoked here whatever the provider says");
      assertEquals(List.of(), identities.revoked);
      identities.failRevoke = false;
      f.service().deviceAction(device, revoke, "administrator");
      assertEquals(List.of("station:dock-1"), identities.revoked);

      // The name is free again: a new code gives the station a new device and a new credential.
      JSONObject replaced = f.service().enrollStation(request(f.service().createStationEnrollment("warehouse", "Dock PC", "dock-1")));
      assertFalse(device.equals(replaced.getString("deviceId")));
      assertFalse(enrolled.getJSONObject("station").getString("secret").equals(replaced.getJSONObject("station").getString("secret")));
      f.service().authorizeStation(replaced.getString("deviceId"), replaced.getString("deviceToken"), "station:dock-1");
      assertEquals(403, status(() -> f.service().authorizeStation(device, proof, "station:dock-1")));
   }


   /** The administrator's process creates a station code, replays it unchanged, and refuses to turn it into another kind. */
   @Test
   void administratorProcessCreatesStationCodes() throws Exception
   {
      var f = PrintingProcessesTest.fixture();
      RunBackendStepInput input = new RunBackendStepInput().withProcessName("printingEnrollStation")
         .addValue("facilityId", "default").addValue("deviceName", "Dock PC").addValue("stationName", "dock-1");
      RunBackendStepOutput prepared = new RunBackendStepOutput();
      new PrintingProcesses.PrepareEnrollment().run(input, prepared);
      input.addValue("printingEnrollmentCode", prepared.getValueString("printingEnrollmentCode")).addValue("printingEnrollmentExpires", prepared.getValueString("printingEnrollmentExpires"));
      assertThrows(QException.class, () -> new PrintingProcesses().run(input, new RunBackendStepOutput()), "No issuer: no station code");
      f.service().withStationIdentities(new Identities());
      RunBackendStepOutput created = new RunBackendStepOutput();
      new PrintingProcesses().run(input, created);
      assertTrue(created.getValueString("result").startsWith("Station enrollment code: " + prepared.getValueString("printingEnrollmentCode")));
      RunBackendStepOutput replayed = new RunBackendStepOutput();
      new PrintingProcesses().run(input, replayed);
      assertEquals(created.getValueString("result"), replayed.getValueString("result"));
      // The same prepared code cannot become a person's pairing code or another station's.
      String code = prepared.getValueString("printingEnrollmentCode");
      String expires = prepared.getValueString("printingEnrollmentExpires");
      assertEquals(409, status(() -> f.service().createEnrollment("default", "Dock PC", code, expires)));
      assertEquals(409, status(() -> f.service().createEnrollment("default", "Dock PC", code, expires, "dock-2")));
      input.addValue("stationName", "Not A Name");
      assertThrows(QException.class, () -> new PrintingProcesses().run(input, new RunBackendStepOutput()));
      assertEquals("svc-print-dock-1", f.service().enrollStation(request(new JSONObject().put("enrollmentCode", code))).getJSONObject("station").getString("username"));
      assertTrue(f.instance().getProcess("printingEnrollStation").getPermissionRules().getCustomPermissionChecker().getName().endsWith("PrintingAdminPermission"));
   }


   /***************************************************************************
    ** End to end over real HTTP and WebSocket. The station enrolls with the code
    ** alone, then works with a bearer credential and its device proof: no
    ** cookie, no person's session. Its permission opens no other route, and a
    ** person's bearer token never holds the realtime channel.
    ***************************************************************************/
   @Test
   void stationEnrollsAndPrintsOverHttpAndRealtimeWithItsOwnCredential() throws Exception
   {
      String jdbc = "jdbc:h2:file:" + directory.resolve("station").toString().replace('\\', '/');
      PrintingLocalHost host = new PrintingLocalHost(new PrintingLocalSettings(jdbc, "sa", "", "demo", 0, "synthetic-management-token-long-enough", "operator", PASSWORD));
      AtomicReference<Javalin> javalin = new AtomicReference<>();
      QApplicationLauncher launcher = QApplicationLauncher.run(host, new QApplicationLauncherConfig().withRegisterShutdownHook(false).withServerCustomizer(server ->
      {
         host.configure(server, false);
         server.withJavalinConfigurationCustomizer(javalin::set);
      }));
      PrintingService service = java.util.Objects.requireNonNull(launcher.getQInstance().getQBits().values().stream().map(value -> value.getConfig()).filter(PrintingQBitConfig.class::isInstance)
         .map(PrintingQBitConfig.class::cast).findFirst().orElseThrow().getService());
      Identities identities = new Identities();
      // The local host authenticates one account; the stand-in provider issues that account as the station's identity.
      identities.fixedPrincipal = "operator";
      String base = "http://127.0.0.1:" + java.util.Objects.requireNonNull(javalin.get(), "Test HTTP server was not started").port();
      String prefix = "/qqq/v1" + PrintingUiApi.PREFIX;
      var auth = launcher.getQInstance().getAuthentication();
      var administratorModule = auth.getModuleCodeReference();
      try(HttpClient client = HttpClient.newHttpClient())
      {
         JSONObject unconfigured = request(new JSONObject().put("enrollmentCode", "no-issuer-on-this-host"));
         assertEquals(503, send(client, base, prefix + "/stations/enroll", "POST", unconfigured, null, null, null, null).statusCode());
         service.withStationIdentities(identities);

         // Enrollment: no session of any kind; the one-use code is the authority.
         JSONObject code = request(service.createStationEnrollment("default", "Dock PC", "dock-1"));
         assertEquals(401, send(client, base, prefix + "/stations/enroll", "POST", request(new JSONObject().put("enrollmentCode", "not-a-code")), null, null, null, null).statusCode());
         JSONObject enrolled = json(send(client, base, prefix + "/stations/enroll", "POST", code, null, null, null, null), 200);
         String device = enrolled.getString("deviceId");
         String proof = enrolled.getString("deviceToken");
         assertEquals("svc-print-dock-1", enrolled.getJSONObject("station").getString("username"));
         assertEquals(identities.secrets.getLast(), enrolled.getJSONObject("station").getString("secret"));
         assertEquals(401, send(client, base, prefix + "/stations/enroll", "POST", code, null, null, null, null).statusCode());

         service.inventory(device, new JSONArray().put(new JSONObject().put("printerId", "queue").put("name", "Synthetic queue").put("status", "READY").put("formats", new JSONArray().put("ZPL"))));
         service.enablePrinter(device, "queue", true);
         byte[] content = "^XA^FO10,10^FDstation^FS^XZ".getBytes(StandardCharsets.UTF_8);
         String job = service.submit(new JSONObject().put("deviceId", device).put("printerId", "queue").put("title", "Station label")
            .put("format", "ZPL").put("contentBase64", Base64.getEncoder().encodeToString(content)).put("idempotencyKey", "station-http")).getString("jobId");

         // The station's credential: with the local host's table sessions the bearer value is the session id; under OAuth2 it is the provider's access token.
         String cookie = login(client, base);
         String bearer = cookie.substring("sessionUUID=".length());

         // While the bearer belongs to an administrator it is a person's credential: it never holds the realtime channel.
         assertThrows(Exception.class, () -> PrintingSocketFixture.connectBearer(client, base, bearer, null, device, proof));

         auth.withModuleCodeReference(new QCodeReference(StationAuthentication.class));
         try
         {
            // The station permission opens no administrative, pairing, operator or generic route.
            assertEquals(403, send(client, base, prefix + "/admin/devices/" + device + "/actions", "POST", action("REVOKE"), bearer, null, null, null).statusCode());
            assertEquals(403, send(client, base, prefix + "/admin/devices/" + device + "/commands", "GET", null, bearer, null, null, null).statusCode());
            assertEquals(403, send(client, base, prefix + "/devices/enroll", "POST", request(service.createEnrollment("default", "Person")), bearer, null, null, null).statusCode());
            assertEquals(403, send(client, base, prefix + "/operator/printers", "GET", null, bearer, null, null, null).statusCode());
            assertTrue(Set.of(403, 404).contains(send(client, base, "/qqq/v1/table/" + PrintingTables.JOB + "/query", "POST", new JSONObject(), bearer, null, null, null).statusCode()));
            assertTrue(Set.of(403, 404).contains(send(client, base, "/qqq/v1/table/" + PrintingTables.DEVICE + "/query", "POST", new JSONObject(), bearer, device, proof, null).statusCode()),
               "Device headers on a generic route prove nothing");
            assertEquals(403, send(client, base, prefix + "/session", "GET", null, bearer, null, null, null).statusCode());

            // On the device routes the proof is required, must be this station's, and never binds.
            assertEquals(403, send(client, base, prefix + "/device/heartbeat", "POST", new JSONObject().put("agentVersion", "test"), bearer, null, null, null).statusCode());
            assertEquals(403, send(client, base, prefix + "/device/heartbeat", "POST", new JSONObject().put("agentVersion", "test"), bearer, device, "wrong-proof", null).statusCode());
            assertEquals(403, send(client, base, prefix + "/device/bind", "POST", new JSONObject(), bearer, device, proof, null).statusCode());

            JSONObject session = json(send(client, base, prefix + "/session", "GET", null, bearer, device, proof, null), 200);
            assertEquals("operator", session.getString("principalId"));
            assertEquals(device, session.getString("deviceId"));
            json(send(client, base, prefix + "/device/heartbeat", "POST", new JSONObject().put("agentVersion", "test"), bearer, device, proof, null), 200);
            assertEquals(1, json(send(client, base, prefix + "/device/jobs/queued", "GET", null, bearer, device, proof, null), 200).getJSONArray("jobs").length());
            json(send(client, base, prefix + "/device/printers", "PUT", new JSONObject().put("printers", new JSONArray().put(new JSONObject().put("printerId", "queue")
               .put("name", "Synthetic queue").put("status", "READY").put("formats", new JSONArray().put("ZPL")))), bearer, device, proof, null), 200);
            // No management action through the device routes either.
            assertEquals(403, send(client, base, prefix + "/device/test-print", "POST", new JSONObject().put("printerId", "queue").put("format", "ZPL"), bearer, device, proof, null).statusCode());
            assertEquals(403, send(client, base, prefix + "/device/jobs/" + job + "/cancel", "POST", new JSONObject(), bearer, device, proof, null).statusCode());

            // The claim guarantees are unchanged: no claim before the realtime connection has applied current state.
            assertEquals(409, send(client, base, prefix + "/device/jobs/claim", "POST", new JSONObject(), bearer, device, proof, null).statusCode());
            // Exactly one credential holds the channel: a bearer and a cookie together are refused.
            assertThrows(Exception.class, () -> PrintingSocketFixture.connectBearer(client, base, bearer, cookie, device, proof));
            assertThrows(Exception.class, () -> PrintingSocketFixture.connectBearer(client, base, bearer, null, device, "wrong-proof"));
            try(PrintingSocketFixture channel = PrintingSocketFixture.connectBearer(client, base, bearer, null, device, proof))
            {
               assertEquals(job, json(send(client, base, prefix + "/device/jobs/claim", "POST", new JSONObject(), bearer, device, proof, null), 200).getJSONObject("job").getString("jobId"));
               HttpResponse<byte[]> downloaded = send(client, base, prefix + "/device/jobs/" + job + "/content", "GET", null, bearer, device, proof, null);
               assertEquals(200, downloaded.statusCode());
               assertArrayEquals(content, downloaded.body());
               JSONObject received = new JSONObject().put("eventId", "station-received").put("status", "RECEIVED");
               json(send(client, base, prefix + "/device/jobs/" + job + "/events", "POST", received, bearer, device, proof, null), 200);
               channel.send("JOB_EVENT", "station-spooled", new JSONObject().put("jobId", job).put("event", new JSONObject().put("eventId", "station-spooled").put("status", "SPOOLED")));
               assertEquals("station-spooled", channel.take("ACK").getJSONObject("payload").getString("acknowledgedMessageId"));
               assertEquals("SPOOLED", service.getJob(job).getString("status"));
               assertTrue(json(send(client, base, prefix + "/device/jobs/claim", "POST", new JSONObject(), bearer, device, proof, null), 200).isNull("job"), "A received job is never handed out again");

               // The credential is verified again on every operation: once it no longer names a station the channel ends.
               auth.withModuleCodeReference(administratorModule);
               channel.send("PING", "no-longer-a-station", new JSONObject());
               assertEquals("AUTHORIZATION_REQUIRED", channel.take("ERROR").getJSONObject("payload").getString("code"));
               assertEquals(1008, channel.closed.get(10, TimeUnit.SECONDS));
            }
            auth.withModuleCodeReference(new QCodeReference(StationAuthentication.class));

            // An administrator revokes the device with an ordinary session; the identity ends at the provider and the station is refused.
            auth.withModuleCodeReference(administratorModule);
            json(send(client, base, prefix + "/admin/devices/" + device + "/actions", "POST", action("REVOKE"), null, null, null, cookie), 200);
            assertEquals(List.of("operator"), identities.revoked);
            auth.withModuleCodeReference(new QCodeReference(StationAuthentication.class));
            assertEquals(403, send(client, base, prefix + "/device/heartbeat", "POST", new JSONObject().put("agentVersion", "test"), bearer, device, proof, null).statusCode());
            assertThrows(Exception.class, () -> PrintingSocketFixture.connectBearer(client, base, bearer, null, device, proof));
         }
         finally
         {
            auth.withModuleCodeReference(administratorModule);
         }
      }
      finally
      {
         launcher.stop();
      }
   }


   /** The same verified account, holding only the station permission: what the host's policy gives a station identity. */
   public static class StationAuthentication extends PrintingLocalAuthentication
   {
      @Override
      public QSession createSession(QInstance instance, Map<String, String> context) throws QAuthenticationException
      {
         QSession session = super.createSession(instance, context);
         session.setPermissions(Set.of(PrintingStationAuthorization.PERMISSION));
         return session;
      }
   }


   /** Recording stand-in for the host's identity provider. */
   private static final class Identities implements PrintingStationIdentities
   {
      private final List<String> issued = new ArrayList<>();
      private final List<String> revoked = new ArrayList<>();
      private final List<String> secrets = new ArrayList<>();
      private boolean failIssue;
      private boolean failRevoke;
      private @Nullable String fixedPrincipal;


      @Override
      public Issued issue(String stationName)
      {
         if(failIssue)
         {
            throw new IllegalStateException("synthetic provider outage");
         }
         issued.add(stationName);
         secrets.add("synthetic-secret-" + UUID.randomUUID());
         return new Issued(fixedPrincipal != null ? fixedPrincipal : "station:" + stationName, "svc-print-" + stationName, secrets.getLast(), "2099-01-01T00:00:00Z");
      }


      @Override
      public void revoke(String principalId)
      {
         if(failRevoke)
         {
            throw new IllegalStateException("synthetic provider outage");
         }
         revoked.add(principalId);
      }
   }


   /** A station session as the host builds it from the identity provider's token: the station permission and the tenant key. */
   private static QSession station(String principal, String tenant)
   {
      return new QSession().withUser(new QUser().withIdReference(principal)).withPermissions(PrintingStationAuthorization.PERMISSION).withSecurityKeyValue("printing_tenant", tenant);
   }


   /** What the print client sends with a code. */
   private static JSONObject request(JSONObject code)
   {
      return code.put("deviceName", "DOCK-PC").put("agentVersion", "test");
   }


   /** The in-memory database of a shared fixture. */
   private static String jdbc(PrintingProcessesTest.Fixture fixture)
   {
      return ((com.kingsrook.qqq.backend.module.rdbms.model.metadata.RDBMSBackendMetaData) fixture.instance().getBackends().values().iterator().next()).getJdbcUrl();
   }


   /** The HTTP status a refused call carries. */
   private static int status(Executable call)
   {
      return assertThrows(PrintingException.class, call).getStatus();
   }


   /** Synthetic PDF job; no printer exists. */
   private static String submit(PrintingService service, String device, String title) throws Exception
   {
      return service.submit(new JSONObject().put("deviceId", device).put("printerId", "laser").put("title", title).put("format", "PDF")
         .put("contentBase64", Base64.getEncoder().encodeToString("%PDF-synthetic".getBytes(StandardCharsets.UTF_8))).put("idempotencyKey", title)).getString("jobId");
   }


   /** One audited device action. */
   private static JSONObject action(String action)
   {
      return new JSONObject().put("requestId", UUID.randomUUID().toString()).put("issuedAt", Instant.now().toString()).put("action", action);
   }


   /** An administrator's ordinary sign-in on the local host. */
   private static String login(HttpClient client, String base) throws Exception
   {
      HttpRequest request = HttpRequest.newBuilder(URI.create(base + "/qqq/v1/manageSession")).header("Origin", base)
         .header("Authorization", "Basic " + Base64.getEncoder().encodeToString(("operator:" + PASSWORD).getBytes(StandardCharsets.UTF_8)))
         .header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString("{}")).build();
      HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
      assertEquals(200, response.statusCode());
      return response.headers().allValues("set-cookie").stream().filter(value -> value.startsWith("sessionUUID=")).findFirst().orElseThrow().split(";", 2)[0];
   }


   /** Real HTTP with a bearer credential or a cookie, never both, plus the separate device proof headers. */
   private static HttpResponse<byte[]> send(HttpClient client, String base, String path, String method, @Nullable JSONObject body, @Nullable String bearer, @Nullable String device, @Nullable String proof, @Nullable String cookie) throws Exception
   {
      HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(base + path)).header("Origin", base).header("X-QQQ-Client", "api/qqq-print-agent");
      if(bearer != null)
      {
         request.header("Authorization", "Bearer " + bearer);
      }
      if(cookie != null)
      {
         request.header("Cookie", cookie);
      }
      if(device != null)
      {
         request.header(PrintingAgentAuthorization.DEVICE_HEADER, device);
      }
      if(proof != null)
      {
         request.header(PrintingAgentAuthorization.TOKEN_HEADER, proof);
      }
      request.method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body.toString()));
      if(body != null)
      {
         request.header("Content-Type", "application/json");
      }
      return client.send(request.build(), HttpResponse.BodyHandlers.ofByteArray());
   }


   /** Check status before interpreting success; no secret-bearing body is echoed on failure. */
   private static JSONObject json(HttpResponse<byte[]> response, int status)
   {
      assertEquals(status, response.statusCode());
      return new JSONObject(new String(response.body(), StandardCharsets.UTF_8));
   }
}
