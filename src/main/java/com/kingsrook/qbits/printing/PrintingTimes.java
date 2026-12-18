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


import java.sql.Connection;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import com.kingsrook.qqq.backend.core.logging.QLogger;
import org.json.JSONObject;
import org.jspecify.annotations.Nullable;
import static com.kingsrook.qqq.backend.core.logging.LogUtils.logPair;


/*******************************************************************************
 ** The date-time columns of the printing tables.
 **
 ** Earlier versions kept every time as ISO-8601 text (created_at, expires_at,
 ** last_seen_at, ...). Each such column now has a date-time column beside it,
 ** named with _time in place of _at (created_time, expires_time, ...): a
 ** TIMESTAMP without time zone that holds UTC, at microseconds, the digits
 ** beyond the sixth dropped. This version compares and sorts on the date-time
 ** columns only.
 **
 ** The text columns are still written, with exactly the text they always held,
 ** because the previous version may be running against the same database during
 ** a rolling deployment and reads that text. For the same reason the text is the
 ** record of a row's last write: a node of the previous version changes the text
 ** and knows nothing of the date-time column. Before a comparison, sync() brings
 ** the date-time columns of the rows it is about to read up to their text.
 **
 ** A text that is not a time is never guessed at: its date-time column is
 ** empty and the row is counted in a warning. Such a row is outside every
 ** window, and in an order by time it stands where the database puts an empty
 ** value.
 *******************************************************************************/
final class PrintingTimes
{
   private static final QLogger LOG = QLogger.getLogger(PrintingTimes.class);

   static final Columns ENROLLMENT = new Columns("printing_enrollment", "code_hash", List.of("expires"));
   static final Columns DEVICE = new Columns("printing_device", "id", List.of("last_seen", "control_last_poll", "revoked", "removed"));
   static final Columns PRINTER = new Columns("printing_printer", "id", List.of("last_seen", "removed"));
   static final Columns JOB = new Columns("printing_job", "id", List.of("created", "completed"));
   static final Columns EVENT = new Columns("printing_event", "id", List.of("created"));
   static final Columns COMMAND = new Columns("printing_device_command", "id", List.of("created", "expires"));
   static final Columns ORPHAN = new Columns("printing_document_orphan", "id", List.of("created"));
   static final Columns ADMISSION = new Columns("printing_admission_event", "id", List.of("created"));
   static final Columns SETTINGS = new Columns("printing_settings", "tenant_id", List.of("last_run", "lease_expires"));

   /** Every table that keeps a time as text, for the schema step and its tests. */
   static final List<Columns> ALL = List.of(ENROLLMENT, DEVICE, PRINTER, JOB, EVENT, COMMAND, ORPHAN, ADMISSION, SETTINGS);

   /** Every table of the service; each carries create_date and modify_date. */
   static final List<String> TABLES = List.of("printing_enrollment", "printing_device", "printing_printer", "printing_job", "printing_event", "printing_device_command", "printing_document_orphan",
      "printing_admission_event", "printing_settings", "printing_resource_usage", "printing_deletion");

   private static final int BATCH = 500;



   /***************************************************************************
    ** One table's times: each stem names a text column (stem_at) and the
    ** date-time column beside it (stem_time).
    ***************************************************************************/
   record Columns(String table, String key, List<String> stems)
   {
   }



   /***************************************************************************
    ** Static helpers only.
    ***************************************************************************/
   private PrintingTimes()
   {
   }



   /***************************************************************************
    ** The instant an ISO-8601 text names, or null when it names none. A zone
    ** offset is honored; nothing else is accepted and nothing is guessed.
    ***************************************************************************/
   static @Nullable Instant parse(@Nullable String text)
   {
      if(text == null || text.isBlank())
      {
         return null;
      }
      try
      {
         return Instant.parse(text);
      }
      catch(DateTimeParseException exception)
      {
         return null;
      }
   }



   /***************************************************************************
    ** An instant as a date-time column holds it: microseconds, the rest dropped.
    ***************************************************************************/
   static Instant micros(Instant value)
   {
      return value.truncatedTo(ChronoUnit.MICROS);
   }



   /***************************************************************************
    ** The value bound to a date-time column: UTC, already at column precision,
    ** so neither the driver nor the database has anything left to round and the
    ** time zone of the JVM or of the session plays no part.
    ***************************************************************************/
   static LocalDateTime column(Instant value)
   {
      return LocalDateTime.ofInstant(micros(value), ZoneOffset.UTC);
   }



