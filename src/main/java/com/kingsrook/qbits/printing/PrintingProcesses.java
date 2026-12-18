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
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import com.kingsrook.qqq.backend.core.actions.processes.BackendStep;
import com.kingsrook.qqq.backend.core.actions.tables.GetAction;
import com.kingsrook.qqq.backend.core.context.QContext;
import com.kingsrook.qqq.backend.core.exceptions.QException;
import com.kingsrook.qqq.backend.core.model.actions.processes.ProcessSummaryLine;
import com.kingsrook.qqq.backend.core.model.actions.processes.ProcessSummaryLineInterface;
import com.kingsrook.qqq.backend.core.model.actions.processes.RunBackendStepInput;
import com.kingsrook.qqq.backend.core.model.actions.processes.RunBackendStepOutput;
import com.kingsrook.qqq.backend.core.model.actions.processes.Status;
import com.kingsrook.qqq.backend.core.model.actions.tables.get.GetInput;
import com.kingsrook.qqq.backend.core.model.actions.tables.query.QCriteriaOperator;
import com.kingsrook.qqq.backend.core.model.actions.tables.query.QFilterCriteria;
import com.kingsrook.qqq.backend.core.model.actions.tables.query.QQueryFilter;
import com.kingsrook.qqq.backend.core.model.data.QRecord;
import com.kingsrook.qqq.backend.core.model.metadata.QInstance;
import com.kingsrook.qqq.backend.core.model.metadata.code.QCodeReference;
import com.kingsrook.qqq.backend.core.model.metadata.fields.QFieldMetaData;
import com.kingsrook.qqq.backend.core.model.metadata.fields.QFieldType;
import com.kingsrook.qqq.backend.core.model.metadata.layout.QAppMetaData;
import com.kingsrook.qqq.backend.core.model.metadata.permissions.QPermissionRules;
import com.kingsrook.qqq.backend.core.model.metadata.possiblevalues.QPossibleValue;
import com.kingsrook.qqq.backend.core.model.metadata.possiblevalues.QPossibleValueSource;
import com.kingsrook.qqq.backend.core.model.metadata.possiblevalues.QPossibleValueSourceType;
import com.kingsrook.qqq.backend.core.model.metadata.processes.QBackendStepMetaData;
import com.kingsrook.qqq.backend.core.model.metadata.processes.QComponentType;
import com.kingsrook.qqq.backend.core.model.metadata.processes.QFrontendComponentMetaData;
import com.kingsrook.qqq.backend.core.model.metadata.processes.QFrontendStepMetaData;
import com.kingsrook.qqq.backend.core.model.metadata.processes.QProcessMetaData;
import com.kingsrook.qqq.backend.core.model.metadata.qbits.QBitMetaData;
import com.kingsrook.qqq.backend.core.processes.implementations.etl.streamedwithfrontend.AbstractLoadStep;
import com.kingsrook.qqq.backend.core.processes.implementations.etl.streamedwithfrontend.AbstractTransformStep;
import com.kingsrook.qqq.backend.core.processes.implementations.etl.streamedwithfrontend.ProcessSummaryProviderInterface;
import com.kingsrook.qqq.backend.core.processes.implementations.etl.streamedwithfrontend.StreamedETLWithFrontendProcess;
import org.json.JSONObject;
import org.jspecify.annotations.Nullable;


/*******************************************************************************
 ** Native QQQ setup forms and backend steps for the initial printing workflow.
 *******************************************************************************/
public class PrintingProcesses implements BackendStep
{
   private static final String TEST_REQUEST_ID = "printingTestRequestId";



