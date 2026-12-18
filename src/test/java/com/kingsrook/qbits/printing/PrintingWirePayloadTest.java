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


import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.util.Base64;
import java.util.List;
import java.util.TreeSet;
import java.util.UUID;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertEquals;


/*******************************************************************************
 ** What a print station and a management client receive, to the character.
 **
 ** The rows are written the way the released versions wrote them: every time as
 ** ISO-8601 text, at the precisions a clock produces (whole seconds, three, six
 ** and nine digits). The payloads the service answers with are compared, as
 ** canonical JSON, with a recorded answer. The recorded answer does not depend
 ** on how the service stores or compares time, so this test passes unchanged on
 ** a version that kept time as text only and on one that compares date-times.
 **
 ** Every time a payload carries is given nine digits in at least one row: the
 ** creation of a job (also inside the history cursor), the last contact of a
 ** station and of a printer, the last control poll, creation and expiry of a
 ** command, the last cleanup run, the acceptance of a retained job and the
 ** recording of a device observation. A date-time column holds six, so an
 ** answer that is produced from one instead of from the text fails here.
 *******************************************************************************/
class PrintingWirePayloadTest
{
   private static final String RETAINED = RetainedPrintFacade.key("request-r");

   private static final String EXPECTED = """
      {
        "acceptance": {
          "acceptedAt": "2026-03-04T05:06:10.000001234Z",
          "acceptedEventId": "accepted-r",
          "binding": {
            "actorId": "actor-1",
            "deviceId": "<station>",
            "options": {
              "copies": 1,
              "scale": "ACTUAL_SIZE"
            },
            "printerId": "labels",
            "printerRecordId": "<printer>",
            "requestId": "request-r",
            "source": {
              "mediaType": "application/vnd.zebra-zpl",
              "sha256": "ed8e714af3487078dad40759796e3ef97afc4585bce78a8c65741604100c436a",
              "sizeBytes": 6
            },
            "tenantId": "tenant-a",
            "title": "retained"
          },
          "jobId": "00000000-0000-4000-8000-000000000004"
        },
        "byKey": {
          "contentLength": 6,
          "contentSha256": "ed8e714af3487078dad40759796e3ef97afc4585bce78a8c65741604100c436a",
          "createdAt": "2026-03-04T05:06:08.500Z",
          "deviceId": "<station>",
          "format": "ZPL",
          "jobId": "00000000-0000-4000-8000-000000000002",
          "message": "",
          "options": {
            "copies": 1,
            "scale": "ACTUAL_SIZE"
          },
          "printerId": "labels",
          "spoolerJobId": "",
          "status": "QUEUED",
          "title": "second"
        },
        "claim": {
          "job": {
            "contentLength": 6,
            "contentSha256": "ed8e714af3487078dad40759796e3ef97afc4585bce78a8c65741604100c436a",
            "createdAt": "2026-03-04T05:06:07Z",
            "deviceId": "<station>",
            "format": "ZPL",
            "jobId": "00000000-0000-4000-8000-000000000001",
            "message": "",
            "options": {
              "copies": 1,
              "scale": "ACTUAL_SIZE"
            },
            "printerId": "labels",
            "spoolerJobId": "",
            "status": "CLAIMED",
            "title": "first"
          }
        },
        "command": {
          "action": "REFRESH_INVENTORY",
          "commandId": "00000000-0000-4000-8000-00000000000b",
          "createdAt": "2026-03-04T05:07:01Z",
          "deviceId": "<station>",
          "expiresAt": "2001-01-01T00:00:00.000000001Z",
          "issuedAt": "2026-03-04T05:07:01Z",
          "requestId": "request-b",
          "status": "EXPIRED"
        },
        "commandAfterPoll": {
          "action": "REFRESH_INVENTORY",
          "commandId": "00000000-0000-4000-8000-00000000000b",
          "createdAt": "2026-03-04T05:07:01Z",
          "deviceId": "<station>",
          "expiresAt": "2001-01-01T00:00:00.000000001Z",
          "issuedAt": "2026-03-04T05:07:01Z",
          "requestId": "request-b",
          "status": "EXPIRED"
        },
        "commands": {
          "commands": [
            {
              "action": "REFRESH_INVENTORY",
              "commandId": "00000000-0000-4000-8000-00000000000c",
              "createdAt": "2026-03-04T05:07:02.123456789Z",
              "deviceId": "<station>",
              "expiresAt": "2026-03-04T05:22:02.123456789Z",
              "issuedAt": "2026-03-04T05:07:02.123456789Z",
              "receipt": {
                "completedAt": "2026-03-04T05:07:03.250Z",
                "outcome": "INVENTORY_REFRESHED",
                "receiptId": "receipt-c"
              },
              "requestId": "request-c",
              "status": "SUCCEEDED"
            },
            {
              "action": "REFRESH_INVENTORY",
              "commandId": "00000000-0000-4000-8000-00000000000b",
              "createdAt": "2026-03-04T05:07:01Z",
              "deviceId": "<station>",
              "expiresAt": "2001-01-01T00:00:00.000000001Z",
              "issuedAt": "2026-03-04T05:07:01Z",
              "requestId": "request-b",
              "status": "EXPIRED"
            }
          ],
          "nextCursor": "00000000-0000-4000-8000-00000000000b"
        },
        "commandsNext": {
          "commands": [
            {
              "action": "REFRESH_INVENTORY",
              "commandId": "00000000-0000-4000-8000-00000000000a",
              "createdAt": "2026-03-04T05:07:00.500Z",
              "deviceId": "<station>",
              "expiresAt": "2999-01-01T00:00:00Z",
              "issuedAt": "2026-03-04T05:07:00.500Z",
              "requestId": "request-a",
              "status": "PENDING"
            }
          ],
          "nextCursor": null
        },
        "devices": [
          {
            "agentVersion": "test",
            "computerName": "station",
            "control": {
              "capabilities": [
                "REFRESH_INVENTORY"
              ],
              "desiredState": {
                "connectionState": "CONNECTED",
                "dispatchPaused": false,
                "revision": 0
              },
              "lastAppliedRevision": 0,
              "lastPollAt": "2026-03-04T05:06:08.000000009Z",
              "supported": true
            },
            "deviceId": "<station>",
            "deviceName": "station",
            "enabled": true,
            "facilityId": "warehouse",
            "lastSeenAt": "2026-03-04T05:06:07.123456789Z",
            "profile": {
              "description": "",
              "location": "",
              "name": ""
            }
          }
        ],
        "history": {
          "jobs": [
            {
              "contentLength": 6,
              "contentSha256": "ed8e714af3487078dad40759796e3ef97afc4585bce78a8c65741604100c436a",
              "createdAt": "2026-03-04T05:06:10.000001Z",
              "deviceId": "<station>",
              "format": "ZPL",
              "jobId": "00000000-0000-4000-8000-000000000004",
              "message": "",
              "options": {
                "copies": 1,
                "scale": "ACTUAL_SIZE"
              },
              "printerId": "labels",
              "spoolerJobId": "",
              "status": "QUEUED",
              "title": "retained"
            },
            {
              "contentLength": 6,
              "contentSha256": "ed8e714af3487078dad40759796e3ef97afc4585bce78a8c65741604100c436a",
              "createdAt": "2026-03-04T05:06:09.123456789Z",
              "deviceId": "<station>",
              "format": "ZPL",
              "jobId": "00000000-0000-4000-8000-000000000003",
              "message": "",
              "options": {
                "copies": 1,
                "scale": "ACTUAL_SIZE"
              },
              "printerId": "labels",
              "spoolerJobId": "",
              "status": "QUEUED",
              "title": "third"
            }
          ],
          "nextCursor": "eyJjcmVhdGVkQXQiOiIyMDI2LTAzLTA0VDA1OjA2OjA5LjEyMzQ1Njc4OVoiLCJqb2JJZCI6IjAwMDAwMDAwLTAwMDAtNDAwMC04MDAwLTAwMDAwMDAwMDAwMyJ9"
        },
        "historyCursor": {
          "createdAt": "2026-03-04T05:06:09.123456789Z",
          "jobId": "00000000-0000-4000-8000-000000000003"
        },
        "historyNext": {
          "jobs": [
            {
              "contentLength": 6,
              "contentSha256": "ed8e714af3487078dad40759796e3ef97afc4585bce78a8c65741604100c436a",
              "createdAt": "2026-03-04T05:06:08.500Z",
              "deviceId": "<station>",
              "format": "ZPL",
              "jobId": "00000000-0000-4000-8000-000000000002",
              "message": "",
              "options": {
                "copies": 1,
                "scale": "ACTUAL_SIZE"
              },
              "printerId": "labels",
              "spoolerJobId": "",
              "status": "QUEUED",
              "title": "second"
            },
            {
              "contentLength": 6,
              "contentSha256": "ed8e714af3487078dad40759796e3ef97afc4585bce78a8c65741604100c436a",
              "createdAt": "2026-03-04T05:06:07Z",
              "deviceId": "<station>",
              "format": "ZPL",
              "jobId": "00000000-0000-4000-8000-000000000001",
              "message": "",
              "options": {
                "copies": 1,
                "scale": "ACTUAL_SIZE"
              },
              "printerId": "labels",
              "spoolerJobId": "",
              "status": "QUEUED",
              "title": "first"
            }
          ],
          "nextCursor": null
        },
        "job": {
          "contentLength": 6,
          "contentSha256": "ed8e714af3487078dad40759796e3ef97afc4585bce78a8c65741604100c436a",
          "createdAt": "2026-03-04T05:06:09.123456789Z",
          "deviceId": "<station>",
          "format": "ZPL",
          "jobId": "00000000-0000-4000-8000-000000000003",
          "message": "",
          "options": {
            "copies": 1,
            "scale": "ACTUAL_SIZE"
          },
          "printerId": "labels",
          "spoolerJobId": "",
          "status": "QUEUED",
          "title": "third"
        },
        "observation": {
          "acceptance": {
            "acceptedAt": "2026-03-04T05:06:10.000001234Z",
            "acceptedEventId": "accepted-r",
            "binding": {
              "actorId": "actor-1",
              "deviceId": "<station>",
              "options": {
                "copies": 1,
                "scale": "ACTUAL_SIZE"
              },
              "printerId": "labels",
              "printerRecordId": "<printer>",
              "requestId": "request-r",
              "source": {
                "mediaType": "application/vnd.zebra-zpl",
                "sha256": "ed8e714af3487078dad40759796e3ef97afc4585bce78a8c65741604100c436a",
                "sizeBytes": 6
              },
              "tenantId": "tenant-a",
              "title": "retained"
            },
            "jobId": "00000000-0000-4000-8000-000000000004"
          },
          "recordedAt": "2026-03-04T05:06:11.987654321Z",
          "spoolerJobId": null,
          "state": "RECEIVED"
        },
        "poll": {
          "commands": [
            {
              "action": "REFRESH_INVENTORY",
              "commandId": "00000000-0000-4000-8000-00000000000a",
              "createdAt": "2026-03-04T05:07:00.500Z",
              "expiresAt": "2999-01-01T00:00:00Z",
              "requestId": "request-a"
            }
          ],
          "controlVersion": 1,
          "desiredState": {
            "connectionState": "CONNECTED",
            "dispatchPaused": false,
            "revision": 0
          },
          "pollIntervalSeconds": 5,
          "serverTime": "<now>"
        },
        "printers": [
          {
            "available": true,
            "description": "",
            "displayName": "",
            "driverName": "",
            "enabled": true,
            "formats": [
              "ZPL"
            ],
            "lastSeenAt": "2026-03-04T05:06:07.120456789Z",
            "location": "",
            "mediaProfiles": [],
            "name": "Labels",
            "portName": "",
            "printerId": "labels",
            "status": "READY"
          }
        ],
        "queued": [
          {
            "contentLength": 6,
            "contentSha256": "ed8e714af3487078dad40759796e3ef97afc4585bce78a8c65741604100c436a",
            "createdAt": "2026-03-04T05:06:07Z",
            "deviceId": "<station>",
            "format": "ZPL",
            "jobId": "00000000-0000-4000-8000-000000000001",
            "message": "",
            "options": {
              "copies": 1,
              "scale": "ACTUAL_SIZE"
            },
            "printerId": "labels",
            "spoolerJobId": "",
            "status": "QUEUED",
            "title": "first"
          },
          {
            "contentLength": 6,
            "contentSha256": "ed8e714af3487078dad40759796e3ef97afc4585bce78a8c65741604100c436a",
            "createdAt": "2026-03-04T05:06:08.500Z",
            "deviceId": "<station>",
            "format": "ZPL",
            "jobId": "00000000-0000-4000-8000-000000000002",
            "message": "",
            "options": {
              "copies": 1,
              "scale": "ACTUAL_SIZE"
            },
            "printerId": "labels",
            "spoolerJobId": "",
            "status": "QUEUED",
            "title": "second"
          },
          {
            "contentLength": 6,
            "contentSha256": "ed8e714af3487078dad40759796e3ef97afc4585bce78a8c65741604100c436a",
            "createdAt": "2026-03-04T05:06:09.123456789Z",
            "deviceId": "<station>",
            "format": "ZPL",
            "jobId": "00000000-0000-4000-8000-000000000003",
            "message": "",
            "options": {
              "copies": 1,
              "scale": "ACTUAL_SIZE"
            },
            "printerId": "labels",
            "spoolerJobId": "",
            "status": "QUEUED",
            "title": "third"
          },
          {
            "contentLength": 6,
            "contentSha256": "ed8e714af3487078dad40759796e3ef97afc4585bce78a8c65741604100c436a",
            "createdAt": "2026-03-04T05:06:10.000001Z",
            "deviceId": "<station>",
            "format": "ZPL",
            "jobId": "00000000-0000-4000-8000-000000000004",
            "message": "",
            "options": {
              "copies": 1,
              "scale": "ACTUAL_SIZE"
            },
            "printerId": "labels",
            "spoolerJobId": "",
            "status": "QUEUED",
            "title": "retained"
          }
        ],
        "retention": {
          "batchSize": 200,
          "days": 365,
          "eligibleBacklog": 0,
          "enabled": true,
          "lastRunAt": "2026-03-04T05:08:00.000000001Z",
          "lastRunCount": 3,
          "lastRunError": "",
          "storageMode": "LEGACY_DATABASE"
        }
      }
      """;



