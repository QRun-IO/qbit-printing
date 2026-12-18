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


import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import com.kingsrook.qqq.backend.core.actions.dashboard.widgets.AbstractWidgetRenderer;
import com.kingsrook.qqq.backend.core.actions.tables.CountAction;
import com.kingsrook.qqq.backend.core.actions.tables.QueryAction;
import com.kingsrook.qqq.backend.core.context.QContext;
import com.kingsrook.qqq.backend.core.exceptions.QException;
import com.kingsrook.qqq.backend.core.exceptions.QPermissionDeniedException;
import com.kingsrook.qqq.backend.core.exceptions.QValueException;
import com.kingsrook.qqq.backend.core.model.actions.tables.count.CountInput;
import com.kingsrook.qqq.backend.core.model.actions.tables.query.QCriteriaOperator;
import com.kingsrook.qqq.backend.core.model.actions.tables.query.QFilterOrderBy;
import com.kingsrook.qqq.backend.core.model.actions.tables.query.QQueryFilter;
import com.kingsrook.qqq.backend.core.model.actions.tables.query.QueryInput;
import com.kingsrook.qqq.backend.core.model.actions.widgets.RenderWidgetInput;
import com.kingsrook.qqq.backend.core.model.actions.widgets.RenderWidgetOutput;
import com.kingsrook.qqq.backend.core.model.dashboard.widgets.CompositeWidgetData;
import com.kingsrook.qqq.backend.core.model.dashboard.widgets.QWidgetData;
import com.kingsrook.qqq.backend.core.model.dashboard.widgets.StatisticsData;
import com.kingsrook.qqq.backend.core.model.dashboard.widgets.TableData;
import com.kingsrook.qqq.backend.core.model.dashboard.widgets.WidgetType;
import com.kingsrook.qqq.backend.core.model.dashboard.widgets.blocks.BlockLink;
import com.kingsrook.qqq.backend.core.model.dashboard.widgets.blocks.text.TextBlockData;
import com.kingsrook.qqq.backend.core.model.dashboard.widgets.blocks.text.TextValues;
import com.kingsrook.qqq.backend.core.model.data.QRecord;
import com.kingsrook.qqq.backend.core.model.metadata.QInstance;
import com.kingsrook.qqq.backend.core.model.metadata.code.QCodeReference;
import com.kingsrook.qqq.backend.core.model.metadata.dashboard.QWidgetMetaData;
import com.kingsrook.qqq.backend.core.model.metadata.layout.QAppMetaData;
import com.kingsrook.qqq.backend.core.model.metadata.permissions.PermissionLevel;
import com.kingsrook.qqq.backend.core.model.metadata.permissions.QPermissionRules;
import com.kingsrook.qqq.backend.core.model.metadata.qbits.QBitMetaData;
import com.kingsrook.qqq.backend.core.utils.JsonUtils;


/*******************************************************************************
 ** Printing administration home rendered by stock QQQ typed widgets.
 ** All reads retain the caller's permission and tenant context.
 *******************************************************************************/
public class PrintingHome extends AbstractWidgetRenderer
{
   private static final DateTimeFormatter DISPLAY_TIME = DateTimeFormatter.ofPattern("MMM d, HH:mm:ss 'UTC'", Locale.ENGLISH).withZone(ZoneOffset.UTC);
   private static final String DEVICE = "printing_device";
   private static final String PRINTER = "printing_printer";
   private static final String JOB = "printing_job";
   private static final List<String> FAILURES = List.of("FAILED", "OUTCOME_UNKNOWN");
   private static final List<String> PENDING = List.of("QUEUED", "CLAIMED", "RECEIVED", "SUBMITTING");



   /***************************************************************************
    ** Register the fixed admin profile: purpose, attention, health, then work.
    ***************************************************************************/
   public static void register(QInstance instance, QAppMetaData app) throws QException
   {
      add(instance, app, "printingHomeHeader", "Printing operations", WidgetType.COMPOSITE, "header", 0, 12);
      add(instance, app, "printingHomeAttention", "Needs attention", WidgetType.TABLE, "systemAttention", 10, 12);
      add(instance, app, "printingHomeOffline", "Disconnected " + PrintingNames.STATIONS_LOWER, WidgetType.STATISTICS, "systemHealth", 20, 3);
      add(instance, app, "printingHomePrinters", PrintingNames.PRINTERS + " needing attention", WidgetType.STATISTICS, "systemHealth", 21, 3);
      add(instance, app, "printingHomeFailures", "Failed or uncertain jobs", WidgetType.STATISTICS, "systemHealth", 22, 3);
      add(instance, app, "printingHomePending", "Pending print jobs", WidgetType.STATISTICS, "systemHealth", 23, 3);
      add(instance, app, "printingHomeControls", "Pending " + PrintingNames.STATION_LOWER + " commands", WidgetType.STATISTICS, "systemHealth", 24, 12);
      add(instance, app, "printingHomeWork", "Pending and recent print work", WidgetType.TABLE, "queue", 30, 12);
   }