   /***************************************************************************
    ** Register the setup and test actions in the Printing app.
    ***************************************************************************/
   public static void register(QInstance instance, QAppMetaData app)
   {
      PrintingJobProcesses.register(instance);
      registerProfiles(instance);
      add(instance, "printingEnrollDevice", "Enroll a " + PrintingNames.STATION_LOWER, List.of(PrintingFacilities.field(instance), field("deviceName", "Computer name")));
      add(instance, "printingEnrollStation", "Enroll a " + PrintingNames.STATION_LOWER + " with its own identity", List.of(PrintingFacilities.field(instance), field("deviceName", "Computer name"),
         field("stationName", "Station name (lowercase letters, digits and hyphens, for example dock-3)")));
      add(instance, "printingEnablePrinter", "Set " + PrintingNames.PRINTER_LOWER + " approval", List.of(deviceField(), printerField(null), new QFieldMetaData("enabled", QFieldType.BOOLEAN).withLabel("Approved for printing").withIsRequired(true)));
      add(instance, "printingTestZpl", "Print a test label", List.of(deviceField(), printerField("ZPL"), profileField(false)));
      add(instance, "printingTestPdf", "Print a test page", List.of(deviceField(), printerField("PDF"), profileField(true)));
      selected(instance, "printingTestSelectedPdf", "Print a test page", "Each selected PDF printer will receive one test page after you continue.");
      selected(instance, "printingTestSelectedZpl", "Print a test label", "Each selected ZPL printer will receive one test label after you continue.");
      selected(instance, "printingEnableSelectedPrinters", "Approve " + PrintingNames.PRINTERS_LOWER, "The selected " + PrintingNames.PRINTERS_LOWER + " will be approved for printing after you continue.");
      selected(instance, "printingDisableSelectedPrinters", "Disable " + PrintingNames.PRINTERS_LOWER, "The selected " + PrintingNames.PRINTERS_LOWER + " will stop receiving new print jobs after you continue.");
   }



   /***************************************************************************
    ** Fixed native choices keep physical stock and resolution explicit.
    ***************************************************************************/
   private static void registerProfiles(QInstance instance)
   {
      ArrayList<QPossibleValue<?>> pdf = new ArrayList<>();
      ArrayList<QPossibleValue<?>> zpl = new ArrayList<>();
      for(TestPrintProfile profile : TestPrintProfile.values())
      {
         QPossibleValue<String> option = new QPossibleValue<>(profile.name(), profile.getLabel());
         if(profile.getDpi() > 0 && profile.getHeightInches() != 6)
         {
            // PDF is vector, so the printer resolution is irrelevant: one friendly choice per short stock.
            if(profile.getDpi() == 300)
            {
               pdf.add(new QPossibleValue<>(profile.name(), "4 x " + profile.getHeightInches() + " in label"));
            }
         }
         else
         {
            pdf.add(option);
         }
         if(profile.getDpi() > 0)
         {
            zpl.add(option);
         }
      }
      instance.addPossibleValueSource(new QPossibleValueSource().withName("printing_testProfilePdf").withType(QPossibleValueSourceType.ENUM).withEnumValues(pdf));
      instance.addPossibleValueSource(new QPossibleValueSource().withName("printing_testProfileZpl").withType(QPossibleValueSourceType.ENUM).withEnumValues(zpl));
   }



   /***************************************************************************
    ** The same profile applies to every selected printer, so group matching stock.
    ***************************************************************************/
   private static QFieldMetaData profileField(boolean pdf)
   {
      return field("testProfile", "Test stock / printer resolution (match every selected printer)")
         .withPossibleValueSourceName(pdf ? "printing_testProfilePdf" : "printing_testProfileZpl")
         .withDefaultValue(pdf ? TestPrintProfile.LETTER.name() : TestPrintProfile.LABEL_4X6_203.name());
   }



   /***************************************************************************
    ** Shared administrator permission for printing apps and processes.
    ***************************************************************************/
   public static QPermissionRules permissionRules()
   {
      return new QPermissionRules().withLevel(com.kingsrook.qqq.backend.core.model.metadata.permissions.PermissionLevel.HAS_ACCESS_PERMISSION)
         .withCustomPermissionChecker(new QCodeReference(PrintingAdminPermission.class));
   }



   /***************************************************************************
    ** The user's tenant-scoped device labels replace raw identifiers.
    ***************************************************************************/
   private static QFieldMetaData deviceField()
   {
      return field("deviceId", PrintingNames.STATION).withPossibleValueSourceName(PrintingTables.DEVICE)
         .withPossibleValueSourceFilter(new QQueryFilter(new QFilterCriteria("removed_time", QCriteriaOperator.IS_BLANK)));
   }



   /***************************************************************************
    ** Queue row IDs resolve to the agent's printer ID only after authorization.
    ***************************************************************************/
   private static QFieldMetaData printerField(@Nullable String format)
   {
      QQueryFilter filter = new QQueryFilter(new QFilterCriteria("device_id", QCriteriaOperator.EQUALS, "${input.deviceId}"))
         .withCriteria(new QFilterCriteria("removed_time", QCriteriaOperator.IS_BLANK));
      if(format != null)
      {
         filter.withCriteria(new QFilterCriteria("enabled", QCriteriaOperator.EQUALS, 1));
         filter.withCriteria(new QFilterCriteria("available", QCriteriaOperator.EQUALS, 1));
         filter.withCriteria(new QFilterCriteria("formats", QCriteriaOperator.CONTAINS, format));
      }
      return field("printerId", PrintingNames.PRINTER).withPossibleValueSourceName(PrintingTables.PRINTER)
         .withPossibleValueSourceFilter(filter).withPossibleValueSourceDependsOn(List.of("deviceId"));
   }