   /***************************************************************************
    ** Every payload that carries a time, from rows whose times are text.
    ***************************************************************************/
   @Test
   void payloadsCarryTheStoredTimesToTheCharacter() throws Exception
   {
      DriverDataSource source = new DriverDataSource("jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1", "sa", "");
      PrintingService service = new PrintingService(source, "tenant-a");
      service.initialize();
      String station = service.enroll(service.createEnrollment("warehouse", "station").put("deviceName", "station").put("agentVersion", "test")).getString("deviceId");
      service.inventory(station, new JSONArray().put(new JSONObject().put("printerId", "labels").put("name", "Labels").put("status", "READY").put("formats", new JSONArray(List.of("ZPL")))));
      service.enablePrinter(station, "labels", true);
      service.deviceControlPoll(station, poll());
      String printerRow;
      String seed = service.submit(new JSONObject().put("deviceId", station).put("printerId", "labels").put("title", "seed").put("format", "ZPL")
         .put("contentBase64", Base64.getEncoder().encodeToString("^XA^XZ".getBytes(StandardCharsets.UTF_8))).put("idempotencyKey", "seed")).getString("jobId");
      service.getRetentionSettings();
      try(Connection connection = source.getConnection())
      {
         // Jobs as a released version queued them: the creation time as text.
         String job = "INSERT INTO printing_job (id, tenant_id, device_id, printer_id, title, format, content_hash, content_base64, content_length, options_json, idempotency_key, created_at, status, printer_row_id) "
            + "SELECT ?, tenant_id, device_id, printer_id, ?, format, content_hash, content_base64, content_length, options_json, ?, ?, 'QUEUED', printer_row_id FROM printing_job WHERE id=?";
         PrintingService.update(connection, job, "00000000-0000-4000-8000-000000000001", "first", "key-1", "2026-03-04T05:06:07Z", seed);
         PrintingService.update(connection, job, "00000000-0000-4000-8000-000000000002", "second", "key-2", "2026-03-04T05:06:08.500Z", seed);
         PrintingService.update(connection, job, "00000000-0000-4000-8000-000000000003", "third", "key-3", "2026-03-04T05:06:09.123456789Z", seed);
         // A job accepted from a retained source, with its acceptance and one device observation, as a released version recorded them.
         JSONObject copied = PrintingService.query(connection, "SELECT content_hash, printer_row_id FROM printing_job WHERE id=?", seed).getFirst();
         printerRow = copied.getString("printer_row_id");
         PrintingService.update(connection, job, "00000000-0000-4000-8000-000000000004", "retained", RETAINED, "2026-03-04T05:06:10.000001Z", seed);
         JSONObject binding = new JSONObject().put("tenantId", "tenant-a").put("actorId", "actor-1").put("requestId", "request-r").put("deviceId", station).put("printerId", "labels")
            .put("printerRecordId", printerRow).put("title", "retained").put("options", new JSONObject().put("copies", 1).put("scale", "ACTUAL_SIZE"))
            .put("source", new JSONObject().put("sha256", copied.getString("content_hash")).put("sizeBytes", 6).put("mediaType", "application/vnd.zebra-zpl"));
         PrintingService.update(connection, "UPDATE printing_job SET retained_actor_id=?, retained_binding_json=?, accepted_event_id=? WHERE id=?", "actor-1", binding.toString(), "accepted-r", "00000000-0000-4000-8000-000000000004");
         String event = "INSERT INTO printing_event (id, job_id, status, event_json, created_at, event_origin) VALUES (?, ?, ?, ?, ?, ?)";
         PrintingService.update(connection, event, "accepted-r", "00000000-0000-4000-8000-000000000004", "QUEUED", "{\"type\":\"ACCEPTED\",\"origin\":\"SERVER_ACCEPTANCE\",\"status\":\"QUEUED\"}", "2026-03-04T05:06:10.000001234Z", "SERVER_ACCEPTANCE");
         PrintingService.update(connection, event, "observed-r", "00000000-0000-4000-8000-000000000004", "RECEIVED", "{\"eventId\":\"observed-r\",\"status\":\"RECEIVED\"}", "2026-03-04T05:06:11.987654321Z", "DEVICE_OBSERVATION");
         PrintingService.update(connection, "DELETE FROM printing_job WHERE id=?", seed);
         // Commands as a released version recorded them: one waiting, one whose time ran out, one answered.
         String command = "INSERT INTO printing_device_command (id,tenant_id,device_id,request_id,action,actor,request_json,status,created_at,expires_at,result_code,receipt_json) VALUES (?,?,?,?,?,?,?,?,?,?,?,?)";
         PrintingService.update(connection, command, "00000000-0000-4000-8000-00000000000a", "tenant-a", station, "request-a", "REFRESH_INVENTORY", "admin",
            "{\"requestId\":\"request-a\",\"issuedAt\":\"2026-03-04T05:07:00.500Z\",\"action\":\"REFRESH_INVENTORY\"}", "PENDING", "2026-03-04T05:07:00.500Z", "2999-01-01T00:00:00Z", null, null);
         PrintingService.update(connection, command, "00000000-0000-4000-8000-00000000000b", "tenant-a", station, "request-b", "REFRESH_INVENTORY", "admin",
            "{\"requestId\":\"request-b\",\"issuedAt\":\"2026-03-04T05:07:01Z\",\"action\":\"REFRESH_INVENTORY\"}", "PENDING", "2026-03-04T05:07:01Z", "2001-01-01T00:00:00.000000001Z", null, null);
         PrintingService.update(connection, command, "00000000-0000-4000-8000-00000000000c", "tenant-a", station, "request-c", "REFRESH_INVENTORY", "admin",
            "{\"requestId\":\"request-c\",\"issuedAt\":\"2026-03-04T05:07:02.123456789Z\",\"action\":\"REFRESH_INVENTORY\"}", "SUCCEEDED", "2026-03-04T05:07:02.123456789Z", "2026-03-04T05:22:02.123456789Z", null,
            "{\"receiptId\":\"receipt-c\",\"outcome\":\"INVENTORY_REFRESHED\",\"completedAt\":\"2026-03-04T05:07:03.250Z\"}");
         // The station, its printer and the cleanup as a released version last wrote them.
         PrintingService.update(connection, "UPDATE printing_device SET last_seen_at=?, control_last_poll_at=? WHERE id=?", "2026-03-04T05:06:07.123456789Z", "2026-03-04T05:06:08.000000009Z", station);
         PrintingService.update(connection, "UPDATE printing_printer SET last_seen_at=? WHERE device_id=?", "2026-03-04T05:06:07.120456789Z", station);
         PrintingService.update(connection, "UPDATE printing_settings SET last_run_at=?, last_run_count=3, last_run_error='' WHERE tenant_id=?", "2026-03-04T05:08:00.000000001Z", "tenant-a");
      }
      JSONObject answers = new JSONObject();
      answers.put("devices", service.devices());
      answers.put("printers", service.printers(station));
      answers.put("retention", service.getRetentionSettings());
      answers.put("job", service.getJob("00000000-0000-4000-8000-000000000003"));
      answers.put("byKey", service.findByIdempotencyKey("key-2"));
      JSONObject newest = service.jobsPage(2, null);
      answers.put("history", newest);
      answers.put("historyCursor", new JSONObject(new String(Base64.getUrlDecoder().decode(newest.getString("nextCursor")), StandardCharsets.UTF_8)));
      answers.put("historyNext", service.jobsPage(2, newest.getString("nextCursor")));
      answers.put("queued", service.queuedJobs(station));
      answers.put("acceptance", service.findRetained(RETAINED, null));
      answers.put("observation", service.retainedObservation(RETAINED, "observed-r"));
      answers.put("command", service.getDeviceCommand(station, "00000000-0000-4000-8000-00000000000b"));
      JSONObject commands = service.deviceCommandsPage(station, 2, null);
      answers.put("commands", commands);
      answers.put("commandsNext", service.deviceCommandsPage(station, 2, commands.getString("nextCursor")));
      answers.put("claim", service.claim(station));
      JSONObject poll = service.deviceControlPoll(station, poll());
      poll.put("serverTime", "<now>");
      answers.put("poll", poll);
      answers.put("commandAfterPoll", service.getDeviceCommand(station, "00000000-0000-4000-8000-00000000000b"));
      assertEquals(EXPECTED.strip(), canonical(answers, 0).replace(station, "<station>").replace(printerRow, "<printer>"));
   }