   /***************************************************************************
    ** The column value for a stored or submitted text; null when it is no time.
    ***************************************************************************/
   static @Nullable LocalDateTime column(@Nullable String text)
   {
      Instant parsed = parse(text);
      return parsed == null ? null : column(parsed);
   }



   /***************************************************************************
    ** The current instant as a column value: create_date, modify_date and
    ** every "now" a date-time column is compared with.
    ***************************************************************************/
   static LocalDateTime now()
   {
      return column(Instant.now());
   }



   /***************************************************************************
    ** A date-time column of a row read by PrintingService.query, or null.
    ***************************************************************************/
   static @Nullable Instant instant(JSONObject row, String column)
   {
      return row.opt(column) instanceof LocalDateTime stored ? stored.toInstant(ZoneOffset.UTC) : null;
   }



   /***************************************************************************
    ** What the date-time columns of a row hold once brought up to its text,
    ** without writing: for each date-time column, the instant its text names at
    ** column precision, and nothing where the text is empty or is not a time.
    ***************************************************************************/
   static java.util.Map<String, @Nullable Instant> current(Columns columns, JSONObject row)
   {
      java.util.Map<String, @Nullable Instant> result = new java.util.HashMap<>();
      for(String stem : columns.stems())
      {
         Instant named = parse(row.optString(stem + "_at", null));
         result.put(stem + "_time", named == null ? null : micros(named));
      }
      return result;
   }



   /***************************************************************************
    ** The schema step of this version, for a host that lets the service own its
    ** schema (PrintingService.initialize): the date-time column beside every
    ** time kept as text, create_date and modify_date on every table, and the
    ** indexes the date-time comparisons use. Then every existing row is given
    ** its values, in batches of a few hundred rows, each its own transaction, so
    ** no table is rewritten or held in one statement.
    **
    ** Every column is nullable and has no default, so the previous version keeps
    ** inserting and updating on this schema. The text columns and their indexes
    ** are left exactly as they are.
    ***************************************************************************/
   static void initialize(Connection connection) throws SQLException
   {
      List<String> statements = new ArrayList<>();
      for(Columns columns : ALL)
      {
         for(String stem : columns.stems())
         {
            statements.add("ALTER TABLE " + columns.table() + " ADD COLUMN IF NOT EXISTS " + stem + "_time TIMESTAMP");
         }
      }
      for(String table : TABLES)
      {
         statements.add("ALTER TABLE " + table + " ADD COLUMN IF NOT EXISTS create_date TIMESTAMP");
         statements.add("ALTER TABLE " + table + " ADD COLUMN IF NOT EXISTS modify_date TIMESTAMP");
      }
      statements.addAll(List.of(
         "CREATE INDEX IF NOT EXISTS printing_job_dispatch_time_idx ON printing_job(tenant_id, device_id, status, created_time, id)",
         "CREATE INDEX IF NOT EXISTS printing_job_retention_completed_time_idx ON printing_job(tenant_id, content_available, status, completed_time, id)",
         "CREATE INDEX IF NOT EXISTS printing_orphan_tenant_time_idx ON printing_document_orphan(tenant_id, created_time, id)",
         "CREATE INDEX IF NOT EXISTS printing_device_tenant_time_idx ON printing_device(tenant_id, last_seen_time)",
         "CREATE INDEX IF NOT EXISTS printing_command_owner_time_idx ON printing_device_command(tenant_id, device_id, created_time, id)",
         "CREATE INDEX IF NOT EXISTS printing_command_pending_time_idx ON printing_device_command(tenant_id, device_id, status, expires_time)",
         "CREATE INDEX IF NOT EXISTS printing_admission_tenant_created_idx ON printing_admission_event(tenant_id, created_time)",
         "CREATE INDEX IF NOT EXISTS printing_admission_device_created_idx ON printing_admission_event(tenant_id, device_id, created_time)"));
      for(String sql : statements)
      {
         PrintingService.update(connection, sql);
      }
      LocalDateTime migrated = now();
      int unreadable = 0;
      for(Columns columns : ALL)
      {
         unreadable += backfill(connection, columns, migrated);
      }
      // The two tables without a time kept as text: a deletion is dated by the time it records, a usage counter by this step (or by the modify_date this version has given it since, when that is earlier).
      PrintingService.update(connection, "UPDATE printing_deletion SET create_date=COALESCE(create_date, deleted_time), modify_date=COALESCE(modify_date, deleted_time) WHERE create_date IS NULL OR modify_date IS NULL");
      PrintingService.update(connection, "UPDATE printing_resource_usage SET create_date=COALESCE(create_date, CASE WHEN modify_date<? THEN modify_date ELSE ? END), modify_date=COALESCE(modify_date, ?) WHERE create_date IS NULL OR modify_date IS NULL", migrated, migrated, migrated);
      if(unreadable > 0)
      {
         LOG.warn("The printing schema step left date-time columns empty: their text is not a time", logPair("values", unreadable));
      }
   }