   /***************************************************************************
    ** Build standard forms; actions belong on dashboards, not navigation menus.
    ***************************************************************************/
   private static void add(QInstance instance, String name, String label, List<QFieldMetaData> fields)
   {
      QProcessMetaData process = new QProcessMetaData().withName(name).withLabel(label).withPermissionRules(permissionRules())
         .withStep(new QFrontendStepMetaData().withName("details").withLabel(label).withFormFields(fields).withComponent(new QFrontendComponentMetaData().withType(QComponentType.EDIT_FORM)))
         .withStep(new QBackendStepMetaData().withName("execute").withCode(new QCodeReference(PrintingProcesses.class)))
         .withStep(new QFrontendStepMetaData().withName("result").withLabel("Result").withViewFields(List.of(field("result", "Result"))).withComponent(new QFrontendComponentMetaData().withType(QComponentType.VIEW_FORM)));
      if("printingEnrollDevice".equals(name) || "printingEnrollStation".equals(name))
      {
         process.withTableName(PrintingTables.DEVICE).withMinInputRecords(0);
         process.withStep(0, new QBackendStepMetaData().withName("prepareEnrollment").withCode(new QCodeReference(PrepareEnrollment.class)));
      }
      if(name.startsWith("printingTest"))
      {
         process.withStep(0, new QBackendStepMetaData().withName("prepareTest").withCode(new QCodeReference(PrepareTest.class)));
      }
      instance.addProcess(process);
   }



   /***************************************************************************
    ** Native ETL supports both table selections and individual record actions.
    ***************************************************************************/
   private static void selected(QInstance instance, String name, String label, String preview)
   {
      Map<String, Serializable> values = new HashMap<>();
      values.put(StreamedETLWithFrontendProcess.FIELD_SOURCE_TABLE, PrintingTables.PRINTER);
      values.put(StreamedETLWithFrontendProcess.FIELD_DESTINATION_TABLE, PrintingTables.PRINTER);
      values.put(StreamedETLWithFrontendProcess.FIELD_SUPPORTS_FULL_VALIDATION, true);
      values.put(StreamedETLWithFrontendProcess.FIELD_DO_FULL_VALIDATION, true);
      values.put(StreamedETLWithFrontendProcess.FIELD_PREVIEW_MESSAGE, preview);
      QProcessMetaData process = StreamedETLWithFrontendProcess.defineProcessMetaData(PrintingExtract.class, SelectedTransform.class, SelectedLoad.class, values)
         .withName(name).withLabel(label).withTableName(PrintingTables.PRINTER).withMinInputRecords(1).withPermissionRules(permissionRules());
      if(name.startsWith("printingTest"))
      {
         process.withStep(0, new QFrontendStepMetaData().withName("testProfile").withLabel("Choose matching stock and resolution")
            .withFormFields(List.of(profileField(name.endsWith("Pdf")))).withComponent(new QFrontendComponentMetaData().withType(QComponentType.EDIT_FORM)));
         process.withStep(0, new QBackendStepMetaData().withName("prepareTest").withCode(new QCodeReference(PrepareTest.class)));
      }
      instance.addProcess(process);
   }



   /***************************************************************************
    ** Required text field for setup forms.
    ***************************************************************************/
   private static QFieldMetaData field(String name, String label)
   {
      return new QFieldMetaData(name, QFieldType.STRING).withLabel(label).withIsRequired(true).withMaxLength("deviceName".equals(name) ? 1024 : 200);
   }



   /***************************************************************************
    ** Find the current instance's runtime, never a shared global cached service.
    ***************************************************************************/
   public static PrintingService currentService() throws QException
   {
      PrintingService service = configuredService();
      Map<String, List<Serializable>> keys = QContext.getQSession() == null ? null : QContext.getQSession().getSecurityKeyValues();
      List<Serializable> tenants = keys == null ? null : keys.get("printing_tenant");
      if(tenants == null || !tenants.contains(service.getTenantId()))
      {
         throw new com.kingsrook.qqq.backend.core.exceptions.QPermissionDeniedException(PrintingMessages.notSetUpForPrinting());
      }
      return service;
   }



