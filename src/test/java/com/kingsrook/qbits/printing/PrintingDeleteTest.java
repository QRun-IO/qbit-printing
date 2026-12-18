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
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import com.kingsrook.qqq.backend.core.actions.tables.AggregateAction;
import com.kingsrook.qqq.backend.core.actions.tables.GetAction;
import com.kingsrook.qqq.backend.core.actions.tables.QueryAction;
import com.kingsrook.qqq.backend.core.context.QContext;
import com.kingsrook.qqq.backend.core.exceptions.QException;
import com.kingsrook.qqq.backend.core.exceptions.QPermissionDeniedException;
import com.kingsrook.qqq.backend.core.model.actions.processes.ProcessSummaryLine;
import com.kingsrook.qqq.backend.core.model.actions.processes.ProcessSummaryLineInterface;
import com.kingsrook.qqq.backend.core.model.actions.processes.RunBackendStepInput;
import com.kingsrook.qqq.backend.core.model.actions.processes.RunBackendStepOutput;
import com.kingsrook.qqq.backend.core.model.actions.processes.Status;
import com.kingsrook.qqq.backend.core.model.actions.reporting.ExportInput;
import com.kingsrook.qqq.backend.core.model.actions.tables.aggregate.Aggregate;
import com.kingsrook.qqq.backend.core.model.actions.tables.aggregate.AggregateInput;
import com.kingsrook.qqq.backend.core.model.actions.tables.aggregate.AggregateOperator;
import com.kingsrook.qqq.backend.core.model.actions.tables.aggregate.AggregateResult;
import com.kingsrook.qqq.backend.core.model.actions.tables.aggregate.GroupBy;
import com.kingsrook.qqq.backend.core.model.actions.tables.delete.DeleteInput;
import com.kingsrook.qqq.backend.core.model.actions.tables.get.GetInput;
import com.kingsrook.qqq.backend.core.model.actions.tables.insert.InsertInput;
import com.kingsrook.qqq.backend.core.model.actions.tables.query.QCriteriaOperator;
import com.kingsrook.qqq.backend.core.model.actions.tables.query.QQueryFilter;
import com.kingsrook.qqq.backend.core.model.actions.tables.query.QueryInput;
import com.kingsrook.qqq.backend.core.model.actions.tables.update.UpdateInput;
import com.kingsrook.qqq.backend.core.model.data.QRecord;
import com.kingsrook.qqq.backend.core.model.metadata.fields.QFieldType;
import com.kingsrook.qqq.backend.core.model.metadata.processes.QFrontendStepMetaData;
import com.kingsrook.qqq.backend.core.model.session.QSession;
import com.kingsrook.qqq.backend.core.model.session.QUser;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;


/*******************************************************************************
 ** Deleting print stations and printers: what goes, what is refused, what the
 ** job history keeps, who may do it, and reading grouped counts of the tables.
 ** Fixtures use in-memory SQL and never contact Windows or physical printers.
 *******************************************************************************/
class PrintingDeleteTest
{
   private static final String FOREIGN_KEYS = "SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLE_CONSTRAINTS WHERE LOWER(TABLE_NAME)='printing_job' AND CONSTRAINT_TYPE='FOREIGN KEY'";



   /***************************************************************************
    ** Prevent one test's authority from leaking into another test.
    ***************************************************************************/
   @AfterEach
   void clearContext()
   {
      QContext.clear();
   }



   /***************************************************************************
    ** Both actions are on their table, need their own grant and ask to confirm.
    ***************************************************************************/
   @Test
   void metadataOffersDeleteWithItsOwnPermissionAndNames() throws Exception
   {
      var fixture = PrintingProcessesTest.fixture();
      var stations = fixture.instance().getProcess(PrintingDeleteProcesses.DEVICES);
      var printers = fixture.instance().getProcess(PrintingDeleteProcesses.PRINTERS);
      assertEquals("Delete print stations", stations.getLabel());
      assertEquals("Delete printers", printers.getLabel());
      assertEquals(PrintingTables.DEVICE, stations.getTableName());
      assertEquals(PrintingTables.PRINTER, printers.getTableName());
      for(var process : List.of(stations, printers))
      {
         assertEquals(PrintingDeletePermission.class.getName(), process.getPermissionRules().getCustomPermissionChecker().getName());
         assertTrue(process.getStep("confirmDelete") instanceof QFrontendStepMetaData);
         assertNotNull(process.getStep("prepareDelete"));
      }
      assertEquals("printing_delete", PrintingDeletePermission.NAME);
      assertEquals("Print stations", fixture.instance().getTable(PrintingTables.DEVICE).getLabel());
      assertEquals("Printers", fixture.instance().getTable(PrintingTables.PRINTER).getLabel());
      assertEquals("Print station", fixture.instance().getTable(PrintingTables.PRINTER).getField("device_id").getLabel());
      assertEquals("Print station", fixture.instance().getTable(PrintingTables.JOB).getField("device_name").getLabel());
      assertEquals("Printer", fixture.instance().getTable(PrintingTables.JOB).getField("printer_name").getLabel());
      assertEquals("Deletion history", fixture.instance().getTable(PrintingTables.DELETION).getLabel());
      assertTrue(fixture.instance().getApp("printing").getChildren().stream().anyMatch(child -> PrintingTables.DELETION.equals(child.getName())));
      assertFalse(PrintingDeleteProcesses.DEVICES_PREVIEW.toLowerCase(java.util.Locale.ROOT).contains("device"));
   }



