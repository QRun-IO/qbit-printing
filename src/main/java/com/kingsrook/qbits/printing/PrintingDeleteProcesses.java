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


import java.io.Serializable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import com.kingsrook.qqq.backend.core.actions.permissions.PermissionEnforcement;
import com.kingsrook.qqq.backend.core.actions.processes.BackendStep;
import com.kingsrook.qqq.backend.core.actions.tables.GetAction;
import com.kingsrook.qqq.backend.core.exceptions.QException;
import com.kingsrook.qqq.backend.core.model.actions.processes.ProcessSummaryLine;
import com.kingsrook.qqq.backend.core.model.actions.processes.ProcessSummaryLineInterface;
import com.kingsrook.qqq.backend.core.model.actions.processes.RunBackendStepInput;
import com.kingsrook.qqq.backend.core.model.actions.processes.RunBackendStepOutput;
import com.kingsrook.qqq.backend.core.model.actions.processes.Status;
import com.kingsrook.qqq.backend.core.model.actions.tables.get.GetInput;
import com.kingsrook.qqq.backend.core.model.data.QRecord;
import com.kingsrook.qqq.backend.core.model.metadata.QInstance;
import com.kingsrook.qqq.backend.core.model.metadata.code.QCodeReference;
import com.kingsrook.qqq.backend.core.model.metadata.fields.QFieldMetaData;
import com.kingsrook.qqq.backend.core.model.metadata.fields.QFieldType;
import com.kingsrook.qqq.backend.core.model.metadata.permissions.PermissionLevel;
import com.kingsrook.qqq.backend.core.model.metadata.permissions.QPermissionRules;
import com.kingsrook.qqq.backend.core.model.metadata.processes.QBackendStepMetaData;
import com.kingsrook.qqq.backend.core.model.metadata.processes.QComponentType;
import com.kingsrook.qqq.backend.core.model.metadata.processes.QFrontendComponentMetaData;
import com.kingsrook.qqq.backend.core.model.metadata.processes.QFrontendStepMetaData;
import com.kingsrook.qqq.backend.core.model.metadata.processes.QProcessMetaData;
import com.kingsrook.qqq.backend.core.processes.implementations.etl.streamedwithfrontend.AbstractLoadStep;
import com.kingsrook.qqq.backend.core.processes.implementations.etl.streamedwithfrontend.AbstractTransformStep;
import com.kingsrook.qqq.backend.core.processes.implementations.etl.streamedwithfrontend.ProcessSummaryProviderInterface;
import com.kingsrook.qqq.backend.core.processes.implementations.etl.streamedwithfrontend.StreamedETLWithFrontendProcess;
import org.json.JSONObject;
import org.jspecify.annotations.Nullable;


/*******************************************************************************
 ** Delete print stations and printers from their lists and record screens.
 **
 ** Both actions need printing_delete as well as printing_admin. They ask for a
 ** confirmation, then show exactly what will happen (printers that go with a
 ** station, queued jobs canceled, jobs closed as outcome unknown, job history
 ** kept) and which records are refused and why. Nothing changes before the
 ** final step; every record is read again there with the caller's access, and
 ** a record that cannot be deleted is reported by name without stopping the
 ** others. PrintingService.deleteDevice and deletePrinter do the work.
 *******************************************************************************/
public final class PrintingDeleteProcesses
{
   public static final String DEVICES = "printingDeleteDevices";
   public static final String PRINTERS = "printingDeleteSelectedPrinters";
   public static final String DEVICES_LABEL = "Delete " + PrintingNames.STATIONS_LOWER;
   public static final String PRINTERS_LABEL = "Delete " + PrintingNames.PRINTERS_LOWER;
   static final String CONFIRM = "confirmPrintingDelete";
   static final String DEVICES_PREVIEW = "Each selected " + PrintingNames.STATION_LOWER + " is deleted together with its " + PrintingNames.PRINTERS_LOWER + ". Its access is revoked first, so the computer must be enrolled again before it can print."
      + " Queued jobs are canceled, and jobs already sent to it without a reported result are closed as outcome unknown. Finished print jobs are kept, with the " + PrintingNames.STATION_LOWER + " and "
      + PrintingNames.PRINTER_LOWER + " names they were printed under. This cannot be undone.";
   static final String PRINTERS_PREVIEW = "Each selected " + PrintingNames.PRINTER_LOWER + " is deleted; its " + PrintingNames.STATION_LOWER + " stays in service. Queued jobs for it are canceled, and jobs already sent without a reported result are closed as outcome unknown."
      + " Finished print jobs are kept, with the " + PrintingNames.PRINTER_LOWER + " and " + PrintingNames.STATION_LOWER + " names they were printed under. A " + PrintingNames.PRINTER_LOWER + " that its " + PrintingNames.STATION_LOWER
      + " still shares comes back as a new " + PrintingNames.PRINTER_LOWER + " awaiting approval; stop sharing it in the print client to keep it away. This cannot be undone.";