   /***************************************************************************
    ** Give the existing rows of one table their date-time columns and their two
    ** dates, walking the rows that lack one once, in key order. On a later start
    ** the table is read and nothing is written, except for a row a node of the
    ** previous version wrote in between.
    **
    ** create_date and modify_date of a row that has a creation time are that
    ** time; of any other row, the time of this step (its create_date is the
    ** modify_date it already carries when that is earlier). A text that is not
    ** a time leaves its date-time column empty and is counted; the count is
    ** returned.
    ***************************************************************************/
   private static int backfill(Connection connection, Columns columns, LocalDateTime migrated) throws SQLException
   {
      StringBuilder select = new StringBuilder("SELECT ").append(columns.key()).append(", create_date, modify_date");
      StringBuilder missing = new StringBuilder("create_date IS NULL OR modify_date IS NULL");
      for(String stem : columns.stems())
      {
         select.append(", ").append(stem).append("_at, ").append(stem).append("_time");
         missing.append(" OR (").append(stem).append("_time IS NULL AND ").append(stem).append("_at IS NOT NULL)");
      }
      select.append(" FROM ").append(columns.table()).append(" WHERE (").append(missing).append(")");
      int unreadable = 0;
      Object last = null;
      boolean autoCommit = connection.getAutoCommit();
      connection.setAutoCommit(false);
      try
      {
         while(true)
         {
            List<JSONObject> rows = last == null ? PrintingService.query(connection, select + " ORDER BY " + columns.key() + " LIMIT " + BATCH)
               : PrintingService.query(connection, select + " AND " + columns.key() + ">? ORDER BY " + columns.key() + " LIMIT " + BATCH, last);
            for(JSONObject row : rows)
            {
               StringBuilder update = new StringBuilder();
               List<@Nullable Object> assigned = new ArrayList<>();
               LocalDateTime created = null;
               for(String stem : columns.stems())
               {
                  LocalDateTime stored = row.opt(stem + "_time") instanceof LocalDateTime value ? value : null;
                  if(stored == null && !row.isNull(stem + "_at"))
                  {
                     stored = column(row.getString(stem + "_at"));
                     if(stored == null)
                     {
                        unreadable++;
                     }
                     else
                     {
                        update.append(update.isEmpty() ? "" : ", ").append(stem).append("_time=?");
                        assigned.add(stored);
                     }
                  }
                  created = "created".equals(stem) ? stored : created;
               }
               if(row.isNull("create_date"))
               {
                  update.append(update.isEmpty() ? "" : ", ").append("create_date=?");
                  assigned.add(createDate(created, row, migrated));
               }
               if(row.isNull("modify_date"))
               {
                  update.append(update.isEmpty() ? "" : ", ").append("modify_date=?");
                  assigned.add(created == null ? migrated : created);
               }
               if(!update.isEmpty())
               {
                  assigned.add(row.get(columns.key()));
                  PrintingService.update(connection, "UPDATE " + columns.table() + " SET " + update + " WHERE " + columns.key() + "=?", assigned.toArray());
               }
            }
            connection.commit();
            if(rows.size() < BATCH)
            {
               return unreadable;
            }
            last = rows.getLast().get(columns.key());
         }
      }
      catch(SQLException | RuntimeException exception)
      {
         connection.rollback();
         throw exception;
      }
      finally
      {
         connection.setAutoCommit(autoCommit);
      }
   }