   /***************************************************************************
    ** One station: the review counts and changes nothing; the delete revokes the
    ** credential, cancels the queued job, removes the station and its printer,
    ** keeps the finished job with the names it had and records who deleted it.
    ***************************************************************************/
   @Test
   void deleteOneStationRevokesCancelsAndKeepsHistory() throws Exception
   {
      var fixture = PrintingProcessesTest.fixture();
      grantDelete();
      PrintingService service = fixture.service();
      JSONObject enrolled = enroll(service, "Dock computer");
      String station = enrolled.getString("deviceId");
      String printer = share(service, station, "Dock label printer");
      String finished = submit(service, station);
      service.claim(station);
      service.event(station, finished, new JSONObject().put("eventId", "finished-" + finished).put("status", "SPOOLED").put("spoolerJobId", "7"));
      String queued = submit(service, station);
      assertEquals(station, service.authenticate(enrolled.getString("deviceToken")));
      silence(fixture, station);

      RunBackendStepInput input = input(PrintingDeleteProcesses.DEVICES, station);
      PrintingDeleteProcesses.Transform review = new PrintingDeleteProcesses.Transform();
      RunBackendStepOutput reviewed = new RunBackendStepOutput();
      review.runOnePage(input, reviewed);
      assertEquals(1, reviewed.getRecords().size());
      List<String> lines = text(review.getProcessSummary(reviewed, false), false);
      assertTrue(lines.contains("1 print station will be deleted; its access is revoked and the computer must be enrolled again before it can print"), lines.toString());
      assertTrue(lines.contains("1 printer will be deleted with its print station"), lines.toString());
      assertTrue(lines.contains("1 queued job will be canceled"), lines.toString());
      assertTrue(lines.contains("1 finished print job keeps its history and the names it was printed under"), lines.toString());
      assertNotNull(get(PrintingTables.DEVICE, station));
      assertEquals("QUEUED", service.getJob(queued).getString("status"));

      assertThrows(QException.class, () -> new PrintingDeleteProcesses.Load().runOnePage(input, new RunBackendStepOutput()));
      assertNotNull(get(PrintingTables.DEVICE, station));
      input.addValue(PrintingDeleteProcesses.CONFIRM, true);
      PrintingDeleteProcesses.Load load = new PrintingDeleteProcesses.Load();
      load.runOnePage(input, new RunBackendStepOutput());
      List<String> result = text(load.getProcessSummary(new RunBackendStepOutput(), true), true);
      assertTrue(result.contains("1 print station was deleted; its access is revoked"), result.toString());
      assertTrue(result.contains("1 queued job was canceled"), result.toString());

      assertNull(get(PrintingTables.DEVICE, station));
      assertNull(get(PrintingTables.PRINTER, printer));
      assertFalse(service.devices().toList().toString().contains(station));
      assertEquals(401, assertThrows(PrintingException.class, () -> service.authenticate(enrolled.getString("deviceToken"))).getStatus());
      assertEquals(2, new QueryAction().execute(new QueryInput(PrintingTables.DEVICE)).getRecords().size());

      QRecord kept = get(PrintingTables.JOB, finished);
      assertEquals("SPOOLED", kept.getValueString("status"));
      assertEquals("Dock computer", kept.getValueString("device_name"));
      assertEquals("Dock computer", kept.getValueString("computer_name"));
      assertEquals("Dock label printer", kept.getValueString("printer_name"));
      assertEquals("Dock label printer", kept.getValueString("queue_name"));
      assertEquals(station, kept.getValueString("device_id"));
      assertEquals(station, service.getJob(finished).getString("deviceId"));
      QRecord cancelled = get(PrintingTables.JOB, queued);
      assertEquals("FAILED", cancelled.getValueString("status"));
      assertEquals("Canceled before dispatch: its print station was deleted", cancelled.getValueString("message"));
      assertEquals("Dock label printer", cancelled.getValueString("printer_name"));
      assertEquals(1, count(fixture, "SELECT COUNT(*) FROM printing_event WHERE job_id='" + queued + "' AND event_origin='SERVER_DELETION' AND status='FAILED' AND event_json LIKE '%\"actor\":\"operator\"%'"));

      List<QRecord> history = new QueryAction().execute(new QueryInput(PrintingTables.DELETION)).getRecords();
      assertEquals(2, history.size());
      QRecord stationRow = history.stream().filter(row -> "DEVICE".equals(row.getValueString("kind"))).findFirst().orElseThrow();
      assertEquals(station, stationRow.getValueString("record_id"));
      assertEquals("Dock computer", stationRow.getValueString("name"));
      assertEquals("operator", stationRow.getValueString("actor"));
      assertEquals(1, stationRow.getValueInteger("printer_count"));
      assertEquals(1, stationRow.getValueInteger("cancelled_job_count"));
      assertEquals(0, stationRow.getValueInteger("unknown_job_count"));
      assertEquals(2, stationRow.getValueInteger("kept_job_count"));
      assertNotNull(stationRow.getValue("deleted_time"));
      QRecord printerRow = history.stream().filter(row -> "PRINTER".equals(row.getValueString("kind"))).findFirst().orElseThrow();
      assertEquals(printer, printerRow.getValueString("record_id"));
      assertEquals(station, printerRow.getValueString("device_id"));
      assertEquals("Dock label printer", printerRow.getValueString("name"));
      assertEquals(0, count(fixture, "SELECT COUNT(*) FROM printing_device_command WHERE device_id='" + station + "'"));
      assertEquals("QUEUED", service.getJob(submit(service, fixture.device())).getString("status"));
   }



   /***************************************************************************
    ** A selection: a station that is connected and printing is refused by name,
    ** another tenant's station is not the caller's to delete, and the rest are
    ** deleted. Once the refused station is disconnected its job is closed as
    ** outcome unknown and everything it sends afterwards is refused cleanly.
    ***************************************************************************/
   @Test
   void deleteSeveralRefusesEachRecordItCannotDeleteAndLateTrafficIsRefused() throws Exception
   {
      var fixture = PrintingProcessesTest.fixture();
      grantDelete();
      PrintingService service = fixture.service();
      service.deviceControlPoll(fixture.device(), new JSONObject().put("controlVersion", 1).put("agentVersion", "test")
         .put("capabilities", new JSONArray(List.of("REFRESH_INVENTORY"))).put("lastAppliedRevision", 0));
      String printing = submit(service, fixture.device());
      service.claim(fixture.device());
      String pending = service.deviceAction(fixture.device(), new JSONObject().put("requestId", "refresh-1").put("issuedAt", Instant.now().toString()).put("action", "REFRESH_INVENTORY"), "operator").getString("commandId");

      RunBackendStepInput input = input(PrintingDeleteProcesses.DEVICES, fixture.device(), fixture.otherDevice(), fixture.foreignDevice());
      input.addValue(PrintingDeleteProcesses.CONFIRM, true);
      PrintingDeleteProcesses.Transform review = new PrintingDeleteProcesses.Transform();
      RunBackendStepOutput reviewed = new RunBackendStepOutput();
      review.runOnePage(input, reviewed);
      assertEquals(List.of(fixture.otherDevice()), reviewed.getRecords().stream().map(row -> row.getValueString("id")).toList());
      ProcessSummaryLine refused = (ProcessSummaryLine) review.getProcessSummary(reviewed, false).stream().filter(line -> ((ProcessSummaryLine) line).getStatus() == Status.ERROR).findFirst().orElseThrow();
      assertEquals(2, refused.getCount());
      assertTrue(refused.getBulletsOfText().stream().anyMatch(line -> line.startsWith("Print station Packing station is connected and is printing 1 job right now")), refused.getBulletsOfText().toString());
      assertTrue(refused.getBulletsOfText().contains("A selected record no longer exists or is not yours to delete"));

      PrintingDeleteProcesses.Load load = new PrintingDeleteProcesses.Load();
      load.runOnePage(input, new RunBackendStepOutput());
      assertNotNull(get(PrintingTables.DEVICE, fixture.device()));
      assertNull(get(PrintingTables.DEVICE, fixture.otherDevice()));
      assertEquals(1, count(fixture, "SELECT COUNT(*) FROM printing_device WHERE id='" + fixture.foreignDevice() + "'"));
      assertEquals(1, count(fixture, "SELECT COUNT(*) FROM printing_printer WHERE id='" + fixture.foreignPrinterId() + "'"));
      assertEquals("CLAIMED", service.getJob(printing).getString("status"));
      assertNull(get(PrintingTables.DEVICE, fixture.device()).getValueString("revoked_time"));
      ProcessSummaryLine notDeleted = (ProcessSummaryLine) load.getProcessSummary(new RunBackendStepOutput(), true).stream().filter(line -> ((ProcessSummaryLine) line).getStatus() == Status.ERROR).findFirst().orElseThrow();
      assertEquals(2, notDeleted.getCount());

      service.deviceAction(fixture.device(), new JSONObject().put("requestId", "disconnect-1").put("issuedAt", Instant.now().toString()).put("action", "DISCONNECT"), "operator");
      JSONObject deleted = service.deleteDevice(fixture.device(), "operator");
      assertEquals(1, deleted.getInt("unknownJobs"));
      assertTrue(deleted.getBoolean("credentialRevoked"));
      QRecord uncertain = get(PrintingTables.JOB, printing);
      assertEquals("OUTCOME_UNKNOWN", uncertain.getValueString("status"));
      assertEquals("Its print station was deleted before a result was reported; check the printer for output before printing again", uncertain.getValueString("message"));
      assertEquals("Packing station", uncertain.getValueString("device_name"));
      assertEquals("Packing laser", uncertain.getValueString("printer_name"));

      JSONObject spooled = new JSONObject().put("eventId", "late-" + printing).put("status", "SPOOLED").put("spoolerJobId", "9");
      assertEquals(404, assertThrows(PrintingException.class, () -> service.event(fixture.device(), printing, spooled)).getStatus());
      assertEquals(404, assertThrows(PrintingException.class, () -> service.deviceControlReceipt(fixture.device(), pending,
         new JSONObject().put("receiptId", "late-receipt").put("outcome", "INVENTORY_REFRESHED").put("completedAt", Instant.now().toString()))).getStatus());
      assertEquals(404, assertThrows(PrintingException.class, () -> service.deviceControlPoll(fixture.device(), new JSONObject().put("controlVersion", 1).put("agentVersion", "test")
         .put("capabilities", new JSONArray()).put("lastAppliedRevision", 0))).getStatus());
      assertEquals(404, assertThrows(PrintingException.class, () -> service.heartbeat(fixture.device(), new JSONObject().put("agentVersion", "test"))).getStatus());
      assertEquals(404, assertThrows(PrintingException.class, () -> service.claim(fixture.device())).getStatus());
      assertEquals(404, assertThrows(PrintingException.class, () -> service.content(fixture.device(), printing)).getStatus());
      assertEquals(404, assertThrows(PrintingException.class, () -> service.inventory(fixture.device(), new JSONArray())).getStatus());
      assertEquals(404, assertThrows(PrintingException.class, () -> service.deviceAction(fixture.device(),
         new JSONObject().put("requestId", "pause-late").put("issuedAt", Instant.now().toString()).put("action", "PAUSE_DISPATCH"), "operator")).getStatus());
      assertEquals(404, assertThrows(PrintingException.class, () -> service.deleteDevice(fixture.device(), "operator")).getStatus());
      assertEquals("OUTCOME_UNKNOWN", service.getJob(printing).getString("status"));
      assertEquals(0, count(fixture, "SELECT COUNT(*) FROM printing_event WHERE id='late-" + printing + "'"));
      QException again = assertThrows(QException.class, () -> new PrintingJobProcesses.Load().runOnePage(new RunBackendStepInput().withProcessName(PrintingJobProcesses.RETRY)
         .withRecords(List.of(new QRecord().withValue("id", printing))).withValues(new java.util.HashMap<>(java.util.Map.<String, java.io.Serializable>of("printingRetryRequestId", "again-1", "confirmDuplicateRisk", true))), new RunBackendStepOutput()));
      assertTrue(String.valueOf(again.getMessage()).contains("its print station was deleted"), again.getMessage());
   }