   /***************************************************************************
    ** Utility class.
    ***************************************************************************/
   private PrintingDeleteProcesses()
   {
   }



   /***************************************************************************
    ** One action on each table, for a selection and for one record.
    ***************************************************************************/
   public static void register(QInstance instance)
   {
      add(instance, DEVICES, DEVICES_LABEL, PrintingTables.DEVICE, DEVICES_PREVIEW,
         "I understand: the selected " + PrintingNames.STATIONS_LOWER + " and their " + PrintingNames.PRINTERS_LOWER + " are deleted, access is revoked and each computer must be enrolled again");
      add(instance, PRINTERS, PRINTERS_LABEL, PrintingTables.PRINTER, PRINTERS_PREVIEW,
         "I understand: the selected " + PrintingNames.PRINTERS_LOWER + " are deleted and their queued jobs are canceled");
   }



   /***************************************************************************
    ** The grant every step of both actions checks.
    ***************************************************************************/
   public static QPermissionRules permissionRules()
   {
      return new QPermissionRules().withLevel(PermissionLevel.HAS_ACCESS_PERMISSION).withCustomPermissionChecker(new QCodeReference(PrintingDeletePermission.class));
   }



   /***************************************************************************
    ** prepare, confirm, review (what will happen), execute, result.
    ***************************************************************************/
   private static void add(QInstance instance, String name, String label, String table, String preview, String confirmation)
   {
      Map<String, Serializable> values = new HashMap<>();
      values.put(StreamedETLWithFrontendProcess.FIELD_SOURCE_TABLE, table);
      values.put(StreamedETLWithFrontendProcess.FIELD_DESTINATION_TABLE, table);
      values.put(StreamedETLWithFrontendProcess.FIELD_SUPPORTS_FULL_VALIDATION, true);
      values.put(StreamedETLWithFrontendProcess.FIELD_DO_FULL_VALIDATION, true);
      values.put(StreamedETLWithFrontendProcess.FIELD_PREVIEW_MESSAGE, preview);
      QProcessMetaData process = StreamedETLWithFrontendProcess.defineProcessMetaData(PrintingExtract.class, Transform.class, Load.class, values)
         .withName(name).withLabel(label).withTableName(table).withMinInputRecords(1).withPermissionRules(permissionRules());
      process.withStep(0, new QBackendStepMetaData().withName("prepareDelete").withCode(new QCodeReference(Prepare.class)));
      process.withStep(1, new QFrontendStepMetaData().withName("confirmDelete").withLabel(label)
         .withFormField(new QFieldMetaData(CONFIRM, QFieldType.BOOLEAN).withLabel(confirmation).withDefaultValue(false))
         .withComponent(new QFrontendComponentMetaData().withType(QComponentType.EDIT_FORM)));
      instance.addProcess(process);
   }



   /***************************************************************************
    ** The signed-in user who holds both grants, in this printing tenant.
    ***************************************************************************/
   static String actor(RunBackendStepInput input) throws QException
   {
      new PrintingDeletePermission().checkPermissionsThrowing(input, null);
      if(!DEVICES.equals(input.getProcessName()) && !PRINTERS.equals(input.getProcessName()))
      {
         throw new QException("Unknown printing delete action");
      }
      return PrintingDeviceProcesses.actor(input);
   }



   /***************************************************************************
    ** The record as the caller may read it now, or null when it is gone or not
    ** the caller's to see.
    ***************************************************************************/
   private static @Nullable QRecord current(String table, @Nullable String id) throws QException
   {
      if(id == null || id.isBlank())
      {
         return null;
      }
      GetInput get = new GetInput();
      get.setTableName(table);
      get.setPrimaryKey(id);
      get.setPermissionEnforcement(PermissionEnforcement.ENFORCE);
      return new GetAction().execute(get).getRecord();
   }



   /***************************************************************************
    ** What a delete of this record would do, or the reason it is refused.
    ***************************************************************************/
   private static JSONObject plan(RunBackendStepInput input, QRecord record) throws QException
   {
      try
      {
         PrintingService service = PrintingProcesses.currentService();
         return DEVICES.equals(input.getProcessName()) ? service.deviceDeletionPlan(record.getValueString("id")) : service.printerDeletionPlan(record.getValueString("id"));
      }
      catch(PrintingException exception)
      {
         return new JSONObject().put("refusal", exception.getStatus() == 404 ? name(input, record) + " no longer exists" : name(input, record) + ": " + exception.getMessage());
      }
      catch(java.sql.SQLException exception)
      {
         throw new QException("Could not read what the delete would do", exception);
      }
   }



