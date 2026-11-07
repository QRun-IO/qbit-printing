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
import java.nio.file.Path;
import java.util.Base64;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import com.kingsrook.qqq.backend.core.actions.processes.RunProcessAction;
import com.kingsrook.qqq.backend.core.actions.tables.QueryAction;
import com.kingsrook.qqq.backend.core.context.QContext;
import com.kingsrook.qqq.backend.core.model.actions.processes.RunProcessInput;
import com.kingsrook.qqq.backend.core.model.actions.tables.query.QueryInput;
import com.kingsrook.qqq.backend.core.model.data.QRecord;
import com.kingsrook.qqq.backend.core.model.session.QSession;
import com.kingsrook.qqq.backend.core.model.session.QUser;
import com.kingsrook.qqq.middleware.javalin.QApplicationLauncher;
import com.kingsrook.qqq.middleware.javalin.QApplicationLauncherConfig;
import io.javalin.Javalin;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;


/*******************************************************************************
 ** Whether a job created through the normal native QQQ process path wakes an
 ** already-connected realtime channel at once. The existing realtime tests
 ** create jobs by calling PrintingService.submit directly; none drives the
 ** native test-print process that an operator uses. The server holds no
 ** periodic reconciliation timer, so a push either arrives from the commit
 ** notification or not until the next client message. Synthetic data only: no
 ** physical printer exists and nothing is dispatched.
 *******************************************************************************/
public class PrintingRealtimeNativeSubmissionTest
{
   private static final long PUSH_BUDGET_MILLIS = 3000;

   @TempDir
   Path directory;



