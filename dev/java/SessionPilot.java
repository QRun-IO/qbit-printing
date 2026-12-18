/*
 * Copyright (c) 2026 Kingsrook, LLC
 * SPDX-License-Identifier: Apache-2.0
 */

/*
 * QQQ - Low-code Application Framework for Engineers.
 * Copyright (C) 2026.  Kingsrook, LLC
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

// SPDX-License-Identifier: Apache-2.0

package com.kingsrook.qbits.printing;


import java.io.BufferedReader;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import com.kingsrook.qqq.middleware.javalin.QApplicationLauncher;
import com.kingsrook.qqq.middleware.javalin.QApplicationLauncherConfig;
import io.javalin.Javalin;
import org.json.JSONObject;


/***************************************************************************
 ** Run a production Print Agent Core client against a new in-memory QQQ host.
 ** Only the child process receives the synthetic login and enrollment code.
 ***************************************************************************/
public final class SessionPilot
{
   private static String stage = "startup";



   /***************************************************************************
    ** Print only controlled milestones. Never echo HTTP errors or child output.
    ***************************************************************************/
   public static void main(String[] args) throws Exception
   {
      int exit = 1;
      try(PrintWriter report = new PrintWriter(Files.newBufferedWriter(Path.of(args[1]), StandardCharsets.UTF_8, StandardOpenOption.CREATE_NEW)))
      {
         try
         {
            run(args[0], report);
            report.println("PASS agent session pilot");
            exit = 0;
         }
         catch(Exception failure)
         {
            report.println("FAIL " + stage + " (" + failure.getClass().getSimpleName() + ")");
         }
      }
      System.exit(exit);
   }



   /***************************************************************************
    ** Start a disposable loopback server and drive a single synthetic queue.
    ***************************************************************************/
   private static void run(String assembly, PrintWriter report) throws Exception
   {
      String password = "Pilot-" + UUID.randomUUID();
      String database = "jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1";
      PrintingLocalHost host = new PrintingLocalHost(new PrintingLocalSettings(database, "sa", "", "pilot", 0,
         UUID.randomUUID().toString(), "operator", password));
      AtomicReference<Javalin> app = new AtomicReference<>();
      QApplicationLauncher launcher = QApplicationLauncher.run(host, new QApplicationLauncherConfig().withRegisterShutdownHook(false)
         .withServerCustomizer(server ->
         {
            host.configure(server, false);
            server.withJavalinConfigurationCustomizer(app::set);
         }));
      try
      {
         PrintingService service = launcher.getQInstance().getQBits().values().stream().map(bit -> bit.getConfig())
            .filter(PrintingQBitConfig.class::isInstance).map(PrintingQBitConfig.class::cast).findFirst().orElseThrow().getService();
         stage = "start client";
         Process child = new ProcessBuilder("dotnet", assembly, "--session-pilot").redirectError(ProcessBuilder.Redirect.DISCARD).start();
         // The client also has its own deadline. Bound pipe reads if it never starts.
         var timer = Executors.newSingleThreadScheduledExecutor();
         var deadline = timer.schedule(child::destroyForcibly, 120, TimeUnit.SECONDS);
         try(BufferedReader fromClient = child.inputReader(StandardCharsets.UTF_8);
             PrintWriter toClient = new PrintWriter(child.outputWriter(StandardCharsets.UTF_8), true))
         {
            toClient.println(app.get().port());
            toClient.println(password);
            toClient.println(service.createEnrollment("default", "Pilot").getString("enrollmentCode"));
            expect(fromClient, report, "paired");
            String device = fromClient.readLine();
            stage = "enable simulated printer";
            service.enablePrinter(device, "synthetic", true);
            JSONObject job = new JSONObject().put("deviceId", device).put("printerId", "synthetic").put("title", "Session pilot")
               .put("format", "ZPL").put("contentBase64", Base64.getEncoder().encodeToString("pilot".getBytes(StandardCharsets.UTF_8)))
               .put("idempotencyKey", UUID.randomUUID().toString());
            String id = service.submit(job).getString("jobId");
            if(!id.equals(service.submit(job).getString("jobId")))
            {
               throw new IllegalStateException("Duplicate submission");
            }
            toClient.println(id);
            expect(fromClient, report, "recovered");
            stage = "verify synthetic receipt";
            if(!"SPOOLED".equals(service.getJob(id).getString("status")))
            {
               throw new IllegalStateException("Missing simulated receipt");
            }
            stage = "revoke";
            service.deviceAction(device, new JSONObject().put("action", "REVOKE").put("requestId", UUID.randomUUID().toString())
               .put("issuedAt", Instant.now().toString()), "operator");
            toClient.println("revoked");
            expect(fromClient, report, "revocation enforced");
            expect(fromClient, report, "signed out");
            if(!child.waitFor(10, TimeUnit.SECONDS) || child.exitValue() != 0)
            {
               throw new IllegalStateException("Client failed");
            }
         }
         finally
         {
            deadline.cancel(false);
            timer.shutdownNow();
            if(child.isAlive())
            {
               child.destroyForcibly();
            }
         }
      }
      finally
      {
         launcher.stop();
      }
   }



   /***************************************************************************
    ** Accept a fixed milestone or a sanitized type and status from the client.
    ***************************************************************************/
   private static void expect(BufferedReader reader, PrintWriter report, String expected) throws Exception
   {
      stage = expected;
      String line = reader.readLine();
      if(!expected.equals(line))
      {
         if(line != null && line.matches("FAIL [a-z ]{1,36} [A-Za-z]{1,42} [A-Za-z0-9]{1,55}"))
         {
            stage = line.substring(5);
         }
         throw new IllegalStateException("Client did not reach milestone");
      }
      report.println("PASS " + expected);
   }
}