   /***************************************************************************
    ** A computer enrolled again after its station was deleted is a new station,
    ** its printer is a new printer awaiting approval, and the old jobs stay with
    ** the identifiers and names of the deleted records.
    ***************************************************************************/
   @Test
   void reEnrollmentAfterDeleteIsANewStationWithNewPrinters() throws Exception
   {
      var fixture = PrintingProcessesTest.fixture();
      grantDelete();
      PrintingService service = fixture.service();
      String job = submit(service, fixture.device());
      silence(fixture, fixture.device());
      service.deleteDevice(fixture.device(), "operator");

      JSONObject enrolled = enroll(service, "Packing station");
      String station = enrolled.getString("deviceId");
      assertNotEquals(fixture.device(), station);
      assertEquals(station, service.authenticate(enrolled.getString("deviceToken")));
      String printer = share(service, station, "Packing laser");
      assertNotEquals(fixture.printerId(), printer);
      service.initialize();
      QRecord old = get(PrintingTables.JOB, job);
      assertEquals(fixture.device(), old.getValueString("device_id"));
      assertEquals(fixture.printerId(), old.getValueString("printer_row_id"));
      assertEquals("Packing laser", old.getValueString("printer_name"));
      assertEquals(0, new QueryAction().execute(new QueryInput(PrintingTables.JOB).withFilter(new QQueryFilter().withCriteria("device_id", QCriteriaOperator.EQUALS, station))).getRecords().size());
      assertEquals(0, new QueryAction().execute(new QueryInput(PrintingTables.JOB).withFilter(new QQueryFilter().withCriteria("printer_row_id", QCriteriaOperator.EQUALS, printer))).getRecords().size());
      String fresh = submit(service, station);
      assertEquals("QUEUED", service.getJob(fresh).getString("status"));
      assertEquals(station, get(PrintingTables.JOB, fresh).getValueString("device_id"));
      assertEquals(404, assertThrows(PrintingException.class, () -> service.retry(fixture.device(), job, new JSONObject().put("requestId", "r1"))).getStatus());
   }



   /***************************************************************************
    ** Deleting a printer cancels its queued job, leaves its station in service
    ** and keeps its finished job with the names it had. A queue the station
    ** still shares comes back as a new printer that is not approved, and the
    ** old jobs are not attached to it, even after the schema is initialized again.
    ***************************************************************************/
   @Test
   void deletePrinterKeepsTheStationAndComesBackAsANewPrinter() throws Exception
   {
      var fixture = PrintingProcessesTest.fixture();
      grantDelete();
      PrintingService service = fixture.service();
      String finished = submit(service, fixture.device());
      service.claim(fixture.device());
      service.event(fixture.device(), finished, new JSONObject().put("eventId", "finished-" + finished).put("status", "SPOOLED").put("spoolerJobId", "3"));
      String queued = submit(service, fixture.device());

      RunBackendStepInput input = input(PrintingDeleteProcesses.PRINTERS, fixture.printerId(), fixture.foreignPrinterId());
      input.addValue(PrintingDeleteProcesses.CONFIRM, true);
      PrintingDeleteProcesses.Transform review = new PrintingDeleteProcesses.Transform();
      RunBackendStepOutput reviewed = new RunBackendStepOutput();
      review.runOnePage(input, reviewed);
      List<String> lines = text(review.getProcessSummary(reviewed, false), false);
      assertTrue(lines.contains("1 printer will be deleted"), lines.toString());
      assertTrue(lines.contains("1 queued job will be canceled"), lines.toString());
      assertTrue(lines.contains("1 record will not be deleted"), lines.toString());
      assertNotNull(get(PrintingTables.PRINTER, fixture.printerId()));

      new PrintingDeleteProcesses.Load().runOnePage(input, new RunBackendStepOutput());
      assertNull(get(PrintingTables.PRINTER, fixture.printerId()));
      assertNotNull(get(PrintingTables.DEVICE, fixture.device()));
      assertNull(get(PrintingTables.DEVICE, fixture.device()).getValueString("revoked_time"));
      assertEquals(1, count(fixture, "SELECT COUNT(*) FROM printing_printer WHERE id='" + fixture.foreignPrinterId() + "'"));
      assertEquals("FAILED", service.getJob(queued).getString("status"));
      assertEquals("Canceled before dispatch: its printer was deleted", get(PrintingTables.JOB, queued).getValueString("message"));
      QRecord kept = get(PrintingTables.JOB, finished);
      assertEquals("SPOOLED", kept.getValueString("status"));
      assertEquals("Packing laser", kept.getValueString("printer_name"));
      assertEquals("Packing station", kept.getValueString("device_name"));
      assertEquals(0, service.printers(fixture.device()).length());
      QRecord record = new QueryAction().execute(new QueryInput(PrintingTables.DELETION)).getRecords().getFirst();
      assertEquals("PRINTER", record.getValueString("kind"));
      assertEquals("operator", record.getValueString("actor"));
      assertEquals(1, record.getValueInteger("cancelled_job_count"));
      assertEquals(404, assertThrows(PrintingException.class, () -> service.deletePrinter(fixture.printerId(), "operator")).getStatus());
      assertEquals(400, assertThrows(PrintingException.class, () -> service.submit(job(fixture.device()))).getStatus());

      service.inventory(fixture.device(), new JSONArray().put(new JSONObject().put("printerId", "laser").put("name", "Packing laser").put("formats", new JSONArray(List.of("PDF")))));
      List<QRecord> rediscovered = new QueryAction().execute(new QueryInput(PrintingTables.PRINTER).withFilter(new QQueryFilter().withCriteria("device_id", QCriteriaOperator.EQUALS, fixture.device()))).getRecords();
      assertEquals(1, rediscovered.size());
      String again = rediscovered.getFirst().getValueString("id");
      assertNotEquals(fixture.printerId(), again);
      assertEquals(0, rediscovered.getFirst().getValueInteger("enabled"));
      assertEquals(1, rediscovered.getFirst().getValueInteger("available"));
      assertNull(rediscovered.getFirst().getValueString("removed_time"));
      assertEquals(1, count(fixture, "SELECT COUNT(*) FROM printing_printer WHERE device_id='" + fixture.device() + "'"));
      service.initialize();
      assertEquals(fixture.printerId(), get(PrintingTables.JOB, finished).getValueString("printer_row_id"));
      assertEquals(0, new QueryAction().execute(new QueryInput(PrintingTables.JOB).withFilter(new QQueryFilter().withCriteria("printer_row_id", QCriteriaOperator.EQUALS, again))).getRecords().size());
      assertTrue(service.claim(fixture.device()).isNull("job"));
   }