   /***************************************************************************
    ** The native process resolves its service from the running QQQ instance.
    ** Its commit must reach the channel served by the host's own routes.
    ***************************************************************************/
   @Test
   void nativeProcessSubmissionPushesToConnectedChannelWithoutAnyClientMessage() throws Exception
   {
      String jdbc = "jdbc:h2:file:" + directory.resolve("native-push").toString().replace('\\', '/');
      PrintingLocalHost host = new PrintingLocalHost(new PrintingLocalSettings(jdbc, "sa", "", "demo", 0, "synthetic-management-token-long-enough", "operator", "synthetic-realtime-password-1234"));
      AtomicReference<Javalin> app = new AtomicReference<>();
      QApplicationLauncher launcher = QApplicationLauncher.run(host, new QApplicationLauncherConfig().withRegisterShutdownHook(false).withServerCustomizer(server ->
      {
         host.configure(server, false);
         server.withJavalinConfigurationCustomizer(app::set);
      }));
      try
      {
         PrintingService service = launcher.getQInstance().getQBits().values().stream().map(value -> value.getConfig()).filter(PrintingQBitConfig.class::isInstance)
            .map(PrintingQBitConfig.class::cast).findFirst().orElseThrow().getService();
         String base = "http://127.0.0.1:" + app.get().port();
         JSONObject enrolled = service.enrollForUser(service.createEnrollment("default", "Native submission fixture").put("deviceName", "Native submission fixture").put("agentVersion", "test"), "operator");
         String device = enrolled.getString("deviceId");
         service.inventory(device, new JSONArray().put(new JSONObject().put("printerId", "queue").put("name", "Synthetic queue").put("status", "READY").put("formats", new JSONArray().put("ZPL"))));
         service.enablePrinter(device, "queue", true);

         try(HttpClient http = HttpClient.newHttpClient(); PrintingSocketFixture channel = PrintingSocketFixture.connect(http, base, login(http, base), device, enrolled.getString("deviceToken")))
         {
            drainUntilQuiet(channel);

            ///////////////////////////////////////////////////////////////////
            // run the operator's real "print a test label" process under    //
            // the host's own QInstance, exactly as the native UI does,      //
            // then wait for the push with no HELLO, PING or other message   //
            // from the client that could stand in for a reconciliation.     //
            ///////////////////////////////////////////////////////////////////
            QContext.init(launcher.getQInstance(), new QSession().withUser(new QUser().withIdReference("operator")).withPermissions("printing_admin").withSecurityKeyValue("printing_tenant", "demo"));
            try
            {
               String printerRowId = printerRowId(device);
               long started = System.nanoTime();
               var result = new RunProcessAction().execute(new RunProcessInput().withProcessName("printingTestZpl")
                  .withFrontendStepBehavior(RunProcessInput.FrontendStepBehavior.SKIP).withValue("deviceId", device).withValue("printerId", printerRowId));
               assertFalse(result.getException().isPresent(), () -> "Native process failed: " + result.getException());
               assertEquals(1, service.queuedJobs(device).length(), "the native process must have queued exactly one durable job");

               JSONObject pushed = channel.take("JOB_AVAILABLE");
               long elapsedMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);
               assertTrue(pushed.has("payload"));
               assertTrue(elapsedMillis < PUSH_BUDGET_MILLIS, "native process commit reached the channel only after " + elapsedMillis + " ms");
            }
            finally
            {
               QContext.clear();
            }
         }
      }
      finally
      {
         launcher.stop();
      }
   }



   /***************************************************************************
    ** Characterization, not a requirement: a second PrintingService over the
    ** same database that was not given the host's bus commits durably but
    ** cannot wake the host's channel. PrintingRealtimeTest.sharedBusRoundTrip
    ** shows the supported arrangement (withRealtimeBus). Keep or delete this
    ** according to the contract the owners choose; it reproduces the only
    ** cross-instance wake hazard found in source.
    ***************************************************************************/
   @Test
   void serviceInstanceWithoutTheHostBusCommitsButDoesNotWakeTheChannel() throws Exception
   {
      String jdbc = "jdbc:h2:file:" + directory.resolve("split-bus").toString().replace('\\', '/');
      PrintingLocalHost host = new PrintingLocalHost(new PrintingLocalSettings(jdbc, "sa", "", "demo", 0, "synthetic-management-token-long-enough", "operator", "synthetic-realtime-password-1234"));
      AtomicReference<Javalin> app = new AtomicReference<>();
      QApplicationLauncher launcher = QApplicationLauncher.run(host, new QApplicationLauncherConfig().withRegisterShutdownHook(false).withServerCustomizer(server ->
      {
         host.configure(server, false);
         server.withJavalinConfigurationCustomizer(app::set);
      }));
      try
      {
         PrintingService service = launcher.getQInstance().getQBits().values().stream().map(value -> value.getConfig()).filter(PrintingQBitConfig.class::isInstance)
            .map(PrintingQBitConfig.class::cast).findFirst().orElseThrow().getService();
         PrintingService split = new PrintingService(new DriverDataSource(jdbc, "sa", ""), "demo");
         String base = "http://127.0.0.1:" + app.get().port();
         JSONObject enrolled = service.enrollForUser(service.createEnrollment("default", "Split bus fixture").put("deviceName", "Split bus fixture").put("agentVersion", "test"), "operator");
         String device = enrolled.getString("deviceId");
         service.inventory(device, new JSONArray().put(new JSONObject().put("printerId", "queue").put("name", "Synthetic queue").put("status", "READY").put("formats", new JSONArray().put("ZPL"))));
         service.enablePrinter(device, "queue", true);

         try(HttpClient http = HttpClient.newHttpClient(); PrintingSocketFixture channel = PrintingSocketFixture.connect(http, base, login(http, base), device, enrolled.getString("deviceToken")))
         {
            drainUntilQuiet(channel);
            split.submit(new JSONObject().put("deviceId", device).put("printerId", "queue").put("title", "Synthetic split bus").put("format", "ZPL")
               .put("contentBase64", Base64.getEncoder().encodeToString("^XA^XZ".getBytes(java.nio.charset.StandardCharsets.US_ASCII))).put("idempotencyKey", "split-bus"));
            assertEquals(1, service.queuedJobs(device).length(), "the commit is durable and visible to the host");
            assertNull(channel.received.poll(1500, TimeUnit.MILLISECONDS), "a service without the host bus is expected not to wake the channel");
         }
      }
      finally
      {
         launcher.stop();
      }
   }



   /***************************************************************************
    ** Discard connection-time frames so the measured push is the only one.
    ***************************************************************************/
   private static void drainUntilQuiet(PrintingSocketFixture channel) throws Exception
   {
      while(channel.received.poll(400, TimeUnit.MILLISECONDS) != null)
      {
         // expected: frames from the initial durable snapshot are discarded here
      }
   }



   /***************************************************************************
    ** Resolve the printer row the process form would have posted.
    ***************************************************************************/
   private static String printerRowId(String device) throws Exception
   {
      QueryInput query = new QueryInput();
      query.setTableName(PrintingTables.PRINTER);
      for(QRecord row : new QueryAction().execute(query).getRecords())
      {
         if(device.equals(row.getValueString("device_id")))
         {
            return (row.getValueString("id"));
         }
      }
      throw new AssertionError("Synthetic printer row was not found");
   }



   /***************************************************************************
    ** Real native password login; the session exists only for this test.
    ***************************************************************************/
   private static String login(HttpClient client, String base) throws Exception
   {
      HttpRequest request = HttpRequest.newBuilder(URI.create(base + "/qqq/v1/manageSession")).header("Origin", base)
         .header("Authorization", "Basic " + Base64.getEncoder().encodeToString("operator:synthetic-realtime-password-1234".getBytes(java.nio.charset.StandardCharsets.UTF_8)))
         .header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString("{}")).build();
      HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
      assertEquals(200, response.statusCode());
      return (response.headers().allValues("set-cookie").stream().filter(value -> value.startsWith("sessionUUID=")).findFirst().orElseThrow().split(";", 2)[0]);
   }
}
