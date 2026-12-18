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
import java.sql.Connection;
import java.sql.SQLException;
import org.jspecify.annotations.Nullable;


/***************************************************************************
 ** The one realtime connection a device holds, recorded on its row so every
 ** node of an application reads the same answer. Each statement is a single
 ** guarded update: the newest connection takes the row, and only the
 ** connection named on the row can renew, mark or clear it. A node that
 ** stops without clearing its row is forgotten when the lease expires.
 **
 ** Lease times are epoch milliseconds from the writing node's clock, compared
 ** with the reading node's clock; nodes are expected to keep ordinary clock
 ** synchronization, and the lease (the heartbeat timeout) is tens of seconds.
 ***************************************************************************/
final class PrintingRealtimeConnections
{
   private final DataSource source;
   private final String tenant;


   /** Bind to the same immutable tenant and pool as the queue. */
   PrintingRealtimeConnections(DataSource source, String tenant)
   {
      this.source = source;
      this.tenant = tenant;
   }


   /** Additive, nullable or defaulted columns: a previous release keeps working on the new schema. */
   static void initialize(Connection connection) throws SQLException
   {
      for(String sql : new String[] {
         "ALTER TABLE printing_device ADD COLUMN IF NOT EXISTS realtime_connection_id VARCHAR(36)",
         "ALTER TABLE printing_device ADD COLUMN IF NOT EXISTS realtime_connection_node VARCHAR(200)",
         "ALTER TABLE printing_device ADD COLUMN IF NOT EXISTS realtime_connection_ready INTEGER DEFAULT 0 NOT NULL",
         "ALTER TABLE printing_device ADD COLUMN IF NOT EXISTS realtime_connection_expires_epoch_ms BIGINT"
      })
      {
         PrintingService.update(connection, sql);
      }
   }


   /** The newest authenticated connection takes the device; it must apply state and settings again before it is ready. */
   void acquire(String device, String connectionId, String node, long expiresAt) throws SQLException
   {
      try(Connection connection = source.getConnection())
      {
         PrintingService.update(connection, "UPDATE printing_device SET realtime_connection_id=?, realtime_connection_node=?, realtime_connection_ready=0, realtime_connection_expires_epoch_ms=?, modify_date=? WHERE tenant_id=? AND id=?",
            connectionId, node.length() > 200 ? node.substring(0, 200) : node, expiresAt, PrintingTimes.now(), tenant, device);
      }
   }


   /** Extend the lease; false means another connection, on this node or another, has taken the device. */
   boolean renew(String device, String connectionId, long expiresAt) throws SQLException
   {
      try(Connection connection = source.getConnection())
      {
         return PrintingService.update(connection, "UPDATE printing_device SET realtime_connection_expires_epoch_ms=?, modify_date=? WHERE tenant_id=? AND id=? AND realtime_connection_id=?", expiresAt, PrintingTimes.now(), tenant, device, connectionId) == 1;
      }
   }


   /** Record that this connection acknowledged everything it was sent; false means it was replaced first. */
   boolean ready(String device, String connectionId, long expiresAt) throws SQLException
   {
      try(Connection connection = source.getConnection())
      {
         return PrintingService.update(connection, "UPDATE printing_device SET realtime_connection_ready=1, realtime_connection_expires_epoch_ms=?, modify_date=? WHERE tenant_id=? AND id=? AND realtime_connection_id=?", expiresAt, PrintingTimes.now(), tenant, device, connectionId) == 1;
      }
   }


   /** Clear only this connection's row; a replacement is never removed by a late close. */
   void release(String device, String connectionId) throws SQLException
   {
      try(Connection connection = source.getConnection())
      {
         PrintingService.update(connection, "UPDATE printing_device SET realtime_connection_id=NULL, realtime_connection_node=NULL, realtime_connection_ready=0, realtime_connection_expires_epoch_ms=NULL, modify_date=? WHERE tenant_id=? AND id=? AND realtime_connection_id=?",
            PrintingTimes.now(), tenant, device, connectionId);
      }
   }


   /***************************************************************************
    ** Whether a connection other than the caller's own holds the device, has
    ** an unexpired lease, and the device has acknowledged the current desired
    ** state and the current settings. This is the claim gate for a request
    ** that reached a node which does not hold the device's socket.
    ***************************************************************************/
   boolean readyElsewhere(String device, @Nullable String localConnectionId, long now) throws SQLException
   {
      try(Connection connection = source.getConnection())
      {
         return !PrintingService.query(connection, "SELECT d.id FROM printing_device d JOIN printing_settings s ON s.tenant_id=d.tenant_id WHERE d.tenant_id=? AND d.id=?"
            + " AND d.enabled=1 AND d.revoked_at IS NULL AND d.removed_at IS NULL AND d.realtime_connection_id IS NOT NULL AND d.realtime_connection_id<>?"
            + " AND d.realtime_connection_ready=1 AND d.realtime_connection_expires_epoch_ms>? AND d.control_applied_revision=d.control_revision AND d.realtime_applied_revision=s.realtime_revision",
            tenant, device, localConnectionId == null ? "" : localConnectionId, now).isEmpty();
      }
   }
}