   /***************************************************************************
    ** The current instance's runtime with no session check. Only a request
    ** that carries its own authority (a station enrollment code) may use it.
    ***************************************************************************/
   static PrintingService configuredService() throws QException
   {
      for(QBitMetaData metadata : QContext.getQInstance().getQBits().values())
      {
         if(metadata.getConfig() instanceof PrintingQBitConfig config && config.getService() != null)
         {
            return config.getService();
         }
      }
      throw new QException("Printing QBit is not configured");
   }



   /***************************************************************************
    ** Execute an authorized setup action and return its user-facing result.
    ***************************************************************************/
   @Override
   public void run(RunBackendStepInput input, RunBackendStepOutput output) throws QException
   {
      new PrintingAdminPermission().checkPermissionsThrowing(input, null);
      PrintingService service = currentService();
      try
      {
         switch(input.getProcessName())
         {
            case "printingEnrollDevice" ->
            {
               JSONObject enrollment = service.createEnrollment(PrintingFacilities.validate(input.getValueString("facilityId")), input.getValueString("deviceName"),
                  input.getValueString("printingEnrollmentCode"), input.getValueString("printingEnrollmentExpires"));
               output.addValue("result", "Enrollment code: " + enrollment.getString("enrollmentCode") + " (expires " + enrollment.getString("expiresAt") + ")");
            }
            case "printingEnrollStation" ->
            {
               JSONObject enrollment = service.createEnrollment(PrintingFacilities.validate(input.getValueString("facilityId")), input.getValueString("deviceName"),
                  input.getValueString("printingEnrollmentCode"), input.getValueString("printingEnrollmentExpires"), service.stationName(input.getValueString("stationName")));
               output.addValue("result", "Station enrollment code: " + enrollment.getString("enrollmentCode") + " (expires " + enrollment.getString("expiresAt")
                  + "). Enter it once in the print client on the station; it creates the station's own identity and cannot be used to pair a person.");
            }
            case "printingEnablePrinter" ->
            {
               QRecord printer = resolvePrinter(input.getValueString("printerId"), input.getValueString("deviceId"));
               service.enablePrinter(printer.getValueString("device_id"), printer.getValueString("printer_id"), Boolean.TRUE.equals(input.getValueBoolean("enabled")));
               output.addValue("result", "Printer configuration saved.");
            }
            case "printingTestZpl", "printingTestPdf" ->
            {
               QRecord printer = resolvePrinter(input.getValueString("printerId"), input.getValueString("deviceId"));
               String job = submitTest(printer, "printingTestPdf".equals(input.getProcessName()), input.getValueString("testProfile"), testRequestKey(input, printer));
               output.addValue("result", "Queued print job " + job + ". Check Print jobs for submission status.");
            }
            default -> throw new QException("Unknown printing action");
         }
      }
      catch(java.sql.SQLException | PrintingException exception)
      {
         throw new QException("Printing action failed: " + exception.getMessage(), exception);
      }
   }



   /***************************************************************************
    ** Re-read records with the caller's permissions; form values are not trusted.
    ***************************************************************************/
   static QRecord resolvePrinter(String id, @Nullable String deviceId) throws QException
   {
      GetInput get = new GetInput();
      get.setPermissionEnforcement(com.kingsrook.qqq.backend.core.actions.permissions.PermissionEnforcement.ENFORCE);
      get.setTableName(PrintingTables.PRINTER);
      get.setPrimaryKey(id);
      QRecord printer = new GetAction().execute(get).getRecord();
      if(printer == null || (deviceId != null && !deviceId.equals(printer.getValueString("device_id"))))
      {
         throw new QException("Choose an accessible " + PrintingNames.PRINTER_LOWER + " belonging to the selected " + PrintingNames.STATION_LOWER);
      }
      return printer;
   }



   /***************************************************************************
    ** Send one native test document through the normal durable queue.
    ***************************************************************************/
   static String submitTest(QRecord printer, boolean pdf) throws QException
   {
      return submitTest(printer, pdf, null);
   }



   /***************************************************************************
    ** All built-in document entrypoints share profile validation and generation.
    ***************************************************************************/
   static String submitTest(QRecord printer, boolean pdf, @Nullable String profileName) throws QException
   {
      return submitTest(printer, pdf, profileName, "test:" + UUID.randomUUID());
   }