   /***************************************************************************
    ** RC.20 carries role/priority hints through defaultValues, not typed fields.
    ***************************************************************************/
   private static void add(QInstance instance, QAppMetaData app, String name, String label, WidgetType type, String role, int priority, int width) throws QException
   {
      QWidgetMetaData widget = new QWidgetMetaData().withName(name).withLabel(label).withType(type.getType()).withGridColumns(width).withShowReloadButton(true)
         .withCodeReference(new QCodeReference(PrintingHome.class)).withDefaultValue("role", role).withDefaultValue("priority", priority)
         .withDefaultValue("refreshSeconds", 60).withDefaultValue("staleAfter", 120).withDefaultValue("storeDropdownSelections", false)
         .withPermissionRules(new QPermissionRules().withLevel(PermissionLevel.HAS_ACCESS_PERMISSION).withCustomPermissionChecker(new QCodeReference(PrintingAdminPermission.class)));
      instance.addWidget(widget);
      if(app.getWidgets() == null)
      {
         app.setWidgets(new ArrayList<>());
      }
      app.getWidgets().add(name);
   }



   /***************************************************************************
    ** Every render independently checks authorization and preserves row locks.
    ***************************************************************************/
   @Override
   public RenderWidgetOutput render(RenderWidgetInput input) throws QException
   {
      new PrintingAdminPermission().checkPermissionsThrowing(input, null);
      if(QContext.getQSession().getSecurityKeyValues("printing_tenant") == null || QContext.getQSession().getSecurityKeyValues("printing_tenant").isEmpty())
      {
         throw new QPermissionDeniedException("A printing tenant is required");
      }
      Instant now = Instant.now();
      syncTimes();
      QWidgetData data = switch(input.getWidgetMetaData().getName())
      {
         case "printingHomeHeader" -> header();
         case "printingHomeAttention" -> attention(now, freshnessSeconds());
         case "printingHomeOffline" -> offlineStatistic(now);
         case "printingHomePrinters" -> statistic(PRINTER, printerIssues(), "Enabled printers · now · target 0 needing attention");
         case "printingHomeFailures" -> statistic(JOB, failures(now), "Jobs created in last 24 hours · target 0 failed or uncertain");
         case "printingHomePending" -> statistic(JOB, statuses(PENDING), "Jobs · now · target queue drains after printing");
         case "printingHomeControls" -> statistic(PrintingTables.COMMAND, statuses(List.of("PENDING"))
            .withCriteria("expires_time", QCriteriaOperator.GREATER_THAN_OR_EQUALS, now.toString()), PrintingNames.STATION + " commands · now · awaiting an agent receipt; not confirmed applied");
         case "printingHomeWork" -> work(now);
         default -> throw new QException("Unknown printing home widget");
      };
      data.setSublabel("Checked " + DISPLAY_TIME.format(now) + " · current tenant · refresh every 60 seconds");
      return new RenderWidgetOutput(data);
   }