   /***************************************************************************
    ** printing_admin alone does not delete: every step refuses, nothing changes.
    ** printing_delete alone is not enough either.
    ***************************************************************************/
   @Test
   void permissionIsRefusedWithoutTheGrant() throws Exception
   {
      var fixture = PrintingProcessesTest.fixture();
      silence(fixture, fixture.device());
      for(Set<String> permissions : List.of(Set.of("printing_admin"), Set.of("printing_delete"), Set.of("printing_operator", "printing_delete"), Set.<String>of()))
      {
         QContext.getQSession().setPermissions(new java.util.HashSet<>(permissions));
         for(String process : List.of(PrintingDeleteProcesses.DEVICES, PrintingDeleteProcesses.PRINTERS))
         {
            RunBackendStepInput input = new RunBackendStepInput().withProcessName(process)
               .withRecords(List.of(new QRecord().withValue("id", PrintingDeleteProcesses.DEVICES.equals(process) ? fixture.device() : fixture.printerId())));
            input.addValue(PrintingDeleteProcesses.CONFIRM, true);
            assertThrows(QPermissionDeniedException.class, () -> new PrintingDeleteProcesses.Prepare().run(input, new RunBackendStepOutput()));
            assertThrows(QPermissionDeniedException.class, () -> new PrintingDeleteProcesses.Transform().runOnePage(input, new RunBackendStepOutput()));
            assertThrows(QPermissionDeniedException.class, () -> new PrintingDeleteProcesses.Load().runOnePage(input, new RunBackendStepOutput()));
            assertThrows(QPermissionDeniedException.class, () -> new PrintingDeletePermission().checkPermissionsThrowing(input, fixture.instance().getProcess(process)));
         }
      }
      assertEquals(1, count(fixture, "SELECT COUNT(*) FROM printing_device WHERE id='" + fixture.device() + "' AND revoked_at IS NULL"));
      assertEquals(1, count(fixture, "SELECT COUNT(*) FROM printing_printer WHERE id='" + fixture.printerId() + "'"));
      assertEquals(0, count(fixture, "SELECT COUNT(*) FROM printing_deletion"));
      grantDelete();
      RunBackendStepInput allowed = input(PrintingDeleteProcesses.DEVICES, fixture.device());
      allowed.addValue(PrintingDeleteProcesses.CONFIRM, true);
      new PrintingDeleteProcesses.Load().runOnePage(allowed, new RunBackendStepOutput());
      assertEquals(0, count(fixture, "SELECT COUNT(*) FROM printing_device WHERE id='" + fixture.device() + "'"));
   }



   /***************************************************************************
    ** The schema step: initialize() drops the job-to-station foreign key and
    ** gives older jobs their names; a database that still has the key refuses
    ** the delete before anything is revoked.
    ***************************************************************************/
   @Test
   void schemaStepDetachesJobsAndNamesOlderJobs() throws Exception
   {
      var fixture = PrintingProcessesTest.fixture();
      String job = submit(fixture.service(), fixture.device());
      silence(fixture, fixture.device());
      assertEquals(0, count(fixture, FOREIGN_KEYS));
      execute(fixture, "UPDATE printing_job SET device_name=NULL, computer_name=NULL, printer_name=NULL, queue_name=NULL");
      execute(fixture, "ALTER TABLE printing_job ADD CONSTRAINT printing_job_device_id_fkey FOREIGN KEY (device_id) REFERENCES printing_device(id)");
      assertEquals(1, count(fixture, FOREIGN_KEYS));
      PrintingException refused = assertThrows(PrintingException.class, () -> fixture.service().deleteDevice(fixture.device(), "operator"));
      assertEquals(409, refused.getStatus());
      assertTrue(String.valueOf(refused.getMessage()).contains("Apply the schema step"), refused.getMessage());
      assertEquals(1, count(fixture, "SELECT COUNT(*) FROM printing_device WHERE id='" + fixture.device() + "' AND revoked_at IS NULL AND enabled=1"));
      fixture.service().initialize();
      assertEquals(0, count(fixture, FOREIGN_KEYS));
      assertEquals(1, count(fixture, "SELECT COUNT(*) FROM printing_job WHERE id='" + job + "' AND device_name='Packing station' AND computer_name='Packing station' AND printer_name='Packing laser' AND queue_name='Packing laser'"));
      execute(fixture, "UPDATE printing_job SET device_name=NULL, printer_name=NULL");
      fixture.service().deleteDevice(fixture.device(), "operator");
      assertEquals(1, count(fixture, "SELECT COUNT(*) FROM printing_job WHERE id='" + job + "' AND device_name='Packing station' AND printer_name='Packing laser' AND status='FAILED'"));
      assertEquals(400, assertThrows(PrintingException.class, () -> fixture.service().deleteDevice(fixture.otherDevice(), " ")).getStatus());
   }



   /***************************************************************************
    ** A grouped read is a read: it is allowed to whoever may query the table and
    ** refused to whoever may not, and an export is treated the same way. An
    ** operator may query print jobs, so may group and export them, and may not
    ** read the control history. Writes stay refused for everybody.
    ***************************************************************************/
   @Test
   void aggregateIsAllowedToAReaderAndRefusedWithoutTheReadPermission() throws Exception
   {
      var fixture = PrintingProcessesTest.fixture();
      submit(fixture.service(), fixture.device());
      submit(fixture.service(), fixture.device());
      Aggregate count = new Aggregate("id", AggregateOperator.COUNT);
      List<AggregateResult> byFormat = new AggregateAction().execute(enforced(new AggregateInput(PrintingTables.JOB).withAggregate(count).withGroupBy(new GroupBy(QFieldType.STRING, "format")))).getResults();
      assertEquals(1, byFormat.size());
      assertEquals("2", String.valueOf(byFormat.getFirst().getAggregateValue(count)));
      assertEquals(1, new AggregateAction().execute(enforced(new AggregateInput(PrintingTables.PRINTER).withAggregate(count).withGroupBy(new GroupBy(QFieldType.STRING, "status")))).getResults().size());

      var jobs = fixture.instance().getTable(PrintingTables.JOB);
      var printers = fixture.instance().getTable(PrintingTables.PRINTER);
      PrintingReadPermission checker = new PrintingReadPermission();
      checker.checkPermissionsThrowing(new AggregateInput(PrintingTables.JOB), jobs);
      checker.checkPermissionsThrowing(new ExportInput(), jobs);
      for(var write : List.of(new InsertInput(PrintingTables.JOB), new UpdateInput(PrintingTables.JOB), new DeleteInput(PrintingTables.JOB), new RunBackendStepInput()))
      {
         assertEquals("Use the printing management service to change operational state", assertThrows(QPermissionDeniedException.class, () -> checker.checkPermissionsThrowing(write, jobs)).getMessage());
      }

      QContext.getQSession().setPermissions(new java.util.HashSet<>(Set.of("printing_operator")));
      assertEquals(1, new AggregateAction().execute(enforced(new AggregateInput(PrintingTables.PRINTER).withAggregate(count).withGroupBy(new GroupBy(QFieldType.STRING, "status")))).getResults().size());
      List<AggregateResult> operatorsByFormat = new AggregateAction().execute(enforced(new AggregateInput(PrintingTables.JOB).withAggregate(count).withGroupBy(new GroupBy(QFieldType.STRING, "format")))).getResults();
      assertEquals("2", String.valueOf(operatorsByFormat.getFirst().getAggregateValue(count)));
      checker.checkPermissionsThrowing(new ExportInput(), jobs);
      var commands = fixture.instance().getTable(PrintingTables.COMMAND);
      assertThrows(QPermissionDeniedException.class, () -> new AggregateAction().execute(enforced(new AggregateInput(PrintingTables.COMMAND).withAggregate(count))));
      assertEquals("You are signed in to this application, but your account is not allowed to manage print stations. Ask an administrator to give you the printing administrator role.",
         assertThrows(QPermissionDeniedException.class, () -> checker.checkPermissionsThrowing(new AggregateInput(PrintingTables.COMMAND), commands)).getMessage());
      assertEquals("Use the printing management service to change operational state", assertThrows(QPermissionDeniedException.class, () -> checker.checkPermissionsThrowing(new UpdateInput(PrintingTables.JOB), jobs)).getMessage());

      QContext.getQSession().setPermissions(new java.util.HashSet<>());
      assertThrows(QPermissionDeniedException.class, () -> new AggregateAction().execute(enforced(new AggregateInput(PrintingTables.JOB).withAggregate(count).withGroupBy(new GroupBy(QFieldType.STRING, "format")))));
      assertThrows(QPermissionDeniedException.class, () -> new AggregateAction().execute(enforced(new AggregateInput(PrintingTables.PRINTER).withAggregate(count).withGroupBy(new GroupBy(QFieldType.STRING, "status")))));
      assertEquals("You are signed in to this application, but your account is not allowed to use printing. Ask an administrator to give you the printing operator role.",
         assertThrows(QPermissionDeniedException.class, () -> checker.checkPermissionsThrowing(new AggregateInput(PrintingTables.PRINTER), printers)).getMessage());
      assertThrows(QPermissionDeniedException.class, () -> checker.checkPermissionsThrowing(new ExportInput(), jobs));
   }