   /***************************************************************************
    ** The native process persists its request identity before operator review.
    ***************************************************************************/
   private static String testRequestKey(RunBackendStepInput input, QRecord printer) throws QException
   {
      String request = input.getValueString(TEST_REQUEST_ID);
      if(request == null || request.isBlank())
      {
         throw new QException("Restart the test-print action to obtain a safe request identity");
      }
      return "native-test:" + request + ":" + printer.getValueString("id");
   }



   /***************************************************************************
    ** Generate one immutable document and deduplicate replays of a process load.
    ***************************************************************************/
   private static String submitTest(QRecord printer, boolean pdf, @Nullable String profileName, String key) throws QException
   {
      try
      {
         TestPrintProfile profile = TestPrintProfile.resolve(pdf ? "PDF" : "ZPL", profileName);
         byte[] bytes = pdf ? PrintingTestDocuments.pdf(profile) : PrintingTestDocuments.zpl(profile);
         JSONObject request = new JSONObject().put("deviceId", printer.getValueString("device_id")).put("printerId", printer.getValueString("printer_id"))
            .put("title", "QQQ print test").put("format", pdf ? "PDF" : "ZPL").put("contentBase64", Base64.getEncoder().encodeToString(bytes)).put("idempotencyKey", key);
         JSONObject options = profile.jobOptions(pdf ? "PDF" : "ZPL");
         if(options != null)
         {
            request.put("options", options);
         }
         JSONObject job = currentService().submit(request);
         return job.getString("jobId");
      }
      catch(java.sql.SQLException | PrintingException exception)
      {
         throw new QException("Could not queue test print: " + exception.getMessage(), exception);
      }
   }



   /***************************************************************************
    ** Prepare once before forms/review; a replay reuses the persisted identity.
    ***************************************************************************/
   public static class PrepareTest implements BackendStep
   {
      /************************************************************************
       ** Direct invocation also requires administrator and tenant access.
       ************************************************************************/
      @Override
      public void run(RunBackendStepInput input, RunBackendStepOutput output) throws QException
      {
         new PrintingAdminPermission().checkPermissionsThrowing(input, null);
         currentService();
         String request = input.getValueString(TEST_REQUEST_ID);
         output.addValue(TEST_REQUEST_ID, request == null || request.isBlank() ? UUID.randomUUID().toString() : request);
         keepSelection(input, output);
      }
   }



   /***************************************************************************
    ** A selection action whose first step is a form loses the init request's
    ** record selection: the UI API passes it only to the init call (as the
    ** callback filter) and the extract step, which would store it, runs after
    ** the form. Keep it as the extract step's own queryFilterJson value.
    ***************************************************************************/
   static void keepSelection(RunBackendStepInput input, RunBackendStepOutput output)
   {
      String kept = input.getValueString("queryFilterJson");
      if((kept == null || kept.isBlank()) && input.getCallback() != null && input.getCallback().getQueryFilter() != null)
      {
         output.addValue("queryFilterJson", com.kingsrook.qqq.backend.core.utils.JsonUtils.toJson(input.getCallback().getQueryFilter()));
      }
   }



   /***************************************************************************
    ** Prepare one short-lived credential in the authorized process state. The
    ** database stores its hash and consumed receipt, never its plaintext value.
    ***************************************************************************/
   public static class PrepareEnrollment implements BackendStep
   {
      /************************************************************************
       ** Keep credential and expiry stable across form and backend replay.
       ************************************************************************/
      @Override
      public void run(RunBackendStepInput input, RunBackendStepOutput output) throws QException
      {
         new PrintingAdminPermission().checkPermissionsThrowing(input, null);
         currentService();
         String code = input.getValueString("printingEnrollmentCode");
         String expires = input.getValueString("printingEnrollmentExpires");
         if(code == null && expires == null)
         {
            byte[] random = new byte[32];
            new java.security.SecureRandom().nextBytes(random);
            code = Base64.getUrlEncoder().withoutPadding().encodeToString(random);
            expires = java.time.Instant.now().plusSeconds(900).toString();
         }
         output.addValue("printingEnrollmentCode", code);
         output.addValue("printingEnrollmentExpires", expires);
      }
   }