   /***************************************************************************
    ** Explain purpose, scope, first setup and help without process navigation.
    ***************************************************************************/
   private static CompositeWidgetData header() throws QException
   {
      CompositeWidgetData data = column().withBlock(text("Keep packing slips and shipping labels moving by resolving disconnected " + PrintingNames.STATIONS_LOWER + ", " + PrintingNames.PRINTER_LOWER + " issues and print failures."))
         .withBlock(text("Scope: current tenant. " + PrintingNames.STATIONS + " and " + PrintingNames.PRINTERS_LOWER + ": now. Job exceptions/recent work: last 24 hours."))
         .withBlock(text("Enroll a " + PrintingNames.STATION_LOWER).withLink(new BlockLink("/app/printingEnrollDevice/?returnTo=%2Fapp%2Fprinting%2F")))
         .withBlock(text("Printing retention settings").withLink(new BlockLink("/app/printingRetentionSettings/?returnTo=%2Fapp%2Fprinting%2F")))
         .withBlock(text("Printing connection and limits").withLink(new BlockLink("/app/printingRealtimeSettings/?returnTo=%2Fapp%2Fprinting%2F")))
         .withBlock(text("Printing queue and storage limits").withLink(new BlockLink("/app/printingAdmissionSettings/?returnTo=%2Fapp%2Fprinting%2F")))
         .withBlock(text("Run retention cleanup").withLink(new BlockLink("/app/printingRunRetention/?returnTo=%2Fapp%2Fprinting%2F")))
         .withBlock(text("Printing setup and help").withLink(new BlockLink("https://github.com/QRun-IO/qbit-printing/blob/main/docs/OPERATIONS.md")));
      QQueryFilter present = new QQueryFilter().withCriteria("removed_time", QCriteriaOperator.IS_BLANK);
      if(count(DEVICE, present) == 0)
      {
         data.withBlock(text("No " + PrintingNames.STATIONS_LOWER + " are connected. Open " + PrintingNames.STATIONS + " and use Enroll a " + PrintingNames.STATION_LOWER + "; then connect the Windows agent and expose its " + PrintingNames.PRINTERS_LOWER + ".").withLink(new BlockLink(tableUrl(DEVICE, present))));
      }
      return data;
   }



   /***************************************************************************
    ** Severity order: failed work, disconnected devices, then printer issues.
    ***************************************************************************/
   private static TableData attention(Instant now, long freshnessSeconds) throws QException
   {
      List<Map<String, Object>> rows = new ArrayList<>();
      for(QRecord job : query(JOB, failures(now).withOrderBy(new QFilterOrderBy("created_time", false)).withLimit(10)))
      {
         rows.add(issue(JOB, job, job.getValueString("title"), job.getValueString("status"), "Check the local queue and physical output before retrying an uncertain job.", "created_time"));
      }
      for(QRecord device : query(DEVICE, offline(now, freshnessSeconds).withOrderBy(new QFilterOrderBy("last_seen_time", true)).withLimit(10)))
      {
         boolean disconnected = "DISCONNECTED".equals(device.getValueString("connection_state"));
         rows.add(issue(DEVICE, device, device.getValueString("name"), disconnected ? "Administratively disconnected" : "No connection for " + freshnessSeconds + " seconds",
            disconnected ? "Open the " + PrintingNames.STATION_LOWER + " and use Reconnect; review its observed control revision." : "Open the Windows agent and check its service, sign-in and outbound connection.", "last_seen_time"));
      }
      for(QRecord device : query(DEVICE, new QQueryFilter().withCriteria("enabled", QCriteriaOperator.EQUALS, 1)
         .withCriteria("dispatch_paused", QCriteriaOperator.EQUALS, 1).withOrderBy(new QFilterOrderBy("name")).withLimit(10)))
      {
         rows.add(issue(DEVICE, device, device.getValueString("name"), "Dispatch paused", "Open the " + PrintingNames.STATION_LOWER + " queue, then use Resume printing when it is ready.", "control_last_poll_time"));
      }
      for(QRecord command : query(PrintingTables.COMMAND, statuses(List.of("PENDING", "FAILED", "EXPIRED", "OUTCOME_UNKNOWN"))
         .withCriteria("created_time", QCriteriaOperator.GREATER_THAN_OR_EQUALS, now.minusSeconds(86400).toString())
         .withOrderBy(new QFilterOrderBy("created_time", false)).withLimit(10)))
      {
         rows.add(issue(PrintingTables.COMMAND, command, command.getValueString("action"), command.getValueString("command_status"),
            "Review command history and the " + PrintingNames.STATION_LOWER + " connection before submitting another request.", "created_time"));
      }
      for(QRecord printer : query(PRINTER, printerIssues().withOrderBy(new QFilterOrderBy("last_seen_time", true)).withLimit(10)))
      {
         rows.add(issue(PRINTER, printer, printer.getValueString("name"), printer.getValueString("status"), "Check paper, paused/error state and whether this queue is still exposed by the agent.", "last_seen_time"));
      }
      return table(rows, "No issues in this scope. If no " + PrintingNames.STATIONS_LOWER + " are enrolled, start from " + PrintingNames.STATIONS + ".",
         new TableData.Column("composite", "Issue / record", "issue", null, "left"),
         new TableData.Column("default", "Next step", "action", null, "left"),
         new TableData.Column("default", "Observed at", "observed", null, "left"));
   }



