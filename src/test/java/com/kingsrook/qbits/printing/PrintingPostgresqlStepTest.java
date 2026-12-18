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


import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;


/*******************************************************************************
 ** The schema step for a host that owns its PostgreSQL schema
 ** (docs/TABLE-STANDARD-postgresql.sql) is not run by this build, which has no
 ** PostgreSQL. What can be held without one is held here: the step covers every
 ** table and date-time column the service writes, never dates a row after it
 ** was modified, and can be run again after deployment without dropping an
 ** index that is in use.
 *******************************************************************************/
class PrintingPostgresqlStepTest
{
   private static final Path STEP = Path.of("docs/TABLE-STANDARD-postgresql.sql");
   private static final Set<String> INDEXES = Set.of("printing_job_dispatch_time_idx", "printing_job_created_time_idx", "printing_job_retention_completed_time_idx", "printing_orphan_tenant_time_idx",
      "printing_device_tenant_time_idx", "printing_command_owner_time_idx", "printing_command_pending_time_idx", "printing_admission_tenant_created_idx", "printing_admission_device_created_idx");



   /***************************************************************************
    ** Every table of the service gets both dates, and every time kept as text
    ** its date-time column, as the type the service binds: no time zone.
    ***************************************************************************/
   @Test
   void theStepCoversEveryTableAndEveryDateTimeColumn() throws Exception
   {
      String step = statements();
      for(String table : PrintingTimes.TABLES)
      {
         String added = alteration(step, table);
         assertTrue(added.contains("ADD COLUMN IF NOT EXISTS create_date TIMESTAMP WITHOUT TIME ZONE"), table + " create_date");
         assertTrue(added.contains("ADD COLUMN IF NOT EXISTS modify_date TIMESTAMP WITHOUT TIME ZONE"), table + " modify_date");
      }
      for(PrintingTimes.Columns columns : PrintingTimes.ALL)
      {
         for(String stem : columns.stems())
         {
            assertTrue(alteration(step, columns.table()).contains("ADD COLUMN IF NOT EXISTS " + stem + "_time TIMESTAMP WITHOUT TIME ZONE"), columns.table() + "." + stem + "_time");
            assertTrue(step.contains("'" + columns.table() + "." + stem + "_at'"), columns.table() + "." + stem + "_at is not in the report of texts that are not a time");
         }
      }
      assertFalse(step.contains("TIMESTAMP WITH TIME ZONE") || step.contains("TIMESTAMPTZ"), "A column is declared with a time zone");
   }



   /***************************************************************************
    ** A row the previous version writes between the trigger and the fill
    ** already has a modify_date when the fill dates it. Where the row has no
    ** creation time of its own, its create_date is then the earlier of that
    ** modify_date and the present, on every table.
    ***************************************************************************/
   @Test
   void theFillNeverDatesARowAfterItWasModified() throws Exception
   {
      int fills = 0;
      for(String line : statements().lines().toList())
      {
         if(line.contains("create_date = COALESCE(create_date"))
         {
            fills++;
            String dated = line.substring(line.indexOf("create_date = COALESCE(create_date"));
            assertTrue(dated.startsWith("create_date = COALESCE(create_date, deleted_time)") || dated.contains("LEAST(modify_date, now() AT TIME ZONE 'UTC'))"), "Dated by the present alone: " + line.strip());
         }
      }
      assertEquals(PrintingTimes.TABLES.size(), fills, "One fill of create_date for each table");
   }



   /***************************************************************************
    ** Running the file again, after the version is deployed, drops no index a
    ** query is using: an index is dropped only where the catalog says a stopped
    ** build left it invalid, and every build is skipped where a valid index of
    ** that name exists.
    ***************************************************************************/
   @Test
   void aSecondRunLeavesAValidIndexAlone() throws Exception
   {
      String step = statements();
      assertFalse(step.contains("DROP INDEX CONCURRENTLY"), "An index is dropped whether it is valid or not");
      Matcher drops = Pattern.compile("DROP INDEX").matcher(step);
      assertTrue(drops.find(), "An invalid index is never dropped, so it is never built again");
      int drop = drops.start();
      assertFalse(drops.find(), "More than one place drops an index");
      int block = step.lastIndexOf("DO\n$$", drop);
      assertTrue(block >= 0 && step.indexOf("$$;", block) > drop, "The drop is not inside the guarded block");
      String guarded = step.substring(block, step.indexOf("$$;", block));
      assertTrue(guarded.contains("NOT i.indisvalid"), "The drop is not limited to an invalid index");
      Set<String> named = new TreeSet<>();
      Matcher quoted = Pattern.compile("'(printing_[a-z_]+_idx)'").matcher(guarded);
      while(quoted.find())
      {
         named.add(quoted.group(1));
      }
      Set<String> built = new TreeSet<>();
      for(String line : step.lines().toList())
      {
         if(line.startsWith("CREATE INDEX"))
         {
            Matcher create = Pattern.compile("^CREATE INDEX CONCURRENTLY IF NOT EXISTS (printing_[a-z_]+_idx) ON ").matcher(line);
            assertTrue(create.find(), "Not built concurrently, or built over a valid index: " + line);
            built.add(create.group(1));
         }
      }
      assertEquals(new TreeSet<>(INDEXES), built);
      assertEquals(built, named, "The indexes checked for validity are the indexes built");
      for(String index : List.copyOf(INDEXES))
      {
         assertTrue(step.indexOf("CREATE INDEX CONCURRENTLY IF NOT EXISTS " + index + " ") > drop, index + " is built before the invalid ones are dropped");
      }
   }



   /***************************************************************************
    ** The file without its comment lines.
    ***************************************************************************/
   private static String statements() throws Exception
   {
      StringBuilder text = new StringBuilder();
      for(String line : Files.readAllLines(STEP))
      {
         if(!line.stripLeading().startsWith("--"))
         {
            text.append(line).append('\n');
         }
      }
      return text.toString();
   }



   /***************************************************************************
    ** The statement that adds the columns of one table.
    ***************************************************************************/
   private static String alteration(String step, String table)
   {
      int start = step.indexOf("ALTER TABLE " + table + "\n   ADD COLUMN");
      assertTrue(start >= 0, "No columns are added to " + table);
      return step.substring(start, step.indexOf(';', start));
   }
}