   /***************************************************************************
    ** The words for one record in a message.
    ***************************************************************************/
   private static String name(RunBackendStepInput input, QRecord record)
   {
      return (DEVICES.equals(input.getProcessName()) ? PrintingNames.STATION : PrintingNames.PRINTER) + " " + record.getValueString("name");
   }



   /***************************************************************************
    ** The line listing every record that is not deleted, with its reason.
    ***************************************************************************/
   private static void addRefusals(List<ProcessSummaryLineInterface> lines, List<String> refusals, boolean past)
   {
      if(!refusals.isEmpty())
      {
         lines.add(new ProcessSummaryLine(Status.ERROR, refusals.size(), refusals.size() == 1 ? (past ? "record was not deleted" : "record will not be deleted") : (past ? "records were not deleted" : "records will not be deleted"))
            .withBulletsOfText(new ArrayList<>(refusals)));
      }
   }



   /***************************************************************************
    ** Keep the selection across the confirmation form.
    ***************************************************************************/
   public static class Prepare implements BackendStep
   {
      /************************************************************************
       ** Nothing is read or changed here beyond the caller's authority.
       ************************************************************************/
      @Override
      public void run(RunBackendStepInput input, RunBackendStepOutput output) throws QException
      {
         actor(input);
         PrintingProcesses.keepSelection(input, output);
      }
   }



   /***************************************************************************
    ** The review: counts what will happen and names what is refused. Read-only.
    ***************************************************************************/
   public static class Transform extends AbstractTransformStep implements ProcessSummaryProviderInterface
   {
      private final List<String> refusals = new ArrayList<>();
      private final ProcessSummaryLine ready = new ProcessSummaryLine(Status.OK, 0, null);
      private boolean devices;
      private long printers;
      private long queued;
      private long inProgress;
      private long kept;



      /************************************************************************
       ** Only records that can be deleted now go on to the final step.
       ************************************************************************/
      @Override
      public void runOnePage(RunBackendStepInput input, RunBackendStepOutput output) throws QException
      {
         actor(input);
         devices = DEVICES.equals(input.getProcessName());
         for(QRecord selected : input.getRecords())
         {
            QRecord record = current(devices ? PrintingTables.DEVICE : PrintingTables.PRINTER, selected.getValueString("id"));
            if(record == null)
            {
               refusals.add("A selected record no longer exists or is not yours to delete");
               continue;
            }
            JSONObject plan = plan(input, record);
            if(plan.has("refusal"))
            {
               refusals.add(plan.getString("refusal"));
               continue;
            }
            printers += plan.optLong("printers", 0);
            queued += plan.getLong("queuedJobs");
            inProgress += plan.getLong("jobsInProgress");
            kept += plan.getLong("jobs") - plan.getLong("queuedJobs") - plan.getLong("jobsInProgress");
            ready.incrementCountAndAddPrimaryKey(record.getValue("id"));
            output.getRecords().add(record);
         }
      }



      /************************************************************************
       ** The records refused in review, for the final step's result.
       ************************************************************************/
      List<String> refusals()
      {
         return refusals;
      }



      /************************************************************************
       ** One line for each consequence that applies, then the refusals.
       ************************************************************************/
      // QQQ ProcessSummaryProvider requires this concrete return type; retain binary/API compatibility.
      @SuppressWarnings("NonApiType")
      @Override
      public ArrayList<ProcessSummaryLineInterface> getProcessSummary(RunBackendStepOutput output, boolean isForResultScreen)
      {
         ArrayList<ProcessSummaryLineInterface> lines = new ArrayList<>();
         if(devices)
         {
            ready.withSingularFutureMessage(PrintingNames.STATION_LOWER + " will be deleted; its access is revoked and the computer must be enrolled again before it can print")
               .withPluralFutureMessage(PrintingNames.STATIONS_LOWER + " will be deleted; their access is revoked and each computer must be enrolled again before it can print");
         }
         else
         {
            ready.withSingularFutureMessage(PrintingNames.PRINTER_LOWER + " will be deleted").withPluralFutureMessage(PrintingNames.PRINTERS_LOWER + " will be deleted");
         }
         ready.addSelfToListIfAnyCount(lines);
         add(lines, Status.WARNING, printers, PrintingNames.PRINTER_LOWER + " will be deleted with its " + PrintingNames.STATION_LOWER, PrintingNames.PRINTERS_LOWER + " will be deleted with their " + PrintingNames.STATIONS_LOWER);
         add(lines, Status.WARNING, queued, "queued job will be canceled", "queued jobs will be canceled");
         add(lines, Status.WARNING, inProgress, "job already sent without a reported result will be closed as outcome unknown", "jobs already sent without a reported result will be closed as outcome unknown");
         add(lines, Status.INFO, kept, "finished print job keeps its history and the names it was printed under", "finished print jobs keep their history and the names they were printed under");
         addRefusals(lines, refusals, false);
         return lines;
      }