   /***************************************************************************
    ** A bounded full-width view of outstanding work and recent submissions.
    ***************************************************************************/
   private static TableData work(Instant now) throws QException
   {
      QQueryFilter filter = new QQueryFilter().withBooleanOperator(QQueryFilter.BooleanOperator.OR)
         .withSubFilter(statuses(PENDING)).withSubFilter(new QQueryFilter().withCriteria("created_time", QCriteriaOperator.GREATER_THAN_OR_EQUALS, now.minusSeconds(86400).toString()));
      List<Map<String, Object>> rows = new ArrayList<>();
      for(QRecord job : query(JOB, filter.withOrderBy(new QFilterOrderBy("created_time", false)).withLimit(25)))
      {
         rows.add(Map.of("job", column().withBlock(text(job.getValueString("title")).withLink(new BlockLink(recordUrl(JOB, job)))),
            "status", job.getValueString("status"), "format", job.getValueString("format"), "created", displayTime(job, "created_time")));
      }
      return table(rows, "No pending or recent print work. Open Printers to enable an exposed queue and run its test-print action.",
         new TableData.Column("composite", "Print job", "job", null, "left"),
         new TableData.Column("default", "Status", "status", null, "left"),
         new TableData.Column("default", "Format", "format", null, "left"),
         new TableData.Column("default", "Created at", "created", null, "left"))
         .withLinkText("Open all pending and recent jobs").withLinkURL(tableUrl(JOB, filter.withLimit(null)));
   }



   /***************************************************************************
    ** Count and drill-through share the exact same filter and caller context.
    ***************************************************************************/
   private static StatisticsData statistic(String table, QQueryFilter filter, String context) throws QException
   {
      return new StatisticsData().withCount(count(table, filter)).withCountContext(context).withCountURL(tableUrl(table, filter));
   }



   /***************************************************************************
    ** Read through QQQ so backend tenant locks and permissions remain active.
    ***************************************************************************/
   private static List<QRecord> query(String table, QQueryFilter filter) throws QException
   {
      QueryInput input = new QueryInput().withTableName(table).withFilter(filter);
      input.setPermissionEnforcement(com.kingsrook.qqq.backend.core.actions.permissions.PermissionEnforcement.ENFORCE);
      return new QueryAction().execute(input).getRecords();
   }



   /***************************************************************************
    ** Count without replacing the current session with a system identity.
    ***************************************************************************/
   private static int count(String table, QQueryFilter filter) throws QException
   {
      CountInput input = new CountInput(table).withFilter(filter);
      input.setPermissionEnforcement(com.kingsrook.qqq.backend.core.actions.permissions.PermissionEnforcement.ENFORCE);
      return new CountAction().execute(input).getCount();
   }



   /***************************************************************************
    ** Current tenant policy controls freshness, retaining the legacy grace period.
    ***************************************************************************/
   private static long freshnessSeconds() throws QException
   {
      try
      {
         return Math.max(90, PrintingProcesses.currentService().realtimePolicy().get("heartbeatTimeoutSeconds"));
      }
      catch(java.sql.SQLException exception)
      {
         throw new QException("Could not read printing connection freshness settings", exception);
      }
   }



   /***************************************************************************
    ** Explain the exact threshold used by the linked native filter.
    ***************************************************************************/
   private static StatisticsData offlineStatistic(Instant now) throws QException
   {
      long seconds = freshnessSeconds();
      return statistic(DEVICE, offline(now, seconds), "Enabled " + PrintingNames.STATIONS_LOWER + " · now · disconnected by an administrator or unseen for " + seconds + " seconds");
   }



   /***************************************************************************
    ** Either authenticated connection proves liveness; requested disconnect stays visible.
    ***************************************************************************/
   private static QQueryFilter offline(Instant now, long freshnessSeconds)
   {
      QQueryFilter unseen = new QQueryFilter().withSubFilter(stale("last_seen_time", now, freshnessSeconds)).withSubFilter(stale("control_last_poll_time", now, freshnessSeconds));
      QQueryFilter disconnected = new QQueryFilter().withBooleanOperator(QQueryFilter.BooleanOperator.OR)
         .withCriteria("connection_state", QCriteriaOperator.EQUALS, "DISCONNECTED").withSubFilter(unseen);
      return new QQueryFilter().withCriteria("enabled", QCriteriaOperator.EQUALS, 1).withSubFilter(disconnected);
   }