   /***************************************************************************
    ** A grouped read of print jobs counts the caller's tenant only, whichever
    ** tenant asks, although every tenant's jobs are in the same table.
    ***************************************************************************/
   @Test
   void aggregateOverPrintJobsCountsOnlyTheCallersTenant() throws Exception
   {
      var fixture = PrintingProcessesTest.fixture();
      submit(fixture.service(), fixture.device());
      submit(fixture.service(), fixture.device());
      submit(fixture.service(), fixture.otherDevice());
      PrintingService otherTenant = new PrintingService(source(fixture), "tenant-b");
      for(int i = 0; i < 4; i++)
      {
         submit(otherTenant, fixture.foreignDevice());
      }
      assertEquals(7, count(fixture, "SELECT COUNT(*) FROM printing_job"));

      Aggregate count = new Aggregate("id", AggregateOperator.COUNT);
      GroupBy station = new GroupBy(QFieldType.STRING, "device_id");
      List<AggregateResult> all = new AggregateAction().execute(enforced(new AggregateInput(PrintingTables.JOB).withAggregate(count))).getResults();
      assertEquals(1, all.size());
      assertEquals("3", String.valueOf(all.getFirst().getAggregateValue(count)));
      List<AggregateResult> byStation = new AggregateAction().execute(enforced(new AggregateInput(PrintingTables.JOB).withAggregate(count).withGroupBy(station))).getResults();
      assertEquals(Set.of(fixture.device() + "=2", fixture.otherDevice() + "=1"), new java.util.HashSet<>(byStation.stream().map(row -> row.getGroupByValue(station) + "=" + row.getAggregateValue(count)).toList()));

      QContext.init(fixture.instance(), new QSession().withUser(new QUser().withIdReference("other-operator")).withPermissions("printing_admin").withSecurityKeyValue("printing_tenant", "tenant-b"));
      List<AggregateResult> foreign = new AggregateAction().execute(enforced(new AggregateInput(PrintingTables.JOB).withAggregate(count).withGroupBy(station))).getResults();
      assertEquals(List.of(fixture.foreignDevice() + "=4"), foreign.stream().map(row -> row.getGroupByValue(station) + "=" + row.getAggregateValue(count)).toList());
   }



   /***************************************************************************
    ** The window the first version left open: the station is idle when the
    ** delete starts, and claims a job after everything the delete reads without
    ** a lock and before its first lock. The refusal is decided under the lock,
    ** so the delete is refused and neither the job nor the station changes.
    ***************************************************************************/
   @Test
   void stationThatClaimsAJobBeforeTheDeleteLocksIsRefusedAndKeepsItsJob() throws Exception
   {
      var fixture = PrintingProcessesTest.fixture();
      PrintingService service = fixture.service();
      service.heartbeat(fixture.device(), new JSONObject().put("agentVersion", "test"));
      String job = submit(service, fixture.device());
      assertFalse(service.deviceDeletionPlan(fixture.device()).has("refusal"));

      PrintingService deleting = beforeFirstLock(fixture, () -> assertFalse(service.claim(fixture.device()).isNull("job")));
      PrintingException refused = assertThrows(PrintingException.class, () -> deleting.deleteDevice(fixture.device(), "operator"));
      assertEquals(409, refused.getStatus());
      assertTrue(String.valueOf(refused.getMessage()).startsWith("Print station Packing station is connected and is printing 1 job right now"), refused.getMessage());
      assertUntouched(fixture, fixture.device(), job, "CLAIMED");

      service.event(fixture.device(), job, new JSONObject().put("eventId", "finished-" + job).put("status", "SPOOLED").put("spoolerJobId", "4"));
      JSONObject deleted = service.deleteDevice(fixture.device(), "operator");
      assertTrue(deleted.getBoolean("credentialRevoked"));
      assertEquals(0, deleted.getInt("unknownJobs"));
      assertEquals("SPOOLED", service.getJob(job).getString("status"));
   }



   /***************************************************************************
    ** The same moment for a printer: its station claims a job for it just
    ** before the delete locks, and the printer delete is refused.
    ***************************************************************************/
   @Test
   void printerWhoseStationClaimsAJobBeforeTheDeleteLocksIsRefused() throws Exception
   {
      var fixture = PrintingProcessesTest.fixture();
      PrintingService service = fixture.service();
      service.heartbeat(fixture.device(), new JSONObject().put("agentVersion", "test"));
      String job = submit(service, fixture.device());
      assertFalse(service.printerDeletionPlan(fixture.printerId()).has("refusal"));

      PrintingService deleting = beforeFirstLock(fixture, () -> assertFalse(service.claim(fixture.device()).isNull("job")));
      PrintingException refused = assertThrows(PrintingException.class, () -> deleting.deletePrinter(fixture.printerId(), "operator"));
      assertEquals(409, refused.getStatus());
      assertTrue(String.valueOf(refused.getMessage()).startsWith("Printer Packing laser is printing 1 job right now on print station Packing station"), refused.getMessage());
      assertUntouched(fixture, fixture.device(), job, "CLAIMED");
   }



   /***************************************************************************
    ** A claim that is in flight holds the station's row lock with its job not
    ** yet committed as claimed. The delete is seen waiting for that lock instead
    ** of deciding from what it could read before, and refuses once the claim lands.
    ***************************************************************************/
   @Test
   void deleteWaitsForAClaimInFlightAndThenRefuses() throws Exception
   {
      var fixture = PrintingProcessesTest.fixture();
      PrintingService service = fixture.service();
      execute(fixture, "SET DEFAULT_LOCK_TIMEOUT 60000");
      service.heartbeat(fixture.device(), new JSONObject().put("agentVersion", "test"));
      String job = submit(service, fixture.device());
      ExecutorService executor = Executors.newSingleThreadExecutor();
      try(Connection claiming = connection(fixture); var statement = claiming.createStatement())
      {
         claiming.setAutoCommit(false);
         statement.executeQuery("SELECT id FROM printing_device WHERE id='" + fixture.device() + "' FOR UPDATE").close();
         statement.executeUpdate("UPDATE printing_job SET status='CLAIMED' WHERE id='" + job + "'");
         Future<JSONObject> delete = executor.submit(() -> service.deleteDevice(fixture.device(), "operator"));
         awaitSessionWaitingForALock(fixture);
         assertFalse(delete.isDone());
         claiming.commit();
         ExecutionException failed = assertThrows(ExecutionException.class, () -> delete.get(60, TimeUnit.SECONDS));
         PrintingException refused = assertInstanceOf(PrintingException.class, failed.getCause());
         assertEquals(409, refused.getStatus());
         assertTrue(String.valueOf(refused.getMessage()).startsWith("Print station Packing station is connected and is printing 1 job right now"), refused.getMessage());
      }
      finally
      {
         executor.shutdownNow();
      }
      assertUntouched(fixture, fixture.device(), job, "CLAIMED");
   }