      /************************************************************************
       ** A counted consequence, shown only when it applies.
       ************************************************************************/
      private static void add(List<ProcessSummaryLineInterface> lines, Status status, long count, String singular, String plural)
      {
         if(count > 0)
         {
            lines.add(new ProcessSummaryLine(status, Math.toIntExact(count), count == 1 ? singular : plural));
         }
      }
   }



   /***************************************************************************
    ** The delete itself, after the confirmation and the review.
    ***************************************************************************/
   public static class Load extends AbstractLoadStep implements ProcessSummaryProviderInterface
   {
      private final List<String> refusals = new ArrayList<>();
      private final ProcessSummaryLine deleted = new ProcessSummaryLine(Status.OK, 0, null);
      private boolean devices;
      private long printers;
      private long cancelled;
      private long unknown;
      private long kept;



      /************************************************************************
       ** Each record is read again with the caller's access and deleted on its
       ** own; a refusal names the record and does not stop the others.
       ************************************************************************/
      @Override
      public void runOnePage(RunBackendStepInput input, RunBackendStepOutput output) throws QException
      {
         String actor = actor(input);
         if(!Boolean.TRUE.equals(input.getValueBoolean(CONFIRM)))
         {
            throw new QException("Confirm the delete before continuing");
         }
         devices = DEVICES.equals(input.getProcessName());
         PrintingService service = PrintingProcesses.currentService();
         for(QRecord selected : input.getRecords())
         {
            QRecord record = current(devices ? PrintingTables.DEVICE : PrintingTables.PRINTER, selected.getValueString("id"));
            if(record == null)
            {
               refusals.add("A selected record no longer exists or is not yours to delete");
               continue;
            }
            try
            {
               JSONObject result = devices ? service.deleteDevice(record.getValueString("id"), actor) : service.deletePrinter(record.getValueString("id"), actor);
               printers += result.optLong("printers", 0);
               cancelled += result.getLong("cancelledJobs");
               unknown += result.getLong("unknownJobs");
               kept += result.getLong("keptJobs") - result.getLong("cancelledJobs") - result.getLong("unknownJobs");
               deleted.incrementCount();
               output.getRecords().add(record);
            }
            catch(PrintingException exception)
            {
               refusals.add(exception.getStatus() == 409 ? exception.getMessage() : exception.getStatus() == 404 ? name(input, record) + " no longer exists" : name(input, record) + ": " + exception.getMessage());
            }
            catch(java.sql.SQLException exception)
            {
               throw new QException(name(input, record) + " could not be deleted; nothing was changed for it. Earlier records in this selection were deleted.", exception);
            }
         }
      }



      /************************************************************************
       ** What was deleted and what went with it, then every refusal, including
       ** the records the review already set aside.
       ************************************************************************/
      // QQQ ProcessSummaryProvider requires this concrete return type; retain binary/API compatibility.
      @SuppressWarnings("NonApiType")
      @Override
      public ArrayList<ProcessSummaryLineInterface> getProcessSummary(RunBackendStepOutput output, boolean isForResultScreen)
      {
         ArrayList<ProcessSummaryLineInterface> lines = new ArrayList<>();
         if(devices)
         {
            deleted.withSingularPastMessage(PrintingNames.STATION_LOWER + " was deleted; its access is revoked").withPluralPastMessage(PrintingNames.STATIONS_LOWER + " were deleted; their access is revoked");
         }
         else
         {
            deleted.withSingularPastMessage(PrintingNames.PRINTER_LOWER + " was deleted").withPluralPastMessage(PrintingNames.PRINTERS_LOWER + " were deleted");
         }
         deleted.addSelfToListIfAnyCount(lines);
         Transform.add(lines, Status.OK, printers, PrintingNames.PRINTER_LOWER + " was deleted with its " + PrintingNames.STATION_LOWER, PrintingNames.PRINTERS_LOWER + " were deleted with their " + PrintingNames.STATIONS_LOWER);
         Transform.add(lines, Status.WARNING, cancelled, "queued job was canceled", "queued jobs were canceled");
         Transform.add(lines, Status.WARNING, unknown, "job was closed as outcome unknown; check the printer for output before printing it again", "jobs were closed as outcome unknown; check the printer for output before printing them again");
         Transform.add(lines, Status.INFO, kept, "finished print job keeps its history and the names it was printed under", "finished print jobs keep their history and the names they were printed under");
         List<String> all = new ArrayList<>(refusals);
         if(getTransformStep() instanceof Transform review)
         {
            all.addAll(review.refusals());
         }
         addRefusals(lines, all, true);
         return lines;
      }
   }
}