   /***************************************************************************
    ** Legacy devices may never have sent a control poll.
    ***************************************************************************/
   private static QQueryFilter stale(String field, Instant now, long freshnessSeconds)
   {
      return new QQueryFilter().withBooleanOperator(QQueryFilter.BooleanOperator.OR)
         .withCriteria(field, QCriteriaOperator.IS_BLANK).withCriteria(field, QCriteriaOperator.LESS_THAN, now.minusSeconds(freshnessSeconds).toString());
   }



   /***************************************************************************
    ** Only enabled queues can block configured printing work.
    ***************************************************************************/
   private static QQueryFilter printerIssues()
   {
      return new QQueryFilter().withCriteria("enabled", QCriteriaOperator.EQUALS, 1).withSubFilter(new QQueryFilter().withBooleanOperator(QQueryFilter.BooleanOperator.OR)
         .withCriteria("status", QCriteriaOperator.NOT_EQUALS, "READY").withCriteria("available", QCriteriaOperator.NOT_EQUALS, 1));
   }



   /***************************************************************************
    ** Explicit job-state group shared by count, attention and drill-through.
    ***************************************************************************/
   private static QQueryFilter statuses(List<String> states)
   {
      return new QQueryFilter().withCriteria("status", QCriteriaOperator.IN, states);
   }



   /***************************************************************************
    ** The 24-hour window is based on creation, which v1 persists for every job.
    ***************************************************************************/
   private static QQueryFilter failures(Instant now)
   {
      return statuses(FAILURES).withCriteria("created_time", QCriteriaOperator.GREATER_THAN_OR_EQUALS, now.minusSeconds(86400).toString());
   }



   /***************************************************************************
    ** Each attention item links to the specific affected record.
    ***************************************************************************/
   private static Map<String, Object> issue(String table, QRecord record, String label, String status, String action, String timestamp) throws QException
   {
      return Map.of("issue", column().withBlock(text(label + " — " + status).withLink(new BlockLink(recordUrl(table, record)))),
         "action", action, "observed", displayTime(record, timestamp));
   }



   /***************************************************************************
    ** Presentation precision is seconds; query boundaries retain exact instants.
    ***************************************************************************/
   private static String displayTime(QRecord record, String field)
   {
      try
      {
         Instant value = record.getValueInstant(field);
         return value == null ? "Unknown time" : DISPLAY_TIME.format(value);
      }
      catch(QValueException exception)
      {
         return "Unknown time";
      }
   }



   /***************************************************************************
    ** The windows of this page are date-time comparisons. Rows a node of the
    ** previous version wrote carry their times as text only; bring them into the
    ** date-time columns before the page counts and lists.
    ***************************************************************************/
   private static void syncTimes() throws QException
   {
      try
      {
         for(QBitMetaData metadata : QContext.getQInstance().getQBits().values())
         {
            if(metadata.getConfig() instanceof PrintingQBitConfig config && config.getService() != null)
            {
               config.getService().syncScreens();
            }
         }
      }
      catch(java.sql.SQLException exception)
      {
         throw new QException("Could not read printing times", exception);
      }
   }



   /***************************************************************************
    ** Standard typed table; the legacy empty-message property contains plain text.
    ***************************************************************************/
   private static TableData table(List<Map<String, Object>> rows, String empty, TableData.Column... columns)
   {
      return new TableData(null, List.of(columns), rows).withRowsPerPage(25).withHidePaginationDropdown(true).withNoRowsFoundHTML(empty);
   }



   /***************************************************************************
    ** Native composite block layout, never custom HTML.
    ***************************************************************************/
   private static CompositeWidgetData column()
   {
      return new CompositeWidgetData().withLayout(CompositeWidgetData.Layout.FLEX_COLUMN);
   }



   /***************************************************************************
    ** Native text block escapes dynamic record labels in the frontend.
    ***************************************************************************/
   private static TextBlockData text(String value)
   {
      return new TextBlockData().withValues(new TextValues(value));
   }



   /***************************************************************************
    ** Record URLs are derived from the host's actual app/table hierarchy.
    ***************************************************************************/
   private static String recordUrl(String table, QRecord record) throws QException
   {
      return QContext.getQInstance().getTablePath(table) + "/" + URLEncoder.encode(record.getValueString("id"), StandardCharsets.UTF_8);
   }



   /***************************************************************************
    ** Native table filtering keeps each KPI and queue link reproducible.
    ***************************************************************************/
   private static String tableUrl(String table, QQueryFilter filter) throws QException
   {
      return QContext.getQInstance().getTablePath(table) + "?filter=" + URLEncoder.encode(JsonUtils.toJson(filter), StandardCharsets.UTF_8);
   }
}