   /***************************************************************************
    ** A printer that is printing on a connected station is refused by name, by
    ** the service, by the review and by the final step, while another printer
    ** of the selection is deleted. Once its station is disconnected the printer
    ** is deleted and its job is closed as outcome unknown.
    ***************************************************************************/
   @Test
   void printerThatIsPrintingOnALiveStationIsRefused() throws Exception
   {
      var fixture = PrintingProcessesTest.fixture();
      grantDelete();
      PrintingService service = fixture.service();
      service.heartbeat(fixture.device(), new JSONObject().put("agentVersion", "test"));
      String job = submit(service, fixture.device());
      service.claim(fixture.device());
      String refusal = "Printer Packing laser is printing 1 job right now on print station Packing station. Wait until it finishes, or disconnect the print station first (the result is then recorded as unknown), and delete it again.";

      PrintingException refused = assertThrows(PrintingException.class, () -> service.deletePrinter(fixture.printerId(), "operator"));
      assertEquals(409, refused.getStatus());
      assertEquals(refusal, refused.getMessage());
      assertEquals(refusal, service.printerDeletionPlan(fixture.printerId()).getString("refusal"));

      RunBackendStepInput input = input(PrintingDeleteProcesses.PRINTERS, fixture.printerId(), fixture.otherPrinterId());
      input.addValue(PrintingDeleteProcesses.CONFIRM, true);
      PrintingDeleteProcesses.Transform review = new PrintingDeleteProcesses.Transform();
      RunBackendStepOutput reviewed = new RunBackendStepOutput();
      review.runOnePage(input, reviewed);
      assertEquals(List.of(fixture.otherPrinterId()), reviewed.getRecords().stream().map(row -> row.getValueString("id")).toList());
      assertEquals(List.of(refusal), refusals(review.getProcessSummary(reviewed, false)));

      PrintingDeleteProcesses.Load load = new PrintingDeleteProcesses.Load();
      load.runOnePage(input, new RunBackendStepOutput());
      assertEquals(List.of(refusal), refusals(load.getProcessSummary(new RunBackendStepOutput(), true)));
      assertNull(get(PrintingTables.PRINTER, fixture.otherPrinterId()));
      assertNotNull(get(PrintingTables.PRINTER, fixture.printerId()));
      assertEquals(0, count(fixture, "SELECT COUNT(*) FROM printing_deletion WHERE record_id='" + fixture.printerId() + "'"));
      assertEquals(0, count(fixture, "SELECT COUNT(*) FROM printing_event WHERE job_id='" + job + "' AND event_origin='SERVER_DELETION'"));
      assertEquals("CLAIMED", service.getJob(job).getString("status"));

      service.deviceAction(fixture.device(), new JSONObject().put("requestId", "disconnect-1").put("issuedAt", Instant.now().toString()).put("action", "DISCONNECT"), "operator");
      JSONObject deleted = service.deletePrinter(fixture.printerId(), "operator");
      assertEquals(1, deleted.getInt("unknownJobs"));
      assertEquals("OUTCOME_UNKNOWN", service.getJob(job).getString("status"));
      assertEquals("Its printer was deleted before a result was reported; check the printer for output before printing again", get(PrintingTables.JOB, job).getValueString("message"));
      assertNull(get(PrintingTables.PRINTER, fixture.printerId()));
      assertNull(get(PrintingTables.DEVICE, fixture.device()).getValueString("revoked_time"));
   }



   /***************************************************************************
    ** A station whose access was revoked earlier is deleted without a second
    ** revocation, even with a job it never reported on. A delete of it whose
    ** transaction fails changes nothing and can simply be run again. This is
    ** also the state the first version left behind when its delete failed after
    ** its revocation had committed.
    ***************************************************************************/
   @Test
   void revokedStationIsDeletedWithoutASecondRevokeAndAFailedDeleteIsRetried() throws Exception
   {
      var fixture = PrintingProcessesTest.fixture();
      PrintingService service = fixture.service();
      service.heartbeat(fixture.device(), new JSONObject().put("agentVersion", "test"));
      String sent = submit(service, fixture.device());
      service.claim(fixture.device());
      String queued = submit(service, fixture.device());
      service.deviceAction(fixture.device(), new JSONObject().put("requestId", "revoke-1").put("issuedAt", Instant.now().toString()).put("action", "REVOKE"), "operator");
      JSONObject plan = service.deviceDeletionPlan(fixture.device());
      assertFalse(plan.getBoolean("credentialLive"));
      assertFalse(plan.has("refusal"));
      assertEquals(1, plan.getLong("jobsInProgress"));

      execute(fixture, "ALTER TABLE printing_deletion ADD CONSTRAINT deletion_fails CHECK (kind='NOTHING')");
      assertThrows(java.sql.SQLException.class, () -> service.deleteDevice(fixture.device(), "operator"));
      assertEquals(1, count(fixture, "SELECT COUNT(*) FROM printing_device WHERE id='" + fixture.device() + "' AND enabled=0 AND revoked_at IS NOT NULL"));
      assertEquals(1, count(fixture, "SELECT COUNT(*) FROM printing_printer WHERE id='" + fixture.printerId() + "'"));
      assertEquals(1, count(fixture, "SELECT COUNT(*) FROM printing_device_command WHERE device_id='" + fixture.device() + "' AND action='REVOKE'"));
      assertEquals(0, count(fixture, "SELECT COUNT(*) FROM printing_event WHERE event_origin='SERVER_DELETION'"));
      assertEquals("CLAIMED", service.getJob(sent).getString("status"));
      assertEquals("QUEUED", service.getJob(queued).getString("status"));
      execute(fixture, "ALTER TABLE printing_deletion DROP CONSTRAINT deletion_fails");

      JSONObject deleted = service.deleteDevice(fixture.device(), "operator");
      assertFalse(deleted.getBoolean("credentialRevoked"));
      assertEquals(1, deleted.getInt("printers"));
      assertEquals(1, deleted.getInt("unknownJobs"));
      assertEquals(1, deleted.getInt("cancelledJobs"));
      assertEquals("OUTCOME_UNKNOWN", service.getJob(sent).getString("status"));
      assertEquals("FAILED", service.getJob(queued).getString("status"));
      assertEquals(0, count(fixture, "SELECT COUNT(*) FROM printing_device WHERE id='" + fixture.device() + "'"));
      assertEquals(0, count(fixture, "SELECT COUNT(*) FROM printing_device_command WHERE device_id='" + fixture.device() + "'"));
      assertEquals(1, count(fixture, "SELECT COUNT(*) FROM printing_deletion WHERE kind='DEVICE' AND record_id='" + fixture.device() + "' AND unknown_job_count=1 AND cancelled_job_count=1"));

      execute(fixture, "UPDATE printing_job SET device_name=NULL, computer_name=NULL, printer_name=NULL, queue_name=NULL WHERE id='" + sent + "'");
      service.initialize();
      assertEquals(1, count(fixture, "SELECT COUNT(*) FROM printing_job WHERE id='" + sent + "' AND device_name IS NULL AND printer_name IS NULL"));
   }



   /***************************************************************************
    ** A delete of a connected station whose transaction fails is rolled back
    ** whole: the station keeps its access, its printer and its queued job, and
    ** the final step says that nothing was changed for it. A foreign key from
    ** print jobs that the delete runs into is named as the missing schema step.
    ***************************************************************************/
   @Test
   void failedDeleteOfALiveStationChangesNothingAndTheForeignKeyIsNamed() throws Exception
   {
      var fixture = PrintingProcessesTest.fixture();
      grantDelete();
      PrintingService service = fixture.service();
      service.heartbeat(fixture.device(), new JSONObject().put("agentVersion", "test"));
      String job = submit(service, fixture.device());

      execute(fixture, "ALTER TABLE printing_deletion ADD CONSTRAINT deletion_fails CHECK (kind='NOTHING')");
      assertThrows(java.sql.SQLException.class, () -> service.deleteDevice(fixture.device(), "operator"));
      assertUntouched(fixture, fixture.device(), job, "QUEUED");
      RunBackendStepInput input = input(PrintingDeleteProcesses.DEVICES, fixture.device());
      input.addValue(PrintingDeleteProcesses.CONFIRM, true);
      QException failed = assertThrows(QException.class, () -> new PrintingDeleteProcesses.Load().runOnePage(input, new RunBackendStepOutput()));
      assertEquals("Print station Packing station could not be deleted; nothing was changed for it. Earlier records in this selection were deleted.", failed.getMessage());
      assertUntouched(fixture, fixture.device(), job, "QUEUED");
      execute(fixture, "ALTER TABLE printing_deletion DROP CONSTRAINT deletion_fails");

      execute(fixture, "ALTER TABLE printing_job ADD CONSTRAINT \"printing-job-station\" FOREIGN KEY (device_id) REFERENCES printing_device(id)");
      PrintingException refused = assertThrows(PrintingException.class, () -> service.deleteDevice(fixture.device(), "operator"));
      assertEquals(409, refused.getStatus());
      assertEquals("Print jobs are still tied to their print station by a database foreign key (printing_job.device_id). Apply the schema step of this qbit-printing version, then delete again.", refused.getMessage());
      assertUntouched(fixture, fixture.device(), job, "QUEUED");
      execute(fixture, "ALTER TABLE printing_job DROP CONSTRAINT \"printing-job-station\"");

      JSONObject deleted = service.deleteDevice(fixture.device(), "operator");
      assertTrue(deleted.getBoolean("credentialRevoked"));
      assertEquals(1, deleted.getInt("cancelledJobs"));
      assertEquals("FAILED", service.getJob(job).getString("status"));
   }