   /***************************************************************************
    ** A control poll of a connector that supports remote inventory refresh.
    ***************************************************************************/
   private static JSONObject poll()
   {
      return new JSONObject().put("controlVersion", 1).put("agentVersion", "test").put("capabilities", new JSONArray(List.of("REFRESH_INVENTORY"))).put("lastAppliedRevision", 0);
   }



   /***************************************************************************
    ** JSON with its keys in order and one value to a line, so that two answers
    ** are equal exactly when every name and every character of every value is.
    ***************************************************************************/
   private static String canonical(Object value, int depth)
   {
      String indent = "  ".repeat(depth + 1);
      if(value instanceof JSONObject object)
      {
         if(object.isEmpty())
         {
            return "{}";
         }
         StringBuilder text = new StringBuilder("{\n");
         for(String key : new TreeSet<>(object.keySet()))
         {
            text.append(indent).append(JSONObject.quote(key)).append(": ").append(canonical(object.get(key), depth + 1)).append(",\n");
         }
         return text.replace(text.length() - 2, text.length(), "\n").append("  ".repeat(depth)).append("}").toString();
      }
      if(value instanceof JSONArray array)
      {
         if(array.isEmpty())
         {
            return "[]";
         }
         StringBuilder text = new StringBuilder("[\n");
         for(Object element : array)
         {
            text.append(indent).append(canonical(element, depth + 1)).append(",\n");
         }
         return text.replace(text.length() - 2, text.length(), "\n").append("  ".repeat(depth)).append("]").toString();
      }
      return JSONObject.valueToString(value);
   }
}