   /***************************************************************************
    ** Bring the date-time columns of the selected rows up to their text: filled
    ** where a previous version wrote the text alone, corrected where it has since
    ** rewritten the text, emptied where it emptied the text or wrote a text
    ** that is not a time. Rows that already agree are not written.
    **
    ** The update of a row applies only while its text is still the text that was
    ** read, so a write that lands in between is never undone. modify_date is not
    ** moved: this records what an earlier write meant, it is not a change. A row
    ** the previous version inserted has no dates at all (where the schema gives
    ** them no default); it gets both here: its creation time where it has one,
    ** otherwise the present, and never a create_date later than a modify_date
    ** this version has given it in the meantime.
    **
    ** The rows are walked in key order, a few hundred at a time, so every row
    ** the predicate selects is reached however many there are, and a row whose
    ** text is not a time is passed once and not read again by the same call.
    **
    ** Returns the number of rows written.
    ***************************************************************************/
   static int sync(Connection connection, Columns columns, String where, @Nullable Object... values) throws SQLException
   {
      StringBuilder select = new StringBuilder("SELECT ").append(columns.key()).append(", create_date, modify_date");
      for(String stem : columns.stems())
      {
         select.append(", ").append(stem).append("_at, ").append(stem).append("_time");
      }
      select.append(" FROM ").append(columns.table()).append(" WHERE (").append(where).append(")");
      int[] counts = new int[2];
      List<JSONObject> rows = PrintingService.query(connection, select + " ORDER BY " + columns.key() + " LIMIT " + BATCH, values);
      while(true)
      {
         for(JSONObject row : rows)
         {
            align(connection, columns, row, counts);
         }
         if(rows.size() < BATCH)
         {
            break;
         }
         Object[] next = java.util.Arrays.copyOf(values, values.length + 1);
         next[values.length] = rows.getLast().get(columns.key());
         rows = PrintingService.query(connection, select + " AND " + columns.key() + ">? ORDER BY " + columns.key() + " LIMIT " + BATCH, next);
      }
      if(counts[1] > 0)
      {
         LOG.warn("Printing rows hold a time as text that is not a time; their date-time column is empty", logPair("table", columns.table()), logPair("values", counts[1]));
      }
      return counts[0];
   }



   /***************************************************************************
    ** The create_date of a row that has none: its creation time where it has
    ** one. Where it has none, the present, or the modify_date the row already
    ** carries when that is earlier (this version wrote the row before it was
    ** dated): a row is never created after it was modified.
    ***************************************************************************/
   private static LocalDateTime createDate(@Nullable LocalDateTime creation, JSONObject row, LocalDateTime present)
   {
      if(creation != null)
      {
         return creation;
      }
      return row.opt("modify_date") instanceof LocalDateTime modified && modified.isBefore(present) ? modified : present;
   }



   /***************************************************************************
    ** Bring the date-time columns of one row up to its text; counts[0] is the
    ** number of rows written, counts[1] the number of texts that are not a time.
    ***************************************************************************/
   private static void align(Connection connection, Columns columns, JSONObject row, int[] counts) throws SQLException
   {
      StringBuilder update = new StringBuilder();
      StringBuilder guard = new StringBuilder();
      List<@Nullable Object> assigned = new ArrayList<>();
      List<@Nullable Object> guards = new ArrayList<>();
      for(String stem : columns.stems())
      {
         String text = row.optString(stem + "_at", null);
         LocalDateTime wanted = column(text);
         if(text != null && wanted == null)
         {
            counts[1]++;
         }
         if(!Objects.equals(wanted, row.opt(stem + "_time")))
         {
            update.append(update.isEmpty() ? "" : ", ").append(stem).append("_time=?");
            assigned.add(wanted);
            guard.append(" AND ").append(stem).append("_at IS NOT DISTINCT FROM ?");
            guards.add(text);
         }
      }
      if(row.isNull("create_date") || row.isNull("modify_date"))
      {
         LocalDateTime created = columns.stems().contains("created") ? column(row.optString("created_at", null)) : null;
         LocalDateTime present = now();
         update.append(update.isEmpty() ? "" : ", ").append("create_date=COALESCE(create_date, ?), modify_date=COALESCE(modify_date, ?)");
         assigned.add(createDate(created, row, present));
         assigned.add(created == null ? present : created);
      }
      if(!update.isEmpty())
      {
         assigned.add(row.get(columns.key()));
         assigned.addAll(guards);
         counts[0] += PrintingService.update(connection, "UPDATE " + columns.table() + " SET " + update + " WHERE " + columns.key() + "=?" + guard, assigned.toArray());
      }
   }
}