   /***************************************************************************
    ** Preview selected queues without printing or changing their approval.
    ***************************************************************************/
   public static class SelectedTransform extends AbstractTransformStep implements ProcessSummaryProviderInterface
   {
      private final ProcessSummaryLine ready = new ProcessSummaryLine(Status.OK, 0, null)
         .withSingularFutureMessage("printer will be processed").withPluralFutureMessage("printers will be processed");



      /***************************************************************************
       ** Check the current queue state before showing the review screen.
       ***************************************************************************/
      @Override
      public void runOnePage(RunBackendStepInput input, RunBackendStepOutput output) throws QException
      {
         new PrintingAdminPermission().checkPermissionsThrowing(input, null);
         for(QRecord selected : input.getRecords())
         {
            QRecord printer = resolvePrinter(selected.getValueString("id"), null);
            if(input.getProcessName().startsWith("printingTest"))
            {
               String format = input.getProcessName().endsWith("Pdf") ? "PDF" : "ZPL";
               try
               {
                  TestPrintProfile.resolve(format, input.getValueString("testProfile"));
               }
               catch(PrintingException exception)
               {
                  throw new QException(exception.getMessage(), exception);
               }
               if(!Integer.valueOf(1).equals(printer.getValueInteger("enabled")) || !Integer.valueOf(1).equals(printer.getValueInteger("available"))
                  || !new org.json.JSONArray(printer.getValueString("formats")).toList().contains(format))
               {
                  throw new QException("Printer " + printer.getValueString("name") + " must be exposed, approved, and support " + format);
               }
            }
            ready.incrementCountAndAddPrimaryKey(printer.getValue("id"));
            output.getRecords().add(printer);
         }
      }



      /***************************************************************************
       ** Standard QQQ review summary.
       ***************************************************************************/
      // QQQ ProcessSummaryProvider requires this concrete return type; retain binary/API compatibility.
      @SuppressWarnings("NonApiType")
      @Override
      public ArrayList<ProcessSummaryLineInterface> getProcessSummary(RunBackendStepOutput output, boolean isForResultScreen)
      {
         return new ArrayList<>(List.of(ready));
      }
   }



   /***************************************************************************
    ** Apply selected actions only after QQQ's standard review confirmation.
    ***************************************************************************/
   public static class SelectedLoad extends AbstractLoadStep implements ProcessSummaryProviderInterface
   {
      private final ProcessSummaryLine done = new ProcessSummaryLine(Status.OK, 0, null)
         .withSingularPastMessage("printer was processed").withPluralPastMessage("printers were processed");



      /***************************************************************************
       ** Resolve each selection again so withdrawn access is respected.
       ***************************************************************************/
      @Override
      public void runOnePage(RunBackendStepInput input, RunBackendStepOutput output) throws QException
      {
         new PrintingAdminPermission().checkPermissionsThrowing(input, null);
         for(QRecord selected : input.getRecords())
         {
            QRecord printer = resolvePrinter(selected.getValueString("id"), null);
            try
            {
               switch(input.getProcessName())
               {
                  case "printingTestSelectedPdf" -> submitTest(printer, true, input.getValueString("testProfile"), testRequestKey(input, printer));
                  case "printingTestSelectedZpl" -> submitTest(printer, false, input.getValueString("testProfile"), testRequestKey(input, printer));
                  case "printingEnableSelectedPrinters", "printingDisableSelectedPrinters" -> currentService().enablePrinter(printer.getValueString("device_id"), printer.getValueString("printer_id"), "printingEnableSelectedPrinters".equals(input.getProcessName()));
                  default -> throw new QException("Unknown selected printing action");
               }
               done.incrementCountAndAddPrimaryKey(printer.getValue("id"));
               output.getRecords().add(printer);
            }
            catch(java.sql.SQLException | PrintingException exception)
            {
               throw new QException("Selected printing action failed: " + exception.getMessage(), exception);
            }
         }
      }



      /***************************************************************************
       ** Standard QQQ result summary links back to the selected queues.
       ***************************************************************************/
      // QQQ ProcessSummaryProvider requires this concrete return type; retain binary/API compatibility.
      @SuppressWarnings("NonApiType")
      @Override
      public ArrayList<ProcessSummaryLineInterface> getProcessSummary(RunBackendStepOutput output, boolean isForResultScreen)
      {
         return new ArrayList<>(List.of(done));
      }
   }



   /***************************************************************************
    ** Generate a small valid PDF test page using the existing QQQ PDF dependency.
    ***************************************************************************/
   static byte[] testPdf() throws QException
   {
      return PrintingTestDocuments.pdf();
   }
}