   /***************************************************************************
    ** A station that passed the review and then started printing is refused by
    ** the final step, by name, and nothing changes for it.
    ***************************************************************************/
   @Test
   void finalStepRefusesAStationThatStartedPrintingAfterTheReview() throws Exception
   {
      var fixture = PrintingProcessesTest.fixture();
      grantDelete();
      PrintingService service = fixture.service();
      service.heartbeat(fixture.device(), new JSONObject().put("agentVersion", "test"));
      String job = submit(service, fixture.device());
      RunBackendStepInput input = input(PrintingDeleteProcesses.DEVICES, fixture.device());
      input.addValue(PrintingDeleteProcesses.CONFIRM, true);
      PrintingDeleteProcesses.Transform review = new PrintingDeleteProcesses.Transform();
      RunBackendStepOutput reviewed = new RunBackendStepOutput();
      review.runOnePage(input, reviewed);
      assertEquals(List.of(fixture.device()), reviewed.getRecords().stream().map(row -> row.getValueString("id")).toList());
      assertTrue(refusals(review.getProcessSummary(reviewed, false)).isEmpty());

      service.claim(fixture.device());
      PrintingDeleteProcesses.Load load = new PrintingDeleteProcesses.Load();
      RunBackendStepOutput loaded = new RunBackendStepOutput();
      load.runOnePage(input, loaded);
      assertTrue(loaded.getRecords().isEmpty());
      List<String> refused = refusals(load.getProcessSummary(loaded, true));
      assertEquals(1, refused.size());
      assertTrue(refused.getFirst().startsWith("Print station Packing station is connected and is printing 1 job right now"), refused.toString());
      assertUntouched(fixture, fixture.device(), job, "CLAIMED");
   }



   /***************************************************************************
    ** A record another administrator deletes while the review or the final step
    ** is working on it is reported as no longer existing, and a plan that is
    ** refused for another reason is reported with the record's name and the
    ** reason. Neither stops the step.
    ***************************************************************************/
   @Test
   void reviewAndFinalStepNameARecordThatWentAwayOrConflicts() throws Exception
   {
      var fixture = PrintingProcessesTest.fixture();
      grantDelete();
      String dock = enroll(fixture.service(), "Dock computer").getString("deviceId");
      PrintingService racing = new PrintingService(source(fixture), "tenant-a")
      {
         // Another administrator deletes one station while its plan is read; the other is refused for a reason of its own.
         @Override
         public JSONObject deviceDeletionPlan(String deviceId) throws java.sql.SQLException
         {
            if(!deviceId.equals(fixture.otherDevice()))
            {
               throw new PrintingException(409, "It is being changed by another administrator");
            }
            super.deleteDevice(deviceId, "another administrator");
            return super.deviceDeletionPlan(deviceId);
         }


         // Another administrator deletes the station just before this delete reaches it.
         @Override
         public JSONObject deleteDevice(String deviceId, String actor) throws java.sql.SQLException
         {
            super.deleteDevice(deviceId, "another administrator");
            return super.deleteDevice(deviceId, actor);
         }
      };
      fixture.instance().getQBits().values().stream().map(metadata -> metadata.getConfig()).filter(PrintingQBitConfig.class::isInstance).map(PrintingQBitConfig.class::cast).forEach(config -> config.withService(racing));

      RunBackendStepInput input = input(PrintingDeleteProcesses.DEVICES, fixture.otherDevice(), fixture.device());
      input.addValue(PrintingDeleteProcesses.CONFIRM, true);
      PrintingDeleteProcesses.Transform review = new PrintingDeleteProcesses.Transform();
      RunBackendStepOutput reviewed = new RunBackendStepOutput();
      review.runOnePage(input, reviewed);
      assertTrue(reviewed.getRecords().isEmpty());
      assertEquals(List.of("Print station Other station no longer exists", "Print station Packing station: It is being changed by another administrator"), refusals(review.getProcessSummary(reviewed, false)));
      assertEquals(1, count(fixture, "SELECT COUNT(*) FROM printing_device WHERE id='" + fixture.device() + "' AND enabled=1 AND revoked_at IS NULL"));

      RunBackendStepInput last = input(PrintingDeleteProcesses.DEVICES, dock);
      last.addValue(PrintingDeleteProcesses.CONFIRM, true);
      PrintingDeleteProcesses.Load load = new PrintingDeleteProcesses.Load();
      RunBackendStepOutput loaded = new RunBackendStepOutput();
      load.runOnePage(last, loaded);
      assertTrue(loaded.getRecords().isEmpty());
      assertEquals(List.of("Print station Dock computer no longer exists"), refusals(load.getProcessSummary(loaded, true)));
      assertEquals(1, count(fixture, "SELECT COUNT(*) FROM printing_deletion WHERE kind='DEVICE' AND record_id='" + dock + "' AND actor='another administrator'"));
   }



   /***************************************************************************
    ** The approval route of the HTTP API answers for a removed printer with the
    ** text it had before stations were renamed in the administrator's screens.
    ***************************************************************************/
   @Test
   void approvalOfARemovedPrinterKeepsItsHttpApiText() throws Exception
   {
      var fixture = PrintingProcessesTest.fixture();
      fixture.service().removePrinter(fixture.device(), "laser");
      PrintingException refused = assertThrows(PrintingException.class, () -> fixture.service().enablePrinter(fixture.device(), "laser", true));
      assertEquals(409, refused.getStatus());
      assertEquals("Printer was removed; share it from the device again before changing its approval", refused.getMessage());
   }



   /***************************************************************************
    ** Nothing of a refused or failed delete is left behind: the station keeps
    ** its access and its printers, the job its status, and there is no deletion
    ** record, deletion event or control receipt.
    ***************************************************************************/
   private static void assertUntouched(PrintingProcessesTest.Fixture fixture, String station, String job, String status) throws Exception
   {
      assertEquals(1, count(fixture, "SELECT COUNT(*) FROM printing_device WHERE id='" + station + "' AND enabled=1 AND revoked_at IS NULL"));
      assertEquals(1, count(fixture, "SELECT COUNT(*) FROM printing_printer WHERE device_id='" + station + "'"));
      assertEquals(1, count(fixture, "SELECT COUNT(*) FROM printing_job WHERE id='" + job + "' AND status='" + status + "'"));
      assertEquals(0, count(fixture, "SELECT COUNT(*) FROM printing_deletion"));
      assertEquals(0, count(fixture, "SELECT COUNT(*) FROM printing_event WHERE event_origin='SERVER_DELETION'"));
      assertEquals(0, count(fixture, "SELECT COUNT(*) FROM printing_device_command WHERE device_id='" + station + "' AND action='REVOKE'"));
   }



