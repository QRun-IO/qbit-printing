-- qbit-printing (QRun-IO/qbit-printing), release line: main (releases are cut from main; this step belongs to the first 1.2.0 release after v1.2.0-RC.5).
--
-- QQQ Printing: the two standard dates on every printing table, and a date-time column beside every time kept as text.
-- For a host that owns the printing schema (it never calls PrintingService.initialize()). PostgreSQL: it uses nothing
-- newer than version 11 (procedures that commit, EXECUTE FUNCTION) and was run on version 17.
-- Licensed under the Apache License, Version 2.0; see LICENSE in the repository.
--
-- RUN THIS BEFORE DEPLOYING THE VERSION. It is written to be run while the previous version (1.2.0-RC.5) is serving
-- print stations, and that version keeps working on the resulting schema for as long as it runs. It follows the
-- earlier schema steps of 1.2.0 (printing_job.created_time, the job name columns, printing_deletion), which a schema
-- still at 1.1.x applies first.
--
-- Column names
--   create_date, modify_date        the fields createDate and modifyDate. They name these columns themselves, and a host
--                                   that derives snake_case column names from field names gets the same two names.
--                                   (Only a host that replaces every column name by its field name unchanged would look
--                                   for "createDate" and "modifyDate"; such a host names the two columns that way here.)
--   <stem>_time beside <stem>_at    the date-time column of each time kept as text: created_time beside created_at,
--                                   last_seen_time beside last_seen_at, and so on. The QQQ field has the name of its
--                                   column (last_seen_time), so deriving a column name from it never yields a text column.
--   Every new column is TIMESTAMP WITHOUT TIME ZONE holding UTC, as printing_job.created_time and
--   printing_deletion.deleted_time already are. Do not declare them WITH TIME ZONE: the library binds and reads UTC wall
--   times and would be shifted by the session time zone.
--
-- What it does, table by table
--   1. Adds the columns: nullable, the date-time columns without a default, the two dates with the default "now, in UTC"
--      set by a separate ALTER COLUMN. Neither statement reads or rewrites a row: PostgreSQL adds a nullable column
--      without a default, and sets a default for future rows, in the catalog alone. (So this does not even rely on
--      PostgreSQL 11's rewrite-free ADD COLUMN ... DEFAULT; existing rows are NULL until step 3.) The previous version
--      omits the columns in its INSERTs; its rows get their two dates from the default.
--   2. Adds a trigger that keeps the new columns true for the statements of the previous version, which writes the text
--      and knows nothing of the date-time: an insert, or an update that changes a text and leaves its date-time as it
--      was, gets the date-time from the text; an insert is dated by the instant its own creation text names (a station
--      and a printer by their first contact), which is the application's clock like every other date here; an update
--      that leaves modify_date as it was gets the current time. A statement of this version sets all of them itself
--      and is left as written, except that modify_date is never left earlier than create_date (the database's clock
--      and an application node's can differ by a moment). The trigger never refuses a write.
--   3. Fills the existing rows in batches of 5000, each batch its own transaction, walking the primary key once. A
--      station or a job waits only for a batch that holds its own row. No table is rewritten in one statement.
--      The date-time comes from the text; create_date and modify_date from the row's creation time where it has one
--      (created_time; deleted_time for a deletion), otherwise the time of this step. A row the previous version
--      updated after its trigger was added and before the fill reached it already has a modify_date then; where the
--      row has no creation time, its create_date is the earlier of that modify_date and the time of the fill, so no
--      row is created after it was modified.
--   4. Builds the indexes the date-time comparisons use, CONCURRENTLY (no write waits for them). An index of that
--      name that is valid is left alone, so running the file again after the version is deployed drops nothing a
--      query is using; an index a stopped build left invalid is dropped first and built again.
--
-- A text that is not a time (anything java.time.Instant.toString could not have written, with or without a numeric
-- offset) never stops the step and is never guessed at: its date-time column stays NULL. The last statement of this
-- file lists how many such values each column has; expect zero rows.
--
-- The text columns, their indexes and every existing constraint are untouched. This version still writes the text
-- columns, with exactly the text it always wrote.
--
-- Running it
--   * As plain SQL, outside a transaction block (psql -v ON_ERROR_STOP=1 -f ...). The CALL statements commit as they
--     go and CREATE INDEX CONCURRENTLY cannot run inside a transaction; in a migration tool, give those statements
--     "run outside a transaction" (Liquibase: runInTransaction:false) and split the file at the "-- step" comments.
--   * Every statement can be run again, before and after the version is deployed. An interrupted run is simply run
--     again from the top.
--   * lock_timeout below makes a statement that needs a table for a moment (ALTER TABLE, CREATE TRIGGER), or a batch
--     that waits for a row somebody holds, give up after five seconds instead of queueing every print station behind a
--     long-running reader. Run the file again then.
--
-- Later (NOT now): two releases on, when no version that reads the text can still be running, the text columns stop
-- being written and are dropped, with their indexes, these triggers and the three helper routines.

SET lock_timeout = '5s';

-- step 0: helpers ------------------------------------------------------------------------------------------------

-- The instant an ISO-8601 text names, as a UTC timestamp at microseconds, the digits beyond the sixth dropped (not
-- rounded: the same rule the library applies). NULL for anything else; it never raises.
CREATE OR REPLACE FUNCTION printing_instant(value text) RETURNS timestamp without time zone
   LANGUAGE plpgsql IMMUTABLE PARALLEL SAFE AS
$$
BEGIN
   IF value IS NULL OR value !~ '^[0-9]{4}-(0[1-9]|1[0-2])-(0[1-9]|[12][0-9]|3[01])T([01][0-9]|2[0-3]):[0-5][0-9]:[0-5][0-9]([.][0-9]{1,9})?(Z|[+-][0-9]{2}:[0-9]{2}(:[0-9]{2})?)$' THEN
      RETURN NULL;
   END IF;
   RETURN (regexp_replace(value, '([.][0-9]{6})[0-9]+', '\1')::timestamp with time zone) AT TIME ZONE 'UTC';
EXCEPTION WHEN others THEN
   -- a day that does not exist (30 February) has the right shape and is not a time
   RETURN NULL;
END
$$;

-- For a table without a time kept as text: an update of the previous version moves modify_date.
CREATE OR REPLACE FUNCTION printing_modified() RETURNS trigger LANGUAGE plpgsql AS
$$
BEGIN
   IF current_setting('printing.backfill', true) = 'on' THEN
      RETURN NEW;
   END IF;
   IF NEW.modify_date IS NOT DISTINCT FROM OLD.modify_date THEN
      NEW.modify_date := now() AT TIME ZONE 'UTC';
   END IF;
   IF NEW.modify_date < NEW.create_date THEN
      NEW.modify_date := NEW.create_date;
   END IF;
   RETURN NEW;
END
$$;

-- Fill the rows "pending" selects, 5000 at a time in primary-key order, each batch committed. A row that cannot be
-- completed (a text that is not a time) is passed once and left as it is.
CREATE OR REPLACE PROCEDURE printing_backfill(target regclass, key name, assignments text, pending text, batch integer DEFAULT 5000)
   LANGUAGE plpgsql AS
$$
DECLARE
   last text := NULL;
BEGIN
   LOOP
      -- the triggers leave the rows of this procedure exactly as it writes them
      PERFORM set_config('printing.backfill', 'on', true);
      EXECUTE format(
         'WITH batch AS (SELECT %1$I AS k FROM %2$s WHERE (%4$s) AND ($1::text IS NULL OR %1$I > $1) ORDER BY %1$I LIMIT $2),
               done AS (UPDATE %2$s SET %3$s FROM batch WHERE %1$I = batch.k RETURNING 1)
          SELECT max(k) FROM batch, (SELECT count(*) FROM done) AS written',
         key, target, assignments, pending)
         INTO last USING last, batch;
      COMMIT;
      EXIT WHEN last IS NULL;
   END LOOP;
END
$$;

-- step 1: printing_enrollment (expires_at) -------------------------------------------------------------------------

BEGIN;
ALTER TABLE printing_enrollment
   ADD COLUMN IF NOT EXISTS expires_time TIMESTAMP WITHOUT TIME ZONE,
   ADD COLUMN IF NOT EXISTS create_date TIMESTAMP WITHOUT TIME ZONE,
   ADD COLUMN IF NOT EXISTS modify_date TIMESTAMP WITHOUT TIME ZONE;
ALTER TABLE printing_enrollment
   ALTER COLUMN create_date SET DEFAULT (now() AT TIME ZONE 'UTC'),
   ALTER COLUMN modify_date SET DEFAULT (now() AT TIME ZONE 'UTC');
CREATE OR REPLACE FUNCTION printing_enrollment_times() RETURNS trigger LANGUAGE plpgsql AS
$$
BEGIN
   IF current_setting('printing.backfill', true) = 'on' THEN
      RETURN NEW;
   END IF;
   IF TG_OP = 'INSERT' THEN
      IF NEW.expires_time IS NULL THEN NEW.expires_time := printing_instant(NEW.expires_at); END IF;
      RETURN NEW;
   END IF;
   IF NEW.expires_at IS DISTINCT FROM OLD.expires_at AND NEW.expires_time IS NOT DISTINCT FROM OLD.expires_time THEN NEW.expires_time := printing_instant(NEW.expires_at); END IF;
   IF NEW.modify_date IS NOT DISTINCT FROM OLD.modify_date THEN NEW.modify_date := now() AT TIME ZONE 'UTC'; END IF;
   IF NEW.modify_date < NEW.create_date THEN NEW.modify_date := NEW.create_date; END IF;
   RETURN NEW;
END
$$;
DROP TRIGGER IF EXISTS printing_enrollment_times ON printing_enrollment;
CREATE TRIGGER printing_enrollment_times BEFORE INSERT OR UPDATE ON printing_enrollment FOR EACH ROW EXECUTE FUNCTION printing_enrollment_times();
COMMIT;

CALL printing_backfill('printing_enrollment', 'code_hash',
   $s$expires_time = COALESCE(expires_time, printing_instant(expires_at)),
      create_date = COALESCE(create_date, LEAST(modify_date, now() AT TIME ZONE 'UTC')),
      modify_date = COALESCE(modify_date, now() AT TIME ZONE 'UTC')$s$,
   $s$create_date IS NULL OR modify_date IS NULL OR (expires_time IS NULL AND expires_at IS NOT NULL)$s$);

-- step 2: printing_device (last_seen_at, control_last_poll_at, revoked_at, removed_at) ------------------------------

BEGIN;
ALTER TABLE printing_device
   ADD COLUMN IF NOT EXISTS last_seen_time TIMESTAMP WITHOUT TIME ZONE,
   ADD COLUMN IF NOT EXISTS control_last_poll_time TIMESTAMP WITHOUT TIME ZONE,
   ADD COLUMN IF NOT EXISTS revoked_time TIMESTAMP WITHOUT TIME ZONE,
   ADD COLUMN IF NOT EXISTS removed_time TIMESTAMP WITHOUT TIME ZONE,
   ADD COLUMN IF NOT EXISTS create_date TIMESTAMP WITHOUT TIME ZONE,
   ADD COLUMN IF NOT EXISTS modify_date TIMESTAMP WITHOUT TIME ZONE;
ALTER TABLE printing_device
   ALTER COLUMN create_date SET DEFAULT (now() AT TIME ZONE 'UTC'),
   ALTER COLUMN modify_date SET DEFAULT (now() AT TIME ZONE 'UTC');
CREATE OR REPLACE FUNCTION printing_device_times() RETURNS trigger LANGUAGE plpgsql AS
$$
BEGIN
   IF current_setting('printing.backfill', true) = 'on' THEN
      RETURN NEW;
   END IF;
   IF TG_OP = 'INSERT' THEN
      IF NEW.last_seen_time IS NULL THEN NEW.last_seen_time := printing_instant(NEW.last_seen_at); END IF;
      IF NEW.control_last_poll_time IS NULL THEN NEW.control_last_poll_time := printing_instant(NEW.control_last_poll_at); END IF;
      IF NEW.revoked_time IS NULL THEN NEW.revoked_time := printing_instant(NEW.revoked_at); END IF;
      IF NEW.removed_time IS NULL THEN NEW.removed_time := printing_instant(NEW.removed_at); END IF;
      -- this version dates a new row by this very instant; a row of the previous version has the database's default instead
      IF NEW.last_seen_time IS NOT NULL AND NEW.create_date IS DISTINCT FROM NEW.last_seen_time THEN
         NEW.create_date := NEW.last_seen_time;
         NEW.modify_date := NEW.last_seen_time;
      END IF;
      RETURN NEW;
   END IF;
   IF NEW.last_seen_at IS DISTINCT FROM OLD.last_seen_at AND NEW.last_seen_time IS NOT DISTINCT FROM OLD.last_seen_time THEN NEW.last_seen_time := printing_instant(NEW.last_seen_at); END IF;
   IF NEW.control_last_poll_at IS DISTINCT FROM OLD.control_last_poll_at AND NEW.control_last_poll_time IS NOT DISTINCT FROM OLD.control_last_poll_time THEN NEW.control_last_poll_time := printing_instant(NEW.control_last_poll_at); END IF;
   IF NEW.revoked_at IS DISTINCT FROM OLD.revoked_at AND NEW.revoked_time IS NOT DISTINCT FROM OLD.revoked_time THEN NEW.revoked_time := printing_instant(NEW.revoked_at); END IF;
   IF NEW.removed_at IS DISTINCT FROM OLD.removed_at AND NEW.removed_time IS NOT DISTINCT FROM OLD.removed_time THEN NEW.removed_time := printing_instant(NEW.removed_at); END IF;
   IF NEW.modify_date IS NOT DISTINCT FROM OLD.modify_date THEN NEW.modify_date := now() AT TIME ZONE 'UTC'; END IF;
   IF NEW.modify_date < NEW.create_date THEN NEW.modify_date := NEW.create_date; END IF;
   RETURN NEW;
END
$$;
DROP TRIGGER IF EXISTS printing_device_times ON printing_device;
CREATE TRIGGER printing_device_times BEFORE INSERT OR UPDATE ON printing_device FOR EACH ROW EXECUTE FUNCTION printing_device_times();
COMMIT;

CALL printing_backfill('printing_device', 'id',
   $s$last_seen_time = COALESCE(last_seen_time, printing_instant(last_seen_at)),
      control_last_poll_time = COALESCE(control_last_poll_time, printing_instant(control_last_poll_at)),
      revoked_time = COALESCE(revoked_time, printing_instant(revoked_at)),
      removed_time = COALESCE(removed_time, printing_instant(removed_at)),
      create_date = COALESCE(create_date, LEAST(modify_date, now() AT TIME ZONE 'UTC')),
      modify_date = COALESCE(modify_date, now() AT TIME ZONE 'UTC')$s$,
   $s$create_date IS NULL OR modify_date IS NULL OR (last_seen_time IS NULL AND last_seen_at IS NOT NULL)
      OR (control_last_poll_time IS NULL AND control_last_poll_at IS NOT NULL) OR (revoked_time IS NULL AND revoked_at IS NOT NULL)
      OR (removed_time IS NULL AND removed_at IS NOT NULL)$s$);

-- step 3: printing_printer (last_seen_at, removed_at) ---------------------------------------------------------------

BEGIN;
ALTER TABLE printing_printer
   ADD COLUMN IF NOT EXISTS last_seen_time TIMESTAMP WITHOUT TIME ZONE,
   ADD COLUMN IF NOT EXISTS removed_time TIMESTAMP WITHOUT TIME ZONE,
   ADD COLUMN IF NOT EXISTS create_date TIMESTAMP WITHOUT TIME ZONE,
   ADD COLUMN IF NOT EXISTS modify_date TIMESTAMP WITHOUT TIME ZONE;
ALTER TABLE printing_printer
   ALTER COLUMN create_date SET DEFAULT (now() AT TIME ZONE 'UTC'),
   ALTER COLUMN modify_date SET DEFAULT (now() AT TIME ZONE 'UTC');
CREATE OR REPLACE FUNCTION printing_printer_times() RETURNS trigger LANGUAGE plpgsql AS
$$
BEGIN
   IF current_setting('printing.backfill', true) = 'on' THEN
      RETURN NEW;
   END IF;
   IF TG_OP = 'INSERT' THEN
      IF NEW.last_seen_time IS NULL THEN NEW.last_seen_time := printing_instant(NEW.last_seen_at); END IF;
      IF NEW.removed_time IS NULL THEN NEW.removed_time := printing_instant(NEW.removed_at); END IF;
      -- this version dates a new row by this very instant; a row of the previous version has the database's default instead
      IF NEW.last_seen_time IS NOT NULL AND NEW.create_date IS DISTINCT FROM NEW.last_seen_time THEN
         NEW.create_date := NEW.last_seen_time;
         NEW.modify_date := NEW.last_seen_time;
      END IF;
      RETURN NEW;
   END IF;
   IF NEW.last_seen_at IS DISTINCT FROM OLD.last_seen_at AND NEW.last_seen_time IS NOT DISTINCT FROM OLD.last_seen_time THEN NEW.last_seen_time := printing_instant(NEW.last_seen_at); END IF;
   IF NEW.removed_at IS DISTINCT FROM OLD.removed_at AND NEW.removed_time IS NOT DISTINCT FROM OLD.removed_time THEN NEW.removed_time := printing_instant(NEW.removed_at); END IF;
   IF NEW.modify_date IS NOT DISTINCT FROM OLD.modify_date THEN NEW.modify_date := now() AT TIME ZONE 'UTC'; END IF;
   IF NEW.modify_date < NEW.create_date THEN NEW.modify_date := NEW.create_date; END IF;
   RETURN NEW;
END
$$;
DROP TRIGGER IF EXISTS printing_printer_times ON printing_printer;
CREATE TRIGGER printing_printer_times BEFORE INSERT OR UPDATE ON printing_printer FOR EACH ROW EXECUTE FUNCTION printing_printer_times();
COMMIT;

CALL printing_backfill('printing_printer', 'id',
   $s$last_seen_time = COALESCE(last_seen_time, printing_instant(last_seen_at)),
      removed_time = COALESCE(removed_time, printing_instant(removed_at)),
      create_date = COALESCE(create_date, LEAST(modify_date, now() AT TIME ZONE 'UTC')),
      modify_date = COALESCE(modify_date, now() AT TIME ZONE 'UTC')$s$,
   $s$create_date IS NULL OR modify_date IS NULL OR (last_seen_time IS NULL AND last_seen_at IS NOT NULL) OR (removed_time IS NULL AND removed_at IS NOT NULL)$s$);

-- step 4: printing_job (created_at, completed_at). LARGE: one row for every job ever printed. ------------------------
-- created_time exists since 1.2.0-RC.1 and is left as it is where it is filled.

BEGIN;
ALTER TABLE printing_job
   ADD COLUMN IF NOT EXISTS created_time TIMESTAMP WITHOUT TIME ZONE,
   ADD COLUMN IF NOT EXISTS completed_time TIMESTAMP WITHOUT TIME ZONE,
   ADD COLUMN IF NOT EXISTS create_date TIMESTAMP WITHOUT TIME ZONE,
   ADD COLUMN IF NOT EXISTS modify_date TIMESTAMP WITHOUT TIME ZONE;
ALTER TABLE printing_job
   ALTER COLUMN create_date SET DEFAULT (now() AT TIME ZONE 'UTC'),
   ALTER COLUMN modify_date SET DEFAULT (now() AT TIME ZONE 'UTC');
CREATE OR REPLACE FUNCTION printing_job_times() RETURNS trigger LANGUAGE plpgsql AS
$$
BEGIN
   IF current_setting('printing.backfill', true) = 'on' THEN
      RETURN NEW;
   END IF;
   IF TG_OP = 'INSERT' THEN
      IF NEW.created_time IS NULL THEN NEW.created_time := printing_instant(NEW.created_at); END IF;
      IF NEW.completed_time IS NULL THEN NEW.completed_time := printing_instant(NEW.completed_at); END IF;
      -- this version dates a new row by this very instant; a row of the previous version has the database's default instead
      IF NEW.created_time IS NOT NULL AND NEW.create_date IS DISTINCT FROM NEW.created_time THEN
         NEW.create_date := NEW.created_time;
         NEW.modify_date := NEW.created_time;
      END IF;
      RETURN NEW;
   END IF;
   IF NEW.created_at IS DISTINCT FROM OLD.created_at AND NEW.created_time IS NOT DISTINCT FROM OLD.created_time THEN NEW.created_time := printing_instant(NEW.created_at); END IF;
   IF NEW.completed_at IS DISTINCT FROM OLD.completed_at AND NEW.completed_time IS NOT DISTINCT FROM OLD.completed_time THEN NEW.completed_time := printing_instant(NEW.completed_at); END IF;
   IF NEW.modify_date IS NOT DISTINCT FROM OLD.modify_date THEN NEW.modify_date := now() AT TIME ZONE 'UTC'; END IF;
   IF NEW.modify_date < NEW.create_date THEN NEW.modify_date := NEW.create_date; END IF;
   RETURN NEW;
END
$$;
DROP TRIGGER IF EXISTS printing_job_times ON printing_job;
CREATE TRIGGER printing_job_times BEFORE INSERT OR UPDATE ON printing_job FOR EACH ROW EXECUTE FUNCTION printing_job_times();
COMMIT;

CALL printing_backfill('printing_job', 'id',
   $s$created_time = COALESCE(created_time, printing_instant(created_at)),
      completed_time = COALESCE(completed_time, printing_instant(completed_at)),
      create_date = COALESCE(create_date, created_time, printing_instant(created_at), LEAST(modify_date, now() AT TIME ZONE 'UTC')),
      modify_date = COALESCE(modify_date, created_time, printing_instant(created_at), now() AT TIME ZONE 'UTC')$s$,
   $s$create_date IS NULL OR modify_date IS NULL OR (created_time IS NULL AND created_at IS NOT NULL) OR (completed_time IS NULL AND completed_at IS NOT NULL)$s$);

-- step 5: printing_event (created_at). LARGE: several rows for every job. --------------------------------------------
-- An event is written once and never changed, so its two dates are its creation time. event_json, which a retained
-- acceptance is verified against, is not touched.

BEGIN;
ALTER TABLE printing_event
   ADD COLUMN IF NOT EXISTS created_time TIMESTAMP WITHOUT TIME ZONE,
   ADD COLUMN IF NOT EXISTS create_date TIMESTAMP WITHOUT TIME ZONE,
   ADD COLUMN IF NOT EXISTS modify_date TIMESTAMP WITHOUT TIME ZONE;
ALTER TABLE printing_event
   ALTER COLUMN create_date SET DEFAULT (now() AT TIME ZONE 'UTC'),
   ALTER COLUMN modify_date SET DEFAULT (now() AT TIME ZONE 'UTC');
CREATE OR REPLACE FUNCTION printing_event_times() RETURNS trigger LANGUAGE plpgsql AS
$$
BEGIN
   IF current_setting('printing.backfill', true) = 'on' THEN
      RETURN NEW;
   END IF;
   IF TG_OP = 'INSERT' THEN
      IF NEW.created_time IS NULL THEN NEW.created_time := printing_instant(NEW.created_at); END IF;
      -- this version dates a new row by this very instant; a row of the previous version has the database's default instead
      IF NEW.created_time IS NOT NULL AND NEW.create_date IS DISTINCT FROM NEW.created_time THEN
         NEW.create_date := NEW.created_time;
         NEW.modify_date := NEW.created_time;
      END IF;
      RETURN NEW;
   END IF;
   IF NEW.created_at IS DISTINCT FROM OLD.created_at AND NEW.created_time IS NOT DISTINCT FROM OLD.created_time THEN NEW.created_time := printing_instant(NEW.created_at); END IF;
   RETURN NEW;
END
$$;
DROP TRIGGER IF EXISTS printing_event_times ON printing_event;
CREATE TRIGGER printing_event_times BEFORE INSERT OR UPDATE ON printing_event FOR EACH ROW EXECUTE FUNCTION printing_event_times();
COMMIT;

CALL printing_backfill('printing_event', 'id',
   $s$created_time = COALESCE(created_time, printing_instant(created_at)),
      create_date = COALESCE(create_date, created_time, printing_instant(created_at), LEAST(modify_date, now() AT TIME ZONE 'UTC')),
      modify_date = COALESCE(modify_date, created_time, printing_instant(created_at), now() AT TIME ZONE 'UTC')$s$,
   $s$create_date IS NULL OR modify_date IS NULL OR (created_time IS NULL AND created_at IS NOT NULL)$s$);

-- step 6: printing_device_command (created_at, expires_at) ---------------------------------------------------------

BEGIN;
ALTER TABLE printing_device_command
   ADD COLUMN IF NOT EXISTS created_time TIMESTAMP WITHOUT TIME ZONE,
   ADD COLUMN IF NOT EXISTS expires_time TIMESTAMP WITHOUT TIME ZONE,
   ADD COLUMN IF NOT EXISTS create_date TIMESTAMP WITHOUT TIME ZONE,
   ADD COLUMN IF NOT EXISTS modify_date TIMESTAMP WITHOUT TIME ZONE;
ALTER TABLE printing_device_command
   ALTER COLUMN create_date SET DEFAULT (now() AT TIME ZONE 'UTC'),
   ALTER COLUMN modify_date SET DEFAULT (now() AT TIME ZONE 'UTC');
CREATE OR REPLACE FUNCTION printing_device_command_times() RETURNS trigger LANGUAGE plpgsql AS
$$
BEGIN
   IF current_setting('printing.backfill', true) = 'on' THEN
      RETURN NEW;
   END IF;
   IF TG_OP = 'INSERT' THEN
      IF NEW.created_time IS NULL THEN NEW.created_time := printing_instant(NEW.created_at); END IF;
      IF NEW.expires_time IS NULL THEN NEW.expires_time := printing_instant(NEW.expires_at); END IF;
      -- this version dates a new row by this very instant; a row of the previous version has the database's default instead
      IF NEW.created_time IS NOT NULL AND NEW.create_date IS DISTINCT FROM NEW.created_time THEN
         NEW.create_date := NEW.created_time;
         NEW.modify_date := NEW.created_time;
      END IF;
      RETURN NEW;
   END IF;
   IF NEW.created_at IS DISTINCT FROM OLD.created_at AND NEW.created_time IS NOT DISTINCT FROM OLD.created_time THEN NEW.created_time := printing_instant(NEW.created_at); END IF;
   IF NEW.expires_at IS DISTINCT FROM OLD.expires_at AND NEW.expires_time IS NOT DISTINCT FROM OLD.expires_time THEN NEW.expires_time := printing_instant(NEW.expires_at); END IF;
   IF NEW.modify_date IS NOT DISTINCT FROM OLD.modify_date THEN NEW.modify_date := now() AT TIME ZONE 'UTC'; END IF;
   IF NEW.modify_date < NEW.create_date THEN NEW.modify_date := NEW.create_date; END IF;
   RETURN NEW;
END
$$;
DROP TRIGGER IF EXISTS printing_device_command_times ON printing_device_command;
CREATE TRIGGER printing_device_command_times BEFORE INSERT OR UPDATE ON printing_device_command FOR EACH ROW EXECUTE FUNCTION printing_device_command_times();
COMMIT;

CALL printing_backfill('printing_device_command', 'id',
   $s$created_time = COALESCE(created_time, printing_instant(created_at)),
      expires_time = COALESCE(expires_time, printing_instant(expires_at)),
      create_date = COALESCE(create_date, created_time, printing_instant(created_at), LEAST(modify_date, now() AT TIME ZONE 'UTC')),
      modify_date = COALESCE(modify_date, created_time, printing_instant(created_at), now() AT TIME ZONE 'UTC')$s$,
   $s$create_date IS NULL OR modify_date IS NULL OR (created_time IS NULL AND created_at IS NOT NULL) OR (expires_time IS NULL AND expires_at IS NOT NULL)$s$);

-- step 7: printing_document_orphan (created_at) -----------------------------------------------------------------------

BEGIN;
ALTER TABLE printing_document_orphan
   ADD COLUMN IF NOT EXISTS created_time TIMESTAMP WITHOUT TIME ZONE,
   ADD COLUMN IF NOT EXISTS create_date TIMESTAMP WITHOUT TIME ZONE,
   ADD COLUMN IF NOT EXISTS modify_date TIMESTAMP WITHOUT TIME ZONE;
ALTER TABLE printing_document_orphan
   ALTER COLUMN create_date SET DEFAULT (now() AT TIME ZONE 'UTC'),
   ALTER COLUMN modify_date SET DEFAULT (now() AT TIME ZONE 'UTC');
CREATE OR REPLACE FUNCTION printing_document_orphan_times() RETURNS trigger LANGUAGE plpgsql AS
$$
BEGIN
   IF current_setting('printing.backfill', true) = 'on' THEN
      RETURN NEW;
   END IF;
   IF TG_OP = 'INSERT' THEN
      IF NEW.created_time IS NULL THEN NEW.created_time := printing_instant(NEW.created_at); END IF;
      -- this version dates a new row by this very instant; a row of the previous version has the database's default instead
      IF NEW.created_time IS NOT NULL AND NEW.create_date IS DISTINCT FROM NEW.created_time THEN
         NEW.create_date := NEW.created_time;
         NEW.modify_date := NEW.created_time;
      END IF;
      RETURN NEW;
   END IF;
   IF NEW.created_at IS DISTINCT FROM OLD.created_at AND NEW.created_time IS NOT DISTINCT FROM OLD.created_time THEN NEW.created_time := printing_instant(NEW.created_at); END IF;
   IF NEW.modify_date IS NOT DISTINCT FROM OLD.modify_date THEN NEW.modify_date := now() AT TIME ZONE 'UTC'; END IF;
   IF NEW.modify_date < NEW.create_date THEN NEW.modify_date := NEW.create_date; END IF;
   RETURN NEW;
END
$$;
DROP TRIGGER IF EXISTS printing_document_orphan_times ON printing_document_orphan;
CREATE TRIGGER printing_document_orphan_times BEFORE INSERT OR UPDATE ON printing_document_orphan FOR EACH ROW EXECUTE FUNCTION printing_document_orphan_times();
COMMIT;

CALL printing_backfill('printing_document_orphan', 'id',
   $s$created_time = COALESCE(created_time, printing_instant(created_at)),
      create_date = COALESCE(create_date, created_time, printing_instant(created_at), LEAST(modify_date, now() AT TIME ZONE 'UTC')),
      modify_date = COALESCE(modify_date, created_time, printing_instant(created_at), now() AT TIME ZONE 'UTC')$s$,
   $s$create_date IS NULL OR modify_date IS NULL OR (created_time IS NULL AND created_at IS NOT NULL)$s$);

-- step 8: printing_admission_event (created_at) -----------------------------------------------------------------------
-- An admission is written once and never changed. The previous version inserts into this table without naming its
-- columns (INSERT ... VALUES of four values, INSERT ... SELECT of four columns): PostgreSQL fills the first four
-- columns and gives the rest their defaults, so the new columns must stay the LAST columns of the table, as ADD COLUMN
-- leaves them.

BEGIN;
ALTER TABLE printing_admission_event
   ADD COLUMN IF NOT EXISTS created_time TIMESTAMP WITHOUT TIME ZONE,
   ADD COLUMN IF NOT EXISTS create_date TIMESTAMP WITHOUT TIME ZONE,
   ADD COLUMN IF NOT EXISTS modify_date TIMESTAMP WITHOUT TIME ZONE;
ALTER TABLE printing_admission_event
   ALTER COLUMN create_date SET DEFAULT (now() AT TIME ZONE 'UTC'),
   ALTER COLUMN modify_date SET DEFAULT (now() AT TIME ZONE 'UTC');
CREATE OR REPLACE FUNCTION printing_admission_event_times() RETURNS trigger LANGUAGE plpgsql AS
$$
BEGIN
   IF current_setting('printing.backfill', true) = 'on' THEN
      RETURN NEW;
   END IF;
   IF TG_OP = 'INSERT' THEN
      IF NEW.created_time IS NULL THEN NEW.created_time := printing_instant(NEW.created_at); END IF;
      -- this version dates a new row by this very instant; a row of the previous version has the database's default instead
      IF NEW.created_time IS NOT NULL AND NEW.create_date IS DISTINCT FROM NEW.created_time THEN
         NEW.create_date := NEW.created_time;
         NEW.modify_date := NEW.created_time;
      END IF;
      RETURN NEW;
   END IF;
   IF NEW.created_at IS DISTINCT FROM OLD.created_at AND NEW.created_time IS NOT DISTINCT FROM OLD.created_time THEN NEW.created_time := printing_instant(NEW.created_at); END IF;
   RETURN NEW;
END
$$;
DROP TRIGGER IF EXISTS printing_admission_event_times ON printing_admission_event;
CREATE TRIGGER printing_admission_event_times BEFORE INSERT OR UPDATE ON printing_admission_event FOR EACH ROW EXECUTE FUNCTION printing_admission_event_times();
COMMIT;

CALL printing_backfill('printing_admission_event', 'id',
   $s$created_time = COALESCE(created_time, printing_instant(created_at)),
      create_date = COALESCE(create_date, created_time, printing_instant(created_at), LEAST(modify_date, now() AT TIME ZONE 'UTC')),
      modify_date = COALESCE(modify_date, created_time, printing_instant(created_at), now() AT TIME ZONE 'UTC')$s$,
   $s$create_date IS NULL OR modify_date IS NULL OR (created_time IS NULL AND created_at IS NOT NULL)$s$);

-- step 9: printing_settings (last_run_at, lease_expires_at) ----------------------------------------------------------

BEGIN;
ALTER TABLE printing_settings
   ADD COLUMN IF NOT EXISTS last_run_time TIMESTAMP WITHOUT TIME ZONE,
   ADD COLUMN IF NOT EXISTS lease_expires_time TIMESTAMP WITHOUT TIME ZONE,
   ADD COLUMN IF NOT EXISTS create_date TIMESTAMP WITHOUT TIME ZONE,
   ADD COLUMN IF NOT EXISTS modify_date TIMESTAMP WITHOUT TIME ZONE;
ALTER TABLE printing_settings
   ALTER COLUMN create_date SET DEFAULT (now() AT TIME ZONE 'UTC'),
   ALTER COLUMN modify_date SET DEFAULT (now() AT TIME ZONE 'UTC');
CREATE OR REPLACE FUNCTION printing_settings_times() RETURNS trigger LANGUAGE plpgsql AS
$$
BEGIN
   IF current_setting('printing.backfill', true) = 'on' THEN
      RETURN NEW;
   END IF;
   IF TG_OP = 'INSERT' THEN
      IF NEW.last_run_time IS NULL THEN NEW.last_run_time := printing_instant(NEW.last_run_at); END IF;
      IF NEW.lease_expires_time IS NULL THEN NEW.lease_expires_time := printing_instant(NEW.lease_expires_at); END IF;
      RETURN NEW;
   END IF;
   IF NEW.last_run_at IS DISTINCT FROM OLD.last_run_at AND NEW.last_run_time IS NOT DISTINCT FROM OLD.last_run_time THEN NEW.last_run_time := printing_instant(NEW.last_run_at); END IF;
   IF NEW.lease_expires_at IS DISTINCT FROM OLD.lease_expires_at AND NEW.lease_expires_time IS NOT DISTINCT FROM OLD.lease_expires_time THEN NEW.lease_expires_time := printing_instant(NEW.lease_expires_at); END IF;
   IF NEW.modify_date IS NOT DISTINCT FROM OLD.modify_date THEN NEW.modify_date := now() AT TIME ZONE 'UTC'; END IF;
   IF NEW.modify_date < NEW.create_date THEN NEW.modify_date := NEW.create_date; END IF;
   RETURN NEW;
END
$$;
DROP TRIGGER IF EXISTS printing_settings_times ON printing_settings;
CREATE TRIGGER printing_settings_times BEFORE INSERT OR UPDATE ON printing_settings FOR EACH ROW EXECUTE FUNCTION printing_settings_times();
COMMIT;

CALL printing_backfill('printing_settings', 'tenant_id',
   $s$last_run_time = COALESCE(last_run_time, printing_instant(last_run_at)),
      lease_expires_time = COALESCE(lease_expires_time, printing_instant(lease_expires_at)),
      create_date = COALESCE(create_date, LEAST(modify_date, now() AT TIME ZONE 'UTC')),
      modify_date = COALESCE(modify_date, now() AT TIME ZONE 'UTC')$s$,
   $s$create_date IS NULL OR modify_date IS NULL OR (last_run_time IS NULL AND last_run_at IS NOT NULL) OR (lease_expires_time IS NULL AND lease_expires_at IS NOT NULL)$s$);

-- step 10: printing_resource_usage (no time kept as text; one row for the tenant and one for each station) ------------
-- The previous version inserts into this table without naming its columns too: the new columns stay the last ones.

BEGIN;
ALTER TABLE printing_resource_usage
   ADD COLUMN IF NOT EXISTS create_date TIMESTAMP WITHOUT TIME ZONE,
   ADD COLUMN IF NOT EXISTS modify_date TIMESTAMP WITHOUT TIME ZONE;
ALTER TABLE printing_resource_usage
   ALTER COLUMN create_date SET DEFAULT (now() AT TIME ZONE 'UTC'),
   ALTER COLUMN modify_date SET DEFAULT (now() AT TIME ZONE 'UTC');
DROP TRIGGER IF EXISTS printing_resource_usage_modified ON printing_resource_usage;
CREATE TRIGGER printing_resource_usage_modified BEFORE UPDATE ON printing_resource_usage FOR EACH ROW EXECUTE FUNCTION printing_modified();
COMMIT;

BEGIN;
SELECT set_config('printing.backfill', 'on', true);
UPDATE printing_resource_usage
   SET create_date = COALESCE(create_date, LEAST(modify_date, now() AT TIME ZONE 'UTC')), modify_date = COALESCE(modify_date, now() AT TIME ZONE 'UTC')
 WHERE create_date IS NULL OR modify_date IS NULL;
COMMIT;

-- step 11: printing_deletion (deleted_time is already a date-time; a deletion is written once and never changed) -----

BEGIN;
ALTER TABLE printing_deletion
   ADD COLUMN IF NOT EXISTS create_date TIMESTAMP WITHOUT TIME ZONE,
   ADD COLUMN IF NOT EXISTS modify_date TIMESTAMP WITHOUT TIME ZONE;
ALTER TABLE printing_deletion
   ALTER COLUMN create_date SET DEFAULT (now() AT TIME ZONE 'UTC'),
   ALTER COLUMN modify_date SET DEFAULT (now() AT TIME ZONE 'UTC');
COMMIT;

UPDATE printing_deletion
   SET create_date = COALESCE(create_date, deleted_time), modify_date = COALESCE(modify_date, deleted_time)
 WHERE create_date IS NULL OR modify_date IS NULL;

-- step 12: indexes for the date-time comparisons -------------------------------------------------------------------
-- Each stands beside the index on the text column it replaces, which stays for the previous version:
--   printing_job_dispatch_time_idx              beside printing_job_dispatch_idx (tenant_id, device_id, status, created_at, id): the queue of a station
--   printing_job_created_time_idx               beside printing_job_history_idx (tenant_id, created_at, id): job history; exists since 1.2.0-RC.1
--   printing_job_retention_completed_time_idx   beside printing_job_retention_completed_idx (..., completed_at, id): retention
--   printing_orphan_tenant_time_idx             beside printing_orphan_tenant_idx (tenant_id, created_at, id): cleanup of abandoned uploads
--   printing_device_tenant_time_idx             beside printing_device_tenant_idx (tenant_id, last_seen_at): stations by last contact
--   printing_command_owner_time_idx             beside printing_command_owner_idx (tenant_id, device_id, created_at, id): command history
--   printing_command_pending_time_idx           beside printing_command_pending_idx (tenant_id, device_id, status, expires_at): command expiry
--   printing_admission_tenant_created_idx       beside printing_admission_tenant_time_idx (tenant_id, created_at): hourly limit of a tenant
--   printing_admission_device_created_idx       beside printing_admission_device_time_idx (tenant_id, device_id, created_at): hourly limit of a station
-- A valid index of the name is kept (IF NOT EXISTS): running this step again, also after the version is deployed, drops
-- nothing a query is using. A concurrent build that was stopped leaves its index behind INVALID; IF NOT EXISTS would
-- keep that too, so exactly those are dropped first, by the catalog's own word (pg_index.indisvalid). DROP INDEX
-- CONCURRENTLY cannot be made conditional in plain SQL, so the block uses a plain DROP INDEX: it needs the table for
-- an instant, and no query can be using an invalid index. lock_timeout (still set) makes it give up after five
-- seconds rather than queue behind a long-running reader; run the step again then.

DO
$$
DECLARE
   broken regclass;
BEGIN
   FOR broken IN
      SELECT i.indexrelid::regclass
        FROM pg_index i
        JOIN pg_class c ON c.oid = i.indexrelid
       WHERE NOT i.indisvalid
         AND i.indrelid IN ('printing_job'::regclass, 'printing_document_orphan'::regclass, 'printing_device'::regclass,
                            'printing_device_command'::regclass, 'printing_admission_event'::regclass)
         AND c.relname IN ('printing_job_dispatch_time_idx', 'printing_job_created_time_idx', 'printing_job_retention_completed_time_idx',
                           'printing_orphan_tenant_time_idx', 'printing_device_tenant_time_idx', 'printing_command_owner_time_idx',
                           'printing_command_pending_time_idx', 'printing_admission_tenant_created_idx', 'printing_admission_device_created_idx')
   LOOP
      EXECUTE format('DROP INDEX %s', broken);
   END LOOP;
END
$$;

-- No lock_timeout for the builds: a concurrent build waits for the transactions that were open when it started and
-- blocks nobody.
RESET lock_timeout;
CREATE INDEX CONCURRENTLY IF NOT EXISTS printing_job_dispatch_time_idx ON printing_job (tenant_id, device_id, status, created_time, id);
CREATE INDEX CONCURRENTLY IF NOT EXISTS printing_job_created_time_idx ON printing_job (tenant_id, created_time, id);
CREATE INDEX CONCURRENTLY IF NOT EXISTS printing_job_retention_completed_time_idx ON printing_job (tenant_id, content_available, status, completed_time, id);
CREATE INDEX CONCURRENTLY IF NOT EXISTS printing_orphan_tenant_time_idx ON printing_document_orphan (tenant_id, created_time, id);
CREATE INDEX CONCURRENTLY IF NOT EXISTS printing_device_tenant_time_idx ON printing_device (tenant_id, last_seen_time);
CREATE INDEX CONCURRENTLY IF NOT EXISTS printing_command_owner_time_idx ON printing_device_command (tenant_id, device_id, created_time, id);
CREATE INDEX CONCURRENTLY IF NOT EXISTS printing_command_pending_time_idx ON printing_device_command (tenant_id, device_id, status, expires_time);
CREATE INDEX CONCURRENTLY IF NOT EXISTS printing_admission_tenant_created_idx ON printing_admission_event (tenant_id, created_time);
CREATE INDEX CONCURRENTLY IF NOT EXISTS printing_admission_device_created_idx ON printing_admission_event (tenant_id, device_id, created_time);

-- step 13: report ------------------------------------------------------------------------------------------------------
-- Texts that are not a time, by column (their date-time is NULL). Expect no rows. Counts only, never a value.

SELECT 'printing_enrollment.expires_at' AS text_column, count(*) AS not_a_time FROM printing_enrollment WHERE expires_at IS NOT NULL AND expires_time IS NULL HAVING count(*) > 0
UNION ALL SELECT 'printing_device.last_seen_at', count(*) FROM printing_device WHERE last_seen_at IS NOT NULL AND last_seen_time IS NULL HAVING count(*) > 0
UNION ALL SELECT 'printing_device.control_last_poll_at', count(*) FROM printing_device WHERE control_last_poll_at IS NOT NULL AND control_last_poll_time IS NULL HAVING count(*) > 0
UNION ALL SELECT 'printing_device.revoked_at', count(*) FROM printing_device WHERE revoked_at IS NOT NULL AND revoked_time IS NULL HAVING count(*) > 0
UNION ALL SELECT 'printing_device.removed_at', count(*) FROM printing_device WHERE removed_at IS NOT NULL AND removed_time IS NULL HAVING count(*) > 0
UNION ALL SELECT 'printing_printer.last_seen_at', count(*) FROM printing_printer WHERE last_seen_at IS NOT NULL AND last_seen_time IS NULL HAVING count(*) > 0
UNION ALL SELECT 'printing_printer.removed_at', count(*) FROM printing_printer WHERE removed_at IS NOT NULL AND removed_time IS NULL HAVING count(*) > 0
UNION ALL SELECT 'printing_job.created_at', count(*) FROM printing_job WHERE created_at IS NOT NULL AND created_time IS NULL HAVING count(*) > 0
UNION ALL SELECT 'printing_job.completed_at', count(*) FROM printing_job WHERE completed_at IS NOT NULL AND completed_time IS NULL HAVING count(*) > 0
UNION ALL SELECT 'printing_event.created_at', count(*) FROM printing_event WHERE created_at IS NOT NULL AND created_time IS NULL HAVING count(*) > 0
UNION ALL SELECT 'printing_device_command.created_at', count(*) FROM printing_device_command WHERE created_at IS NOT NULL AND created_time IS NULL HAVING count(*) > 0
UNION ALL SELECT 'printing_device_command.expires_at', count(*) FROM printing_device_command WHERE expires_at IS NOT NULL AND expires_time IS NULL HAVING count(*) > 0
UNION ALL SELECT 'printing_document_orphan.created_at', count(*) FROM printing_document_orphan WHERE created_at IS NOT NULL AND created_time IS NULL HAVING count(*) > 0
UNION ALL SELECT 'printing_admission_event.created_at', count(*) FROM printing_admission_event WHERE created_at IS NOT NULL AND created_time IS NULL HAVING count(*) > 0
UNION ALL SELECT 'printing_settings.last_run_at', count(*) FROM printing_settings WHERE last_run_at IS NOT NULL AND last_run_time IS NULL HAVING count(*) > 0
UNION ALL SELECT 'printing_settings.lease_expires_at', count(*) FROM printing_settings WHERE lease_expires_at IS NOT NULL AND lease_expires_time IS NULL HAVING count(*) > 0;