   /***************************************************************************
    ** Return once a database session is waiting for a lock that another holds.
    ***************************************************************************/
   private static void awaitSessionWaitingForALock(PrintingProcessesTest.Fixture fixture) throws Exception
   {
      long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);
      while(count(fixture, "SELECT COUNT(*) FROM INFORMATION_SCHEMA.SESSIONS WHERE BLOCKER_ID IS NOT NULL") == 0)
      {
         assertTrue(System.nanoTime() < deadline, "No session waited for a lock");
         TimeUnit.MILLISECONDS.sleep(10);
      }
   }



   /***************************************************************************
    ** The reasons listed on the line of records that are not deleted.
    ***************************************************************************/
   private static List<String> refusals(List<ProcessSummaryLineInterface> lines)
   {
      return lines.stream().map(ProcessSummaryLine.class::cast).filter(line -> line.getStatus() == Status.ERROR).flatMap(line -> line.getBulletsOfText().stream()).toList();
   }



   /***************************************************************************
    ** The fixture's database as a data source, for another service on it.
    ***************************************************************************/
   private static DriverDataSource source(PrintingProcessesTest.Fixture fixture)
   {
      var backend = (com.kingsrook.qqq.backend.module.rdbms.model.metadata.RDBMSBackendMetaData) fixture.instance().getBackends().values().iterator().next();
      return new DriverDataSource(backend.getJdbcUrl(), "sa", "");
   }



   /***************************************************************************
    ** A step that arranges what another actor does at a chosen moment.
    ***************************************************************************/
   @FunctionalInterface
   private interface Step
   {
      /************************************************************************
       ** Do it.
       ************************************************************************/
      void run() throws Exception;
   }



   /***************************************************************************
    ** A service on the fixture's database that runs the step once, immediately
    ** before the first statement that takes a row lock (FOR UPDATE): whatever
    ** the service read earlier it read without a lock.
    ***************************************************************************/
   private static PrintingService beforeFirstLock(PrintingProcessesTest.Fixture fixture, Step step)
   {
      DriverDataSource real = source(fixture);
      AtomicBoolean ran = new AtomicBoolean();
      DataSource hooked = (DataSource) Proxy.newProxyInstance(DataSource.class.getClassLoader(), new Class<?>[] {DataSource.class}, (proxy, method, arguments) ->
      {
         Object result = invoke(method, real, arguments);
         if(!(result instanceof Connection connection))
         {
            return result;
         }
         return Proxy.newProxyInstance(Connection.class.getClassLoader(), new Class<?>[] {Connection.class}, (ignored, call, values) ->
         {
            if("prepareStatement".equals(call.getName()) && String.valueOf(values[0]).contains("FOR UPDATE") && ran.compareAndSet(false, true))
            {
               step.run();
            }
            return invoke(call, connection, values);
         });
      });
      return new PrintingService(hooked, "tenant-a");
   }



   /***************************************************************************
    ** Call through a proxy and surface the real failure, not its wrapper.
    ***************************************************************************/
   private static Object invoke(Method method, Object target, Object[] arguments) throws Throwable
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
    ** The aggregate asks for permission enforcement as a user's request does.
    ***************************************************************************/
   private static AggregateInput enforced(AggregateInput input)
   {
      input.setPermissionEnforcement(com.kingsrook.qqq.backend.core.actions.permissions.PermissionEnforcement.ENFORCE);
      return input;
   }



   /***************************************************************************
    ** The fixture's administrator also holds the delete grant.
    ***************************************************************************/
   private static void grantDelete()
   {
      QContext.getQSession().setPermissions(new java.util.HashSet<>(Set.of("printing_admin", "printing_delete")));
   }



   /***************************************************************************
    ** Enroll a computer and keep its one-time credential.
    ***************************************************************************/
   private static JSONObject enroll(PrintingService service, String name) throws Exception
   {
      return service.enroll(service.createEnrollment("warehouse", name).put("deviceName", name).put("agentVersion", "test"));
   }



   /***************************************************************************
    ** Share and approve one synthetic queue; returns the printer row.
    ***************************************************************************/
   private static String share(PrintingService service, String station, String name) throws Exception
   {
      service.inventory(station, new JSONArray().put(new JSONObject().put("printerId", "laser").put("name", name).put("formats", new JSONArray(List.of("PDF")))));
      service.enablePrinter(station, "laser", true);
      JSONArray printers = service.printersPage(station, 50, null).getJSONArray("printers");
      assertEquals(1, printers.length());
      List<QRecord> rows = new QueryAction().execute(new QueryInput(PrintingTables.PRINTER).withFilter(new QQueryFilter().withCriteria("device_id", QCriteriaOperator.EQUALS, station))).getRecords();
      assertEquals(1, rows.size());
      return rows.getFirst().getValueString("id");
   }



   /***************************************************************************
    ** A station that has not been heard from for a while (it shows OFFLINE).
    ***************************************************************************/
   private static void silence(PrintingProcessesTest.Fixture fixture, String station) throws Exception
   {
      execute(fixture, "UPDATE printing_device SET last_seen_at='" + Instant.now().minusSeconds(600) + "' WHERE id='" + station + "'");
   }



   /***************************************************************************
    ** One synthetic PDF request for the station's "laser" queue.
    ***************************************************************************/
   private static JSONObject job(String station)
   {
      return new JSONObject().put("deviceId", station).put("printerId", "laser").put("title", "Delete fixture")
         .put("format", "PDF").put("contentBase64", Base64.getEncoder().encodeToString("%PDF-1.4 fixture".getBytes(StandardCharsets.UTF_8)))
         .put("idempotencyKey", UUID.randomUUID().toString());
   }



   /***************************************************************************
    ** Synthetic jobs never leave the in-memory server fixture.
    ***************************************************************************/
   private static String submit(PrintingService service, String station) throws Exception
   {
      return service.submit(job(station)).getString("jobId");
   }



   /***************************************************************************
    ** A selection as the review and final steps receive it, after preparation.
    ***************************************************************************/
   private static RunBackendStepInput input(String process, String... ids) throws QException
   {
      List<QRecord> records = new ArrayList<>();
      for(String id : ids)
      {
         records.add(new QRecord().withValue("id", id));
      }
      RunBackendStepInput input = new RunBackendStepInput().withProcessName(process).withRecords(records);
      new PrintingDeleteProcesses.Prepare().run(input, new RunBackendStepOutput());
      return input;
   }



   /***************************************************************************
    ** The summary as an administrator reads it: "count message".
    ***************************************************************************/
   private static List<String> text(List<ProcessSummaryLineInterface> lines, boolean result)
   {
      List<String> out = new ArrayList<>();
      for(ProcessSummaryLineInterface line : lines)
      {
         line.prepareForFrontend(result);
         ProcessSummaryLine summary = (ProcessSummaryLine) line;
         out.add(summary.getCount() + " " + summary.getMessage());
      }
      return out;
   }



   /***************************************************************************
    ** Read through QQQ with the session's permissions and tenant.
    ***************************************************************************/
   private static QRecord get(String table, String id) throws QException
   {
      GetInput input = new GetInput();
      input.setTableName(table);
      input.setPrimaryKey(id);
      return new GetAction().execute(input).getRecord();
   }



   /***************************************************************************
    ** The fixture's database, reached through the QQQ backend it is defined on.
    ***************************************************************************/
   private static Connection connection(PrintingProcessesTest.Fixture fixture) throws Exception
   {
      var backend = (com.kingsrook.qqq.backend.module.rdbms.model.metadata.RDBMSBackendMetaData) fixture.instance().getBackends().values().iterator().next();
      return java.sql.DriverManager.getConnection(backend.getJdbcUrl(), "sa", "");
   }



   /***************************************************************************
    ** One number straight from the database, across tenants.
    ***************************************************************************/
   private static int count(PrintingProcessesTest.Fixture fixture, String sql) throws Exception
   {
      try(Connection connection = connection(fixture); var statement = connection.createStatement(); var rows = statement.executeQuery(sql))
      {
         rows.next();
         return rows.getInt(1);
      }
   }



   /***************************************************************************
    ** Arrange database state a test needs that no service call produces.
    ***************************************************************************/
   private static void execute(PrintingProcessesTest.Fixture fixture, String sql) throws Exception
   {
      try(Connection connection = connection(fixture); var statement = connection.createStatement())
      {
         statement.execute(sql);
      }
   }
}
